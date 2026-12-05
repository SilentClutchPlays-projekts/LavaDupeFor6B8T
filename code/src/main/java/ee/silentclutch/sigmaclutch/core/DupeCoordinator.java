package ee.silentclutch.sigmaclutch.core;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.features.DupeAudit;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class DupeCoordinator {
    private final AntiDupeService antiDupe;
    private final SmartDupeLimits limits;
    private final DupeAudit audit;

    public DupeCoordinator(AntiDupeService antiDupe, SmartDupeLimits limits, DupeAudit audit) {
        this.antiDupe = antiDupe;
        this.limits = limits;
        this.audit = audit;
    }

    public int authorize(UUID playerId, String playerName, String module, String world,
                         JsonObject moduleConfig, ItemStack item, int requestedExtra, int configuredChance) {
        if (requestedExtra <= 0) return 0;
        String reason = antiDupe.denialReason(item);
        if (reason == null) reason = localDenialReason(moduleConfig, item);
        if (reason != null) {
            audit.record(playerId, playerName, module, world, "DENIED", item.getType().name(),
                    requestedExtra, 0, reason);
            return 0;
        }
        int chance = LimitMath.clampChance(configuredChance);
        if (chance == 0 || (chance < 100 && ThreadLocalRandom.current().nextInt(100) >= chance)) {
            audit.record(playerId, playerName, module, world, "CHANCE_MISSED", item.getType().name(),
                    requestedExtra, 0, "configured chance " + chance + "%");
            return 0;
        }
        int allowed = limits.allow(playerId, module, requestedExtra);
        String result = allowed == requestedExtra ? "ALLOWED" : allowed > 0 ? "PARTIAL" : "LIMIT_BLOCKED";
        audit.record(playerId, playerName, module, world, result, item.getType().name(),
                requestedExtra, allowed, allowed < requestedExtra ? "limited by Smart Dupe Limits" : "approved");
        return allowed;
    }

    private String localDenialReason(JsonObject config, ItemStack item) {
        if (config == null) return null;
        String material = item.getType().name();
        if (!config.has("blocked_items") || !config.get("blocked_items").isJsonArray()) return null;
        for (var element : config.getAsJsonArray("blocked_items")) {
            try {
                if (material.equals(element.getAsString().trim().toUpperCase(java.util.Locale.ROOT))) return "module-local blacklist: " + material;
            } catch (RuntimeException ignored) { }
        }
        return null;
    }
}
