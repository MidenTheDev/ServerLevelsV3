package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * Called after a player's exp gains in a level system are paused or unpaused, e.g. with /sl pause.
 * See {@link LevelSystemPlayerEvent} for which thread it's called on.
 */
public class ExpPauseEvent extends LeveledPlayerEvent {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final boolean paused;

    @ApiStatus.Internal
    public ExpPauseEvent(@NotNull LeveledPlayer leveledPlayer, boolean paused) {
        super(leveledPlayer);
        this.paused = paused;
    }

    /***
     * @return true if the player's gains were paused, false if they were unpaused
     */
    public boolean isPaused() {
        return paused;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
