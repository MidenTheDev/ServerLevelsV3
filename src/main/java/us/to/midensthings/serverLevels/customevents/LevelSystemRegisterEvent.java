package us.to.midensthings.serverLevels.customevents;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LevelSystem;

/***
 * Called after a level system is registered: when ServerLevels starts, when a system is created with /ls create or
 * registered by a plugin, and for every system loaded from its file by /sl reload (which replaces each system with a
 * new LevelSystem object, so drop any you kept). Called on the global region thread (the main thread on Paper).
 */
public class LevelSystemRegisterEvent extends Event {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final LevelSystem levelSystem;
    private final boolean reload;

    @ApiStatus.Internal
    public LevelSystemRegisterEvent(@NotNull LevelSystem levelSystem, boolean reload) {
        this.levelSystem = levelSystem;
        this.reload = reload;
    }

    public @NotNull LevelSystem getLevelSystem() {
        return levelSystem;
    }

    /***
     * @return whether the system was registered by /sl reload
     */
    public boolean isReload() {
        return reload;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLER_LIST;
    }
}
