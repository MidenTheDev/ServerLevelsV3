package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * Called after a player levels up in a level system. See {@link LevelSystemPlayerEvent} for which thread it's called on.
 */
public class LevelUpEvent extends LeveledPlayerEvent {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final int newLevel;

    public LevelUpEvent(@NotNull LeveledPlayer leveledPlayer) {
        this(leveledPlayer, leveledPlayer.getLevel());
    }

    public LevelUpEvent(@NotNull LeveledPlayer leveledPlayer, int newLevel) {
        super(leveledPlayer);
        this.newLevel = newLevel;
    }

    /***
     * @return the level the player reached with this level up. When a player gains several levels at once,
     * one event fires per level, and the LeveledPlayer will already be at the final level.
     */
    public int getNewLevel() {
        return newLevel;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
