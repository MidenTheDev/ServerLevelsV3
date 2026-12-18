package us.to.midensthings.serverLevels.util;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import us.to.midensthings.serverLevels.ServerLevels;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/***
 * Schedules work on the right thread for both Paper and Folia.
 * <p>
 * Folia has no single main thread: each region of the world ticks on its own thread, the global region thread handles
 * things like console commands, and the Bukkit scheduler isn't available. These helpers use Paper's region aware schedulers,
 * which Paper also implements (on its main thread), so the same code works on both.
 * <ul>
 * <li>Player tasks run on the thread that owns the player (Paper: the main thread)</li>
 * <li>Global tasks run on the global region thread (Paper: the main thread)</li>
 * <li>Async tasks run on a background thread</li>
 * </ul>
 * The "run" methods run the task right away when already on the right thread, otherwise schedule it for the next tick.
 * Nothing is scheduled once the plugin is disabled, since the schedulers reject tasks then.
 */
@ApiStatus.Internal
public final class Tasks {
    private static final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);
    private static final boolean FOLIA = classExists("io.papermc.paper.threadedregions.RegionizedServer");

    /***
     * Runs tasks on the global region thread (the main thread on Paper)
     */
    public static final Executor GLOBAL = Tasks::runGlobal;
    /***
     * Runs tasks on a background thread
     */
    public static final Executor ASYNC = Tasks::runAsync;

    private Tasks() {}

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /***
     * @return whether the server is running Folia
     */
    public static boolean isFolia() {
        return FOLIA;
    }

    /***
     * Runs the task on the thread that owns the player, right away if this is that thread.
     * The task is dropped if the player logs off before it runs.
     */
    public static void runForPlayer(Player player, Runnable task) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            task.run();
            return;
        }
        if (plugin.isEnabled()) {
            player.getScheduler().run(plugin, scheduled -> task.run(), null);
        }
    }

    /***
     * Runs the task on the thread that owns the player, right away if this is that thread.
     * @param dropped runs instead if the task can't run: the player logs off first, or the plugin is disabled
     */
    public static void runForPlayer(Player player, Runnable task, Runnable dropped) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            task.run();
            return;
        }
        if (!plugin.isEnabled() || player.getScheduler().run(plugin, scheduled -> task.run(), dropped) == null) {
            dropped.run();
        }
    }

    /***
     * Runs the task on the thread that owns the player after the delay, at least 1 tick.
     * The task is dropped if the player logs off before it runs.
     */
    public static void runForPlayerLater(Player player, long delayTicks, Runnable task) {
        if (plugin.isEnabled()) {
            player.getScheduler().runDelayed(plugin, scheduled -> task.run(), null, Math.max(1, delayTicks));
        }
    }

    /***
     * Runs the task on the global region thread (the main thread on Paper), right away if this is that thread
     */
    public static void runGlobal(Runnable task) {
        if (Bukkit.isGlobalTickThread()) {
            task.run();
            return;
        }
        if (plugin.isEnabled()) {
            Bukkit.getGlobalRegionScheduler().execute(plugin, task);
        }
    }

    /***
     * Runs the task on the global region thread (the main thread on Paper) after the delay, at least 1 tick
     */
    public static void runGlobalLater(long delayTicks, Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getGlobalRegionScheduler().runDelayed(plugin, scheduled -> task.run(), Math.max(1, delayTicks));
        }
    }

    /***
     * Runs the task on the thread that owns the location after the delay, at least 1 tick
     */
    public static void runAtLater(Location location, long delayTicks, Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getRegionScheduler().runDelayed(plugin, location, scheduled -> task.run(), Math.max(1, delayTicks));
        }
    }

    /***
     * Runs the task on a background thread. Runs it right away on this thread if the plugin is disabled,
     * since async tasks can't be scheduled while it's shutting down
     */
    public static void runAsync(Runnable task) {
        if (plugin.isEnabled()) {
            Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run());
        } else {
            task.run();
        }
    }

    /***
     * Repeats the task on the global region thread (the main thread on Paper)
     * @param delayTicks ticks before the first run, at least 1
     * @param periodTicks ticks between runs, at least 1
     */
    public static ScheduledTask globalTimer(Runnable task, long delayTicks, long periodTicks) {
        return Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, scheduled -> task.run(), Math.max(1, delayTicks), Math.max(1, periodTicks));
    }

    /***
     * Repeats the task on a background thread
     */
    public static ScheduledTask asyncTimer(Runnable task, Duration delay, Duration period) {
        return Bukkit.getAsyncScheduler().runAtFixedRate(plugin, scheduled -> task.run(), delay.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
    }

    /***
     * Cancels every task this plugin has on the global and async schedulers. Player tasks end when the player logs off.
     */
    public static void cancelAll() {
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
        Bukkit.getAsyncScheduler().cancelTasks(plugin);
    }
}
