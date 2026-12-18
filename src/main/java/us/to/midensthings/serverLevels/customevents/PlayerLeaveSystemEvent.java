package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

import java.util.UUID;

/***
 * Called after a player is removed from a level system and their data in it is deleted.
 * See {@link LevelSystemPlayerEvent} for which thread it's called on.
 */
public class PlayerLeaveSystemEvent extends LevelSystemPlayerEvent {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    public enum Reason {
        // /sl removeSystem
        COMMAND,
        // Another plugin, through ServerLevelsAPI
        PLUGIN
    }

    private final Reason reason;
    private final LeveledPlayer removedData;

    @ApiStatus.Internal
    public PlayerLeaveSystemEvent(@NotNull UUID uuid, @NotNull String systemName, @Nullable LeveledPlayer removedData, @NotNull Reason reason) {
        super(uuid, systemName);
        this.removedData = removedData;
        this.reason = reason;
    }

    public @NotNull Reason getReason() {
        return reason;
    }

    /***
     * @return the player's data from just before it was deleted, or null if they were offline (it isn't loaded then)
     */
    public @Nullable LeveledPlayer getRemovedData() {
        return removedData;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
