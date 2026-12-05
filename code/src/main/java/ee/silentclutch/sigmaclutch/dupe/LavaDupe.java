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
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class LavaDupe implements Listener {
    private final JavaPlugin plugin;
    private final DupeCoordinator coordinator;
    private final int chance;
    private final int minimumDistance;
    private final int maximumDistance;
    private final boolean debug;
    private final JsonObject config;
    private final NamespacedKey attemptedKey;
    private final NamespacedKey processedKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey ownerNameKey;
    private final Set<UUID> monitoredItems = new HashSet<>();
    private final Map<UUID, Boolean> previousInvulnerability = new HashMap<>();

    public LavaDupe(JavaPlugin plugin, DupeCoordinator coordinator, JsonObject config, boolean debug) {
        this.plugin = plugin;
        this.coordinator = coordinator;
        this.config = config;
        this.debug = debug;
        this.chance = JsonFiles.integer(config, "chance", 100, 0, 100);
        this.minimumDistance = JsonFiles.integer(config, "minimum_lava_to_hopper_distance", 3, 2, 10);
        this.maximumDistance = JsonFiles.integer(config, "maximum_lava_to_hopper_distance", 10,
                minimumDistance, 10);
        this.attemptedKey = new NamespacedKey(plugin, "lava_dupe_attempted");
        this.processedKey = new NamespacedKey(plugin, "lava_dupe_processed");
        this.ownerKey = new NamespacedKey(plugin, "lava_dupe_owner");
        this.ownerNameKey = new NamespacedKey(plugin, "lava_dupe_owner_name");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        startMonitoring(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDrop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        item.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING,
                event.getPlayer().getUniqueId().toString());
        item.getPersistentDataContainer().set(ownerNameKey, PersistentDataType.STRING,
                event.getPlayer().getName());
        startMonitoring(item);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLavaDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Item item)
                || event.getCause() != EntityDamageEvent.DamageCause.LAVA) return;

        Block hopper = findHopperBelow(item.getLocation().getBlock());
        if (hopper == null) {
            debug("LAVA damage received for " + item.getItemStack().getType()
                    + ", but no hopper is below it within " + maximumDistance + " blocks.");
            return;
        }

        startMonitoring(item);
        event.setCancelled(true);
        protectWhileInLava(item);
        debug("Cancelled lava damage for " + item.getItemStack().getType()
                + "; hopper is " + (item.getLocation().getBlockY() - hopper.getY())
                + " blocks below the item.");

        Block touchingLava = findLavaTouching(item);
        if (touchingLava == null) {
            debug("Item remains protected; could not resolve the lava block touching its bounding box.");
            return;
        }
        attemptDuplicate(item, touchingLava);
    }

    private void startMonitoring(Item item) {
        if (findHopperBelow(item.getLocation().getBlock()) == null
                && findLavaTouching(item) == null) return;

        UUID id = item.getUniqueId();
        if (!monitoredItems.add(id)) return;

        final int[] checks = {0};
        final BukkitTask[] task = new BukkitTask[1];
        task[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!item.isValid()) {
                restoreInvulnerability(item);
                monitoredItems.remove(id);
                task[0].cancel();
                return;
            }

            checks[0]++;
            Block touchingLava = findLavaTouching(item);
            Block hopper = findHopperBelow(item.getLocation().getBlock());

            if (touchingLava != null && hopper != null) {
                protectWhileInLava(item);
                attemptDuplicate(item, touchingLava);
                return;
            }

            restoreInvulnerability(item);
            if (checks[0] >= 100) {
                monitoredItems.remove(id);
                task[0].cancel();
            }
        }, 1L, 1L);
    }

    private void protectWhileInLava(Item item) {
        previousInvulnerability.putIfAbsent(item.getUniqueId(), item.isInvulnerable());
        item.setInvulnerable(true);
    }

    private void restoreInvulnerability(Item item) {
        Boolean previous = previousInvulnerability.remove(item.getUniqueId());
        if (previous != null && item.isValid()) item.setInvulnerable(previous);
    }

    private Block findLavaTouching(Item item) {
        BoundingBox box = item.getBoundingBox();
        int minX = floor(box.getMinX());
        int maxX = floor(box.getMaxX() - 1.0E-7);
        int minY = floor(box.getMinY());
        int maxY = floor(box.getMaxY() - 1.0E-7);
        int minZ = floor(box.getMinZ());
        int maxZ = floor(box.getMaxZ() - 1.0E-7);

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Block block = item.getWorld().getBlockAt(x, y, z);
                    if (block.getType() == Material.LAVA) return block;
                }
            }
        }

        Block locationBlock = item.getLocation().getBlock();
        return locationBlock.getType() == Material.LAVA ? locationBlock : null;
    }

    private int floor(double value) {
        return (int) Math.floor(value);
    }

    private Block findHopperBelow(Block itemBlock) {
        int depth = Math.min(maximumDistance, itemBlock.getY() - itemBlock.getWorld().getMinHeight());
        for (int distance = 1; distance <= depth; distance++) {
            Block candidate = itemBlock.getRelative(0, -distance, 0);
            if (candidate.getType() == Material.HOPPER) return candidate;
        }
        return null;
    }

    private Block resolveSourceLava(Block touchingLava) {
        if (touchingLava.getType() != Material.LAVA) return null;
        if (touchingLava.getBlockData() instanceof Levelled levelled && levelled.getLevel() == 0) {
            return touchingLava;
        }

        Block directlyAbove = touchingLava.getRelative(0, 1, 0);
        if (directlyAbove.getType() == Material.LAVA
                && directlyAbove.getBlockData() instanceof Levelled sourceLevel
                && sourceLevel.getLevel() == 0) {
            debug("Item touched flowing lava at " + location(touchingLava)
                    + "; resolved source lava one block above at " + location(directlyAbove) + ".");
            return directlyAbove;
        }

        debug("Touching lava is flowing, but there is no source lava directly above it.");
        return null;
    }

    private void attemptDuplicate(Item item, Block touchingLava) {
        if (item.getPersistentDataContainer().has(attemptedKey, PersistentDataType.BYTE)
                || item.getPersistentDataContainer().has(processedKey, PersistentDataType.BYTE)) return;

        Block sourceLava = resolveSourceLava(touchingLava);
        if (sourceLava == null) {
            debug("Protection active; duplication skipped because no valid source lava was found.");
            return;
        }

        Block hopperBlock = findHopperForDuplication(sourceLava);
        if (hopperBlock == null) {
            debug("Protection active; duplication layout invalid below source lava at "
                    + location(sourceLava) + ". A hopper must be the first non-air/non-flowing-lava block "
                    + "below the source, with the configured minimum spacing.");
            return;
        }
        if (!(hopperBlock.getState() instanceof Hopper hopper)) {
            debug("Protection active; detected hopper block state could not be read.");
            return;
        }

        ItemStack original = item.getItemStack().clone();
        if (original.getType().isAir() || original.getAmount() <= 0) return;

        Inventory inventory = hopper.getInventory();
        int requestedExtra = Math.min(original.getAmount(), maxAdditionalFit(inventory, original));
        if (requestedExtra <= 0) {
            debug("Protection active; hopper has no room for the original stack plus a duplicate.");
            return;
        }

        item.getPersistentDataContainer().set(attemptedKey, PersistentDataType.BYTE, (byte) 1);
        UUID owner = item.getOwner();
        String ownerId = item.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (ownerId != null) {
            try {
                owner = UUID.fromString(ownerId);
            } catch (IllegalArgumentException ex) {
                debug("Invalid stored owner UUID; using entity owner if available.");
            }
        }
        String ownerName = item.getPersistentDataContainer().get(ownerNameKey, PersistentDataType.STRING);
        int extra = coordinator.authorize(owner, ownerName == null ? "unknown" : ownerName,
                "lava", item.getWorld().getName(), config, original, requestedExtra, chance);
        if (extra <= 0) {
            debug("Protection active; duplication denied by anti-dupe, blacklist, chance, or dupe limits.");
            return;
        }

        ItemStack output = original.clone();
        output.setAmount(original.getAmount() + extra);
        item.getPersistentDataContainer().set(processedKey, PersistentDataType.BYTE, (byte) 1);

        Map<Integer, ItemStack> leftovers = inventory.addItem(output);
        if (!leftovers.isEmpty()) {
            for (ItemStack leftover : leftovers.values()) {
                hopperBlock.getWorld().dropItemNaturally(
                        hopperBlock.getLocation().add(0.5, 1.0, 0.5), leftover);
            }
            debug("Unexpected hopper leftovers were dropped beside the hopper, not deleted.");
        }

        plugin.getServer().getScheduler().runTask(plugin, item::remove);
        debug("Lava Dupe success: inserted " + output.getAmount() + " " + output.getType()
                + " into hopper at " + location(hopperBlock) + ".");
    }

    private Block findHopperForDuplication(Block sourceLava) {
        int depth = Math.min(maximumDistance,
                sourceLava.getY() - sourceLava.getWorld().getMinHeight());
        boolean flowingLavaImmediatelyBelow = isFlowingLava(sourceLava.getRelative(0, -1, 0));
        int requiredDistance = flowingLavaImmediatelyBelow ? Math.min(minimumDistance, 2) : minimumDistance;

        for (int distance = 1; distance <= depth; distance++) {
            Block candidate = sourceLava.getRelative(0, -distance, 0);
            if (candidate.getType() == Material.LAVA) {
                if (isFlowingLava(candidate)) continue;
                return null;
            }
            if (candidate.getType().isAir()) continue;
            if (candidate.getType() != Material.HOPPER || distance < requiredDistance) return null;
            return candidate;
        }
        return null;
    }

    private boolean isFlowingLava(Block block) {
        return block.getType() == Material.LAVA
                && block.getBlockData() instanceof Levelled levelled
                && levelled.getLevel() > 0;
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
