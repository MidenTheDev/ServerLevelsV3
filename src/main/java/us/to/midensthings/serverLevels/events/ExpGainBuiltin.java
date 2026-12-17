package us.to.midensthings.serverLevels.events;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import us.to.midensthings.serverLevels.ServerLevels;
import us.to.midensthings.serverLevels.compat.MythicMobsCompat;
import us.to.midensthings.serverLevels.data.ExpRateLimiter;
import us.to.midensthings.serverLevels.data.PlacedBlockTracker;
import us.to.midensthings.serverLevels.systems.BuiltInExpGain;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;
import us.to.midensthings.serverLevels.util.EntityUtil;
import us.to.midensthings.serverLevels.util.Harvestables;
import us.to.midensthings.serverLevels.util.Tasks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/***
 * Gives exp for the built-in sources, set in each system's exp-gain.built-in section. Every handler runs at MONITOR and
 * ignores cancelled events, so actions another plugin blocked (WorldGuard regions, land claims, muted chat, cancelled deaths)
 * don't give exp. MONITOR runs after every other priority, so it sees the final cancelled state. These handlers only read
 * the event, never change it.
 */
public class ExpGainBuiltin implements Listener {
    private final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        // Chat events are async. Level ups run milestone commands and touch player data, so handle them on the player's thread
        Tasks.runForPlayer(p, () -> {
            if (p.isOnline()) {
                give(p, BuiltInExpGain.CHAT, "chat", LevelSystem::getExpOnChat);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobKill(EntityDeathEvent event) {
        Player p = event.getEntity().getKiller();
        // Breaking an armor stand also fires this event, with the player as the killer
        if (p == null || !EntityUtil.canGiveExp(event.getEntity())) {
            return;
        }

        // Player was killed
        // Normally a separate event, but EntityDeathEvent and PlayerDeathEvent both fire when a player dies, so this is required
        if (event.getEntity() instanceof Player victim) {
            // Repeats are counted per victim, so killing the same player over and over gives less exp
            give(p, BuiltInExpGain.PLAYER_KILL, victim.getUniqueId().toString(), LevelSystem::getExpOnPlayerKill);
            return;
        }

        // Other entity was killed. Mythic mobs use the system's exp-gain.mythicmobs section, left out means no exp
        boolean isMythicMob = plugin.enabledCompats.contains("MythicMobs") && plugin.getMythicMobsCompat().isMythicMob(event.getEntity());
        boolean fromSpawner = EntityUtil.isFromSpawner(event.getEntity());
        String mobKey = isMythicMob ? plugin.getMythicMobsCompat().getMobName(event.getEntity()) : event.getEntityType().name();

        give(p, BuiltInExpGain.KILL, String.valueOf(mobKey), system -> {
            if (!isMythicMob) {
                // Vanilla mob, use the exp for the mob from the system's mobs section, adjusted if it came from a mob spawner
                return system.getMobKillExp(event.getEntityType(), fromSpawner);
            }
            MythicMobsCompat mmComp = plugin.getMythicMobsCompat();
            String systemName = system.getSystemName();
            double exp = mmComp.getConfig().getDouble(systemName + ".kill");
            if (mmComp.getConfig().isConfigurationSection(systemName + ".mobs")) {
                for (String mob : mmComp.getConfig().getConfigurationSection(systemName + ".mobs").getKeys(false)) {
                    if (mob.equals(mobKey)) {
                        exp = mmComp.getConfig().getDouble(systemName + ".mobs." + mob);
                    }
                }
            }
            return fromSpawner ? exp * system.getSpawnerMobMultiplier() : exp;
        });
    }

    /***
     * Crops give harvest-crop exp when fully grown, and never block-break exp. Plants that grow or spread on their own give
     * harvest-crop exp for each block that grew naturally. Everything else gives block-break exp. Blocks placed by players
     * give neither in systems with ignore-placed-blocks on.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        Block block = event.getBlock();
        Material type = block.getType();
        PlacedBlockTracker tracker = plugin.getPlacedBlockTracker();

        switch (Harvestables.kind(type)) {
            case IGNORED -> tracker.setPlaced(block, false);
            case CROP -> {
                boolean placed = tracker.isPlaced(block);
                tracker.setPlaced(block, false);
                if (Harvestables.isFullyGrown(block.getBlockData())) {
                    give(p, BuiltInExpGain.HARVEST_CROP, type.name(),
                            system -> placed && system.ignoresPlacedBlocks() ? 0 : system.getHarvestExp(type));
                }
            }
            case GROWN_PLANT -> {
                // Breaking a tall plant like sugar cane breaks every block of it above too, each one counts.
                // The marks are read before clearing, the blocks above break without an event
                List<Block> broken = Harvestables.brokenWith(block);
                List<Material> types = new ArrayList<>(broken.size());
                List<Boolean> placed = new ArrayList<>(broken.size());
                for (Block brokenBlock : broken) {
                    types.add(brokenBlock.getType());
                    placed.add(tracker.isPlaced(brokenBlock));
                    tracker.setPlaced(brokenBlock, false);
                }
                give(p, BuiltInExpGain.HARVEST_CROP, type.name(), system -> {
                    double exp = 0;
                    for (int i = 0; i < types.size(); i++) {
                        if (!(placed.get(i) && system.ignoresPlacedBlocks())) {
                            exp += system.getHarvestExp(types.get(i));
                        }
                    }
                    return exp;
                });
            }
            case NONE -> {
                boolean placed = tracker.isPlaced(block);
                tracker.setPlaced(block, false);
                // Check if player was using silk touch or not
                boolean silkTouch = p.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SILK_TOUCH) != 0;
                // ItemsAdder and CraftEngine blocks are made from vanilla blocks, but use their own exp, never the vanilla block's
                String customBlockId = plugin.getCustomBlockId(block);
                give(p, BuiltInExpGain.BLOCK_BREAK, customBlockId != null ? customBlockId : type.name(), system -> {
                    if (placed && system.ignoresPlacedBlocks()) {
                        return 0;
                    }
                    return customBlockId != null ? system.getCustomBlockBreakExp(customBlockId, silkTouch) : system.getBlockBreakExp(type, silkTouch);
                });
            }
        }
    }

    // Right clicking sweet berry bushes and glow berries. Harvesting by breaking them is handled above
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHarvest(PlayerHarvestBlockEvent event) {
        Block block = event.getHarvestedBlock();
        Material type = block.getType();
        boolean placed = plugin.getPlacedBlockTracker().isPlaced(block);
        give(event.getPlayer(), BuiltInExpGain.HARVEST_CROP, type.name(),
                system -> placed && system.ignoresPlacedBlocks() ? 0 : system.getHarvestExp(type));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        Block block = event.getBlock();
        if (plugin.hasCustomBlocks()) {
            // ItemsAdder and CraftEngine may turn the block into their custom block after this event, so check a tick later.
            // The block is read on the thread that owns it, then the exp is given on the player's thread (they may have moved)
            Tasks.runAtLater(block.getLocation(), 1, () -> {
                Material type = block.getType();
                String customBlockId = plugin.getCustomBlockId(block);
                Tasks.runForPlayer(p, () -> {
                    if (p.isOnline()) {
                        giveBlockPlaceExp(p, type, customBlockId);
                    }
                });
            });
            return;
        }
        giveBlockPlaceExp(p, block.getType(), null);
    }

    private void giveBlockPlaceExp(Player p, Material type, String customBlockId) {
        give(p, BuiltInExpGain.BLOCK_PLACE, customBlockId != null ? customBlockId : type.name(),
                system -> customBlockId != null ? system.getCustomBlockPlaceExp(customBlockId) : system.getBlockPlaceExp(type));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }
        String caught = event.getCaught() instanceof Item item ? item.getItemStack().getType().name() : "fish";
        give(event.getPlayer(), BuiltInExpGain.FISH, caught, system -> system.getBuiltInExp(BuiltInExpGain.FISH));
    }

    // Vanilla enchanting tables
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        give(event.getEnchanter(), BuiltInExpGain.ENCHANT, event.getItem().getType().name(),
                system -> system.getBuiltInExp(BuiltInExpGain.ENCHANT));
    }

    // Per item taken out of a furnace, smoker or blast furnace
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSmelt(FurnaceExtractEvent event) {
        int amount = event.getItemAmount();
        if (amount <= 0) {
            return;
        }
        give(event.getPlayer(), BuiltInExpGain.SMELT, event.getItemType().name(),
                system -> system.getBuiltInExp(BuiltInExpGain.SMELT) * amount);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent event) {
        if (event.getBreeder() instanceof Player p) {
            give(p, BuiltInExpGain.BREED, event.getEntityType().name(), system -> system.getBuiltInExp(BuiltInExpGain.BREED));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent event) {
        if (event.getOwner() instanceof Player p) {
            give(p, BuiltInExpGain.TAME, event.getEntityType().name(), system -> system.getBuiltInExp(BuiltInExpGain.TAME));
        }
    }

    // Each trade with a villager or wandering trader
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent event) {
        give(event.getPlayer(), BuiltInExpGain.TRADE, event.getTrade().getResult().getType().name(),
                system -> system.getBuiltInExp(BuiltInExpGain.TRADE));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent event) {
        give(event.getPlayer(), BuiltInExpGain.SHEAR, event.getEntity().getType().name(),
                system -> system.getBuiltInExp(BuiltInExpGain.SHEAR));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        // Recipe unlocks and other hidden advancements have no display, only count the ones players see
        if (event.getAdvancement().getDisplay() == null) {
            return;
        }
        give(event.getPlayer(), BuiltInExpGain.ADVANCEMENT, event.getAdvancement().getKey().asString(),
                system -> system.getBuiltInExp(BuiltInExpGain.ADVANCEMENT));
    }

    // Per point of vanilla exp from exp orbs, after mending has used its share
    @EventHandler(priority = EventPriority.MONITOR)
    public void onVanillaExp(PlayerExpChangeEvent event) {
        int amount = event.getAmount();
        if (amount <= 0 || !(event.getSource() instanceof ExperienceOrb)) {
            return;
        }
        give(event.getPlayer(), BuiltInExpGain.VANILLA_EXP, "orb", system -> system.getBuiltInExp(BuiltInExpGain.VANILLA_EXP) * amount);
    }

    /***
     * Gives each system its exp for one action. The exp is worked out on this thread (the event's), then given on the thread
     * that owns the player, right away if that's this one. On Folia the player could be in another region, e.g. a killer
     * standing across a region border. One action counts as one repeat for the rate limiter, however many systems give exp.
     * @param key what was done, e.g. the mob type or block, repeats are counted per key
     * @param expFor the exp before the rate limiter for each system, 0 for none
     */
    private void give(Player p, BuiltInExpGain gainType, String key, ToDoubleFunction<LevelSystem> expFor) {
        // NPCs don't get exp
        if (p == null || EntityUtil.isNPC(p)) {
            return;
        }
        Map<LevelSystem, Double> baseExp = new LinkedHashMap<>();
        for (LevelSystem system : plugin.getLevelSystemRegistry().getAllSystems()) {
            double exp = expFor.applyAsDouble(system);
            if (exp != 0) {
                baseExp.put(system, exp);
            }
        }
        if (baseExp.isEmpty()) {
            // No system gives exp for this, so it isn't recorded as a repeat either
            return;
        }
        ExpRateLimiter.Gain gain = plugin.getExpRateLimiter().recordGain(p, gainType.getRateLimiterSource(), key);
        Map<LevelSystem, Double> expBySystem = new LinkedHashMap<>();
        baseExp.forEach((system, exp) -> expBySystem.put(system, exp * gain.multiplierFor(system)));

        Tasks.runForPlayer(p, () -> {
            if (p.isOnline()) {
                expBySystem.forEach((system, exp) -> giveExp(p, system, exp));
            }
        });
    }

    // Adds the exp to the player in the system, autosave writes it to the database. Does nothing if the exp is 0 or the player isn't in the system
    private void giveExp(Player p, LevelSystem system, double expToAdd) {
        if (expToAdd == 0) {
            return;
        }
        LeveledPlayer lp = LeveledPlayer.fromPlayer(p, system.getSystemName());
        if (lp == null) {
            // Player isn't in this system
            return;
        }
        lp.gainExp(expToAdd);
    }
}
