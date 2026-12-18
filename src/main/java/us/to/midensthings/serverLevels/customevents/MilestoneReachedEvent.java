package us.to.midensthings.serverLevels.customevents;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LeveledPlayer;

/***
 * Called when a player reaches a level with a milestone, once per milestone: a level with both its own milestone and a
 * repeating one (like every-10) calls it twice. Called before the milestone's rewards are given. Cancel it to skip the
 * built-in rewards (messages, commands and permissions).
 * <p>
 * Plugins can add their own reward types by reading their own keys from {@link #getMilestone()}, e.g. an {@code items:} list
 * in the milestone's section of the system file.
 * <p>
 * Only called for online players, on their own thread.
 */
public class MilestoneReachedEvent extends LeveledPlayerEvent implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final Player player;
    private final int level;
    private final String milestoneKey;
    private final ConfigurationSection milestone;
    private boolean cancelled;

    @ApiStatus.Internal
    public MilestoneReachedEvent(@NotNull LeveledPlayer leveledPlayer, @NotNull Player player, int level,
                                 @NotNull String milestoneKey, @NotNull ConfigurationSection milestone) {
        super(leveledPlayer);
        this.player = player;
        this.level = level;
        this.milestoneKey = milestoneKey;
        this.milestone = milestone;
    }

    /***
     * @return the player, always online for this event
     */
    @Override
    public @NotNull Player getPlayer() {
        return player;
    }

    /***
     * @return the level reached
     */
    public int getLevel() {
        return level;
    }

    /***
     * @return the milestone's key in the milestones section, the level (e.g. "10") or a repeating milestone (e.g. "every-10")
     */
    public @NotNull String getMilestoneKey() {
        return milestoneKey;
    }

    /***
     * @return whether this is a repeating (every-N) milestone
     */
    public boolean isRepeating() {
        return milestoneKey.toLowerCase(java.util.Locale.ROOT).startsWith("every-");
    }

    /***
     * @return the milestone's section of the system file, with its messages, commands, permissions and any other keys
     */
    public @NotNull ConfigurationSection getMilestone() {
        return milestone;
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
