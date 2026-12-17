package us.to.midensthings.serverLevels.data;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.FallingBlock;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import us.to.midensthings.serverLevels.ServerLevels;
import us.to.midensthings.serverLevels.util.Harvestables;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/***
 * Remembers which blocks were placed by players, so breaking them doesn't give exp (stops placing and breaking the same
 * block over and over, or mining a cobblestone generator). Level systems choose whether to use it with ignore-placed-blocks.
 * <p>
 * Each chunk stores its placed blocks in its own persistent data, one bitmap (4096 bits) per 16 block tall section that has
 * any, so they're saved and loaded with the world and cost about 512 bytes per section. Decoded sections are cached while
 * the chunk is loaded, and every change is written straight back.
 * <p>
 * Blocks that grow or spread on their own (crops, sugar cane, mushrooms, trees, ...) are natural, so growth clears the mark.
 * Blocks that move (pistons, falling sand) take their mark with them, and blocks that are destroyed lose it.
 * <p>
 * Every method must be called on the thread that owns the block (the main thread on Paper).
 */
public class PlacedBlockTracker implements Listener {
    private final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);

    private static final int SECTION_LONGS = 64;
    // Marks a section that's been looked up and has no placed blocks, so its data isn't read again
    private static final long[] EMPTY = new long[0];
    // On a falling block, whether the block it came from was placed
    private final NamespacedKey fallingPlacedKey = new NamespacedKey(plugin, "falling_placed");
    private final Map<Integer, NamespacedKey> sectionKeys = new ConcurrentHashMap<>();

    // Blocks made when lava and water meet. Made by players' generators far more than naturally, so they count as placed
    private static final Set<Material> FLUID_FORMED = EnumSet.of(Material.COBBLESTONE, Material.STONE, Material.OBSIDIAN, Material.BASALT);

    // World -> chunk key -> section y -> bitmap. A chunk's sections are only used by the thread that owns the chunk
    private final Map<UUID, Map<Long, Map<Integer, long[]>>> cache = new ConcurrentHashMap<>();

    /***
     * @return whether the block was placed by a player
     */
    public boolean isPlaced(Block block) {
        long[] bits = section(block, false);
        if (bits == null) {
            return false;
        }
        int index = index(block);
        return (bits[index >>> 6] & (1L << (index & 63))) != 0;
    }

    /***
     * Marks the block as placed by a player, or natural
     */
    public void setPlaced(Block block, boolean placed) {
        long[] bits = section(block, placed);
        if (bits == null) {
            // Not placed, and nothing in its section is
            return;
        }
        int index = index(block);
        long mask = 1L << (index & 63);
        long before = bits[index >>> 6];
        long after = placed ? before | mask : before & ~mask;
        if (before == after) {
            return;
        }
        bits[index >>> 6] = after;
        save(block, bits);
    }

    private static int index(Block block) {
        return ((block.getY() & 15) << 8) | ((block.getZ() & 15) << 4) | (block.getX() & 15);
    }

    // The section's bitmap, read from the chunk the first time. Null if nothing in it is placed, unless create is true
    private long[] section(Block block, boolean create) {
        Chunk chunk = block.getChunk();
        Map<Integer, long[]> sections = cache
                .computeIfAbsent(block.getWorld().getUID(), uid -> new ConcurrentHashMap<>())
                .computeIfAbsent(chunk.getChunkKey(), key -> new HashMap<>());
        int sectionY = block.getY() >> 4;
        long[] bits = sections.get(sectionY);
        if (bits == null) {
            long[] stored = chunk.getPersistentDataContainer().get(sectionKey(sectionY), PersistentDataType.LONG_ARRAY);
            bits = stored != null && stored.length == SECTION_LONGS ? stored : EMPTY;
            sections.put(sectionY, bits);
        }
        if (bits == EMPTY) {
            if (!create) {
                return null;
            }
            bits = new long[SECTION_LONGS];
            sections.put(sectionY, bits);
        }
        return bits;
    }

    private void save(Block block, long[] bits) {
        PersistentDataContainer pdc = block.getChunk().getPersistentDataContainer();
        NamespacedKey key = sectionKey(block.getY() >> 4);
        for (long word : bits) {
            if (word != 0) {
                pdc.set(key, PersistentDataType.LONG_ARRAY, bits.clone());
                return;
            }
        }
        // Nothing left in the section
        pdc.remove(key);
        Map<Long, Map<Integer, long[]>> chunks = cache.get(block.getWorld().getUID());
        Map<Integer, long[]> sections = chunks == null ? null : chunks.get(block.getChunk().getChunkKey());
        if (sections != null) {
            sections.put(block.getY() >> 4, EMPTY);
        }
    }

    private NamespacedKey sectionKey(int sectionY) {
        return sectionKeys.computeIfAbsent(sectionY,
                y -> new NamespacedKey(plugin, "placed_blocks_" + (y < 0 ? "n" + (-y) : String.valueOf(y))));
    }

    private void clear(Collection<Block> blocks) {
        blocks.forEach(block -> setPlaced(block, false));
    }

    private void clearStates(Collection<BlockState> states) {
        states.forEach(state -> setPlaced(state.getBlock(), false));
    }

    // ---- Unloading ----

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Map<Long, Map<Integer, long[]>> chunks = cache.get(event.getWorld().getUID());
        if (chunks != null) {
            chunks.remove(event.getChunk().getChunkKey());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        cache.remove(event.getWorld().getUID());
    }

    // ---- Placing ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        setPlaced(block, true);
        // The other half of doors, tall flowers and beds is set after this event, without its own event.
        // Stairs and trapdoors use half for which way up they are. Crops (pitcher pods) grow their top half later, naturally
        BlockData data = block.getBlockData();
        if (data instanceof Bisected bisected && !(data instanceof org.bukkit.block.data.type.Stairs)
                && !(data instanceof org.bukkit.block.data.type.TrapDoor) && !(data instanceof org.bukkit.block.data.Ageable)) {
            setPlaced(block.getRelative(bisected.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN), true);
        } else if (data instanceof Bed bed) {
            setPlaced(block.getRelative(bed.getPart() == Bed.Part.FOOT ? bed.getFacing() : bed.getFacing().getOppositeFace()), true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMultiPlace(BlockMultiPlaceEvent event) {
        event.getReplacedBlockStates().forEach(state -> setPlaced(state.getBlock(), true));
    }

    // ---- Blocks destroyed without a player breaking them. Breaking is handled by ExpGainBuiltin, which reads the mark first ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        clear(event.blockList());
        setPlaced(event.getBlock(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        clear(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        setPlaced(event.getBlock(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        setPlaced(event.getBlock(), false);
    }

    // Sugar cane losing its support, crops washed away, and other blocks the game breaks
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent event) {
        setPlaced(event.getBlock(), false);
    }

    // Water or lava flowing into a block washes it away
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        setPlaced(event.getToBlock(), false);
    }

    // Ice and snow melting, fire burning out, coral dying. Only a block that turns into nothing loses its mark,
    // dead coral from placed coral is still placed
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        Material newType = event.getNewState().getType();
        if (newType.isAir() || newType == Material.WATER || newType == Material.LAVA) {
            setPlaced(event.getBlock(), false);
        }
    }

    // ---- Forming and growing ----

    // Cobblestone generators and the like count as placed. Snow and ice forming in empty space or water are natural.
    // Anything else (concrete powder hardening) keeps its mark
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        Block block = event.getBlock();
        if (FLUID_FORMED.contains(event.getNewState().getType())) {
            setPlaced(block, true);
        } else if (block.isEmpty() || block.isLiquid()) {
            setPlaced(block, false);
        }
    }

    // Frost walker ice and snow golem trails
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityForm(EntityBlockFormEvent event) {
        if (event.getBlock().isEmpty() || event.getBlock().isLiquid()) {
            setPlaced(event.getBlock(), false);
        }
    }

    // Mushrooms, vines, fire, grass... A block spreading into an empty spot grew naturally. Spreading over an existing
    // block (grass onto placed dirt) keeps that block's mark
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (Harvestables.isNaturalGrowthSpot(event.getBlock())) {
            setPlaced(event.getBlock(), false);
        }
    }

    // Crops getting older, sugar cane and cactus growing taller, melons and pumpkins growing from their stem
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent event) {
        setPlaced(event.getBlock(), false);
    }

    // Bone meal, from a player or a dispenser
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        for (BlockState state : event.getBlocks()) {
            if (Harvestables.isNaturalGrowthSpot(state.getBlock())) {
                setPlaced(state.getBlock(), false);
            }
        }
    }

    // Trees and huge mushrooms and fungi
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        for (BlockState state : event.getBlocks()) {
            if (Harvestables.isNaturalGrowthSpot(state.getBlock())) {
                setPlaced(state.getBlock(), false);
            }
        }
    }

    // ---- Moving ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        movePistonBlocks(event.getBlock(), event.getBlocks(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        movePistonBlocks(event.getBlock(), event.getBlocks(), true);
    }

    private void movePistonBlocks(Block piston, List<Block> moved, boolean retracting) {
        if (moved.isEmpty() || !(piston.getBlockData() instanceof Directional directional)) {
            return;
        }
        // Worked out from the piston's facing, extending pushes blocks the way it faces and retracting pulls them back
        BlockFace direction = retracting ? directional.getFacing().getOppositeFace() : directional.getFacing();
        List<Block> placed = new ArrayList<>();
        for (Block block : moved) {
            if (isPlaced(block)) {
                placed.add(block);
            }
        }
        clear(moved);
        placed.forEach(block -> setPlaced(block.getRelative(direction), true));
    }

    // Sand and gravel keep their mark while they fall. Blocks taken by endermen, ravagers and withers lose theirs
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        Block block = event.getBlock();
        if (event.getEntity() instanceof FallingBlock falling) {
            if (event.getTo().isAir()) {
                // Starting to fall
                if (isPlaced(block)) {
                    falling.getPersistentDataContainer().set(fallingPlacedKey, PersistentDataType.BOOLEAN, true);
                }
                setPlaced(block, false);
            } else {
                // Landing
                setPlaced(block, falling.getPersistentDataContainer().getOrDefault(fallingPlacedKey, PersistentDataType.BOOLEAN, false));
            }
        } else if (event.getTo().isAir()) {
            setPlaced(block, false);
        }
    }

    /***
     * Forgets everything cached, used when the plugin disables. Marks are already saved in the chunks
     */
    public void clearCache() {
        cache.clear();
    }
}
