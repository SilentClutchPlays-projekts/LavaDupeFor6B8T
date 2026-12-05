package ee.silentclutch.sigmaclutch.dupe;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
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
    private final int maxStack;
    private final double radius;
    private final boolean debug;
    private final JsonObject config;

    public CraftingDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config, boolean debug) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.debug = debug;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.minClicks = JsonFiles.integer(config, "min_clicks", 3, 1, 100);
        this.maxClicks = Math.max(minClicks, JsonFiles.integer(config, "max_clicks", 5, 1, 100));
        this.maxStack = JsonFiles.integer(config, "max_result_stack", 99, 99, 99);
        this.radius = JsonFiles.decimal(config, "dropped_item_range", 4.0, 1.0, 16.0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Item dropped = event.getItemDrop();
        UUID playerId = event.getPlayer().getUniqueId();
        dropped.setPickupDelay(Math.max(dropped.getPickupDelay(), 20 * 16));

        Session session = new Session(dropped.getUniqueId(), System.currentTimeMillis() + 15_000L, 0, 0L);
        Session previous = sessions.put(playerId, session);
        if (previous != null) releaseSession(previous);
        debug("Started crafting session for " + event.getPlayer().getName() + "; item="
                + dropped.getItemStack().getType() + " x" + dropped.getItemStack().getAmount() + ".");

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Session current = sessions.get(playerId);
            if (current != null && current.expiresAt() == session.expiresAt()) {
                sessions.remove(playerId);
                releaseSession(current);
                debug("Crafting session expired after " + current.clicks() + " clicks; pickup restored.");
            }
        }, 300L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Session session = sessions.remove(event.getPlayer().getUniqueId());
        if (session != null) releaseSession(session);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrackedItemMerge(ItemMergeEvent event) {
        Item source = event.getEntity();
        Item target = event.getTarget();
        UUID sourceId = source.getUniqueId();
        UUID targetId = target.getUniqueId();
        Map<UUID, Session> moved = new HashMap<>();

        for (Map.Entry<UUID, Session> entry : new HashMap<>(sessions).entrySet()) {
            UUID playerId = entry.getKey();
            Session session = entry.getValue();
            if (!session.itemId().equals(sourceId)) continue;

            boolean targetAlreadyTracked = sessions.entrySet().stream()
                    .anyMatch(other -> !other.getKey().equals(playerId)
                            && other.getValue().itemId().equals(targetId));
            if (targetAlreadyTracked) {
                sessions.remove(playerId);
                debug("Cancelled session because its item merged into another player's tracked item.");
            } else {
                moved.put(playerId, session);
                sessions.put(playerId, new Session(targetId, session.expiresAt(),
                        session.clicks(), session.generation()));
            }
        }

        if (moved.isEmpty()) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!source.isValid()) {
                if (target.isValid()) target.setPickupDelay(Math.max(target.getPickupDelay(), 20 * 16));
                return;
            }
            for (Map.Entry<UUID, Session> entry : moved.entrySet()) {
                Session current = sessions.get(entry.getKey());
                if (current != null && current.itemId().equals(targetId)
                        && current.generation() == entry.getValue().generation()) {
                    sessions.put(entry.getKey(), entry.getValue());
                }
            }
            debug("Item merge was cancelled; restored crafting sessions to their original item.");
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        InventoryType topType = event.getView().getTopInventory().getType();
        if (topType != InventoryType.CRAFTING && topType != InventoryType.WORKBENCH) return;
        if (event.getRawSlot() != 0 || event.getSlotType() != InventoryType.SlotType.RESULT) return;

        UUID playerId = player.getUniqueId();
        Session session = sessions.get(playerId);
        if (session == null) {
            debug("CraftItemEvent by " + player.getName() + " ignored: no active dropped-item session.");
            return;
        }
        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(playerId);
            releaseSession(session);
            debug("CraftItemEvent ignored: session expired; pickup restored.");
            return;
        }

        Item dropped = findTrackedItem(session.itemId());
        if (dropped == null || !dropped.isValid()) {
            sessions.remove(playerId);
            debug("CraftItemEvent ignored: tracked dropped item no longer exists.");
            return;
        }
        if (!dropped.getWorld().equals(player.getWorld())
                || dropped.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            sessions.remove(playerId);
            dropped.setPickupDelay(0);
            debug("CraftItemEvent ignored: dropped item is outside " + radius + " block range; pickup restored.");
            return;
        }

        int clicks = Math.min(maxClicks, session.clicks() + 1);
        long generation = session.generation() + 1L;
        Session updated = new Session(session.itemId(), session.expiresAt(), clicks, generation);
        sessions.put(playerId, updated);

        ItemStack recipeOutput = event.getCurrentItem();
        debug("CraftItemEvent counted " + clicks + "/" + maxClicks + " for "
                + player.getName() + "; recipe output="
                + (recipeOutput == null ? "unknown" : recipeOutput.getType())
                + ", dropped item=" + dropped.getItemStack().getType() + ".");

        if (clicks >= minClicks) {
            // Complete after vanilla has processed this recipe click.
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> finish(playerId, generation));
        }
    }

    private void finish(UUID playerId, long generation) {
        Session session = sessions.get(playerId);
        if (session == null || session.generation() != generation) return;
        sessions.remove(playerId);

        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null || !player.isOnline()) {
            releaseSession(session);
            debug("Crafting dupe could not finish: player is offline; pickup restored.");
            return;
        }

        Item dropped = findTrackedItem(session.itemId());
        if (dropped == null || !dropped.isValid()) {
            debug("Crafting dupe could not finish: dropped item entity no longer exists.");
            return;
        }
        if (!dropped.getWorld().equals(player.getWorld())
                || dropped.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            dropped.setPickupDelay(0);
            debug("Crafting dupe could not finish: dropped item moved outside the configured range; pickup restored.");
            return;
        }

        ItemStack original = dropped.getItemStack().clone();
        int requestedExtra = Math.max(0, maxStack - original.getAmount());
        if (requestedExtra <= 0) {
            dropped.setPickupDelay(0);
            debug("Crafting dupe skipped: dropped item already has " + original.getAmount() + " items; pickup restored.");
            return;
        }

        int allowed = coordinator.authorize(playerId, player.getName(), "crafting",
                player.getWorld().getName(), config, original, requestedExtra, chance);
        if (allowed < requestedExtra) {
            dropped.setPickupDelay(0);
            debug("Crafting dupe needs " + requestedExtra + " extra items to create a 99-stack, but shared "
                    + "protections/limits approved only " + allowed + ". Item was left untouched; pickup restored.");
            return;
        }

        ItemStack overstack = original.clone();
        overstack.setAmount(maxStack);
        boolean inserted = putExactStackInInventory(player.getInventory(), overstack);
        if (!inserted) {
            // Preserve the exact 99-stack even when every storage slot is occupied.
            Item entity = player.getWorld().dropItemNaturally(player.getLocation(), overstack);
            entity.setPickupDelay(10);
            debug("Player inventory had no empty slot; dropped the exact 99-stack at the player's feet.");
        }

        dropped.remove();
        debug("Crafting Dupe success: returned the dropped item as an exact 99-stack for "
                + player.getName() + ". The item has no custom metadata and remains a normal material stack.");
    }

    private boolean putExactStackInInventory(PlayerInventory inventory, ItemStack stack) {
        // Inventory.addItem() splits oversized stacks at the material's vanilla max size.
        // Set the stack directly into an empty storage slot to preserve the requested amount of 99.
        for (int slot = 0; slot < 36; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (existing == null || existing.getType().isAir()) {
                inventory.setItem(slot, stack.clone());
                return true;
            }
        }
        return false;
    }

    private void releaseSession(Session session) {
        Item item = findTrackedItem(session.itemId());
        if (item != null && item.isValid()) item.setPickupDelay(0);
    }

    private Item findTrackedItem(UUID id) {
        for (var world : plugin.getServer().getWorlds()) {
            var entity = world.getEntity(id);
            if (entity instanceof Item item) return item;
        }
        return null;
    }

    private void debug(String message) {
        if (debug) plugin.getLogger().info("[Crafting Dupe] " + message);
    }
}
