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
import org.bukkit.event.entity.ItemMergeEvent;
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
    private final int clickIdleTimeoutTicks;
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
        this.itemsPerClick = JsonFiles.integer(config, "extra_items_per_click", 1, 1, 99);
        this.maxStack = JsonFiles.integer(config, "max_result_stack", 99, 1, 99);
        this.clickIdleTimeoutTicks = JsonFiles.integer(config, "click_idle_timeout_ticks", 20, 1, 100);
        this.radius = JsonFiles.decimal(config, "dropped_item_range", 4.0, 1.0, 16.0);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (event.isCancelled()) return;

        UUID playerId = event.getPlayer().getUniqueId();
        Item dropped = event.getItemDrop();
        // Keep the source entity available for the full 15-second interaction window.
        // The previous delay was only about one second, so it could be picked up before enough clicks.
        dropped.setPickupDelay(Math.max(dropped.getPickupDelay(), 300));

        Session session = new Session(dropped.getUniqueId(), System.currentTimeMillis() + 15_000L, 0, 0L);
        sessions.put(playerId, session);
        debug("Started session for " + event.getPlayer().getName() + "; dropped="
                + dropped.getItemStack().getType() + " x" + dropped.getItemStack().getAmount() + ".");

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Session current = sessions.get(playerId);
            if (current != null && current.itemId().equals(session.itemId())) {
                sessions.remove(playerId);
                debug("Session expired after " + current.clicks() + " qualifying clicks.");
            }
        }, 300L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrackedItemMerge(ItemMergeEvent event) {
        Item source = event.getEntity();
        Item target = event.getTarget();
        UUID sourceId = source.getUniqueId();
        UUID targetId = target.getUniqueId();
        Map<UUID, Session> movedSessions = new HashMap<>();

        // Move the active session immediately so multiple merges in the same tick can be followed.
        for (Map.Entry<UUID, Session> entry : new HashMap<>(sessions).entrySet()) {
            UUID playerId = entry.getKey();
            Session session = entry.getValue();
            if (!session.itemId().equals(sourceId)) continue;

            boolean targetAlreadyTracked = sessions.entrySet().stream()
                    .anyMatch(other -> !other.getKey().equals(playerId)
                            && other.getValue().itemId().equals(targetId));
            if (targetAlreadyTracked) {
                sessions.remove(playerId);
                debug("Cancelled crafting session for " + playerId
                        + ": its dropped item merged into an item already tracked by another player.");
                continue;
            }

            movedSessions.put(playerId, session);
            sessions.put(playerId, new Session(targetId, session.expiresAt(),
                    session.clicks(), session.generation()));
        }

        if (movedSessions.isEmpty()) return;
        debug("Moved " + movedSessions.size() + " crafting session(s) to merged item " + targetId + ".");

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            // A later plugin may cancel a merge. Restore the original entity reference in that case.
            if (!source.isValid()) return;
            for (Map.Entry<UUID, Session> entry : movedSessions.entrySet()) {
                Session current = sessions.get(entry.getKey());
                if (current != null && current.itemId().equals(targetId)
                        && current.generation() == entry.getValue().generation()) {
                    sessions.put(entry.getKey(), entry.getValue());
                }
            }
            debug("Merge was cancelled; restored affected crafting sessions to their original item.");
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        InventoryType type = event.getView().getTopInventory().getType();
        if (type != InventoryType.CRAFTING && type != InventoryType.WORKBENCH) return;
        if (event.getSlotType() != InventoryType.SlotType.RESULT || event.getRawSlot() != 0) return;

        UUID playerId = player.getUniqueId();
        Session session = sessions.get(playerId);
        if (session == null) {
            debug("Ignored crafting output click by " + player.getName() + ": no active dropped-item session.");
            return;
        }

        ItemStack recipeResult = event.getCurrentItem();
        if (recipeResult == null || recipeResult.getType().isAir()) {
            debug("Ignored crafting output click: result slot is empty.");
            return;
        }

        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(playerId);
            debug("Ignored crafting output click: session expired.");
            return;
        }

        Item entity = findTrackedItem(session.itemId());
        if (entity == null || !entity.isValid()) {
            sessions.remove(playerId);
            debug("Ignored crafting output click: dropped source item no longer exists.");
            return;
        }

        if (!entity.getWorld().equals(player.getWorld())
                || entity.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            sessions.remove(playerId);
            debug("Ignored crafting output click: dropped item is outside " + radius + " block range.");
            return;
        }

        // Deliberately do not require the recipe output to match the dropped item's material.
        // The recipe click is the trigger; the tracked dropped stack is the item being duplicated.
        int clicks = Math.min(maxClicks, session.clicks() + 1);
        long generation = session.generation() + 1L;
        sessions.put(playerId, new Session(session.itemId(), session.expiresAt(), clicks, generation));
        debug("Counted crafting result click " + clicks + "/" + maxClicks + " for "
                + player.getName() + "; recipe=" + recipeResult.getType()
                + ", dropped=" + entity.getItemStack().getType() + ".");

        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> finalizeSession(playerId, generation), clickIdleTimeoutTicks);
    }

    private void finalizeSession(UUID playerId, long generation) {
        Session session = sessions.get(playerId);
        if (session == null || session.generation() != generation) return;
        sessions.remove(playerId);

        if (System.currentTimeMillis() > session.expiresAt()) {
            debug("Session expired before finalization.");
            return;
        }

        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null || !player.isOnline()) {
            debug("Could not finish: player is offline.");
            return;
        }

        Item entity = findTrackedItem(session.itemId());
        if (entity == null || !entity.isValid()) {
            debug("Could not finish: tracked dropped item no longer exists.");
            return;
        }
        if (!entity.getWorld().equals(player.getWorld())
                || entity.getLocation().distanceSquared(player.getLocation()) > radius * radius) {
            debug("Could not finish: dropped item is outside the configured range.");
            return;
        }
        if (session.clicks() < minClicks) {
            debug("Only " + session.clicks() + " qualifying clicks; " + minClicks + " are required.");
            return;
        }

        ItemStack dropped = entity.getItemStack().clone();
        int requested = Math.min(maxStack - dropped.getAmount(), session.clicks() * itemsPerClick);
        if (requested <= 0) {
            debug("Stack cap " + maxStack + " reached; no extra items requested.");
            return;
        }

        int allowed = coordinator.authorize(playerId, player.getName(), "crafting",
                player.getWorld().getName(), config, dropped, requested, chance);
        if (allowed <= 0) {
            debug("Attempt rejected by blacklist, chance, or dupe limits for " + dropped.getType() + ".");
            return;
        }

        ItemStack output = dropped.clone();
        output.setAmount(Math.min(maxStack, dropped.getAmount() + allowed));
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(output);
        overflow.values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        entity.remove();

        debug("Granted " + allowed + " extra " + dropped.getType() + " to " + player.getName()
                + " after " + session.clicks() + " qualifying crafting clicks.");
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
