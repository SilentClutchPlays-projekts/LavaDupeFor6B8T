package ee.silentclutch.sigmaclutch.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.features.DupeAudit;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Set;
import java.util.HashSet;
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
        Set<String> blocked = materialSet(config, "blocked_items");
        if (blocked.contains(material)) return "module-local blacklist: " + material;
        Set<String> allowed = materialSet(config, "allowed_items");
        if (!allowed.isEmpty() && !allowed.contains(material)) return "not present in module-local allowed_items";
        return null;
    }

    private Set<String> materialSet(JsonObject config, String key) {
        Set<String> values = new HashSet<>();
        if (!config.has(key) || !config.get(key).isJsonArray()) return values;
        JsonArray array = config.getAsJsonArray(key);
        for (var element : array) {
            try {
                String value = element.getAsString().trim().toUpperCase(Locale.ROOT);
                if (!value.isEmpty()) values.add(value);
            } catch (RuntimeException ignored) {
                // Invalid optional item entries are ignored safely.
            }
        }
        return values;
    }
}
