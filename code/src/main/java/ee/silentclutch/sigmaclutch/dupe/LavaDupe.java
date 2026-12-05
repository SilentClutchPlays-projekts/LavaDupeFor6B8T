package ee.silentclutch.sigmaclutch.dupe;

import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import com.google.gson.JsonObject;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Hopper;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class LavaDupe implements Listener {
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final int chance;
    private final JsonObject config;
    private final NamespacedKey processedKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey ownerNameKey;

    public LavaDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.processedKey = new NamespacedKey(plugin, "lava_dupe_processed");
        this.ownerKey = new NamespacedKey(plugin, "lava_dupe_owner");
        this.ownerNameKey = new NamespacedKey(plugin, "lava_dupe_owner_name");
    }

    @EventHandler
    public void onPlayerDrop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        item.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, event.getPlayer().getUniqueId().toString());
        item.getPersistentDataContainer().set(ownerNameKey, PersistentDataType.STRING, event.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLavaDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Item item) || event.getCause() != EntityDamageEvent.DamageCause.LAVA) return;
        if (item.getPersistentDataContainer().has(processedKey, PersistentDataType.BYTE)) return;

        Block lava = item.getLocation().getBlock();
        if (lava.getType() != Material.LAVA) return;
        Block lowerAir = lava.getRelative(0, -1, 0);
        if (!lowerAir.getType().isAir()) return;
        Block hopperBlock = lowerAir.getRelative(0, -1, 0);
        if (hopperBlock.getType() != Material.HOPPER) return;

        if (!(hopperBlock.getState() instanceof Hopper hopper)) return;
        Inventory inventory = hopper.getInventory();
        ItemStack original = item.getItemStack().clone();
        if (original.getType().isAir() || original.getAmount() <= 0) return;

        int requestedExtra = Math.min(original.getAmount(), maxAdditionalFit(inventory, original));
        if (requestedExtra <= 0) return;
        UUID owner = item.getOwner();
        String ownerId = item.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (ownerId != null) {
            try { owner = UUID.fromString(ownerId); } catch (IllegalArgumentException ignored) {}
        }
        String ownerName = item.getPersistentDataContainer().get(ownerNameKey, PersistentDataType.STRING);
        int extra = coordinator.authorize(owner, ownerName == null ? "unknown" : ownerName, "lava", item.getWorld().getName(), config,
                original, requestedExtra, chance);
        if (extra <= 0) return;

        ItemStack output = original.clone();
        output.setAmount(original.getAmount() + extra);
        item.getPersistentDataContainer().set(processedKey, PersistentDataType.BYTE, (byte) 1);
        event.setCancelled(true);
        inventory.addItem(output);
        plugin.getServer().getScheduler().runTask(plugin, item::remove);
    }

    private int maxAdditionalFit(Inventory inventory, ItemStack stack) {
        int capacity = 0;
        int max = Math.min(stack.getMaxStackSize(), inventory.getMaxStackSize());
        for (ItemStack existing : inventory.getStorageContents()) {
            if (existing == null || existing.getType().isAir()) capacity += max;
            else if (existing.isSimilar(stack)) capacity += Math.max(0, max - existing.getAmount());
        }
        return Math.max(0, capacity - stack.getAmount());
    }
}
