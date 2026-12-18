package us.to.midensthings.serverLevels.api;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToDoubleFunction;

/***
 * The entry point for other plugins. Get it with {@link #get()}, or from Bukkit's ServicesManager:
 * <pre>{@code
 * ServerLevelsAPI api = Bukkit.getServicesManager().load(ServerLevelsAPI.class);
 * }</pre>
 * Every method can be called from any thread unless it says otherwise. Futures may complete on a background thread:
 * get back onto the right thread (player.getScheduler() or the global region scheduler) before using most of the Bukkit API.
 * <p>
 * Events are in the {@code customevents} package, e.g. {@link us.to.midensthings.serverLevels.customevents.ExpGainEvent}.
 */
public interface ServerLevelsAPI {

    /***
     * @return the API, or null if ServerLevels isn't enabled
     */
    static @Nullable ServerLevelsAPI get() {
        return Bukkit.getServicesManager().load(ServerLevelsAPI.class);
    }

    // Level systems

    /***
     * @return the level system with this name, or null if there isn't one
     */
    @Nullable LevelSystem getLevelSystem(@NotNull String name);

    /***
     * @return every registered level system
     */
    @NotNull Collection<LevelSystem> getLevelSystems();

    /***
     * Registers a level system made in code, e.g. with {@link LevelSystem#createEmpty(String)}. Its database table is created,
     * and online players are loaded into it (and added, if it auto adds players).
     * <p>
     * Systems registered here are kept by /sl reload. If a file in systems/ has the same name, it's ignored while this system
     * is registered. The system isn't written to a file unless you call {@link LevelSystem#saveToConfig()}.
     * @throws IllegalArgumentException if the name isn't valid (letters, numbers and underscores) or a system already uses it
     */
    void registerLevelSystem(@NotNull LevelSystem levelSystem);

    /***
     * Unregisters a level system, saving its online players' data first. Their data stays in the database.
     * Systems from files come back on the next /sl reload, unless their file is removed or disabled.
     * @return whether a system with that name was registered
     */
    boolean unregisterLevelSystem(@NotNull String name);

    // Players

    /***
     * @return the online player's data in the system, or null if they aren't in it (or it's still loading after they joined)
     */
    @Nullable LeveledPlayer getLeveledPlayer(@NotNull Player player, @NotNull String system);

    /***
     * Gets a player's data in the system, online or offline. Online players' data comes from the cache right away.
     * Offline players' data is loaded from the database and isn't cached, so call {@link LeveledPlayer#save()} after changing it.
     * @return a future with the data, or null if they aren't in the system or it doesn't exist
     */
    @NotNull CompletableFuture<@Nullable LeveledPlayer> getLeveledPlayer(@NotNull UUID uuid, @NotNull String system);

    /***
     * Adds a player to a level system with 0 exp at level 0. Does nothing if they're already in it.
     * Calls {@link us.to.midensthings.serverLevels.customevents.PlayerJoinSystemEvent} if they weren't.
     * @return a future with their data in the system (also if they were already in it), or null if the system doesn't exist
     */
    @NotNull CompletableFuture<@Nullable LeveledPlayer> addPlayer(@NotNull UUID uuid, @NotNull String system);

    /***
     * Removes a player from a level system, deleting their exp and level in it.
     * Calls {@link us.to.midensthings.serverLevels.customevents.PlayerLeaveSystemEvent}.
     * @return a future that completes once their data is deleted, with whether they were in the system
     */
    @NotNull CompletableFuture<Boolean> removePlayer(@NotNull UUID uuid, @NotNull String system);

    // Exp

    /***
     * Gives a player exp for one action in every level system, the same way ServerLevels' own exp gains work. The rate limiter
     * counts the action once (however many systems give exp), and lowers the exp for repeats of the same source and key if
     * the source is limited. Each system's exp then goes through {@link LeveledPlayer#gainExp(double, ExpSource, String)}.
     * <p>
     * Systems the player isn't in are skipped, as are NPCs. Can be called from any thread, the exp is given on the player's.
     * @param source where the exp comes from, see {@link #registerExpSource(String, boolean)}
     * @param key what exactly was done, e.g. a quest id. Repeats are counted per key
     * @param expPerSystem the exp for each system before multipliers, 0 for none. Called on this thread
     */
    void giveExp(@NotNull Player player, @NotNull ExpSource source, @NotNull String key, @NotNull ToDoubleFunction<LevelSystem> expPerSystem);

    /***
     * Registers an exp source for your plugin, see {@link ExpSource#register(String, boolean)}
     */
    default @NotNull ExpSource registerExpSource(@NotNull String id, boolean limitedByDefault) {
        return ExpSource.register(id, limitedByDefault);
    }

    // Exp curves

    /***
     * Registers an exp curve, so system files can use it by name in {@code exp-requirements.exp-scalar-type}. Systems already
     * loaded with that name (which fell back to LINEAR) switch to it straight away.
     * @param name letters, numbers and underscores, any case. Can't be one of the built-in names (LINEAR, EXPONENTIAL, SQRT)
     */
    void registerExpCurve(@NotNull String name, @NotNull ExpCurve curve);

    /***
     * @return the curve registered with this name (any case), a built-in {@link us.to.midensthings.serverLevels.systems.ScalarType},
     * or null if there isn't one
     */
    @Nullable ExpCurve getExpCurve(@NotNull String name);

    // Leaderboards

    /***
     * Gets the top players of a level system, ranked by level then exp. Includes online players' latest unsaved progress.
     * @param limit how many players, at most
     * @return a future with the players, best first. Empty if the system doesn't exist
     */
    @NotNull CompletableFuture<List<LeaderboardEntry>> getTopPlayers(@NotNull String system, int limit);

    /***
     * Gets a player's rank in a level system, 1 for the top player. Includes online players' latest unsaved progress.
     * @return a future with the rank, or empty if the player isn't in the system or it doesn't exist
     */
    @NotNull CompletableFuture<OptionalInt> getRank(@NotNull UUID uuid, @NotNull String system);

    // Boosters

    /***
     * @return the multiplier of the system's active booster, 1 if none is active
     */
    double getBoosterMultiplier(@NotNull String system);

    /***
     * Adds an exp booster to the system. It starts right away if no booster is active, otherwise after every queued one ends.
     * @return how long until it starts, zero if it started right away
     */
    @NotNull Duration addBooster(@NotNull String system, double multiplier, @NotNull Duration duration);
}
