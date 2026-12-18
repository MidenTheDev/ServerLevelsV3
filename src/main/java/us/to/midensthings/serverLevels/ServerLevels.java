package us.to.midensthings.serverLevels;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import us.to.midensthings.serverLevels.commands.LSCommands;
import us.to.midensthings.serverLevels.commands.SLCommands;
import us.to.midensthings.serverLevels.compat.CraftEngineCompat;
import us.to.midensthings.serverLevels.compat.ItemsAdderCompat;
import us.to.midensthings.serverLevels.compat.MythicMobsCompat;
import us.to.midensthings.serverLevels.compat.PAPIExpansion;
import us.to.midensthings.serverLevels.compat.PKAbilityUseTracker;
import us.to.midensthings.serverLevels.compat.events.NouveauEnchantingCompatEvents;
import us.to.midensthings.serverLevels.compat.events.ProjectKorraCompatEvents;
import us.to.midensthings.serverLevels.api.ServerLevelsAPI;
import us.to.midensthings.serverLevels.customevents.LevelSystemRegisterEvent;
import us.to.midensthings.serverLevels.customevents.LevelSystemUnregisterEvent;
import us.to.midensthings.serverLevels.customevents.ServerLevelsReloadEvent;
import us.to.midensthings.serverLevels.data.BoosterManager;
import us.to.midensthings.serverLevels.data.ExpRateLimiter;
import us.to.midensthings.serverLevels.data.SystemConfigs;
import us.to.midensthings.serverLevels.data.DatabaseManager;
import us.to.midensthings.serverLevels.data.LevelSystemRegistry;
import us.to.midensthings.serverLevels.data.PlayerLoader;
import us.to.midensthings.serverLevels.data.PlacedBlockTracker;
import us.to.midensthings.serverLevels.systems.LevelSystem;
import us.to.midensthings.serverLevels.data.Registries;
import us.to.midensthings.serverLevels.events.ExpGainBuiltin;
import us.to.midensthings.serverLevels.events.PlayerJoin;
import us.to.midensthings.serverLevels.events.PlayerLeave;
import us.to.midensthings.serverLevels.util.ConfigUpdater;
import us.to.midensthings.serverLevels.util.DurationParser;
import us.to.midensthings.serverLevels.util.Messages;
import us.to.midensthings.serverLevels.util.Tasks;
import us.to.midensthings.serverLevels.util.UpdateTracker;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public final class ServerLevels extends JavaPlugin {
    // Used when autosave-interval is missing or invalid
    private static final String DEFAULT_AUTOSAVE_INTERVAL = "5m";
    private ScheduledTask autosaveTask;
    private volatile boolean debugMode = false;
    private final AtomicBoolean reloading = new AtomicBoolean(false);

    Logger logger = this.getLogger();
    // volatile since it's replaced on reload and read from other threads
    private volatile LevelSystemRegistry levelSystemRegistry;

    // Each level system's file in systems/, by system name. Concurrent since commands can run on several threads on Folia
    private volatile Map<String, YamlConfiguration> systemFiles = new ConcurrentHashMap<>();
    // Combined views of every system file, keyed by system name, see SystemConfigs.
    // volatile since they're replaced on reload and read from every region thread on Folia
    private volatile YamlConfiguration levelSystemsConf;
    private volatile YamlConfiguration milestonesConf;
    private volatile YamlConfiguration mobsConf;
    private volatile YamlConfiguration blocksConf;
    private volatile Map<String, YamlConfiguration> compatConfs = new HashMap<>();

    private DatabaseManager databaseManager;
    private BoosterManager boosterManager;
    private ExpRateLimiter expRateLimiter;
    private PlacedBlockTracker placedBlockTracker;
    private PluginManager pm;
    private UpdateTracker updateTracker;
    private final ServerLevelsAPIImpl api = new ServerLevelsAPIImpl(this);

    public List<String> enabledCompats = new ArrayList<>();

    private NouveauEnchantingCompatEvents nouveauEnchantingCompatEvents;
    private ProjectKorraCompatEvents projectKorraCompatEvents;
    private MythicMobsCompat mythicMobsCompat;
    private PAPIExpansion papiExpansion;

    @Override
    public void onEnable() {
        // Plugin startup logic
        pm = Bukkit.getPluginManager();
        logger.info("ServerLevels is starting up" + (Tasks.isFolia() ? " on Folia" : ""));

        getConfig().options().copyDefaults();
        saveDefaultConfig();
        ConfigUpdater.update(this);
        loadConfigs();
        Messages.load(this);

        logger.info("Starting Database Manager");
        databaseManager = new DatabaseManager();
        databaseManager.setupDatabase();

        boosterManager = new BoosterManager();
        boosterManager.start();
        expRateLimiter = new ExpRateLimiter();
        expRateLimiter.load(getConfig(), levelSystemsConf);
        loadDebugMode();

        // Level systems must exist before the join listener can load players into them
        registerLevelSystems(false);
        registerEvents();
        registerCommands();
        loadCompats();
        startAutosave();

        // For API usage. Plugins that depend on ServerLevels enable after it, so it's ready for them
        Bukkit.getServicesManager().register(ServerLevelsAPI.class, api, this, ServicePriority.Normal);

        updateTracker = new UpdateTracker();
        if (getConfig().getBoolean("check-for-updates", true)) {
            updateTracker.checkForUpdates();
        }
    }

    @Override
    public void onDisable() {
        // Plugin shutdown logic
        Bukkit.getServicesManager().unregisterAll(this);
        // Stops the autosave and booster timers. Booster time is saved below
        Tasks.cancelAll();
        // Unregister so a plugin manager reload doesn't leave the old expansion registered
        if (this.papiExpansion != null) {
            this.papiExpansion.unregister();
        }
        // Saves how much time active boosters have left
        if (this.boosterManager != null) {
            this.boosterManager.shutdown();
        }
        // databaseManager is null if startup failed before it was created
        if (this.databaseManager != null) {
            if (levelSystemRegistry != null) {
                levelSystemRegistry.getAllSystems().forEach(levelSystem -> {
                    levelSystem.getPlayerCache().saveAllPlayers();
                });
            }
            // Waits for the saves queued above to finish before closing the connections
            this.databaseManager.shutDownDatabase();
        }
    }


    public void loadConfigs() {
        applyConfigFiles(SystemConfigs.load(this));
    }

    private void applyConfigFiles(SystemConfigs.Loaded loaded) {
        systemFiles = new ConcurrentHashMap<>(loaded.files());
        levelSystemsConf = loaded.levelSystems();
        milestonesConf = loaded.section(SystemConfigs.MILESTONES);
        mobsConf = loaded.section(SystemConfigs.MOBS);
        blocksConf = loaded.section(SystemConfigs.BLOCKS);
        compatConfs = Map.of(
                SystemConfigs.PROJECTKORRA, loaded.section(SystemConfigs.PROJECTKORRA),
                SystemConfigs.MYTHICMOBS, loaded.section(SystemConfigs.MYTHICMOBS),
                SystemConfigs.NOUVEAUENCHANTING, loaded.section(SystemConfigs.NOUVEAUENCHANTING));
    }

    /***
     * Reloads every config file, the database connection, and the level systems, without blocking the main thread.
     * Files are read and the database is set up in the background, then the new settings are swapped in on the global region
     * thread (the main thread on Paper). Can be called from any server thread.
     * @return a future that completes once the reload is done, or fails if a reload is already running
     */
    public CompletableFuture<Void> reloadAsync() {
        if (!reloading.compareAndSet(false, true)) {
            return CompletableFuture.failedFuture(new IllegalStateException("A reload is already in progress"));
        }

        // config.yml is small and is read on the main thread elsewhere, so reload it here
        reloadConfig();
        ConfigUpdater.update(this);
        FileConfiguration config = getConfig();

        return CompletableFuture
                .supplyAsync(() -> SystemConfigs.load(this), Tasks.ASYNC)
                // Creates tables for any new systems before they're registered below. Systems from other plugins too, in case
                // the database changed
                .thenCompose(files -> databaseManager.setupDatabaseAsync(config, files.levelSystems(),
                        levelSystemRegistry.getPluginSystems().stream().map(LevelSystem::getSystemName).toList()).thenApply(ignored -> files))
                .thenAcceptAsync(files -> {
                    applyConfigFiles(files);
                    reloadCompatConfigs();
                    registerLevelSystems(true);
                    startAutosave();
                    expRateLimiter.load(getConfig(), levelSystemsConf);
                    loadDebugMode();
                    Messages.load(this);
                    new ServerLevelsReloadEvent().callEvent();
                }, Tasks.GLOBAL)
                .whenComplete((ignored, error) -> reloading.set(false));
    }

    private void registerEvents() {
        // Remembers player placed blocks, so they don't give exp in systems with ignore-placed-blocks on
        placedBlockTracker = new PlacedBlockTracker();
        pm.registerEvents(placedBlockTracker, this);
        pm.registerEvents(new PlayerJoin(), this);
        pm.registerEvents(new ExpGainBuiltin(), this);
        pm.registerEvents(new PlayerLeave(), this);
    }

    /***
     * Registers every enabled level system from systems/, replacing the current ones. Systems registered by other plugins are kept.
     * Must be called on the global region thread (the main thread on Paper).
     * @param reload whether this is /sl reload, for LevelSystemRegisterEvent
     */
    @org.jetbrains.annotations.ApiStatus.Internal
    public void registerLevelSystems(boolean reload) {
        List<LevelSystem> registered = new ArrayList<>();
        List<LevelSystem> removed = new ArrayList<>();
        // Locked so a plugin can't register a system into the old registry while it's being replaced
        synchronized (LevelSystemRegistry.NAME_LOCK) {
            LevelSystemRegistry oldRegistry = levelSystemRegistry;
            List<LevelSystem> pluginSystems = oldRegistry == null ? List.of() : oldRegistry.getPluginSystems();

            // Build the new registry fully before swapping it in, so nothing ever sees a half filled registry
            LevelSystemRegistry newRegistry = new LevelSystemRegistry();
            levelSystemsConf.getConfigurationSection("").getKeys(false).forEach(system -> {
                if (!LevelSystemRegistry.isValidSystemName(system)) {
                    logger.warning("Level system '" + system + "' has an invalid name and will not be loaded. Names can only contain letters, numbers, and underscores");
                    return;
                }
                if (pluginSystems.stream().anyMatch(pluginSystem -> pluginSystem.getSystemName().equalsIgnoreCase(system))) {
                    logger.info("Skipping systems/" + system + ".yml, a plugin registered a level system with that name");
                    return;
                }
                if (levelSystemsConf.getBoolean(system+".enabled",true)) {
                    newRegistry.registerLevelSystem(system);
                    registered.add(newRegistry.getLevelSystem(system));
                }

            });
            pluginSystems.forEach(newRegistry::registerPluginSystem);

            if (oldRegistry != null) {
                // Keep the cached player data of systems that still exist, and save and drop systems that were removed
                oldRegistry.getAllSystems().forEach(oldSystem -> {
                    LevelSystem newSystem = newRegistry.getLevelSystem(oldSystem.getSystemName());
                    if (newSystem != null) {
                        newSystem.setPlayerCache(oldSystem.getPlayerCache());
                    } else {
                        oldSystem.getPlayerCache().unloadAllPlayers();
                        removed.add(oldSystem);
                    }
                });
            }
            levelSystemRegistry = newRegistry;
        }

        removed.forEach(system -> new LevelSystemUnregisterEvent(system).callEvent());
        registered.forEach(system -> new LevelSystemRegisterEvent(system, reload).callEvent());

        // Load online players into any systems they aren't cached in yet. This covers players already online when
        // the plugin enables, systems added by a reload, and systems that now auto add players.
        // Each player is loaded on their own thread, since their data container belongs to it on Folia
        Bukkit.getOnlinePlayers().forEach(PlayerLoader::loadOnlinePlayerSafely);
    }

    /***
     * Starts the autosave timer using autosave-interval from config.yml, replacing the current timer if there is one
     */
    /***
     * Reads debug-mode from config.yml
     */
    public void loadDebugMode() {
        debugMode = getConfig().getBoolean("debug-mode", false);
        if (debugMode) {
            logger.info("Debug mode is on, exp gains and ProjectKorra ability uses will be logged");
        }
    }

    /***
     * @return whether debug-mode is on in config.yml
     */
    public boolean isDebugMode() {
        return debugMode;
    }

    /***
     * Logs the message when debug-mode is on in config.yml
     */
    public void debug(String message) {
        if (debugMode) {
            logger.info("[Debug] " + message);
        }
    }

    public void startAutosave() {
        if (autosaveTask != null) {
            autosaveTask.cancel();
        }

        String configuredInterval = getConfig().getString("autosave-interval", DEFAULT_AUTOSAVE_INTERVAL);
        Duration interval = DurationParser.parse(configuredInterval);
        if (interval == null || interval.toSeconds() < 1) {
            logger.warning("Invalid autosave-interval '" + configuredInterval + "' in config.yml, using " + DEFAULT_AUTOSAVE_INTERVAL
                    + ". Use d, h, m and s, e.g. 1d5h4m2s, 30m or 45s");
            configuredInterval = DEFAULT_AUTOSAVE_INTERVAL;
            interval = DurationParser.parse(DEFAULT_AUTOSAVE_INTERVAL);
        }

        // Runs in the background, LeveledPlayer takes a consistent copy of its data under its own lock.
        // The saves themselves happen on the database thread
        autosaveTask = Tasks.asyncTimer(this::autosave, interval, interval);
        logger.info("Autosaving player data every " + configuredInterval);
    }

    /***
     * Saves every cached player whose data changed since their last save
     */
    public void autosave() {
        logger.info("Autosaving player data...");
        int saved = 0;
        for (LevelSystem levelSystem : levelSystemRegistry.getAllSystems()) {
            saved += levelSystem.getPlayerCache().saveAllPlayers();
        }
        logger.info("Autosave complete, saved " + saved + " player record" + (saved == 1 ? "" : "s"));
    }

    /***
     * Reloads the config files of all enabled compatibilities
     */
    public void reloadCompatConfigs() {
        if (nouveauEnchantingCompatEvents != null) {
            nouveauEnchantingCompatEvents.reloadConfig();
        }
        if (projectKorraCompatEvents != null) {
            projectKorraCompatEvents.reloadConfig();
        }
        if (mythicMobsCompat != null) {
            mythicMobsCompat.reloadConfig();
        }
    }

    private void registerCommands() {
        this.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, commands -> {
            SLCommands cmdCore = new SLCommands();
            commands.registrar().register(cmdCore.rootCommand, "sl");
            LSCommands lsCommands = new LSCommands();
            commands.registrar().register(lsCommands.lsRootCommand,"ls");
        });
    }

    private void loadCompats() {
        enabledCompats.clear();
        // Nouveau Enchanting
        if (pm.getPlugin("NouveauEnchanting") != null) {
            logger.info("Enabling NouveauEnchanting Support");
            enabledCompats.add("NouveauEnchanting");
            nouveauEnchantingCompatEvents = new NouveauEnchantingCompatEvents();
            pm.registerEvents(nouveauEnchantingCompatEvents,this);
        }

        // Project Korra
        if (pm.getPlugin("ProjectKorra") != null) {
            logger.info("Enabling ProjectKorra Support");
            enabledCompats.add("ProjectKorra");
            projectKorraCompatEvents = new ProjectKorraCompatEvents();
            pm.registerEvents(projectKorraCompatEvents,this);
            // Works out when abilities are used, once per use, and gives the exp for it
            pm.registerEvents(new PKAbilityUseTracker(projectKorraCompatEvents::onAbilityUsed), this);
        }

        // Mythic Mobs
        if (pm.getPlugin("MythicMobs") != null) {
            logger.info("Enabling MythicMobs Support");
            enabledCompats.add("MythicMobs");
            mythicMobsCompat = new MythicMobsCompat();
        }

        // Luckperms
        if (pm.getPlugin("LuckPerms") != null) {
            logger.info("Enabling LuckPerms support");
            enabledCompats.add("LuckPerms");
        }

        // Custom blocks in the blocks section of system files
        if (pm.getPlugin("ItemsAdder") != null) {
            logger.info("Enabling ItemsAdder support");
            enabledCompats.add("ItemsAdder");
        }
        if (pm.getPlugin("CraftEngine") != null) {
            logger.info("Enabling CraftEngine support");
            enabledCompats.add("CraftEngine");
        }

        if (pm.getPlugin("PlaceholderAPI") != null) {
            logger.info("Enabling PlaceholderAPI Support");
            enabledCompats.add("PlaceholderAPI");
            papiExpansion = new PAPIExpansion();
            papiExpansion.register();
        }
    }

    /***
     * @return the level system's file in systems/, a new empty one if it doesn't have one yet (e.g. a system made with /ls create)
     */
    public YamlConfiguration getSystemFile(String system) {
        return systemFiles.computeIfAbsent(system, name -> new YamlConfiguration());
    }

    /***
     * @return the sections for a compatibility (e.g. "projectkorra") of every system file, keyed by system name
     */
    public YamlConfiguration getCompatConf(String compat) {
        return compatConfs.getOrDefault(compat, new YamlConfiguration());
    }

    /***
     * @return the block's ItemsAdder or CraftEngine id, like "itemsadder:namespace:id", or null if it's a vanilla block
     */
    public String getCustomBlockId(Block block) {
        if (enabledCompats.contains("ItemsAdder")) {
            String id = ItemsAdderCompat.getCustomBlockId(block);
            if (id != null) {
                return id;
            }
        }
        if (enabledCompats.contains("CraftEngine")) {
            return CraftEngineCompat.getCustomBlockId(block);
        }
        return null;
    }

    /***
     * @return whether a plugin that adds custom blocks (ItemsAdder or CraftEngine) is installed
     */
    public boolean hasCustomBlocks() {
        return enabledCompats.contains("ItemsAdder") || enabledCompats.contains("CraftEngine");
    }

    public YamlConfiguration getLevelSystemsConf() {
        return levelSystemsConf;
    }

    public YamlConfiguration getMilestonesConf() {
        return milestonesConf;
    }

    public YamlConfiguration getMobsConf() {return mobsConf;}

    public YamlConfiguration getBlocksConf() {return blocksConf;}

    /***
     * @return the tracker of blocks placed by players. Its methods must be called on the thread that owns the block
     */
    public PlacedBlockTracker getPlacedBlockTracker() {
        return placedBlockTracker;
    }

    public ExpRateLimiter getExpRateLimiter() {
        return expRateLimiter;
    }

    public BoosterManager getBoosterManager() {
        return boosterManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public LevelSystemRegistry getLevelSystemRegistry() {
        return levelSystemRegistry;
    }

    /***
     * @return the API, the same object as in Bukkit's ServicesManager
     */
    public ServerLevelsAPIImpl getApi() {
        return api;
    }

    /***
     * @return the MythicMobs compatibility, or null if MythicMobs isn't installed
     */
    public MythicMobsCompat getMythicMobsCompat() {
        return mythicMobsCompat;
    }

    public UpdateTracker getUpdateTracker() {
        return updateTracker;
    }
}
