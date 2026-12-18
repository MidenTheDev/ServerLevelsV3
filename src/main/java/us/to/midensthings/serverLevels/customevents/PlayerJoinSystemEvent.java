package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * Called after a player is added to a level system for the first time. Not called when a player who's already in the
 * system logs in. See {@link LevelSystemPlayerEvent} for which thread it's called on.
 */
public class PlayerJoinSystemEvent extends LeveledPlayerEvent {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    public enum Reason {
        // The system has auto-add-players on, and the player logged in or the system was added
        AUTO_ADD,
        // /sl addSystem
        COMMAND,
        // Another plugin, through ServerLevelsAPI
        PLUGIN
    }

    private final Reason reason;

    @ApiStatus.Internal
    public PlayerJoinSystemEvent(@NotNull LeveledPlayer leveledPlayer, @NotNull Reason reason) {
        super(leveledPlayer);
        this.reason = reason;
    }

    public @NotNull Reason getReason() {
        return reason;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
