package ee.silentclutch.sigmaclutch.dupe;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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
    public void onItemRemoved(PlayerItemFrameChangeEvent event) {
        if (event.getAction() != PlayerItemFrameChangeEvent.ItemFrameChangeAction.REMOVE) {
            if (debug) debug("Ignored item-frame action " + event.getAction() + "; only REMOVE duplicates.");
            return;
        }
        if (copies <= 0) {
            debug("Item was removed from frame, but extra_copies is 0.");
            return;
        }

        ItemFrame frame = event.getItemFrame();
        ItemStack contents = frame.getItem();
        if (contents == null || contents.getType().isAir() || contents.getAmount() <= 0) {
            debug("REMOVE event fired, but the frame's stored item was already empty.");
            return;
        }
        final ItemStack framed = contents.clone();

        UUID frameId = frame.getUniqueId();
        if (!pendingFrames.add(frameId)) {
            debug("Ignored duplicate REMOVE event for frame " + frameId + ".");
            return;
        }

        Location location = frame.getLocation().clone().add(0.5, 0.5, 0.5);
        Player player = event.getPlayer();
        debug("Captured " + framed.getType() + " x" + framed.getAmount()
                + " from frame " + frameId + " after player " + player.getName() + " removed it.");

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingFrames.remove(frameId);
            duplicate(location, framed, player);
        });
    }

    private void duplicate(Location location, ItemStack framed, Player player) {
        if (location.getWorld() == null) return;

        int requested = framed.getAmount() * copies;
        int allowed = coordinator.authorize(player.getUniqueId(), player.getName(), "item_frame",
                location.getWorld().getName(), config, framed, requested, chance);
        if (allowed <= 0) {
            debug("Item-frame removal captured " + framed.getType()
                    + ", but copying was denied by anti-dupe, blacklist, chance, or limits.");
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
                + framed.getType() + " item(s) for " + player.getName()
                + ". The vanilla removed item is still dropped separately.");
    }

    private void debug(String message) {
        if (debug) plugin.getLogger().info("[Item Frame Dupe] " + message);
    }
}
