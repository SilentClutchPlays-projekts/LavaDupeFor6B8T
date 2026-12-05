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
import org.bukkit.plugin.java.JavaPlugin;

public final class SigmaClutchServerPlugin extends JavaPlugin {
    private DroppedItemTimer droppedItemTimer;
    private DupeAudit audit;

    @Override
    public void onEnable() {
        JsonObject main = JsonFiles.load(this, "config.json", DEFAULT_MAIN_CONFIG);
        JsonObject pluginSettings = object(main, "plugin");
        if (!JsonFiles.bool(pluginSettings, "enabled", true)) {
            getLogger().warning("Plugin is disabled in config.json.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        boolean debug = JsonFiles.bool(pluginSettings, "debug", false);
        getLogger().info("Starting on Minecraft " + Bukkit.getMinecraftVersion()
                + " / Java " + Runtime.version().feature() + ".");

        AntiDupeService antiDupe = new AntiDupeService(this, object(main, "global_anti_dupe"));
        JsonObject features = object(main, "features");
        JsonObject dupes = object(main, "dupes");

        boolean auditEnabled = featureEnabled(features, "dupe_audit", false);
        JsonObject auditConfig = JsonFiles.load(this, "configs/dupe_audit_config.json", AUDIT_CONFIG);
        audit = new DupeAudit(this, auditConfig, auditEnabled);

        boolean limitsEnabled = featureEnabled(features, "smart_dupe_limits", false);
        JsonObject limitsConfig = JsonFiles.load(this, "configs/smart_dupe_limits_config.json", LIMITS_CONFIG);
        SmartDupeLimits limits = new SmartDupeLimits(limitsConfig, limitsEnabled);
        DupeCoordinator coordinator = new DupeCoordinator(antiDupe, limits, audit);

        // Generate and validate every optional config on first startup, even when its module is disabled.
        JsonObject lavaConfig = JsonFiles.load(this, "configs/lava_dupe_config.json", LAVA_CONFIG);
        JsonObject craftingConfig = JsonFiles.load(this, "configs/crafting_dupe_config.json", CRAFTING_CONFIG);
        JsonObject itemFrameConfig = JsonFiles.load(this, "configs/item_frame_dupe_config.json", ITEM_FRAME_CONFIG);
        JsonObject timerConfig = JsonFiles.load(this, "configs/dropped_item_timer_config.json", TIMER_CONFIG);

        if (moduleEnabled(dupes, "lava", true)) {
            Bukkit.getPluginManager().registerEvents(new LavaDupe(this, coordinator, lavaConfig), this);
            getLogger().info("Lava Dupe enabled.");
        }
        if (moduleEnabled(dupes, "crafting", false)) {
            Bukkit.getPluginManager().registerEvents(new CraftingDupe(this, coordinator, craftingConfig), this);
            getLogger().info("Crafting Dupe enabled.");
        }
        if (moduleEnabled(dupes, "item_frame", false)) {
            Bukkit.getPluginManager().registerEvents(new ItemFrameDupe(this, coordinator, itemFrameConfig), this);
            getLogger().info("Item Frame Dupe enabled.");
        }
        if (featureEnabled(features, "dropped_item_timer", false)) {
            droppedItemTimer = new DroppedItemTimer(this, timerConfig);
            Bukkit.getPluginManager().registerEvents(droppedItemTimer, this);
            getLogger().info("Dropped Item Timer enabled.");
        }

        if (audit.isEnabled()) getLogger().info("Dupe Audit enabled.");
        if (limits.isEnabled()) getLogger().info("Smart Dupe Limits enabled.");
        if (debug) getLogger().info("Debug logging is enabled.");
        getLogger().info("SigmaClutchServerPlugin startup complete. No outbound network calls are made by the plugin.");
    }

    @Override
    public void onDisable() {
        if (droppedItemTimer != null) droppedItemTimer.shutdown();
        if (audit != null) audit.shutdown();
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
            "blocked_items": ["BEDROCK", "COMMAND_BLOCK"],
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
          "blocked_items": [],
          "allowed_items": []
        }
        """;
    private static final String CRAFTING_CONFIG = """
        {
          "config_version": 1,
          "chance": 100,
          "min_clicks": 3,
          "max_clicks": 5,
          "extra_items_per_click": 1,
          "settle_delay_ticks": 5,
          "max_result_stack": 99,
          "dropped_item_range": 4.0,
          "blocked_items": [],
          "allowed_items": []
        }
        """;
    private static final String ITEM_FRAME_CONFIG = """
        {
          "config_version": 1,
          "chance": 100,
          "extra_copies": 1,
          "blocked_items": [],
          "allowed_items": []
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
          "enabled": true,
          "console": false,
          "max_file_size_mb": 5
        }
        """;
    private static final String LIMITS_CONFIG = """
        {
          "config_version": 1,
          "enabled": true,
          "per_player_items": 100,
          "global_items": 1000,
          "max_items_per_event": 64,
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
