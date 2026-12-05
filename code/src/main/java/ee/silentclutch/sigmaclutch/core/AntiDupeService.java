package ee.silentclutch.sigmaclutch.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import org.bukkit.block.Container;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashSet;
import java.util.Set;

public final class AntiDupeService {
    private final boolean enabled;
    private final boolean checkContainers;
    private final Set<String> blocked = new HashSet<>();

    public AntiDupeService(JavaPlugin plugin, JsonObject config) {
        this.enabled = JsonFiles.bool(config, "enabled", true);
        this.checkContainers = JsonFiles.bool(config, "check_shulkers", true);
        JsonArray list = config.has("blocked_items") && config.get("blocked_items").isJsonArray()
                ? config.getAsJsonArray("blocked_items") : new JsonArray();
        for (var element : list) {
            try {
                String name = element.getAsString().trim().toUpperCase(java.util.Locale.ROOT);
                if (!name.isEmpty()) blocked.add(name);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Ignoring invalid entry in global_anti_dupe.blocked_items.");
            }
        }
    }

    public String denialReason(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return "empty item";
        if (!enabled) return null;
        if (blocked.contains(stack.getType().name())) return "globally blocked material: " + stack.getType().name();
        if (checkContainers && containsContainer(stack, 0)) return "container/shulker item is protected";
        return null;
    }

    private boolean containsContainer(ItemStack stack, int depth) {
        if (stack == null || stack.getType().isAir() || depth > 4) return false;
        if (stack.getType().name().endsWith("SHULKER_BOX")) return true;
        if (!(stack.getItemMeta() instanceof BlockStateMeta meta)) return false;
        if (!(meta.getBlockState() instanceof Container container)) return false;
        for (ItemStack nested : container.getInventory().getContents()) {
            if (nested == null || nested.getType().isAir()) continue;
            if (nested.getType().name().endsWith("SHULKER_BOX") || containsContainer(nested, depth + 1)) return true;
        }
        return false;
    }

    public boolean isEnabled() { return enabled; }
}
