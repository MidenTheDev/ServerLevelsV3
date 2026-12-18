package us.to.midensthings.serverLevels.customevents;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import us.to.midensthings.serverLevels.ServerLevels;
import us.to.midensthings.serverLevels.systems.LevelSystem;

import java.util.UUID;

/***
 * An event about a player in a level system.
 * <p>
 * These don't extend Bukkit's PlayerEvent, since the player can be offline: plugins can change offline players' data,
 * and players can be added to or removed from systems while offline. {@link #getPlayer()} is null then.
 * <p>
 * Called on the thread that owns the player (the main thread on Paper, the player's region thread on Folia). For offline
 * players it's called on the global region thread (the main thread on Paper), or on the thread the change was made on if
 * that isn't a server thread, in which case {@link #isAsynchronous()} is true.
 */
public abstract class LevelSystemPlayerEvent extends Event {
    private final UUID uuid;
    private final String systemName;

    protected LevelSystemPlayerEvent(@NotNull UUID uuid, @NotNull String systemName) {
        super(!Bukkit.isPrimaryThread());
        this.uuid = uuid;
        this.systemName = systemName;
    }

    public @NotNull UUID getUniqueId() {
        return uuid;
    }

    /***
     * @return the player, or null if they're offline
     */
    public @Nullable Player getPlayer() {
        return Bukkit.getPlayer(uuid);
    }

    public @NotNull String getSystemName() {
        return systemName;
    }

    /***
     * @return the level system, or null if it was unregistered since
     */
    public @Nullable LevelSystem getLevelSystem() {
        return ServerLevels.getPlugin(ServerLevels.class).getLevelSystemRegistry().getLevelSystem(systemName);
    }
}
