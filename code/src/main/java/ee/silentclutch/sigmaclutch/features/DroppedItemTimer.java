package ee.silentclutch.sigmaclutch.features;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public final class DroppedItemTimer implements Listener {
    private static final class Entry {
        long expiresAt;
        final String originalName;
        final boolean originalVisible;
        Entry(long expiresAt, String originalName, boolean originalVisible) {
            this.expiresAt = expiresAt;
            this.originalName = originalName;
            this.originalVisible = originalVisible;
        }
    }

    private final JavaPlugin plugin;
    private final int lifetimeSeconds;
    private final String template;
    private final boolean antiTimerExploit;
    private final Map<UUID, Entry> tracked = new HashMap<>();

    public DroppedItemTimer(JavaPlugin plugin, JsonObject config) {
        this.plugin = plugin;
        this.lifetimeSeconds = JsonFiles.integer(config, "lifetime_seconds", 10, 1, 86_400);
        String configured = JsonFiles.string(config, "name_template", "{time}s");
        if (configured == null || configured.isBlank() || !configured.contains("{time}")) {
            plugin.getLogger().warning("Invalid dropped-item timer name_template; falling back to {time}s.");
            configured = "{time}s";
        }
        this.template = configured;
        this.antiTimerExploit = JsonFiles.bool(config, "antitimerexploit", true);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (item.isValid()) start(item, System.currentTimeMillis() + lifetimeSeconds * 1000L);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        Item source = event.getEntity();
        Item target = event.getTarget();
        UUID sourceId = source.getUniqueId();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            // A later listener may cancel a merge even after this MONITOR callback.
            // Only transfer the timer if the source entity was actually removed.
            if (source.isValid()) return;
            Entry sourceEntry = tracked.remove(sourceId);
            Entry targetEntry = tracked.computeIfAbsent(target.getUniqueId(),
                    ignored -> new Entry(System.currentTimeMillis() + lifetimeSeconds * 1000L,
                            target.getCustomName(), target.isCustomNameVisible()));
            if (antiTimerExploit && sourceEntry != null) {
                targetEntry.expiresAt = Math.min(targetEntry.expiresAt, sourceEntry.expiresAt);
            }
            if (target.isValid()) updateLabel(target, targetEntry);
        });
    }

    private void start(Item item, long expiry) {
        Entry entry = tracked.computeIfAbsent(item.getUniqueId(),
                ignored -> new Entry(expiry, item.getCustomName(), item.isCustomNameVisible()));
        updateLabel(item, entry);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Entry>> iterator = tracked.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Entry> mapEntry = iterator.next();
            Entity entity = Bukkit.getEntity(mapEntry.getKey());
            if (!(entity instanceof Item item) || !item.isValid()) {
                iterator.remove();
                continue;
            }
            if (now >= mapEntry.getValue().expiresAt) {
                item.remove();
                iterator.remove();
                continue;
            }
            updateLabel(item, mapEntry.getValue());
        }
    }

    private void updateLabel(Item item, Entry entry) {
        long remaining = Math.max(0L, entry.expiresAt - System.currentTimeMillis());
        long seconds = (remaining + 999L) / 1000L;
        String label = template.replace("{time}", Long.toString(seconds));
        if (entry.originalName != null && !entry.originalName.isBlank()) label += " | " + entry.originalName;
        item.setCustomName(label);
        item.setCustomNameVisible(true);
    }

    public void shutdown() {
        for (Map.Entry<UUID, Entry> entry : tracked.entrySet()) {
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (entity instanceof Item item && item.isValid()) {
                item.setCustomName(entry.getValue().originalName);
                item.setCustomNameVisible(entry.getValue().originalVisible);
            }
        }
        tracked.clear();
    }
}
