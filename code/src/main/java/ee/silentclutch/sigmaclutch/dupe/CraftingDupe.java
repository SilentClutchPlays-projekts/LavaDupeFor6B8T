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
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class CraftingDupe implements Listener {
    private record Session(UUID itemId, long expiresAt, int clicks) {}
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final int chance;
    private final int requiredClicks;
    private final int itemsPerClick;
    private final int maxStack;
    private final double radius;
    private final JsonObject config;

    public CraftingDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.requiredClicks = JsonFiles.integer(config, "required_clicks", 3, 1, 100);
        this.itemsPerClick = JsonFiles.integer(config, "extra_items_per_click", 1, 1, 99);
        this.maxStack = JsonFiles.integer(config, "max_result_stack", 99, 1, 99);
        this.radius = JsonFiles.decimal(config, "dropped_item_range", 4.0, 1.0, 16.0);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        sessions.put(event.getPlayer().getUniqueId(),
                new Session(event.getItemDrop().getUniqueId(), System.currentTimeMillis() + 15_000L, 0));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        InventoryType type = event.getInventory().getType();
        if (type != InventoryType.CRAFTING && type != InventoryType.WORKBENCH) return;
        if (event.getSlot() != 0) return;
        ItemStack result = event.getCurrentItem();
        if (result == null || result.getType().isAir()) return;

        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;
        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(player.getUniqueId());
            return;
        }
        Item entity = findTrackedItem(session.itemId());
        if (entity == null || !entity.isValid() || !entity.getWorld().equals(player.getWorld())
                || entity.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            sessions.remove(player.getUniqueId());
            return;
        }
        ItemStack dropped = entity.getItemStack();
        if (result.getType() != dropped.getType()) return;

        int clicks = session.clicks() + 1;
        sessions.put(player.getUniqueId(), new Session(session.itemId(), session.expiresAt(), clicks));
        if (clicks < requiredClicks) return;

        int requested = Math.min(maxStack - dropped.getAmount(), clicks * itemsPerClick);
        if (requested <= 0) {
            sessions.remove(player.getUniqueId());
            return;
        }
        int allowed = coordinator.authorize(player.getUniqueId(), player.getName(), "crafting",
                player.getWorld().getName(), config, dropped, requested, chance);
        if (allowed <= 0) {
            sessions.remove(player.getUniqueId());
            return;
        }

        event.setCancelled(true);
        ItemStack output = dropped.clone();
        output.setAmount(Math.min(maxStack, dropped.getAmount() + allowed));
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(output);
        overflow.values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        entity.remove();
        sessions.remove(player.getUniqueId());
    }

    private Item findTrackedItem(UUID id) {
        for (var world : plugin.getServer().getWorlds()) {
            var entity = world.getEntity(id);
            if (entity instanceof Item item) return item;
        }
        return null;
    }
}
