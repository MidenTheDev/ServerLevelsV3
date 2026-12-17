package us.to.midensthings.serverLevels.data;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import us.to.midensthings.serverLevels.ServerLevels;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.util.DurationParser;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/***
 * Lowers the exp a player gets from doing the same thing over and over, like a mob grinder killing the same mob
 * or spamming one ability. Each exp action has a source key (e.g. "mob-kill:ZOMBIE"). Repeats of the same key within
 * the window give full exp up to free-repeats, then each further repeat gives less, down to minimum-multiplier.
 * <p>
 * The rate-limiter section in config.yml is the default for every level system. A level system can override any of it
 * with its own rate-limiter section.
 */
public class ExpRateLimiter {
    private final ServerLevels plugin = ServerLevels.getPlugin(ServerLevels.class);

    /***
     * The kinds of exp sources, each can be limited or not in the config
     */
    public enum Source {
        CHAT("chat", true),
        MOB_KILL("mob-kill", true),
        PLAYER_KILL("player-kill", true),
        // Mining the same block over and over is normal play
        BLOCK_BREAK("block-break", false),
        BLOCK_PLACE("block-place", true),
        // Harvesting the same crop over and over is normal farming
        HARVEST_CROP("harvest-crop", false),
        ENCHANTING("enchanting", false),
        FISHING("fishing", true),
        SMELTING("smelting", false),
        BREEDING("breeding", true),
        TAMING("taming", true),
        TRADING("trading", true),
        SHEARING("shearing", true),
        // Each advancement only completes once
        ADVANCEMENT("advancement", false),
        // Every exp orb counts as a repeat, so limiting it would cut off normal play almost straight away
        VANILLA_EXP("vanilla-exp", false),
        BENDING_ABILITY("bending-ability", true),
        BENDING_DAMAGE("bending-damage", true),
        BENDING_KILL("bending-kill", true);

        private final String configKey;
        private final boolean limitedByDefault;

        Source(String configKey, boolean limitedByDefault) {
            this.configKey = configKey;
            this.limitedByDefault = limitedByDefault;
        }

        public String getConfigKey() {
            return configKey;
        }

        /***
         * @return whether the source is limited when the rate-limiter section doesn't say
         */
        public boolean isLimitedByDefault() {
            return limitedByDefault;
        }
    }

    private record Settings(boolean enabled, long windowMillis, int freeRepeats, double reductionPerRepeat,
                            double minimumMultiplier, Set<Source> limitedSources) {

        static final Settings DISABLED = new Settings(false, 0, 0, 0, 1, Set.of());

        boolean limits(Source source) {
            return enabled && limitedSources.contains(source);
        }

        // How many repeats it takes to reach the minimum multiplier, older repeats don't change anything
        int repeatsNeeded() {
            return freeRepeats + (reductionPerRepeat > 0 ? (int) Math.ceil((1 - minimumMultiplier) / reductionPerRepeat) : 0) + 1;
        }

        double multiplier(int repeats) {
            if (repeats < freeRepeats) {
                return 1;
            }
            return Math.max(minimumMultiplier, 1 - (repeats - freeRepeats + 1) * reductionPerRepeat);
        }
    }

    /***
     * One recorded exp gain. Each level system gets its own multiplier from it, using its own rate limiter settings
     */
    public final class Gain {
        private final Source source;
        private final String key;
        private final long time;
        // Times of earlier gains with the same key, oldest first
        private final long[] earlierTimes;

        private Gain(Source source, String key, long time, long[] earlierTimes) {
            this.source = source;
            this.key = key;
            this.time = time;
            this.earlierTimes = earlierTimes;
        }

        /***
         * @return the multiplier for this gain's exp in the system, 1 for full exp
         */
        public double multiplierFor(LevelSystem system) {
            Settings s = settingsFor(system.getSystemName());
            if (!s.limits(source)) {
                return 1;
            }
            int repeats = 0;
            for (long earlier : earlierTimes) {
                if (time - earlier <= s.windowMillis()) {
                    repeats++;
                }
            }
            double multiplier = s.multiplier(repeats);
            if (multiplier < 1) {
                plugin.debug("Rate limiter: " + key + " repeated " + repeats + " times in " + DurationParser.format(Duration.ofMillis(s.windowMillis()))
                        + ", exp in " + system.getSystemName() + " multiplied by " + multiplier);
            }
            return multiplier;
        }
    }

    private volatile Settings defaults = Settings.DISABLED;
    // Settings for each level system, from its rate-limiter section on top of the defaults
    private volatile Map<String, Settings> systemSettings = Map.of();
    // The longest window and most repeats any system needs, so recorded gains are kept long enough for all of them
    private volatile long longestWindowMillis = 0;
    private volatile int mostRepeatsNeeded = 0;

    // Times of recent exp gains for each player, by source key. Each player's map is locked on its own, so players in
    // different Folia regions don't wait on each other
    private final Map<UUID, Map<String, ArrayDeque<Long>>> recentGains = new ConcurrentHashMap<>();

    /***
     * Reads the default settings from config.yml and each level system's overrides from its file in systems/
     */
    public void load(FileConfiguration config, YamlConfiguration levelSystemsConf) {
        Settings newDefaults = readSettings(config.getConfigurationSection("rate-limiter"), Settings.DISABLED, "config.yml");

        Map<String, Settings> newSystemSettings = new HashMap<>();
        for (String system : levelSystemsConf.getKeys(false)) {
            ConfigurationSection override = levelSystemsConf.getConfigurationSection(system + ".rate-limiter");
            newSystemSettings.put(system, override == null ? newDefaults : readSettings(override, newDefaults, system));
        }

        long longestWindow = newDefaults.enabled() ? newDefaults.windowMillis() : 0;
        int mostRepeats = newDefaults.enabled() ? newDefaults.repeatsNeeded() : 0;
        for (Settings s : newSystemSettings.values()) {
            if (s.enabled()) {
                longestWindow = Math.max(longestWindow, s.windowMillis());
                mostRepeats = Math.max(mostRepeats, s.repeatsNeeded());
            }
        }

        defaults = newDefaults;
        systemSettings = newSystemSettings;
        mostRepeatsNeeded = mostRepeats;
        longestWindowMillis = longestWindow;
        if (longestWindow == 0) {
            recentGains.clear();
        }
    }

    // Reads a rate-limiter section, using the fallback for anything it doesn't set
    private Settings readSettings(ConfigurationSection section, Settings fallback, String where) {
        if (section == null) {
            return fallback;
        }
        boolean enabled = section.getBoolean("enabled", fallback.enabled());
        if (!enabled) {
            return Settings.DISABLED;
        }

        long windowMillis = fallback.windowMillis() > 0 ? fallback.windowMillis() : Duration.ofMinutes(1).toMillis();
        if (section.contains("window")) {
            String windowText = section.getString("window");
            Duration window = DurationParser.parse(windowText);
            if (window == null || window.toSeconds() < 1) {
                plugin.getLogger().warning("Invalid rate-limiter window '" + windowText + "' for " + where + ", using "
                        + DurationParser.format(Duration.ofMillis(windowMillis)));
            } else {
                windowMillis = window.toMillis();
            }
        }

        // Sources not listed keep the fallback's setting. With no fallback, each source uses its own default,
        // same as the default config.yml
        boolean fallbackHasSources = fallback.enabled();
        EnumSet<Source> limited = EnumSet.noneOf(Source.class);
        for (Source source : Source.values()) {
            boolean defaultValue = fallbackHasSources
                    ? fallback.limitedSources().contains(source)
                    : source.isLimitedByDefault();
            if (section.getBoolean("sources." + source.getConfigKey(), defaultValue)) {
                limited.add(source);
            }
        }

        return new Settings(true, windowMillis,
                Math.max(0, section.getInt("free-repeats", fallback.enabled() ? fallback.freeRepeats() : 10)),
                Math.max(0, section.getDouble("reduction-per-repeat", fallback.enabled() ? fallback.reductionPerRepeat() : 0.1)),
                Math.clamp(section.getDouble("minimum-multiplier", fallback.enabled() ? fallback.minimumMultiplier() : 0.1), 0, 1),
                limited);
    }

    private Settings settingsFor(String system) {
        return systemSettings.getOrDefault(system, defaults);
    }

    /***
     * Records an exp gain from the source. Call this once per action, not once per level system, so one action only
     * counts as one repeat, then use the result's multiplierFor for each system's exp.
     * @param key what was done, e.g. the mob type or ability name. Repeats are counted per key
     */
    public Gain recordGain(Player p, Source source, String key) {
        long now = System.currentTimeMillis();
        String fullKey = source.getConfigKey() + ":" + key;
        long longestWindow = longestWindowMillis;
        if (longestWindow == 0) {
            // No system limits anything, nothing to record
            return new Gain(source, fullKey, now, new long[0]);
        }
        int maxRepeats = mostRepeatsNeeded;

        Map<String, ArrayDeque<Long>> playerGains = recentGains.computeIfAbsent(p.getUniqueId(), uuid -> new HashMap<>());
        long[] earlier;
        synchronized (playerGains) {
            ArrayDeque<Long> times = playerGains.computeIfAbsent(fullKey, k -> new ArrayDeque<>());
            while (!times.isEmpty() && now - times.peekFirst() > longestWindow) {
                times.pollFirst();
            }
            earlier = times.stream().mapToLong(Long::longValue).toArray();

            times.addLast(now);
            // Once every system is at its minimum multiplier, older entries don't change anything, so cap the memory used
            while (times.size() > maxRepeats) {
                times.pollFirst();
            }
        }
        return new Gain(source, fullKey, now, earlier);
    }

    /***
     * Forgets a player's recent gains, called when they log off
     */
    public void clearPlayer(UUID uuid) {
        recentGains.remove(uuid);
    }
}
