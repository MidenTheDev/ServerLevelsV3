package us.to.midensthings.serverLevels.systems;

import us.to.midensthings.serverLevels.api.ExpSource;

import java.util.Locale;

/***
 * The built-in ways to gain exp, each set in a level system's exp-gain.built-in section by its config key.
 * A gain left out of the config gives no exp in that system.
 */
public enum BuiltInExpGain {
    CHAT("chat", ExpSource.CHAT),
    // Killing a mob. Mobs in the system's mobs section override this
    KILL("kill", ExpSource.MOB_KILL),
    PLAYER_KILL("player-kill", ExpSource.PLAYER_KILL),
    // Breaking a block that isn't a crop or a plant that grows or spreads. Overridden by blocks.break
    BLOCK_BREAK("block-break", ExpSource.BLOCK_BREAK),
    BLOCK_PLACE("block-place", ExpSource.BLOCK_PLACE),
    // Harvesting a fully grown crop, or a plant that grew or spread on its own. Overridden by blocks.harvest
    HARVEST_CROP("harvest-crop", ExpSource.HARVEST_CROP),
    FISH("fish", ExpSource.FISHING),
    // Enchanting at a vanilla enchanting table
    ENCHANT("enchant", ExpSource.ENCHANTING),
    // Per item taken out of a furnace, smoker or blast furnace
    SMELT("smelt", ExpSource.SMELTING),
    BREED("breed", ExpSource.BREEDING),
    TAME("tame", ExpSource.TAMING),
    // Per trade with a villager or wandering trader
    TRADE("trade", ExpSource.TRADING),
    SHEAR("shear", ExpSource.SHEARING),
    // Completing an advancement (recipe unlocks don't count)
    ADVANCEMENT("advancement", ExpSource.ADVANCEMENT),
    // Per point of vanilla exp picked up from exp orbs
    VANILLA_EXP("vanilla-exp", ExpSource.VANILLA_EXP);

    private final String configKey;
    private final ExpSource rateLimiterSource;

    BuiltInExpGain(String configKey, ExpSource rateLimiterSource) {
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
     * @return the source of exp from this gain, repeats are counted under it by the rate limiter
     */
    public ExpSource getRateLimiterSource() {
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
