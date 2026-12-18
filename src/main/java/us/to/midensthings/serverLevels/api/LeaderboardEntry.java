package us.to.midensthings.serverLevels.api;

import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/***
 * A player's place on a level system's leaderboard. Players are ranked by level, then by exp.
 * @param rank 1 for the top player. Players with the same level and exp share a rank
 */
public record LeaderboardEntry(int rank, @NotNull UUID uuid, int level, double exp) {}
