package ee.silentclutch.sigmaclutch.dupe;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import ee.silentclutch.sigmaclutch.core.DupeCoordinator;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Hopper;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;

public final class LavaDupe implements Listener {
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final int chance;
    private final int minimumDistance;
    private final int maximumDistance;
    private final boolean debug;
    private final JsonObject config;
    private final NamespacedKey processedKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey ownerNameKey;

    public LavaDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config, boolean debug) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.debug = debug;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.minimumDistance = JsonFiles.integer(config, "minimum_lava_to_hopper_distance", 3, 2, 10);
        this.maximumDistance = JsonFiles.integer(config, "maximum_lava_to_hopper_distance", 10,
                minimumDistance, 10);
        this.processedKey = new NamespacedKey(plugin, "lava_dupe_processed");
        this.ownerKey = new NamespacedKey(plugin, "lava_dupe_owner");
        this.ownerNameKey = new NamespacedKey(plugin, "lava_dupe_owner_name");
    }

    @EventHandler
    public void onPlayerDrop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        item.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING,
                event.getPlayer().getUniqueId().toString());
        item.getPersistentDataContainer().set(ownerNameKey, PersistentDataType.STRING,
                event.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLavaDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Item item)
                || event.getCause() != EntityDamageEvent.DamageCause.LAVA) return;

        if (item.getPersistentDataContainer().has(processedKey, PersistentDataType.BYTE)) {
            event.setCancelled(true);
            return;
        }

        Block lava = event instanceof EntityDamageByBlockEvent byBlock ? byBlock.getDamager() : null;
        if (lava == null || lava.getType() != Material.LAVA) {
            lava = item.getLocation().getBlock();
        }
        if (lava.getType() != Material.LAVA) {
            debug("LAVA damage received, but the item's current block is " + lava.getType() + ".");
            return;
        }

        // Protection is independent of whether the dupe itself can run.
        // Any hopper in the same vertical column within the configured maximum protects the item.
        Block protectionHopper = findProtectionHopperBelow(item.getLocation().getBlock());
        if (protectionHopper == null) {
            debug("No hopper found within " + maximumDistance + " blocks below item at "
                    + location(lava) + "; vanilla lava damage is allowed.");
            return;
        }

        event.setCancelled(true);
        debug("Protected " + item.getItemStack().getType() + " from lava; hopper is "
                + (lava.getY() - protectionHopper.getY()) + " blocks below.");

        // Actual duplication still requires a source lava block and the exact hopper/air layout.
        if (!(lava.getBlockData() instanceof Levelled levelled) || levelled.getLevel() != 0) {
            debug("Item is protected, but the lava is flowing; duplication requires source lava.");
            return;
        }

        Block hopperBlock = findHopperForDuplication(lava);
        if (hopperBlock == null) {
            debug("Item is protected, but the first non-air block below the source lava is not a valid hopper layout.");
            return;
        }
        if (!(hopperBlock.getState() instanceof Hopper hopper)) {
            debug("Detected hopper block could not be read as a Hopper state.");
            return;
        }

        Inventory inventory = hopper.getInventory();
        ItemStack original = item.getItemStack().clone();
        if (original.getType().isAir() || original.getAmount() <= 0) {
            debug("Ignored empty dropped stack.");
            return;
        }

        int requestedExtra = Math.min(original.getAmount(), maxAdditionalFit(inventory, original));
        if (requestedExtra <= 0) {
            debug("Item protected, but hopper has insufficient room for the original stack plus a duplicate.");
            return;
        }

        UUID owner = item.getOwner();
        String ownerId = item.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (ownerId != null) {
            try {
                owner = UUID.fromString(ownerId);
            } catch (IllegalArgumentException ex) {
                debug("Invalid stored owner UUID; using the entity owner if available.");
            }
        }
        String ownerName = item.getPersistentDataContainer().get(ownerNameKey, PersistentDataType.STRING);
        int extra = coordinator.authorize(owner, ownerName == null ? "unknown" : ownerName,
                "lava", item.getWorld().getName(), config, original, requestedExtra, chance);
        if (extra <= 0) {
            debug("Item remains protected, but duplication was denied by blacklist, chance, or dupe limits.");
            return;
        }

        ItemStack output = original.clone();
        output.setAmount(original.getAmount() + extra);

        // Cancelled lava damage keeps the source entity alive until this transaction is completed.
        item.getPersistentDataContainer().set(processedKey, PersistentDataType.BYTE, (byte) 1);
        Map<Integer, ItemStack> leftovers = inventory.addItem(output);
        if (!leftovers.isEmpty()) {
            // Capacity is pre-calculated, but do not destroy items if a custom inventory behaves unexpectedly.
            leftovers.values().forEach(leftover ->
                    hopperBlock.getWorld().dropItemNaturally(hopperBlock.getLocation().add(0.5, 1.0, 0.5), leftover));
            debug("Inventory returned leftover items; dropped them beside the hopper instead of deleting them.");
        }
        plugin.getServer().getScheduler().runTask(plugin, item::remove);
        debug("Duplicated " + original.getAmount() + " -> " + (original.getAmount() + extra)
                + " " + original.getType() + " into hopper at " + location(hopperBlock) + ".");
    }

    private Block findProtectionHopperBelow(Block itemBlock) {
        for (int distance = 1; distance <= maximumDistance; distance++) {
            Block candidate = itemBlock.getRelative(0, -distance, 0);
            if (candidate.getType() == Material.HOPPER) return candidate;
        }
        return null;
    }

    /**
     * The duplication layout requires the first non-air block below source lava to be a hopper.
     * The minimum distance of 3 leaves exactly two air blocks between lava and hopper.
     */
    private Block findHopperForDuplication(Block lava) {
        int depth = Math.min(maximumDistance, lava.getY() - lava.getWorld().getMinHeight());
        for (int distance = 1; distance <= depth; distance++) {
            Block candidate = lava.getRelative(0, -distance, 0);
            if (candidate.getType().isAir()) continue;
            if (candidate.getType() != Material.HOPPER || distance < minimumDistance) return null;
            return candidate;
        }
        return null;
    }

    private int maxAdditionalFit(Inventory inventory, ItemStack stack) {
        int capacity = 0;
        int max = Math.min(stack.getMaxStackSize(), inventory.getMaxStackSize());
        for (ItemStack existing : inventory.getStorageContents()) {
            if (existing == null || existing.getType().isAir()) {
                capacity += max;
            } else if (existing.isSimilar(stack)) {
                capacity += Math.max(0, max - existing.getAmount());
            }
        }
        return Math.max(0, capacity - stack.getAmount());
    }

    private String location(Block block) {
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private void debug(String message) {
        if (debug) plugin.getLogger().info("[Lava Dupe] " + message);
    }
}
