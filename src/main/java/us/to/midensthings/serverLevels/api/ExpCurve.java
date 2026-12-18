package us.to.midensthings.serverLevels.api;

import org.jetbrains.annotations.NotNull;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.systems.ScalarType;

/***
 * How much exp each level of a level system costs. ServerLevels' own curves are the {@link ScalarType}s (LINEAR, EXPONENTIAL, SQRT).
 * <p>
 * Set a curve on a system with {@link LevelSystem#setExpCurve(ExpCurve)}, or register it with
 * {@link ServerLevelsAPI#registerExpCurve(String, ExpCurve)} so system files can use it by name in
 * {@code exp-requirements.exp-scalar-type}.
 * <p>
 * Level 0 always costs the system's {@code base-exp-req}, and {@code max-exp-req} is applied to whatever this returns.
 * Costs are worked out once and cached whenever the system's requirement settings change, so this should only depend
 * on its arguments.
 */
@FunctionalInterface
public interface ExpCurve {

    /***
     * @param level the level being left, 1 or more. The result is the exp to go from this level to level + 1
     * @param previousCost what the level before cost, before {@code max-exp-req} was applied. The base requirement for level 1
     * @param system the level system, for its {@link LevelSystem#getBaseExpRequirement() base requirement} and
     *               {@link LevelSystem#getExpRequirementMultiplier() multiplier}
     * @return the exp to go from this level to the next
     */
    double levelCost(int level, double previousCost, @NotNull LevelSystem system);
}
