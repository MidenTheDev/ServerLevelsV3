package us.to.midensthings.serverLevels.systems;

import org.jetbrains.annotations.ApiStatus;
import us.to.midensthings.serverLevels.api.ExpCurve;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/***
 * The exp curves systems can use by name: the built-in ScalarTypes and curves registered by other plugins.
 * Use ServerLevelsAPI.registerExpCurve to add one.
 */
@ApiStatus.Internal
public final class ExpCurveRegistry {
    private static final Map<String, ExpCurve> CURVES = new ConcurrentHashMap<>();

    private ExpCurveRegistry() {}

    /***
     * @return the curve with this name (any case), or null if there isn't one
     */
    public static ExpCurve get(String name) {
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (ScalarType type : ScalarType.values()) {
            if (type.name().equals(key)) {
                return type;
            }
        }
        return CURVES.get(key);
    }

    /***
     * @return the name a curve is registered under, or null if it isn't
     */
    public static String nameOf(ExpCurve curve) {
        if (curve instanceof ScalarType type) {
            return type.name();
        }
        for (Map.Entry<String, ExpCurve> entry : CURVES.entrySet()) {
            if (entry.getValue() == curve) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static void register(String name, ExpCurve curve) {
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (ScalarType type : ScalarType.values()) {
            if (type.name().equals(key)) {
                throw new IllegalArgumentException("'" + name + "' is a built-in exp curve");
            }
        }
        if (!key.matches("[A-Z0-9_]+")) {
            throw new IllegalArgumentException("Invalid exp curve name '" + name + "', use letters, numbers and underscores");
        }
        CURVES.put(key, curve);
    }
}
