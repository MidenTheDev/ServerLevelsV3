package us.to.midensthings.serverLevels.systems;

import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.api.ExpCurve;

/***
 * ServerLevels' own exp curves, set with exp-requirements.exp-scalar-type. Plugins can add their own with {@link ExpCurve}.
 */
public enum ScalarType implements ExpCurve {
    // Each level costs base * multiplier more than the last
    LINEAR {
        @Override
        public double levelCost(int level, double previousCost, @NotNull LevelSystem system) {
            double base = system.getBaseExpRequirement();
            return level * (base * system.getExpRequirementMultiplier()) + base;
        }
    },
    // Each level costs multiplier times the last
    EXPONENTIAL {
        @Override
        public double levelCost(int level, double previousCost, @NotNull LevelSystem system) {
            return previousCost * system.getExpRequirementMultiplier();
        }
    },
    // base + base * multiplier * sqrt(level). Each level costs more than the last, but the increase gets smaller,
    // so it's gentler than LINEAR at high levels
    SQRT {
        @Override
        public double levelCost(int level, double previousCost, @NotNull LevelSystem system) {
            double base = system.getBaseExpRequirement();
            return base + base * system.getExpRequirementMultiplier() * Math.sqrt(level);
        }
    };
}
