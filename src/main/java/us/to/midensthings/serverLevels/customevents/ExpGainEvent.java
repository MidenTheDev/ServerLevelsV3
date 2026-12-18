package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.api.ExpSource;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * Called when a player is about to gain exp in a level system, after the system's, the player's and any booster's
 * multipliers have been worked out but before the exp is added. Cancel it to stop the gain, or change the amount with
 * {@link #setExpGained(double)}.
 * <p>
 * Called for every gain of more than 0 exp: gameplay, admin commands ({@link ExpSource#COMMAND}) and other plugins.
 * Not called while the player's gains are paused, or when they can't gain exp (creative mode or a disabled world, if the
 * system says so). Level ups from the gain happen after this event.
 * <p>
 * Called on the thread that owns the player, see {@link LevelSystemPlayerEvent}. A gain started on another thread waits
 * for the player's thread, so it happens slightly later.
 */
public class ExpGainEvent extends LeveledPlayerEvent implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final double baseExp;
    private final ExpSource source;
    private final String key;
    private double expGained;
    private boolean cancelled;

    @ApiStatus.Internal
    public ExpGainEvent(@NotNull LeveledPlayer leveledPlayer, double expGained, double baseExp, @NotNull ExpSource source, @Nullable String key) {
        super(leveledPlayer);
        this.expGained = expGained;
        this.baseExp = baseExp;
        this.source = source;
        this.key = key;
    }

    /***
     * @deprecated the event now says where the exp came from, use the constructor with an ExpSource
     */
    @Deprecated
    public ExpGainEvent(@NotNull LeveledPlayer leveledPlayer, double expGained, double baseExp) {
        this(leveledPlayer, expGained, baseExp, ExpSource.PLUGIN, null);
    }

    /***
     * @return the exp the player will gain, after the system's, the player's and any booster's multipliers
     */
    public double getExpGained() {
        return expGained;
    }

    /***
     * Changes how much exp the player gains. Multipliers aren't applied again
     */
    public void setExpGained(double expGained) {
        this.expGained = expGained;
    }

    /***
     * @return the exp before the system's, the player's and any booster's multipliers. Already lowered by the rate limiter
     * for gameplay exp
     */
    public double getBaseExp() {
        return baseExp;
    }

    /***
     * @return where the exp came from
     */
    public @NotNull ExpSource getSource() {
        return source;
    }

    /***
     * @return what exactly was done, e.g. the block or mob type for block breaks and kills ("DIAMOND_ORE", "ZOMBIE"),
     * or null if the gain didn't say
     */
    public @Nullable String getKey() {
        return key;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
