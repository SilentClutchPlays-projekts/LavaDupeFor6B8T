package ee.silentclutch.sigmaclutch;
import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.AntiDupeService;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import ee.silentclutch.sigmaclutch.core.SmartDupeLimits;
import ee.silentclutch.sigmaclutch.dupe.CraftingDupe;
import ee.silentclutch.sigmaclutch.dupe.ItemFrameDupe;
import ee.silentclutch.sigmaclutch.dupe.LavaDupe;
import ee.silentclutch.sigmaclutch.features.DroppedItemTimer;
import ee.silentclutch.sigmaclutch.features.DupeAudit;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
public final class SigmaClutchServerPlugin extends JavaPlugin implements CommandExecutor, TabCompleter {
    private DroppedItemTimer droppedItemTimer;
    private DupeAudit audit;
    private JsonObject mainConfig;
    @Override
    public void onEnable() {
        mainConfig = JsonFiles.load(this, "config.json", DEFAULT_MAIN_CONFIG);
        if (!JsonFiles.bool(object(mainConfig, "plugin"), "enabled", true)) {
            getLogger().warning("Plugin is disabled in config.json.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        if (getCommand("sigmaclutchserverplugin") == null) {
            getLogger().severe("Admin command is missing from plugin.yml; disabling plugin.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("sigmaclutchserverplugin").setExecutor(this);
        getCommand("sigmaclutchserverplugin").setTabCompleter(this);
        int javaVersion = Runtime.version().feature();
        getLogger().info("Runtime: " + Bukkit.getName() + " " + Bukkit.getBukkitVersion()
                + " | Minecraft " + Bukkit.getMinecraftVersion() + " | Java " + javaVersion + ".");
        getLogger().info("Compatibility: " + compatibilityStatus(Bukkit.getMinecraftVersion(), javaVersion) + ".");
        initializeModules();
        getLogger().info("SigmaClutchServerPlugin startup complete. No outbound network calls are made by the plugin.");
    }
    private void initializeModules() {
        JsonObject pluginSettings = object(mainConfig, "plugin");
        boolean debug = JsonFiles.bool(pluginSettings, "debug", false);
        AntiDupeService antiDupe = new AntiDupeService(this, object(mainConfig, "global_anti_dupe"));
        JsonObject features = object(mainConfig, "features");
        JsonObject dupes = object(mainConfig, "dupes");
        boolean auditEnabled = featureEnabled(features, "dupe_audit", false);
        JsonObject auditConfig = JsonFiles.load(this, "configs/dupe_audit_config.json", AUDIT_CONFIG);
        audit = new DupeAudit(this, auditConfig, auditEnabled);
        boolean limitsEnabled = featureEnabled(features, "smart_dupe_limits", false);
        JsonObject limitsConfig = JsonFiles.load(this, "configs/smart_dupe_limits_config.json", LIMITS_CONFIG);
        migrateSmartDupeLimits(limitsConfig);
        SmartDupeLimits limits = new SmartDupeLimits(limitsConfig, limitsEnabled);
        DupeCoordinator coordinator = new DupeCoordinator(antiDupe, limits, audit);
        // Generate optional configs on first startup and safely add newly introduced defaults.
        JsonObject lavaConfig = JsonFiles.load(this, "configs/lava_dupe_config.json", LAVA_CONFIG);
        int lavaMinimumDistance = JsonFiles.integer(lavaConfig, "minimum_lava_to_hopper_distance", 3, 2, 10);
        int lavaMaximumDistance = JsonFiles.integer(lavaConfig, "maximum_lava_to_hopper_distance", 10,
                lavaMinimumDistance, 10);
        boolean lavaConfigChanged = !lavaConfig.has("minimum_lava_to_hopper_distance")
                || !lavaConfig.has("maximum_lava_to_hopper_distance")
                || JsonFiles.integer(lavaConfig, "minimum_lava_to_hopper_distance", -1, 2, 10) != lavaMinimumDistance
                || JsonFiles.integer(lavaConfig, "maximum_lava_to_hopper_distance", -1, lavaMinimumDistance, 10) != lavaMaximumDistance;
        if (lavaConfigChanged) {
            lavaConfig.addProperty("minimum_lava_to_hopper_distance", lavaMinimumDistance);
            lavaConfig.addProperty("maximum_lava_to_hopper_distance", lavaMaximumDistance);
            saveConfig("configs/lava_dupe_config.json", lavaConfig);
        }
        JsonObject craftingConfig = JsonFiles.load(this, "configs/crafting_dupe_config.json", CRAFTING_CONFIG);
        migrateCraftingClickWindow(craftingConfig);
        removeLegacyWhitelist(lavaConfig, "configs/lava_dupe_config.json");
        removeLegacyWhitelist(craftingConfig, "configs/crafting_dupe_config.json");
        JsonObject itemFrameConfig = JsonFiles.load(this, "configs/item_frame_dupe_config.json", ITEM_FRAME_CONFIG);
        removeLegacyWhitelist(itemFrameConfig, "configs/item_frame_dupe_config.json");
        JsonObject timerConfig = JsonFiles.load(this, "configs/dropped_item_timer_config.json", TIMER_CONFIG);
        if (moduleEnabled(dupes, "lava", true)) {
            Bukkit.getPluginManager().registerEvents(new LavaDupe(this, coordinator, lavaConfig, debug), this);
            getLogger().info("Lava Dupe enabled.");
        } else getLogger().info("Lava Dupe is disabled in config.json; enable it with /scsp enable lava.");
        if (moduleEnabled(dupes, "crafting", false)) {
            Bukkit.getPluginManager().registerEvents(new CraftingDupe(this, coordinator, craftingConfig, debug), this);
            getLogger().info("Crafting Dupe enabled.");
        } else getLogger().info("Crafting Dupe is disabled in config.json; enable it with /scsp enable crafting.");
        if (moduleEnabled(dupes, "item_frame", false)) {
            Bukkit.getPluginManager().registerEvents(new ItemFrameDupe(this, coordinator, itemFrameConfig, debug), this);
            getLogger().info("Item Frame Dupe enabled.");
        } else getLogger().info("Item Frame Dupe is disabled in config.json; enable it with /scsp enable item_frame.");
        if (featureEnabled(features, "dropped_item_timer", false)) {
            droppedItemTimer = new DroppedItemTimer(this, timerConfig);
            Bukkit.getPluginManager().registerEvents(droppedItemTimer, this);
            getLogger().info("Dropped Item Timer enabled.");
        } else if (debug) getLogger().info("Dropped Item Timer disabled by config.");
        if (audit.isEnabled()) getLogger().info("Dupe Audit enabled.");
        if (limits.isEnabled()) getLogger().info("Smart Dupe Limits enabled.");
        if (debug) getLogger().info("Debug logging is enabled.");
    }
    private void stopRuntimeModules() {
        HandlerList.unregisterAll(this);
        Bukkit.getScheduler().cancelTasks(this);
        if (droppedItemTimer != null) {
            droppedItemTimer.shutdown();
            droppedItemTimer = null;
        }
        if (audit != null) {
            audit.shutdown();
            audit = null;
        }
    }
    private void reloadPluginConfiguration(CommandSender sender, boolean restartLabel) {
        JsonObject reloaded = JsonFiles.load(this, "config.json", DEFAULT_MAIN_CONFIG);
        if (!JsonFiles.bool(object(reloaded, "plugin"), "enabled", true)) {
            sender.sendMessage("§ePlugin is disabled in config.json; disabling it now.");
            Bukkit.getScheduler().runTask(this, () -> Bukkit.getPluginManager().disablePlugin(this));
            return;
        }
        stopRuntimeModules();
        mainConfig = reloaded;
        initializeModules();
        sender.sendMessage("§aSigmaClutchServerPlugin " + (restartLabel ? "restarted" : "configuration reloaded") + ".");
        getLogger().info("Runtime modules were " + (restartLabel ? "restarted" : "reloaded") + " by " + sender.getName() + ".");
    }
    @Override
    public void onDisable() {
        stopRuntimeModules();
    }
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player && !player.isOp()) {
            sender.sendMessage("§cOnly server operators (OP) can use this command.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "restart" -> reloadPluginConfiguration(sender, true);
            case "reload" -> reloadPluginConfiguration(sender, false);
            case "status" -> sendStatus(sender);
            case "version" -> sender.sendMessage("§eSigmaClutchServerPlugin §f" + getDescription().getVersion()
                    + " §7| Minecraft " + Bukkit.getMinecraftVersion() + " | Java " + Runtime.version().feature());
            case "enable", "disable" -> {
                if (args.length != 2) {
                    sender.sendMessage("§cUsage: /" + label + " " + args[0].toLowerCase(Locale.ROOT) + " <module>");
                    return true;
                }
                setModule(sender, args[1], args[0].equalsIgnoreCase("enable"));
            }
            case "debug" -> {
                if (args.length != 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                    sender.sendMessage("§cUsage: /" + label + " debug <on|off>");
                    return true;
                }
                JsonObject settings = object(mainConfig, "plugin");
                settings.addProperty("debug", args[1].equalsIgnoreCase("on"));
                mainConfig.add("plugin", settings);
                if (saveMainConfig()) reloadPluginConfiguration(sender, false);
            }
            default -> sendHelp(sender, label);
        }
        return true;
    }
    private void setModule(CommandSender sender, String input, boolean enabled) {
        String module = normalizeModule(input);
        if (module == null) {
            sender.sendMessage("§cUnknown module. Use: lava, crafting, item_frame, timer, audit, limits.");
            return;
        }
        String parentName = switch (module) {
            case "lava", "crafting", "item_frame" -> "dupes";
            default -> "features";
        };
        String key = switch (module) {
            case "timer" -> "dropped_item_timer";
            case "audit" -> "dupe_audit";
            case "limits" -> "smart_dupe_limits";
            default -> module;
        };
        JsonObject parent = object(mainConfig, parentName);
        JsonObject entry = object(parent, key);
        entry.addProperty("enabled", enabled);
        parent.add(key, entry);
        mainConfig.add(parentName, parent);
        if (saveMainConfig()) {
            sender.sendMessage("§a" + module + " " + (enabled ? "enabled" : "disabled") + ".");
            reloadPluginConfiguration(sender, false);
        }
    }
    private String normalizeModule(String value) {
        return switch (value.toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "lava" -> "lava";
            case "crafting" -> "crafting";
            case "item_frame", "itemframe" -> "item_frame";
            case "timer", "dropped_item_timer" -> "timer";
            case "audit", "dupe_audit" -> "audit";
            case "limits", "smart_dupe_limits" -> "limits";
            default -> null;
        };
    }
    private String compatibilityStatus(String minecraftVersion, int javaVersion) {
        return switch (minecraftVersion) {
            case "1.20.1" -> javaVersion >= 17 ? "primary target (Java 17+)" : "unsupported runtime; requires Java 17+";
            case "1.21.11" -> javaVersion >= 21 ? "supported target (Java 21+)" : "unsupported runtime; requires Java 21+";
            case "26.3" -> javaVersion >= 25 ? "experimental target (Java 25+)" : "unsupported runtime; requires Java 25+";
            default -> "unverified Minecraft version; gameplay compatibility is not claimed";
        };
    }

    private void sendStatus(CommandSender sender) {
        JsonObject dupes = object(mainConfig, "dupes");
        JsonObject features = object(mainConfig, "features");
        sender.sendMessage("§6[SigmaClutchServerPlugin] Module status:");
        sender.sendMessage("§eLava: " + state(moduleEnabled(dupes, "lava", true)));
        sender.sendMessage("§eCrafting: " + state(moduleEnabled(dupes, "crafting", false)));
        sender.sendMessage("§eItem Frame: " + state(moduleEnabled(dupes, "item_frame", false)));
        sender.sendMessage("§eDropped Item Timer: " + state(featureEnabled(features, "dropped_item_timer", false)));
        sender.sendMessage("§eDupe Audit: " + state(featureEnabled(features, "dupe_audit", false)));
        sender.sendMessage("§eSmart Dupe Limits: " + state(featureEnabled(features, "smart_dupe_limits", false)));
        sender.sendMessage("§eDebug: " + state(JsonFiles.bool(object(mainConfig, "plugin"), "debug", false)));
    }
    private String state(boolean enabled) {
        return enabled ? "§aON" : "§cOFF";
    }
    private void sendHelp(CommandSender sender, String label) {
        sender.sendMessage("§6SigmaClutchServerPlugin admin commands (OP only):");
        sender.sendMessage("§e/" + label + " restart §7- restart/re-register plugin modules");
        sender.sendMessage("§e/" + label + " reload §7- reload JSON configuration and modules");
        sender.sendMessage("§e/" + label + " status §7- show module states");
        sender.sendMessage("§e/" + label + " enable <module> §7- enable a module");
        sender.sendMessage("§e/" + label + " disable <module> §7- disable a module");
        sender.sendMessage("§e/" + label + " debug <on|off> §7- toggle diagnostic logging");
        sender.sendMessage("§e/" + label + " version §7- show plugin/runtime version");
        sender.sendMessage("§7Modules: lava, crafting, item_frame, timer, audit, limits");
    }
    private boolean saveMainConfig() {
        try {
            JsonFiles.save(this, "config.json", mainConfig);
            return true;
        } catch (IOException ex) {
            getLogger().severe("Could not save config.json: " + ex.getMessage());
            return false;
        }
    }
    private void saveConfig(String path, JsonObject config) {
        try { JsonFiles.save(this, path, config); }
        catch (IOException ex) { getLogger().warning("Could not update " + path + ": " + ex.getMessage()); }
    }
    private void removeLegacyWhitelist(JsonObject config, String path) {
        if (config.has("allowed_items")) {
            config.remove("allowed_items");
            saveConfig(path, config);
            getLogger().info("Removed obsolete allowed_items from " + path + "; all materials are allowed unless blacklisted.");
        }
    }
    private void migrateSmartDupeLimits(JsonObject config) {
        int version = JsonFiles.integer(config, "config_version", 1, 1, 2);
        if (version >= 2) return;

        int previousEventLimit = JsonFiles.integer(config, "max_items_per_event", 64, 1, 99_999);
        boolean changed = false;
        // 64 was the plugin's previous generated default. The new Crafting Dupe
        // requires up to 98 extra items to return an exact 99-count stack.
        if (previousEventLimit == 64) {
            config.addProperty("max_items_per_event", 99);
            changed = true;
        }
        config.addProperty("config_version", 2);
        saveConfig("configs/smart_dupe_limits_config.json", config);
        if (changed) {
            getLogger().info("Smart Dupe Limits migrated max_items_per_event from its previous default 64 to 99.");
        }
    }

    private void migrateCraftingClickWindow(JsonObject config) {
        if (config.has("click_idle_timeout_ticks")) return;
        int previous = JsonFiles.integer(config, "settle_delay_ticks", 20, 1, 100);
        int migrated = previous == 5 ? 20 : previous;
        config.addProperty("click_idle_timeout_ticks", migrated);
        config.remove("settle_delay_ticks");
        saveConfig("configs/crafting_dupe_config.json", config);
        getLogger().info("Crafting Dupe click idle timeout: " + migrated + " ticks.");
    }
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (sender instanceof Player player && !player.isOp()) return List.of();
        if (args.length == 1) return matching(List.of("help", "restart", "reload", "status", "enable", "disable", "debug", "version"), args[0]);
        if (args.length == 2 && (args[0].equalsIgnoreCase("enable") || args[0].equalsIgnoreCase("disable"))) {
            return matching(List.of("lava", "crafting", "item_frame", "timer", "audit", "limits"), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("debug")) return matching(List.of("on", "off"), args[1]);
        return List.of();
    }
    private List<String> matching(List<String> values, String prefix) {
        List<String> result = new ArrayList<>();
        for (String value : values) if (value.startsWith(prefix.toLowerCase(Locale.ROOT))) result.add(value);
        return result;
    }
    private boolean moduleEnabled(JsonObject parent, String key, boolean fallback) {
        return JsonFiles.bool(object(parent, key), "enabled", fallback);
    }
    private boolean featureEnabled(JsonObject parent, String key, boolean fallback) {
        return JsonFiles.bool(object(parent, key), "enabled", fallback);
    }
    private JsonObject object(JsonObject parent, String key) {
        if (parent != null && parent.has(key) && parent.get(key).isJsonObject()) return parent.getAsJsonObject(key);
        return new JsonObject();
    }
    private static final String DEFAULT_MAIN_CONFIG = """
        {
          "config_version": 1,
          "plugin": { "enabled": true, "debug": false },
          "global_anti_dupe": {
            "enabled": true,
            "blocked_items": [],
            "check_shulkers": true
          },
          "dupes": {
            "lava": { "enabled": true },
            "crafting": { "enabled": false },
            "item_frame": { "enabled": false }
          },
          "features": {
            "dropped_item_timer": { "enabled": false },
            "dupe_audit": { "enabled": false },
            "smart_dupe_limits": { "enabled": false }
          }
        }
        """;
    private static final String LAVA_CONFIG = """
        {
          "config_version": 1,
          "chance": 100,
          "minimum_lava_to_hopper_distance": 3,
          "blocked_items": []
        }
        """;
    private static final String CRAFTING_CONFIG = """
        {
          "config_version": 1,
          "chance": 100,
          "min_clicks": 3,
          "max_clicks": 5,
          "extra_items_per_click": 1,
          "click_idle_timeout_ticks": 20,
          "max_result_stack": 99,
          "dropped_item_range": 4.0,
          "session_seconds": 15,
          "blocked_items": []
        }
        """;
    private static final String ITEM_FRAME_CONFIG = """
        {
          "config_version": 1,
          "chance": 100,
          "extra_copies": 1,
          "blocked_items": []
        }
        """;
    private static final String TIMER_CONFIG = """
        {
          "config_version": 1,
          "lifetime_seconds": 10,
          "name_template": "{time}s",
          "antitimerexploit": true
        }
        """;
    private static final String AUDIT_CONFIG = """
        {
          "config_version": 1,
          "enabled": false,
          "console": false,
          "max_file_size_mb": 5
        }
        """;
    private static final String LIMITS_CONFIG = """
        {
          "config_version": 2,
          "enabled": false,
          "per_player_items": 100,
          "global_items": 1000,
          "max_items_per_event": 99,
          "window_seconds": 60,
          "module_cooldown_ms": 1000,
          "module_cooldowns_ms": {
            "lava": 1000,
            "crafting": 1000,
            "item_frame": 1000
          }
        }
        """;
}