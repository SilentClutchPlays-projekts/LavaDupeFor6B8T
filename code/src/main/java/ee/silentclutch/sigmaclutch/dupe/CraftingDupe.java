package ee.silentclutch.sigmaclutch.dupe;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class CraftingDupe implements Listener {
    private record Session(UUID itemId, long expiresAt, int clicks, long generation) {}
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final int chance;
    private final int minClicks;
    private final int maxClicks;
    private final int itemsPerClick;
    private final int maxStack;
    private final int settleDelayTicks;
    private final double radius;
    private final JsonObject config;

    public CraftingDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.minClicks = JsonFiles.integer(config, "min_clicks", 3, 1, 100);
        this.maxClicks = Math.max(minClicks, JsonFiles.integer(config, "max_clicks", 5, 1, 100));
        this.itemsPerClick = JsonFiles.integer(config, "extra_items_per_click", 1, 1, 99);
        this.maxStack = JsonFiles.integer(config, "max_result_stack", 99, 1, 99);
        this.settleDelayTicks = JsonFiles.integer(config, "settle_delay_ticks", 5, 1, 40);
        this.radius = JsonFiles.decimal(config, "dropped_item_range", 4.0, 1.0, 16.0);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        Session session = new Session(event.getItemDrop().getUniqueId(),
                System.currentTimeMillis() + 15_000L, 0, 0L);
        sessions.put(playerId, session);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Session current = sessions.get(playerId);
            if (current != null && current.itemId().equals(session.itemId())) sessions.remove(playerId);
        }, 300L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        InventoryType type = event.getInventory().getType();
        if (type != InventoryType.CRAFTING && type != InventoryType.WORKBENCH) return;
        if (event.getSlot() != 0) return;
        ItemStack result = event.getCurrentItem();
        if (result == null || result.getType().isAir()) return;

        UUID playerId = player.getUniqueId();
        Session session = sessions.get(playerId);
        if (session == null) return;
        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(playerId);
            return;
        }
        Item entity = findTrackedItem(session.itemId());
        if (entity == null || !entity.isValid() || !entity.getWorld().equals(player.getWorld())
                || entity.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            sessions.remove(playerId);
            return;
        }
        if (result.getType() != entity.getItemStack().getType()) return;

        int clicks = Math.min(maxClicks, session.clicks() + 1);
        long generation = session.generation() + 1L;
        sessions.put(playerId, new Session(session.itemId(), session.expiresAt(), clicks, generation));

        // Let normal crafting clicks happen; after a short pause, resolve the accumulated dupe attempt.
        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> finalizeSession(playerId, generation), settleDelayTicks);
    }

    private void finalizeSession(UUID playerId, long generation) {
        Session session = sessions.get(playerId);
        if (session == null || session.generation() != generation) return;
        sessions.remove(playerId);
        if (System.currentTimeMillis() > session.expiresAt() || session.clicks() < minClicks) return;

        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null || !player.isOnline()) return;
        Item entity = findTrackedItem(session.itemId());
        if (entity == null || !entity.isValid() || !entity.getWorld().equals(player.getWorld())
                || entity.getLocation().distanceSquared(player.getLocation()) > radius * radius) return;

        ItemStack dropped = entity.getItemStack();
        int requested = Math.min(maxStack - dropped.getAmount(), session.clicks() * itemsPerClick);
        if (requested <= 0) return;
        int allowed = coordinator.authorize(player.getUniqueId(), player.getName(), "crafting",
                player.getWorld().getName(), config, dropped, requested, chance);
        if (allowed <= 0) return;

        ItemStack output = dropped.clone();
        output.setAmount(Math.min(maxStack, dropped.getAmount() + allowed));
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(output);
        overflow.values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        entity.remove();
    }

    private Item findTrackedItem(UUID id) {
        for (var world : plugin.getServer().getWorlds()) {
            var entity = world.getEntity(id);
            if (entity instanceof Item item) return item;
        }
        return null;
    }
}
