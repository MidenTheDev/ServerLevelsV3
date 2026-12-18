package us.to.midensthings.serverLevels;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.api.ExpCurve;
import us.to.midensthings.serverLevels.api.ExpSource;
import us.to.midensthings.serverLevels.api.LeaderboardEntry;
import us.to.midensthings.serverLevels.api.ServerLevelsAPI;
import us.to.midensthings.serverLevels.customevents.LevelSystemRegisterEvent;
import us.to.midensthings.serverLevels.customevents.LevelSystemUnregisterEvent;
import us.to.midensthings.serverLevels.customevents.PlayerJoinSystemEvent;
import us.to.midensthings.serverLevels.customevents.PlayerLeaveSystemEvent;
import us.to.midensthings.serverLevels.data.DatabaseManager;
import us.to.midensthings.serverLevels.data.ExpRateLimiter;
import us.to.midensthings.serverLevels.data.LevelSystemRegistry;
import us.to.midensthings.serverLevels.data.PlayerLoader;
import us.to.midensthings.serverLevels.systems.ExpCurveRegistry;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;
import us.to.midensthings.serverLevels.util.EntityUtil;
import us.to.midensthings.serverLevels.util.Tasks;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToDoubleFunction;

/***
 * ServerLevels' implementation of its API, registered with Bukkit's ServicesManager. ServerLevels' own commands and exp gains
 * go through it too, so events are called the same way for everyone.
 */
@ApiStatus.Internal
public final class ServerLevelsAPIImpl implements ServerLevelsAPI {
    private final ServerLevels plugin;

    ServerLevelsAPIImpl(ServerLevels plugin) {
        this.plugin = plugin;
    }

    private LevelSystemRegistry registry() {
        return plugin.getLevelSystemRegistry();
    }

    // Level systems

    @Override
    public @Nullable LevelSystem getLevelSystem(@NotNull String name) {
        return registry().getLevelSystem(name);
    }

    @Override
    public @NotNull Collection<LevelSystem> getLevelSystems() {
        return List.copyOf(registry().getAllSystems());
    }

    @Override
    public void registerLevelSystem(@NotNull LevelSystem levelSystem) {
        String name = levelSystem.getSystemName();
        if (!LevelSystemRegistry.isValidSystemName(name)) {
            throw new IllegalArgumentException("Invalid level system name '" + name + "', use letters, numbers and underscores");
        }
        LevelSystem replaced;
        synchronized (LevelSystemRegistry.NAME_LOCK) {
            LevelSystemRegistry registry = registry();
            LevelSystem existing = registry.getLevelSystemIgnoreCase(name);
            // A system from a file with exactly this name is replaced, it uses the same table. Anything else is a clash
            if (existing != null && (registry.isPluginSystem(existing.getSystemName()) || !existing.getSystemName().equals(name))) {
                throw new IllegalArgumentException("A level system named '" + existing.getSystemName() + "' is already registered");
            }
            // Queued on the database thread before anything that loads players into the system
            plugin.getDatabaseManager().createTable(name);
            replaced = registry.registerPluginSystem(levelSystem);
            if (replaced != null && replaced != levelSystem) {
                // Same table, so the players' cached data carries over
                levelSystem.setPlayerCache(replaced.getPlayerCache());
            }
        }
        plugin.getLogger().info("Registered level system " + name + (replaced != null ? ", replacing the one from systems/" + name + ".yml" : ""));
        Bukkit.getOnlinePlayers().forEach(PlayerLoader::loadOnlinePlayerSafely);
        Tasks.runGlobal(() -> new LevelSystemRegisterEvent(levelSystem, false).callEvent());
    }

    @Override
    public boolean unregisterLevelSystem(@NotNull String name) {
        LevelSystem removed;
        synchronized (LevelSystemRegistry.NAME_LOCK) {
            removed = registry().unregisterLevelSystem(name);
        }
        if (removed == null) {
            return false;
        }
        removed.getPlayerCache().unloadAllPlayers();
        plugin.getLogger().info("Unregistered level system " + name);
        Tasks.runGlobal(() -> new LevelSystemUnregisterEvent(removed).callEvent());
        return true;
    }

    // Players

    @Override
    public @Nullable LeveledPlayer getLeveledPlayer(@NotNull Player player, @NotNull String system) {
        LevelSystem levelSystem = getLevelSystem(system);
        return levelSystem == null ? null : levelSystem.getPlayerCache().getLeveledPlayer(player.getUniqueId());
    }

    @Override
    public @NotNull CompletableFuture<@Nullable LeveledPlayer> getLeveledPlayer(@NotNull UUID uuid, @NotNull String system) {
        return LeveledPlayer.fromUuidAsync(uuid, system);
    }

    @Override
    public @NotNull CompletableFuture<@Nullable LeveledPlayer> addPlayer(@NotNull UUID uuid, @NotNull String system) {
        return addPlayer(uuid, system, PlayerJoinSystemEvent.Reason.PLUGIN);
    }

    /***
     * Adds the player to the system, see addPlayer(UUID, String)
     */
    public CompletableFuture<LeveledPlayer> addPlayer(UUID uuid, String system, PlayerJoinSystemEvent.Reason reason) {
        LevelSystem levelSystem = getLevelSystem(system);
        if (levelSystem == null) {
            return CompletableFuture.completedFuture(null);
        }
        LeveledPlayer cached = levelSystem.getPlayerCache().getLeveledPlayer(uuid);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        double expMultiplier = PlayerLoader.readExpMultiplier(Bukkit.getOfflinePlayer(uuid).getPersistentDataContainer(), system);
        CompletableFuture<LeveledPlayer> result = new CompletableFuture<>();
        plugin.getDatabaseManager().addPlayer(uuid, system, expMultiplier).whenComplete((added, error) -> {
            if (error != null) {
                result.completeExceptionally(error);
                return;
            }
            if (added.player() == null) {
                result.complete(null);
                return;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) {
                // Offline, nothing to cache
                if (added.added()) {
                    Tasks.runGlobal(() -> new PlayerJoinSystemEvent(added.player(), reason).callEvent());
                }
                result.complete(added.player());
                return;
            }
            // Cached on the player's own thread, so it can't happen at the same time as their quit
            Tasks.runForPlayer(player, () -> {
                LevelSystem current = getLevelSystem(system);
                LeveledPlayer lp = added.player();
                if (current != null && Bukkit.getPlayer(uuid) == player && !current.getPlayerCache().putIfAbsent(uuid, lp)) {
                    // Loaded by something else in the meantime, e.g. a reload
                    lp = current.getPlayerCache().getLeveledPlayer(uuid);
                }
                if (added.added() && lp != null) {
                    new PlayerJoinSystemEvent(lp, reason).callEvent();
                }
                result.complete(lp);
            }, () -> result.complete(added.player()));
        });
        return result;
    }

    @Override
    public @NotNull CompletableFuture<Boolean> removePlayer(@NotNull UUID uuid, @NotNull String system) {
        return removePlayer(uuid, system, PlayerLeaveSystemEvent.Reason.PLUGIN);
    }

    /***
     * Removes the player from the system, see removePlayer(UUID, String)
     */
    public CompletableFuture<Boolean> removePlayer(UUID uuid, String system, PlayerLeaveSystemEvent.Reason reason) {
        LevelSystem levelSystem = getLevelSystem(system);
        if (levelSystem == null) {
            return CompletableFuture.completedFuture(false);
        }
        // Dropped from the cache without saving, so the deleted data isn't written back
        LeveledPlayer removed = levelSystem.getPlayerCache().getLeveledPlayer(uuid);
        levelSystem.getPlayerCache().deletePlayer(uuid);
        return plugin.getDatabaseManager().removePlayer(uuid, system).thenApply(deleted -> {
            if (deleted || removed != null) {
                Runnable callEvent = () -> new PlayerLeaveSystemEvent(uuid, system, removed, reason).callEvent();
                Player player = Bukkit.getPlayer(uuid);
                if (player != null) {
                    Tasks.runForPlayer(player, callEvent);
                } else {
                    Tasks.runGlobal(callEvent);
                }
            }
            return deleted || removed != null;
        });
    }

    // Exp

    @Override
    public void giveExp(@NotNull Player player, @NotNull ExpSource source, @NotNull String key, @NotNull ToDoubleFunction<LevelSystem> expPerSystem) {
        // NPCs don't get exp
        if (EntityUtil.isNPC(player)) {
            return;
        }
        Map<LevelSystem, Double> baseExp = new LinkedHashMap<>();
        for (LevelSystem system : registry().getAllSystems()) {
            double exp = expPerSystem.applyAsDouble(system);
            if (exp != 0) {
                baseExp.put(system, exp);
            }
        }
        if (baseExp.isEmpty()) {
            // No system gives exp for this, so it isn't recorded as a repeat either
            return;
        }
        // One action counts as one repeat, however many systems give exp
        ExpRateLimiter.Gain gain = plugin.getExpRateLimiter().recordGain(player, source, key);
        Map<LevelSystem, Double> expBySystem = new LinkedHashMap<>();
        baseExp.forEach((system, exp) -> expBySystem.put(system, exp * gain.multiplierFor(system)));

        // On Folia the player could be in another region, e.g. a killer standing across a region border
        Tasks.runForPlayer(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            expBySystem.forEach((system, exp) -> {
                LeveledPlayer lp = system.getPlayerCache().getLeveledPlayer(player.getUniqueId());
                // Skipped if the player isn't in this system
                if (lp != null && exp != 0) {
                    lp.gainExp(exp, source, key);
                }
            });
        });
    }

    // Exp curves

    @Override
    public void registerExpCurve(@NotNull String name, @NotNull ExpCurve curve) {
        ExpCurveRegistry.register(name, curve);
        String key = name.trim().toUpperCase(Locale.ROOT);
        // Systems whose file asked for this curve before it was registered (or for an older version of it)
        for (LevelSystem system : registry().getAllSystems()) {
            if (key.equals(system.getExpCurveName()) && !key.equals(ExpCurveRegistry.nameOf(system.getExpCurve()))) {
                system.setExpCurve(curve);
                plugin.getLogger().info("Level system " + system.getSystemName() + " now uses the " + key + " exp curve");
            }
        }
    }

    @Override
    public @Nullable ExpCurve getExpCurve(@NotNull String name) {
        return ExpCurveRegistry.get(name);
    }

    // Leaderboards

    @Override
    public @NotNull CompletableFuture<List<LeaderboardEntry>> getTopPlayers(@NotNull String system, int limit) {
        LevelSystem levelSystem = getLevelSystem(system);
        if (levelSystem == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        return plugin.getDatabaseManager().getTopPlayers(system, limit, cachedStandings(levelSystem));
    }

    @Override
    public @NotNull CompletableFuture<OptionalInt> getRank(@NotNull UUID uuid, @NotNull String system) {
        LevelSystem levelSystem = getLevelSystem(system);
        if (levelSystem == null) {
            return CompletableFuture.completedFuture(OptionalInt.empty());
        }
        return plugin.getDatabaseManager().getRank(uuid, system, cachedStandings(levelSystem));
    }

    // Online players' current level and exp, which may be newer than the database
    private Map<UUID, DatabaseManager.Standing> cachedStandings(LevelSystem levelSystem) {
        Map<UUID, DatabaseManager.Standing> standings = new HashMap<>();
        for (LeveledPlayer lp : levelSystem.getPlayerCache().getCachedPlayers()) {
            synchronized (lp) {
                standings.put(lp.getUuid(), new DatabaseManager.Standing(lp.getLevel(), lp.getExp()));
            }
        }
        return standings;
    }

    // Boosters

    @Override
    public double getBoosterMultiplier(@NotNull String system) {
        return plugin.getBoosterManager().getMultiplier(system);
    }

    @Override
    public @NotNull Duration addBooster(@NotNull String system, double multiplier, @NotNull Duration duration) {
        return plugin.getBoosterManager().addBooster(system, multiplier, duration).startsIn();
    }
}
