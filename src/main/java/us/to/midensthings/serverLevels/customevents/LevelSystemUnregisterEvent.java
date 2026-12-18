package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LevelSystem;

/***
 * Called after a level system is unregistered: by a plugin, or by /sl reload when its file was removed or disabled.
 * Its players' data has been saved. Called on the global region thread (the main thread on Paper).
 */
public class LevelSystemUnregisterEvent extends Event {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final LevelSystem levelSystem;

    @ApiStatus.Internal
    public LevelSystemUnregisterEvent(@NotNull LevelSystem levelSystem) {
        this.levelSystem = levelSystem;
    }

    public @NotNull LevelSystem getLevelSystem() {
        return levelSystem;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
