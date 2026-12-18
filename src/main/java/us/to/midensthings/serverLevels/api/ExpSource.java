package us.to.midensthings.serverLevels.api;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/***
 * Where an exp gain came from, like mining, chat or another plugin's custom action. Every gain carries a source, shown in
 * {@link us.to.midensthings.serverLevels.customevents.ExpGainEvent}, and the rate limiter counts repeats per source.
 * <p>
 * Each source can be turned on or off in the rate limiter with {@code rate-limiter.sources.<id>} in config.yml or a system's file.
 * Plugins register their own sources with {@link #register(String, boolean)} (or {@link ServerLevelsAPI#registerExpSource}),
 * and server owners can limit them the same way, e.g. {@code myplugin:quest-complete: true}.
 */
public final class ExpSource {
    // Ids go into config paths, where '.' separates sections
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_\\-:]+");
    private static final Map<String, ExpSource> REGISTRY = new ConcurrentHashMap<>();

    public static final ExpSource CHAT = builtIn("chat", true);
    public static final ExpSource MOB_KILL = builtIn("mob-kill", true);
    public static final ExpSource PLAYER_KILL = builtIn("player-kill", true);
    // Mining the same block over and over is normal play
    public static final ExpSource BLOCK_BREAK = builtIn("block-break", false);
    public static final ExpSource BLOCK_PLACE = builtIn("block-place", true);
    // Harvesting the same crop over and over is normal farming
    public static final ExpSource HARVEST_CROP = builtIn("harvest-crop", false);
    public static final ExpSource ENCHANTING = builtIn("enchanting", false);
    public static final ExpSource FISHING = builtIn("fishing", true);
    public static final ExpSource SMELTING = builtIn("smelting", false);
    public static final ExpSource BREEDING = builtIn("breeding", true);
    public static final ExpSource TAMING = builtIn("taming", true);
    public static final ExpSource TRADING = builtIn("trading", true);
    public static final ExpSource SHEARING = builtIn("shearing", true);
    // Each advancement only completes once
    public static final ExpSource ADVANCEMENT = builtIn("advancement", false);
    // Every exp orb counts as a repeat, so limiting it would cut off normal play almost straight away
    public static final ExpSource VANILLA_EXP = builtIn("vanilla-exp", false);
    public static final ExpSource BENDING_ABILITY = builtIn("bending-ability", true);
    public static final ExpSource BENDING_DAMAGE = builtIn("bending-damage", true);
    public static final ExpSource BENDING_KILL = builtIn("bending-kill", true);

    // The sources above, in order. They're the ones listed in the default config.yml
    private static final List<ExpSource> RATE_LIMITED_BUILT_INS = List.of(CHAT, MOB_KILL, PLAYER_KILL, BLOCK_BREAK, BLOCK_PLACE,
            HARVEST_CROP, ENCHANTING, FISHING, SMELTING, BREEDING, TAMING, TRADING, SHEARING, ADVANCEMENT, VANILLA_EXP,
            BENDING_ABILITY, BENDING_DAMAGE, BENDING_KILL);

    /***
     * Exp given by an admin command, like /sl exp add. Never rate limited
     */
    public static final ExpSource COMMAND = builtIn("command", false);
    /***
     * Exp given by another plugin that didn't say where it came from
     */
    public static final ExpSource PLUGIN = builtIn("plugin", false);

    private final String id;
    private final boolean limitedByDefault;
    private final boolean builtIn;

    private ExpSource(String id, boolean limitedByDefault, boolean builtIn) {
        this.id = id;
        this.limitedByDefault = limitedByDefault;
        this.builtIn = builtIn;
    }

    private static ExpSource builtIn(String id, boolean limitedByDefault) {
        ExpSource source = new ExpSource(id, limitedByDefault, true);
        REGISTRY.put(id, source);
        return source;
    }

    /***
     * Registers an exp source for another plugin. Registering an id that already exists returns the existing source,
     * so it's safe to call again after a reload.
     * @param id lower case letters, numbers, '-', '_' and ':'. Use your plugin's name as a prefix so ids don't clash,
     *           e.g. {@code myplugin:quest-complete}
     * @param limitedByDefault whether the rate limiter lowers repeats of this source when config.yml doesn't say
     * @throws IllegalArgumentException if the id isn't valid
     */
    public static @NotNull ExpSource register(@NotNull String id, boolean limitedByDefault) {
        Objects.requireNonNull(id, "id");
        String normalized = id.toLowerCase(Locale.ROOT);
        if (!VALID_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid exp source id '" + id + "', use lower case letters, numbers, '-', '_' and ':'");
        }
        return REGISTRY.computeIfAbsent(normalized, key -> new ExpSource(key, limitedByDefault, false));
    }

    /***
     * @return the source with this id (any case), or null if nothing registered it
     */
    public static @Nullable ExpSource get(@NotNull String id) {
        return REGISTRY.get(id.toLowerCase(Locale.ROOT));
    }

    /***
     * @return every registered source, built-in and from other plugins
     */
    public static @NotNull Collection<ExpSource> values() {
        return Collections.unmodifiableCollection(REGISTRY.values());
    }

    /***
     * @return ServerLevels' own sources that can be rate limited, in the order they're listed in config.yml
     */
    public static @NotNull List<ExpSource> rateLimitedBuiltIns() {
        return RATE_LIMITED_BUILT_INS;
    }

    /***
     * @return the id, also the source's key in {@code rate-limiter.sources}
     */
    public @NotNull String getId() {
        return id;
    }

    /***
     * @deprecated use {@link #getId()}, kept from when sources were an enum
     */
    @Deprecated
    public @NotNull String getConfigKey() {
        return id;
    }

    /***
     * @return whether the rate limiter lowers repeats of this source when the config doesn't say
     */
    public boolean isLimitedByDefault() {
        return limitedByDefault;
    }

    /***
     * @return whether this is one of ServerLevels' own sources
     */
    public boolean isBuiltIn() {
        return builtIn;
    }

    @Override
    public String toString() {
        return id;
    }
}
