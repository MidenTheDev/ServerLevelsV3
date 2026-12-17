package us.to.midensthings.serverLevels.systems;

import us.to.midensthings.serverLevels.data.ExpRateLimiter;

import java.util.Locale;

/***
 * The built-in ways to gain exp, each set in a level system's exp-gain.built-in section by its config key.
 * A gain left out of the config gives no exp in that system.
 */
public enum BuiltInExpGain {
    CHAT("chat", ExpRateLimiter.Source.CHAT),
    // Killing a mob. Mobs in the system's mobs section override this
    KILL("kill", ExpRateLimiter.Source.MOB_KILL),
    PLAYER_KILL("player-kill", ExpRateLimiter.Source.PLAYER_KILL),
    // Breaking a block that isn't a crop or a plant that grows or spreads. Overridden by blocks.break
    BLOCK_BREAK("block-break", ExpRateLimiter.Source.BLOCK_BREAK),
    BLOCK_PLACE("block-place", ExpRateLimiter.Source.BLOCK_PLACE),
    // Harvesting a fully grown crop, or a plant that grew or spread on its own. Overridden by blocks.harvest
    HARVEST_CROP("harvest-crop", ExpRateLimiter.Source.HARVEST_CROP),
    FISH("fish", ExpRateLimiter.Source.FISHING),
    // Enchanting at a vanilla enchanting table
    ENCHANT("enchant", ExpRateLimiter.Source.ENCHANTING),
    // Per item taken out of a furnace, smoker or blast furnace
    SMELT("smelt", ExpRateLimiter.Source.SMELTING),
    BREED("breed", ExpRateLimiter.Source.BREEDING),
    TAME("tame", ExpRateLimiter.Source.TAMING),
    // Per trade with a villager or wandering trader
    TRADE("trade", ExpRateLimiter.Source.TRADING),
    SHEAR("shear", ExpRateLimiter.Source.SHEARING),
    // Completing an advancement (recipe unlocks don't count)
    ADVANCEMENT("advancement", ExpRateLimiter.Source.ADVANCEMENT),
    // Per point of vanilla exp picked up from exp orbs
    VANILLA_EXP("vanilla-exp", ExpRateLimiter.Source.VANILLA_EXP);

    private final String configKey;
    private final ExpRateLimiter.Source rateLimiterSource;

    BuiltInExpGain(String configKey, ExpRateLimiter.Source rateLimiterSource) {
        this.configKey = configKey;
        this.rateLimiterSource = rateLimiterSource;
    }

    /***
     * @return the key in exp-gain.built-in, e.g. harvest-crop
     */
    public String getConfigKey() {
        return configKey;
    }

    /***
     * @return the rate limiter source repeats of this gain are counted under
     */
    public ExpRateLimiter.Source getRateLimiterSource() {
        return rateLimiterSource;
    }

    /***
     * @return the gain with this config key (any case), or null if there isn't one
     */
    public static BuiltInExpGain fromConfigKey(String key) {
        for (BuiltInExpGain gain : values()) {
            if (gain.configKey.equalsIgnoreCase(key)) {
                return gain;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return configKey.toLowerCase(Locale.ROOT);
    }
}
