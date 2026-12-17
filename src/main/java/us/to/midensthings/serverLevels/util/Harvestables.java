package us.to.midensthings.serverLevels.util;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/***
 * Sorts plants into the ones that give harvest-crop exp instead of block-break exp.
 * <ul>
 * <li>Crops: give harvest exp only when fully grown. Never block-break exp, at any stage</li>
 * <li>Grown plants: plants that grow or spread on their own (sugar cane, mushrooms, glow lichen, ...). Give harvest exp
 * for each block that grew naturally. The blocks players placed themselves (the "starter" plant) don't count when the level
 * system ignores placed blocks. Never block-break exp</li>
 * <li>Stems: melon and pumpkin stems give no exp at all, the melon or pumpkin they grow is the harvest</li>
 * </ul>
 */
public final class Harvestables {
    private Harvestables() {}

    public enum Kind {
        // Not a plant handled here, uses block-break
        NONE,
        CROP,
        GROWN_PLANT,
        // Gives no exp from breaking it
        IGNORED
    }

    // Torchflower crops turn into a torchflower when they finish growing, so they're never fully grown as a crop.
    // The torchflower they become is a grown plant
    private static final Set<Material> CROPS = EnumSet.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS, Material.NETHER_WART, Material.COCOA,
            Material.SWEET_BERRY_BUSH, Material.TORCHFLOWER_CROP, Material.PITCHER_CROP);

    private static final Set<Material> STEMS = EnumSet.of(
            Material.MELON_STEM, Material.PUMPKIN_STEM, Material.ATTACHED_MELON_STEM, Material.ATTACHED_PUMPKIN_STEM);

    // Plants that grow upwards, where breaking one also breaks every block of it above
    private static final List<Set<Material>> GROW_UP = List.of(
            EnumSet.of(Material.SUGAR_CANE),
            EnumSet.of(Material.CACTUS, Material.CACTUS_FLOWER),
            EnumSet.of(Material.BAMBOO),
            EnumSet.of(Material.KELP, Material.KELP_PLANT),
            EnumSet.of(Material.TWISTING_VINES, Material.TWISTING_VINES_PLANT));

    // Plants that grow downwards, where breaking one also breaks every block of it below
    private static final List<Set<Material>> GROW_DOWN = List.of(
            EnumSet.of(Material.CAVE_VINES, Material.CAVE_VINES_PLANT),
            EnumSet.of(Material.WEEPING_VINES, Material.WEEPING_VINES_PLANT));

    // Other plants that grow or spread on their own
    private static final Set<Material> OTHER_GROWN_PLANTS = EnumSet.of(
            Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.CRIMSON_FUNGUS, Material.WARPED_FUNGUS,
            Material.GLOW_LICHEN, Material.VINE, Material.MELON, Material.PUMPKIN, Material.SEA_PICKLE,
            Material.CHORUS_PLANT, Material.CHORUS_FLOWER, Material.TORCHFLOWER, Material.BAMBOO_SAPLING);

    private static final Set<Material> GROWN_PLANTS = EnumSet.copyOf(OTHER_GROWN_PLANTS);
    static {
        GROW_UP.forEach(GROWN_PLANTS::addAll);
        GROW_DOWN.forEach(GROWN_PLANTS::addAll);
    }

    // The most blocks of a tall plant counted from one break. Far more than any naturally grown plant reaches
    private static final int MAX_PLANT_LENGTH = 64;

    public static Kind kind(Material type) {
        if (CROPS.contains(type)) {
            return Kind.CROP;
        }
        if (GROWN_PLANTS.contains(type)) {
            return Kind.GROWN_PLANT;
        }
        if (STEMS.contains(type)) {
            return Kind.IGNORED;
        }
        return Kind.NONE;
    }

    /***
     * @return whether the block is a crop or a plant that grows or spreads, so it never gives block-break exp
     */
    public static boolean isPlant(Material type) {
        return kind(type) != Kind.NONE;
    }

    /***
     * @return whether the crop is at its last growth stage
     */
    public static boolean isFullyGrown(BlockData data) {
        return data instanceof Ageable ageable && ageable.getAge() >= ageable.getMaximumAge();
    }

    /***
     * @return the blocks breaking this grown plant removes: the block itself, then for tall plants like sugar cane every
     * block of it above (or below, for hanging vines), which break with it without their own break event
     */
    public static List<Block> brokenWith(Block block) {
        List<Block> blocks = new ArrayList<>();
        blocks.add(block);
        Material type = block.getType();
        BlockFace direction = null;
        Set<Material> family = null;
        for (Set<Material> up : GROW_UP) {
            if (up.contains(type)) {
                direction = BlockFace.UP;
                family = up;
            }
        }
        for (Set<Material> down : GROW_DOWN) {
            if (down.contains(type)) {
                direction = BlockFace.DOWN;
                family = down;
            }
        }
        if (direction == null) {
            return blocks;
        }
        Block next = block.getRelative(direction);
        while (blocks.size() < MAX_PLANT_LENGTH && family.contains(next.getType())) {
            blocks.add(next);
            next = next.getRelative(direction);
        }
        return blocks;
    }

    /***
     * @return whether a block that grows into this spot is natural: the spot is empty, liquid or replaceable (like grass),
     * or already holds a plant or sapling that is growing. Growth over anything else (e.g. moss spreading over stone)
     * keeps the block's placed status
     */
    public static boolean isNaturalGrowthSpot(Block spot) {
        Material type = spot.getType();
        return spot.isEmpty() || spot.isLiquid() || spot.isReplaceable() || isPlant(type) || Tag.SAPLINGS.isTagged(type)
                || type == Material.MANGROVE_PROPAGULE;
    }
}
