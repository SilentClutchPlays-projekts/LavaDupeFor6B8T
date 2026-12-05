package ee.silentclutch.sigmaclutch.features;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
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
    private final NamespacedKey expiryKey;
    private final NamespacedKey originalNameKey;
    private final NamespacedKey originalVisibleKey;
    private final NamespacedKey craftingDupeActiveKey;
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
        this.expiryKey = new NamespacedKey(plugin, "item_timer_expiry");
        this.originalNameKey = new NamespacedKey(plugin, "item_timer_original_name");
        this.originalVisibleKey = new NamespacedKey(plugin, "item_timer_original_visible");
        this.craftingDupeActiveKey = new NamespacedKey(plugin, "crafting_dupe_active");

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            for (org.bukkit.World world : plugin.getServer().getWorlds()) {
                for (Entity entity : world.getEntities()) {
                    if (entity instanceof Item item) start(item);
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (item.isValid()) start(item);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof Item item) start(item);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        Item source = event.getEntity();
        Item target = event.getTarget();
        UUID sourceId = source.getUniqueId();
        Entry sourceSnapshot = tracked.get(sourceId);
        if (sourceSnapshot == null) sourceSnapshot = readOrCreateEntry(source);
        tracked.put(sourceId, sourceSnapshot);
        Entry finalSourceSnapshot = sourceSnapshot;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            // A later listener may cancel a merge even after this MONITOR callback.
            // Only transfer the timer if the source entity was actually removed.
            if (source.isValid()) return;
            tracked.remove(sourceId);
            Entry targetEntry = tracked.computeIfAbsent(target.getUniqueId(), ignored -> readOrCreateEntry(target));
            if (antiTimerExploit && finalSourceSnapshot != null) {
                targetEntry.expiresAt = Math.min(targetEntry.expiresAt, finalSourceSnapshot.expiresAt);
                target.getPersistentDataContainer().set(expiryKey, PersistentDataType.LONG, targetEntry.expiresAt);
            }
            if (target.isValid()) updateLabel(target, targetEntry);
        });
    }

    private void start(Item item) {
        Entry entry = tracked.computeIfAbsent(item.getUniqueId(), ignored -> readOrCreateEntry(item));
        updateLabel(item, entry);
    }

    private Entry readOrCreateEntry(Item item) {
        PersistentDataContainer data = item.getPersistentDataContainer();
        long now = System.currentTimeMillis();
        Long storedExpiry = data.get(expiryKey, PersistentDataType.LONG);
        long expiry = storedExpiry == null ? now + lifetimeSeconds * 1000L : storedExpiry;
        String originalName = data.get(originalNameKey, PersistentDataType.STRING);
        byte visible = data.getOrDefault(originalVisibleKey, PersistentDataType.BYTE,
                (byte) (item.isCustomNameVisible() ? 1 : 0));
        if (storedExpiry == null) {
            if (item.getCustomName() != null) data.set(originalNameKey, PersistentDataType.STRING, item.getCustomName());
            data.set(originalVisibleKey, PersistentDataType.BYTE, visible);
            data.set(expiryKey, PersistentDataType.LONG, expiry);
            originalName = item.getCustomName();
        }
        return new Entry(expiry, originalName, visible == 1);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Entry>> iterator = tracked.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Entry> mapEntry = iterator.next();
            Entity entity = Bukkit.getEntity(mapEntry.getKey());
            if (!(entity instanceof Item item) || !item.isValid()) {
                // Persistent expiry data stays on the entity and is restored on chunk load.
                iterator.remove();
                continue;
            }
            if (item.getPersistentDataContainer().has(craftingDupeActiveKey, PersistentDataType.BYTE)) {
                // A Crafting Dupe session temporarily owns this dropped entity. Do not despawn
                // its source item before the player finishes the configured crafting sequence.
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
                // Keep the persisted expiry and original-name metadata.
                // This lets the countdown resume correctly after plugin/server reloads
                // instead of granting every dropped item a fresh lifetime.
            }
        }
        tracked.clear();
    }
}
