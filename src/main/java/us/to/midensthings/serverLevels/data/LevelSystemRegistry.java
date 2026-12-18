package us.to.midensthings.serverLevels.data;

import org.jetbrains.annotations.ApiStatus;
import us.to.midensthings.serverLevels.systems.LevelSystem;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/***
 * The registered level systems. /sl reload replaces this with a new registry, so look it up each time with
 * ServerLevelsAPI or plugin.getLevelSystemRegistry() instead of keeping it.
 * <p>
 * Use ServerLevelsAPI to register and unregister systems.
 */
public class LevelSystemRegistry {
    // System names are used directly in SQL table names, so only allow safe identifier characters
    private static final Pattern VALID_SYSTEM_NAME = Pattern.compile("[A-Za-z0-9_]+");

    /***
     * Held while checking a name is free and registering it, so two systems can't be created with the same name at once
     */
    @ApiStatus.Internal
    public static final Object NAME_LOCK = new Object();

    private final Map<String, LevelSystem> systemMap = new ConcurrentHashMap<>();
    // Names of the systems registered by other plugins, kept by /sl reload
    private final Set<String> pluginSystems = ConcurrentHashMap.newKeySet();

    public static boolean isValidSystemName(String systemName) {
        return VALID_SYSTEM_NAME.matcher(systemName).matches();
    }

    /***
     * Registers the level system from its file in systems/
     */
    @ApiStatus.Internal
    public void registerLevelSystem(String systemName) {
        systemMap.put(systemName, new LevelSystem(systemName));
    }

    /***
     * Registers an already created level system, e.g. one made with LevelSystem.createEmpty(). It's dropped by /sl reload
     * unless it has a file in systems/ by then. Plugins should use ServerLevelsAPI.registerLevelSystem instead.
     */
    @ApiStatus.Internal
    public void registerLevelSystem(LevelSystem levelSystem) {
        systemMap.put(levelSystem.getSystemName(), levelSystem);
    }

    /***
     * Registers a level system from another plugin, kept by /sl reload. Replaces a system from a file with the same name
     * @return the system it replaced, or null
     */
    @ApiStatus.Internal
    public LevelSystem registerPluginSystem(LevelSystem levelSystem) {
        pluginSystems.add(levelSystem.getSystemName());
        return systemMap.put(levelSystem.getSystemName(), levelSystem);
    }

    /***
     * @return the removed system, or null if there wasn't one with that name
     */
    @ApiStatus.Internal
    public LevelSystem unregisterLevelSystem(String systemName) {
        pluginSystems.remove(systemName);
        return systemMap.remove(systemName);
    }

    /***
     * @return whether the system was registered by another plugin
     */
    public boolean isPluginSystem(String systemName) {
        return pluginSystems.contains(systemName);
    }

    /***
     * @return the systems registered by other plugins
     */
    @ApiStatus.Internal
    public List<LevelSystem> getPluginSystems() {
        List<LevelSystem> systems = new ArrayList<>();
        for (String name : pluginSystems) {
            LevelSystem system = systemMap.get(name);
            if (system != null) {
                systems.add(system);
            }
        }
        return systems;
    }

    public LevelSystem getLevelSystem(String systemName) {
        return systemMap.get(systemName);
    }

    /***
     * @return the registered system whose name matches ignoring case, or null
     */
    public LevelSystem getLevelSystemIgnoreCase(String systemName) {
        LevelSystem exact = systemMap.get(systemName);
        if (exact != null) {
            return exact;
        }
        for (LevelSystem system : systemMap.values()) {
            if (system.getSystemName().equalsIgnoreCase(systemName)) {
                return system;
            }
        }
        return null;
    }

    public Collection<LevelSystem> getAllSystems() {
        return systemMap.values();
    }

    void clearRegistry() {
        systemMap.clear();
        pluginSystems.clear();
    }
}
