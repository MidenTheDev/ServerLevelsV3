package us.to.midensthings.serverLevels.customevents;

import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * An event about a player's data in a level system. See {@link LevelSystemPlayerEvent} for which thread it's called on.
 */
public abstract class LeveledPlayerEvent extends LevelSystemPlayerEvent {
    private final LeveledPlayer leveledPlayer;

    protected LeveledPlayerEvent(@NotNull LeveledPlayer leveledPlayer) {
        super(leveledPlayer.getUuid(), leveledPlayer.getSystemName());
        this.leveledPlayer = leveledPlayer;
    }

    public @NotNull LeveledPlayer getLeveledPlayer() {
        return leveledPlayer;
    }
}
