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

public final class ItemFrameDupe implements Listener {
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final int chance;
    private final int copies;
    private final JsonObject config;

    public ItemFrameDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.copies = JsonFiles.integer(config, "extra_copies", 1, 0, 99);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFrameBreak(HangingBreakByEntityEvent event) {
        if (!(event.getEntity() instanceof ItemFrame frame)) return;
        ItemStack framed = frame.getItem();
        if (framed == null || framed.getType().isAir() || copies <= 0) return;
        Location location = frame.getLocation().clone().add(0.5, 0.5, 0.5);
        Entity remover = event.getRemover();
        Player player = remover instanceof Player p ? p : null;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!frame.isValid()) duplicate(location, framed, player);
        });
    }

    private void duplicate(Location location, ItemStack framed, Player player) {
        if (location.getWorld() == null) return;
        int requested = Math.multiplyExact(framed.getAmount(), copies);
        int allowed = coordinator.authorize(player == null ? null : player.getUniqueId(),
                player == null ? "unknown" : player.getName(), "item_frame", location.getWorld().getName(), config,
                framed, requested, chance);
        if (allowed <= 0) return;

        int remaining = allowed;
        while (remaining > 0) {
            ItemStack stack = framed.clone();
            int amount = Math.min(stack.getMaxStackSize(), remaining);
            stack.setAmount(amount);
            Item dropped = location.getWorld().dropItemNaturally(location, stack);
            dropped.setPickupDelay(10);
            remaining -= amount;
        }
    }
}
