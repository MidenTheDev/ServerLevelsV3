package us.to.midensthings.serverLevels.systems;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.ServerLevels;
import us.to.midensthings.serverLevels.api.ExpSource;
import us.to.midensthings.serverLevels.customevents.ExpPauseEvent;
import us.to.midensthings.serverLevels.util.MessageFormatter;
import us.to.midensthings.serverLevels.customevents.ExpGainEvent;
import us.to.midensthings.serverLevels.customevents.LevelDownEvent;
import us.to.midensthings.serverLevels.customevents.LevelUpEvent;
import us.to.midensthings.serverLevels.util.NamespacedKeys;
import us.to.midensthings.serverLevels.util.Tasks;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/***
 Represents the data of a player from a specified level system.
 <p>
 Thread safe: on Folia a player's data can be changed from several threads at once (their own region, the global thread for
 console commands, another admin's region). Exp, level, multiplier and paused are guarded by this object's lock. Level up and
 level down events, ExpGainEvent, messages and milestones run on the thread that owns the player (the main thread on Paper),
 after the lock is released, right away if the change was made on that thread.
 <p>
 Exp gains (gainExp and incrementExp) call ExpGainEvent before the exp is added, which has to happen on the thread that owns
 the player. A gain started on any other thread is passed to that thread, so it happens slightly later: use the returned
 future to know when it's done.
 */
public class LeveledPlayer {
    private static final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);

    // Formats exp for the exp gain message. Reused instead of created on every gain, one per thread since DecimalFormat isn't thread safe
    private static final ThreadLocal<DecimalFormat> EXP_FORMAT = ThreadLocal.withInitial(() -> {
        DecimalFormat df = new DecimalFormat("##.##");
        df.setRoundingMode(RoundingMode.DOWN);
        return df;
    });

    // The level system the player data belongs to
    final String system;
    // the player's UUID
    final UUID uuid;
    // player's current exp. Guarded by this
    double exp;
    // Guarded by this
    double expMultiplier;
    // players current level. Guarded by this
    int level;

    // Whether the player's exp gains from gameplay are paused. Stored in the database
    private boolean paused;

    // Whether exp, level or paused changed since the last save, so autosave can skip players with nothing new
    private volatile boolean dirty = false;



    public LeveledPlayer(String system, UUID uuid, double exp, int level, double expMultiplier) {
        this(system, uuid, exp, level, expMultiplier, false);
    }

    public LeveledPlayer(String system, String uuid, double exp, int level, double expMultiplier) {
        this(system, UUID.fromString(uuid), exp, level, expMultiplier, false);
    }

    public LeveledPlayer(String system, String uuid, double exp, int level, double expMultiplier, boolean paused) {
        this(system, UUID.fromString(uuid), exp, level, expMultiplier, paused);
    }

    public LeveledPlayer(String system, UUID uuid, double exp, int level, double expMultiplier, boolean paused) {
        this.system = system;
        this.uuid = uuid;
        this.exp = exp;
        this.level = level;
        this.expMultiplier = expMultiplier;
        this.paused = paused;
    }

    /***
     * @return whether the player's exp gains from gameplay are paused in this system
     */
    public synchronized boolean isPaused() {
        return paused;
    }

    /***
     * Pauses or unpauses the player's exp gains from gameplay in this system. While paused, gainExp does nothing,
     * but incrementExp and the other setters still work, so admins can still change the player's exp and level.
     * Calls ExpPauseEvent if it changed.
     */
    public void setPaused(boolean paused) {
        synchronized (this) {
            if (this.paused == paused) {
                return;
            }
            this.paused = paused;
            dirty = true;
        }
        runForPlayer(() -> new ExpPauseEvent(this, paused).callEvent());
    }

    /***
     * Gives the player exp earned through gameplay from another plugin, see {@link #gainExp(double, ExpSource, String)}.
     * @return whether the exp was given. If this isn't the player's thread the gain happens on it slightly later, and this
     * returns true unless the player's gains are paused
     */
    public boolean gainExp(double expToAdd) {
        return gainExp(expToAdd, ExpSource.PLUGIN, null).getNow(true);
    }

    /***
     * Gives the player exp earned through gameplay, see {@link #gainExp(double, ExpSource, String)}
     */
    public @NotNull CompletableFuture<Boolean> gainExp(double expToAdd, @NotNull ExpSource source) {
        return gainExp(expToAdd, source, null);
    }

    /***
     * Gives the player exp earned through gameplay, like mining or killing mobs. The system's, the player's and any
     * booster's multipliers are applied, then ExpGainEvent is called. Does nothing while the player is paused, or while they
     * can't gain exp in this system (creative mode or a disabled world, if the system says so).
     * Use incrementExp to give exp regardless of those.
     * <p>
     * This doesn't go through the rate limiter. Use ServerLevelsAPI.giveExp to give exp for an action in every system with
     * the rate limiter, the way ServerLevels' own gains work.
     * @param source where the exp came from
     * @param key what exactly was done, e.g. a block or mob type, or null. Shown in ExpGainEvent
     * @return a future with whether the exp was given, completed right away if this is the player's thread (or they're offline)
     */
    public @NotNull CompletableFuture<Boolean> gainExp(double expToAdd, @NotNull ExpSource source, @Nullable String key) {
        if (isPaused()) {
            plugin.debug(getPlayerName() + " didn't get " + expToAdd + " exp in " + system + ", their exp gains are paused");
            return CompletableFuture.completedFuture(false);
        }
        return addExp(expToAdd, source, key, true);
    }

    /***
     * Gets the player's data in the level system. Online players come from the cache, offline players are loaded from the database.
     * For offline players this waits for the database, so avoid calling it on the main thread for them. Use fromUuidAsync instead.
     * @return the player's data, or null if they aren't in the level system or the system doesn't exist
     */
    public static LeveledPlayer fromUuid(UUID uuid, String systemName) {
        if (plugin.getLevelSystemRegistry().getLevelSystem(systemName) == null) {
            // System doesn't exist
            return null;
        }
        LeveledPlayer lp = plugin.getLevelSystemRegistry().getLevelSystem(systemName).getPlayerCache().getLeveledPlayer(uuid);
        if (lp != null || Bukkit.getPlayer(uuid) != null) {
            return lp;   // online and not cached → not in this system
        }
        return plugin.getDatabaseManager().getLeveledPlayer(uuid, systemName);  // offline lookup (API use)
    }

    /***
     * Gets the player's data in the level system without blocking. Online players come from the cache and complete right away,
     * offline players are loaded from the database in the background.
     * <p>
     * The future may complete on the database thread. Get back to the right thread before using most of the Bukkit API:
     * the player's own scheduler (player.getScheduler()) for player state, or the global region scheduler otherwise.
     * Both work on Paper and Folia. Offline players' data isn't cached, so call save() after changing it.
     * @return a future with the player's data, or null if they aren't in the level system or the system doesn't exist
     */
    public static CompletableFuture<LeveledPlayer> fromUuidAsync(UUID uuid, String systemName) {
        LevelSystem system = plugin.getLevelSystemRegistry().getLevelSystem(systemName);
        if (system == null) {
            // System doesn't exist
            return CompletableFuture.completedFuture(null);
        }
        LeveledPlayer lp = system.getPlayerCache().getLeveledPlayer(uuid);
        if (lp != null || Bukkit.getPlayer(uuid) != null) {
            return CompletableFuture.completedFuture(lp);   // online and not cached → not in this system
        }
        return plugin.getDatabaseManager().getLeveledPlayerAsync(uuid, systemName);
    }


    public String getSystemName() {
        return system;
    }

    public LevelSystem getSystem() {
        return plugin.getLevelSystemRegistry().getLevelSystem(system);
    }

    public UUID getUuid() {
        return uuid;
    }

    public static LeveledPlayer fromPlayer(Player p, String systemName) {
        return fromUuid(p.getUniqueId(),systemName);
    }

    public synchronized int getLevel() {
        return level;
    }

    /***
     * Sets the leveled player's level, kept between 0 and the system's max level.
     * Does NOT adjust exp. Use LeveledPlayer.adjustExp()
     * @param level
     */
    public synchronized void setLevel(int level) {
        this.level = Math.clamp(level, 0, getSystem().getMaxLevel());
        dirty = true;
    }

    /***
     * @return how far the player is through their current level, from 0 to 1. 1 at max level
     */
    public synchronized double getLevelProgress() {
        LevelSystem ls = getSystem();
        if (level >= ls.getMaxLevel()) {
            return 1;
        }
        // Measured from the exp needed to reach the current level to the exp needed for the next one
        double levelStartExp = ls.getExpRequirement(level - 1);
        double nextLevelExp = ls.getExpRequirement(level);
        if (nextLevelExp <= levelStartExp) {
            return 1;
        }
        return Math.clamp((exp - levelStartExp) / (nextLevelExp - levelStartExp), 0, 1);
    }

    /***
     * @return the total exp needed to reach the next level
     */
    public synchronized double getNextLevelExp() {
        return getSystem().getExpRequirement(level);
    }

    public synchronized double getExp() {
        return exp;
    }

    /***
     * Sets the leveled player's exp to the specified value.
     * Does NOT trigger a level up. Use LeveledPlayer.adjustLevel()
     * @param exp
     */
    public synchronized void setExp(double exp) {
        this.exp = exp;
        dirty = true;
    }

    /***
     * Gets the player's exp gain multiplier, 1 for normal exp. Exp the player gains with incrementExp is multiplied by it,
     * the level system's multiplier, and any active booster.
     * @return the multiplier
     */
    public synchronized double getExpMultiplier() {
        return expMultiplier;
    }

    /***
     * Sets the player's exp gain multiplier, 1 for normal exp. Exp the player gains with incrementExp is multiplied by it,
     * the level system's multiplier, and any active booster.
     * @return the multiplier
     */
    public void setExpMultiplier(double expMultiplier) {
        synchronized (this) {
            this.expMultiplier = expMultiplier;
        }
        Player player = getPlayer();
        if (player == null) {
            // Can only store the multiplier on online players
            return;
        }
        // The player's data container belongs to the thread that owns the player
        Tasks.runForPlayer(player, () -> player.getPersistentDataContainer()
                .set(NamespacedKeys.generatePlayerExpMultiplierKey(this.getSystemName()), PersistentDataType.DOUBLE, expMultiplier));
    }

    // The player's name for log messages, or their uuid if they're offline
    private String getPlayerName() {
        Player player = getPlayer();
        return player != null ? player.getName() : uuid.toString();
    }

    public Player getPlayer() {
        return Bukkit.getPlayer(uuid);
    }

    /***
     * Increases the player's exp by the given value, from another plugin. See {@link #incrementExp(double, ExpSource)}
     */
    public void incrementExp(double expToAdd) {
        incrementExp(expToAdd, ExpSource.PLUGIN);
    }

    /***
     * Increases the player's exp by the given value, with the system's, the player's and any booster's multipliers.
     * Works while the player is paused, in creative mode or in a disabled world, unlike gainExp. Calls ExpGainEvent for gains
     * above 0. Triggers level ups. Does NOT save to database.
     * @param source where the exp came from, e.g. ExpSource.COMMAND
     * @return a future with whether the exp was given (false if an ExpGainEvent listener cancelled it), completed right away
     * if this is the player's thread (or they're offline)
     */
    public @NotNull CompletableFuture<Boolean> incrementExp(double expToAdd, @NotNull ExpSource source) {
        return addExp(expToAdd, source, null, false);
    }

    // Adds the exp on the thread that owns the player, so ExpGainEvent can be called there
    private CompletableFuture<Boolean> addExp(double expToAdd, ExpSource source, String key, boolean gameplay) {
        Player player = getPlayer();
        if (player == null || Bukkit.isOwnedByCurrentRegion(player)) {
            return CompletableFuture.completedFuture(addExpNow(player, expToAdd, source, key, gameplay));
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Tasks.runForPlayer(player, () -> {
            try {
                result.complete(addExpNow(player, expToAdd, source, key, gameplay));
            } catch (Throwable t) {
                result.completeExceptionally(t);
                throw t;
            }
        }, () -> result.complete(false));
        return result;
    }

    // Must be on the thread that owns the player, or any thread if they're offline (player is null)
    private boolean addExpNow(Player player, double expToAdd, ExpSource source, String key, boolean gameplay) {
        LevelSystem ls = getSystem();
        if (ls == null) {
            // The system was unregistered
            return false;
        }
        if (gameplay && player != null && !ls.canGainExp(player)) {
            plugin.debug(player.getName() + " didn't get " + expToAdd + " exp in " + system + ", they're in creative/spectator mode or a disabled world");
            return false;
        }
        // An active booster multiplies the total, so a 2x booster doubles whatever the player would normally get
        double boosterMultiplier = plugin.getBoosterManager().getMultiplier(system);
        double playerMultiplier = getExpMultiplier();
        double expGained = expToAdd * ls.getExpMultiplier() * playerMultiplier * boosterMultiplier;
        if (expGained > 0) {
            ExpGainEvent event = new ExpGainEvent(this, expGained, expToAdd, source, key);
            if (!event.callEvent()) {
                plugin.debug(getPlayerName() + "'s " + expGained + " exp in " + system + " was cancelled by another plugin");
                return false;
            }
            expGained = event.getExpGained();
        }

        List<LevelChange> changes;
        synchronized (this) {
            if (plugin.isDebugMode()) {
                plugin.debug(getPlayerName() + " gained " + expGained + " exp in " + system + " from " + source + (key == null ? "" : " (" + key + ")")
                        + " (base " + expToAdd + ", system multiplier " + ls.getExpMultiplier() + " x player multiplier " + playerMultiplier
                        + " x booster " + boosterMultiplier + ")");
            }
            this.exp += expGained;
            dirty = true;
            // Check if exp is under zero, and if it is, set it to zero
            if (exp <= 0) {
                exp = 0;
            }
            changes = adjustLevelLocked(ls);
        }

        if (player == null) {
            // Offline, level up events go to the global thread
            dispatchLevelChanges(ls, changes);
            return true;
        }
        if (ls.showExpGain()) {
            // Show the exp actually gained after multipliers
            String expMsg = ls.getExpGainMsg().replace("%exp%",EXP_FORMAT.get().format(expGained)).replace("%system%",system);
            Component expGainMsg = MessageFormatter.format(player, expMsg);
            player.sendActionBar(expGainMsg);
        }
        fireLevelChanges(ls, changes);
        return true;
    }

    /***
     * Decreases the player's exp by the given value, without exp multipliers.
     * Exp will not go below zero. Triggers level downs. Does NOT save to database.
     * @param expToRemove
     */
    public void decrementExp(double expToRemove) {
        LevelSystem ls = getSystem();
        List<LevelChange> changes;
        synchronized (this) {
            this.exp = Math.max(0, this.exp - expToRemove);
            dirty = true;
            changes = adjustLevelLocked(ls);
        }
        dispatchLevelChanges(ls, changes);
    }

    /***
     * Saves the current player data to the plugin's database.
     * Cached players are autosaved, and saved when they log off, so this is only needed to save right away.
     */
    public void save() {
        // The values are taken and the save is queued under the lock, so saves reach the database in the order they were made
        // and a change made at the same time can't be lost: it either makes it into this save or marks the player dirty again
        synchronized (this) {
            dirty = false;
            plugin.getDatabaseManager().saveLeveledPlayer(this);
        }
    }

    /***
     * Saves the player data to the database only if it changed since the last save.
     * @return true if the player was saved
     */
    public synchronized boolean saveIfDirty() {
        if (!dirty) {
            return false;
        }
        save();
        return true;
    }

    /***
     * @return whether the player's exp or level changed since they were last saved
     */
    public boolean isDirty() {
        return dirty;
    }

    /***
     * Adjusts this player's level according to their exp value.
     * Does nothing if the player is already the appropriate level
     */
    public void adjustLevel() {
        LevelSystem ls = getSystem();
        List<LevelChange> changes;
        synchronized (this) {
            changes = adjustLevelLocked(ls);
        }
        dispatchLevelChanges(ls, changes);
    }

    // A level gained (up) or lost, newLevel is the level after it
    private record LevelChange(boolean up, int newLevel) {}

    // Changes the level to match exp and returns each level gained or lost, in order. Must hold the lock.
    // Events and rewards for the changes are handled by the caller after releasing the lock
    private List<LevelChange> adjustLevelLocked(LevelSystem ls) {
        List<LevelChange> changes = List.of();
        // Negative exp would otherwise make the level down loop below run forever
        if (exp < 0) {
            exp = 0;
        }
        // check if level was DECREASED
        double expForCurrentLevel = ls.getExpRequirement(level-1);
        if (exp < expForCurrentLevel) {

            // While the player has less exp than was required for their current level.
            while (level > 0 && exp < expForCurrentLevel) {
                // decrease level
                level--;
                dirty = true;
                if (changes.isEmpty()) {
                    changes = new ArrayList<>();
                }
                changes.add(new LevelChange(false, level));

                // update exp requirement to reflect new level
                expForCurrentLevel = ls.getExpRequirement(level-1);
            }
        } else {
            // Player must have more exp than required for their current level, check if they have enough to level up
            double expToNextLevel = ls.getExpRequirement(level);

            // While the player has more or equal exp than is required for the next level, up to the max level
            while (level < ls.getMaxLevel() && exp >= expToNextLevel) {
                // increase level
                level++;
                dirty = true;
                if (changes.isEmpty()) {
                    changes = new ArrayList<>();
                }
                changes.add(new LevelChange(true, level));

                // update the exp requirement to reflect new level
                expToNextLevel = ls.getExpRequirement(level);
            }
        }
        return changes;
    }

    private void dispatchLevelChanges(LevelSystem ls, List<LevelChange> changes) {
        if (!changes.isEmpty()) {
            runForPlayer(() -> fireLevelChanges(ls, changes));
        }
    }

    // Sends the level up messages, calls the events and runs the milestones of each change. Must be on the player's thread
    private void fireLevelChanges(LevelSystem ls, List<LevelChange> changes) {
        for (LevelChange change : changes) {
            if (change.up()) {
                ls.sendLevelupMessage(getPlayer(), change.newLevel());
                new LevelUpEvent(this, change.newLevel()).callEvent();
                ls.runMilestone(this, change.newLevel());
            } else {
                new LevelDownEvent(this, change.newLevel()).callEvent();
            }
        }
    }

    // Runs the task on the thread that owns the player, right away if this is that thread.
    // Offline players (changed through the API) have no owning thread, so their tasks run on the global thread
    private void runForPlayer(Runnable task) {
        Player player = getPlayer();
        if (player != null) {
            Tasks.runForPlayer(player, task);
        } else {
            Tasks.runGlobal(task);
        }
    }


    /***
     * Sets the player's exp and changes their level to match, in one step. Calls level up and level down events
     * and gives milestone rewards, like gaining or losing the exp would. Does NOT save to database.
     */
    public void setExpAndAdjust(double exp) {
        LevelSystem ls = getSystem();
        List<LevelChange> changes;
        synchronized (this) {
            this.exp = Math.max(0, exp);
            dirty = true;
            changes = adjustLevelLocked(ls);
        }
        dispatchLevelChanges(ls, changes);
    }

    /***
     * Sets the player's level (kept between 0 and the max level) and their exp to the minimum for it, in one step.
     * Like /sl level set, this doesn't call level up or level down events or give milestone rewards. Does NOT save to database.
     */
    public synchronized void setLevelAndAdjust(int level) {
        setLevel(level);
        adjustExp();
    }

    /***
     * Adjusts this player's exp according to their current level.
     * This will always reset their exp to the minimum required for their current level.
     */
    public synchronized void adjustExp() {
        LevelSystem ls = getSystem();

        double minExpForCurrentLevel = ls.getExpRequirement(level-1);
        exp = minExpForCurrentLevel;
        dirty = true;

    }
}
