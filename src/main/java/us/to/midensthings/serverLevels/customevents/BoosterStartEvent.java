package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/***
 * Called when an exp booster starts in a level system, either because it was added with nothing else active, or because the
 * booster before it ended. Not called for boosters resuming after a restart. Called on the global region thread
 * (the main thread on Paper).
 */
public class BoosterStartEvent extends Event {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final String systemName;
    private final double multiplier;
    private final Duration duration;

    @ApiStatus.Internal
    public BoosterStartEvent(@NotNull String systemName, double multiplier, @NotNull Duration duration) {
        this.systemName = systemName;
        this.multiplier = multiplier;
        this.duration = duration;
    }

    public @NotNull String getSystemName() {
        return systemName;
    }

    public double getMultiplier() {
        return multiplier;
    }

    /***
     * @return how long the booster lasts
     */
    public @NotNull Duration getDuration() {
        return duration;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
