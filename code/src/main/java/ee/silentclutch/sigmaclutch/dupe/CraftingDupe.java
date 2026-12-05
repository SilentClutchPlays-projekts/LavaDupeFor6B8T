package ee.silentclutch.sigmaclutch.dupe;

import com.destroystokyo.paper.event.player.PlayerRecipeBookClickEvent;
import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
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
    private final int sessionSeconds;
    private final boolean debug;
    private final JsonObject config;
    private final NamespacedKey activeSessionKey;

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
        this.sessionSeconds = JsonFiles.integer(config, "session_seconds", 15, 5, 60);
        this.activeSessionKey = new NamespacedKey(plugin, "crafting_dupe_active");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Item dropped = event.getItemDrop();
        UUID playerId = event.getPlayer().getUniqueId();
        dropped.setPickupDelay(Math.max(dropped.getPickupDelay(), 20 * sessionSeconds));
        dropped.getPersistentDataContainer().set(activeSessionKey, PersistentDataType.BYTE, (byte) 1);

        Session session = new Session(dropped.getUniqueId(),
                System.currentTimeMillis() + sessionSeconds * 1000L, 0, 0L);
        Session previous = sessions.put(playerId, session);
        if (previous != null) releaseSession(previous);

        debug("Started crafting session for " + event.getPlayer().getName() + "; item="
                + dropped.getItemStack().getType() + " x" + dropped.getItemStack().getAmount()
                + "; trigger window=" + sessionSeconds + "s.");

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Session current = sessions.get(playerId);
            if (current != null && current.expiresAt() == session.expiresAt()) {
                sessions.remove(playerId);
                releaseSession(current);
                debug("Crafting session expired after " + current.clicks() + " qualifying clicks; pickup restored.");
            }
        }, sessionSeconds * 20L);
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
                if (target.isValid()) {
                    target.setPickupDelay(Math.max(target.getPickupDelay(), 20 * sessionSeconds));
                    target.getPersistentDataContainer().set(activeSessionKey, PersistentDataType.BYTE, (byte) 1);
                }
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRecipeBookClick(PlayerRecipeBookClickEvent event) {
        Player player = event.getPlayer();
        recordQualifyingClick(player, "recipe-book selection");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        Session session = sessions.get(player.getUniqueId());
        if (session == null) return;

        InventoryType topType = event.getView().getTopInventory().getType();
        debug("InventoryClickEvent observed during crafting session: view=" + topType
                + ", rawSlot=" + event.getRawSlot()
                + ", slotType=" + event.getSlotType()
                + ", action=" + event.getAction() + ".");

        if (topType != InventoryType.CRAFTING && topType != InventoryType.WORKBENCH) return;
        if (event.getSlotType() != InventoryType.SlotType.RESULT) return;

        ItemStack result = event.getCurrentItem();
        if (result == null || result.getType().isAir()) return;

        recordQualifyingClick(player, "crafting result click (" + result.getType() + ")");
    }

    private void recordQualifyingClick(Player player, String trigger) {
        UUID playerId = player.getUniqueId();
        Session session = sessions.get(playerId);
        if (session == null) {
            debug("Ignored " + trigger + ": no active dropped-item session for " + player.getName() + ".");
            return;
        }
        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(playerId);
            releaseSession(session);
            debug("Ignored " + trigger + ": session expired; pickup restored.");
            return;
        }

        Item dropped = findTrackedItem(session.itemId());
        if (dropped == null || !dropped.isValid()) {
            sessions.remove(playerId);
            debug("Ignored " + trigger + ": tracked dropped item no longer exists.");
            return;
        }
        if (!dropped.getWorld().equals(player.getWorld())
                || dropped.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            sessions.remove(playerId);
            releaseSession(session);
            debug("Ignored " + trigger + ": dropped item is outside " + radius + " block range; pickup restored.");
            return;
        }

        int clicks = Math.min(maxClicks, session.clicks() + 1);
        long generation = session.generation() + 1L;
        sessions.put(playerId, new Session(session.itemId(), session.expiresAt(), clicks, generation));

        debug("Counted qualifying click " + clicks + "/" + maxClicks + " for "
                + player.getName() + "; trigger=" + trigger + "; dropped item="
                + dropped.getItemStack().getType() + ".");

        if (clicks >= minClicks) {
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
            releaseSession(session);
            debug("Crafting dupe could not finish: dropped item moved outside the configured range; pickup restored.");
            return;
        }

        ItemStack original = dropped.getItemStack().clone();
        int requestedExtra = Math.max(0, maxStack - original.getAmount());
        if (requestedExtra <= 0) {
            releaseSession(session);
            debug("Crafting dupe skipped: dropped item already has " + original.getAmount()
                    + " items; pickup restored.");
            return;
        }

        int allowed = coordinator.authorize(playerId, player.getName(), "crafting",
                player.getWorld().getName(), config, original, requestedExtra, chance);
        if (allowed < requestedExtra) {
            releaseSession(session);
            debug("Crafting dupe needs " + requestedExtra + " extra items for a 99-stack, but shared "
                    + "protections/limits approved only " + allowed + ". Item remains and pickup is restored.");
            return;
        }

        ItemStack overstack = original.clone();
        overstack.setAmount(maxStack);
        boolean inserted = putExactStackInInventory(player.getInventory(), overstack);
        if (!inserted) {
            Item entity = player.getWorld().dropItemNaturally(player.getLocation(), overstack);
            entity.setPickupDelay(10);
            debug("Player inventory had no empty slot; dropped the exact 99-stack at the player's feet.");
        }

        dropped.getPersistentDataContainer().remove(activeSessionKey);
        dropped.remove();
        debug("Crafting Dupe success: returned the dropped " + original.getType()
                + " as an exact 99-stack for " + player.getName() + ".");
    }

    private boolean putExactStackInInventory(PlayerInventory inventory, ItemStack stack) {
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
        if (item != null && item.isValid()) {
            item.setPickupDelay(0);
            item.getPersistentDataContainer().remove(activeSessionKey);
        }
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
