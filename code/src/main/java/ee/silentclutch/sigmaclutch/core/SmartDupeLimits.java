package ee.silentclutch.sigmaclutch.core;

import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class SmartDupeLimits {
    private static final class Window {
        long startedAt;
        int used;
        Window(long now) { startedAt = now; }
    }

    private final boolean enabled;
    private final int playerLimit;
    private final int globalLimit;
    private final int eventLimit;
    private final long windowMillis;
    private final long defaultCooldownMillis;
    private final Map<String, Long> moduleCooldowns = new HashMap<>();
    private final Map<String, Window> windows = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private int operations;

    public SmartDupeLimits(JsonObject config, boolean enabledByMainConfig) {
        this.enabled = enabledByMainConfig && bool(config, "enabled", true);
        this.playerLimit = number(config, "per_player_items", 100, 1, 1_000_000);
        this.globalLimit = number(config, "global_items", 1000, 1, 10_000_000);
        this.eventLimit = number(config, "max_items_per_event", 64, 1, 99_999);
        this.windowMillis = number(config, "window_seconds", 60, 1, 86_400) * 1000L;
        this.defaultCooldownMillis = number(config, "module_cooldown_ms", 1000, 0, 3_600_000);
        if (config.has("module_cooldowns_ms") && config.get("module_cooldowns_ms").isJsonObject()) {
            JsonObject cooldowns = config.getAsJsonObject("module_cooldowns_ms");
            for (String module : cooldowns.keySet()) {
                try {
                    long value = cooldowns.get(module).getAsLong();
                    moduleCooldowns.put(module.toLowerCase(Locale.ROOT), Math.max(0L, Math.min(3_600_000L, value)));
                } catch (RuntimeException ignored) {
                    // Invalid per-module values safely fall back to the common cooldown.
                }
            }
        }
    }

    private static boolean bool(JsonObject o, String k, boolean d) {
        try { return o.has(k) ? o.get(k).getAsBoolean() : d; }
        catch (RuntimeException ex) { return d; }
    }

    private static int number(JsonObject o, String k, int d, int min, int max) {
        try { return Math.max(min, Math.min(max, o.get(k).getAsInt())); }
        catch (RuntimeException ex) { return d; }
    }

    public synchronized int allow(UUID playerId, String module, int requested) {
        if (requested <= 0) return 0;
        if (!enabled) return requested;
        long now = System.currentTimeMillis();
        if (++operations % 256 == 0) prune(now);
        String normalizedModule = module.toLowerCase(Locale.ROOT);
        String cooldownKey = (playerId == null ? "server" : playerId.toString()) + ":" + normalizedModule;
        Long nextAllowed = cooldowns.get(cooldownKey);
        if (nextAllowed != null && now < nextAllowed) return 0;

        Window global = window("global", now);
        int globalRemaining = Math.max(0, globalLimit - global.used);
        Window player = playerId == null ? null : window("player:" + playerId, now);
        int playerRemaining = player == null ? Integer.MAX_VALUE : Math.max(0, playerLimit - player.used);
        int allowed = LimitMath.allowed(requested, eventLimit, globalRemaining, playerRemaining);
        if (allowed <= 0) return 0;

        global.used += allowed;
        if (player != null) player.used += allowed;
        long cooldown = moduleCooldowns.getOrDefault(normalizedModule, defaultCooldownMillis);
        if (cooldown > 0) cooldowns.put(cooldownKey, now + cooldown);
        return allowed;
    }

    private Window window(String key, long now) {
        Window current = windows.get(key);
        if (current == null || now - current.startedAt >= windowMillis || now < current.startedAt) {
            current = new Window(now);
            windows.put(key, current);
        }
        return current;
    }

    private void prune(long now) {
        Iterator<Map.Entry<String, Window>> windowIterator = windows.entrySet().iterator();
        while (windowIterator.hasNext()) {
            if (now - windowIterator.next().getValue().startedAt >= windowMillis * 2L) windowIterator.remove();
        }
        cooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    public boolean isEnabled() { return enabled; }
}
