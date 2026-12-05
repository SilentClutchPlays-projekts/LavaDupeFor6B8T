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
import org.bukkit.event.hanging.HangingBreakEvent;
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
    public void onFrameBreak(HangingBreakEvent event) {
        if (!(event.getEntity() instanceof ItemFrame frame)) return;
        if (copies <= 0) {
            debug("Frame was removed, but extra_copies is 0.");
            return;
        }

        ItemStack contents = frame.getItem();
        if (contents == null || contents.getType().isAir() || contents.getAmount() <= 0) {
            debug("Frame removal event had no stored item.");
            return;
        }
        final ItemStack framed = contents.clone();

        UUID frameId = frame.getUniqueId();
        if (!pendingFrames.add(frameId)) {
            debug("Ignored duplicate break event for frame " + frameId + ".");
            return;
        }

        Location location = frame.getLocation().clone().add(0.5, 0.5, 0.5);
        Entity remover = event instanceof HangingBreakByEntityEvent byEntity ? byEntity.getRemover() : null;
        Player player = remover instanceof Player p ? p : null;

        debug("Captured " + framed.getType() + " x" + framed.getAmount()
                + " from frame " + frameId + "; cause=" + event.getCause()
                + "; remover=" + (player == null ? "non-player/unknown" : player.getName()) + ".");

        // A non-cancelled HangingBreakEvent is the authoritative removal notification.
        // Do not wait for isValid() to flip: some implementations keep the wrapper valid for this tick.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingFrames.remove(frameId);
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
            debug("Frame item " + framed.getType()
                    + " was not copied: rejected by anti-dupe, blacklist, chance, or limits.");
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

        debug("Item Frame Dupe success: spawned " + allowed + " extra "
                + framed.getType() + " item(s) for " + (player == null ? "unknown" : player.getName()) + ".");
    }

    private void debug(String message) {
        if (debug) plugin.getLogger().info("[Item Frame Dupe] " + message);
    }
}
