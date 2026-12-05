package ee.silentclutch.sigmaclutch.dupe;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class ItemFrameDupe implements Listener {
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final int chance;
    private final int copies;
    private final boolean debug;
    private final JsonObject config;
    private final Set<UUID> pendingFrames = new HashSet<>();

    public ItemFrameDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config, boolean debug) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.debug = debug;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.copies = JsonFiles.integer(config, "extra_copies", 1, 0, 99);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFrameBreak(HangingBreakByEntityEvent event) {
        if (!(event.getEntity() instanceof ItemFrame frame)) return;
        if (copies <= 0) {
            debug("Frame was broken, but extra_copies is set to 0.");
            return;
        }

        ItemStack frameContents = frame.getItem();
        if (frameContents == null || frameContents.getType().isAir() || frameContents.getAmount() <= 0) {
            debug("Frame was broken, but it did not contain an item.");
            return;
        }
        final ItemStack framed = frameContents.clone();

        UUID frameId = frame.getUniqueId();
        if (!pendingFrames.add(frameId)) {
            debug("Ignored duplicate break notification for frame " + frameId + ".");
            return;
        }

        Location location = frame.getLocation().clone().add(0.5, 0.5, 0.5);
        Entity remover = event.getRemover();
        Player player = remover instanceof Player p ? p : null;

        debug("Captured " + framed.getType() + " x" + framed.getAmount() + " from frame "
                + frameId + "; remover=" + (player == null ? "non-player" : player.getName()) + ".");

        // The hanging entity is removed by vanilla after the break event. Wait one tick before dropping copies.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingFrames.remove(frameId);
            if (frame.isValid()) {
                debug("Frame " + frameId + " still exists after the break event; no copies were spawned.");
                return;
            }
            duplicate(location, framed, player);
        });
    }

    private void duplicate(Location location, ItemStack framed, Player player) {
        if (location.getWorld() == null) return;

        int requested = framed.getAmount() * copies;
        int allowed = coordinator.authorize(player == null ? null : player.getUniqueId(),
                player == null ? "unknown" : player.getName(), "item_frame",
                location.getWorld().getName(), config, framed, requested, chance);
        if (allowed <= 0) {
            debug("Frame item " + framed.getType() + " was not copied: rejected by blacklist, chance, or dupe limits.");
            return;
        }

        int remaining = allowed;
        while (remaining > 0) {
            ItemStack stack = framed.clone();
            int amount = Math.min(stack.getMaxStackSize(), remaining);
            stack.setAmount(amount);
            Item dropped = location.getWorld().dropItemNaturally(location, stack);
            dropped.setPickupDelay(10);
            remaining -= amount;
        }

        debug("Spawned " + allowed + " additional " + framed.getType()
                + " item(s) after an item-frame break.");
    }

    private void debug(String message) {
        if (debug) plugin.getLogger().info("[Item Frame Dupe] " + message);
    }
}
