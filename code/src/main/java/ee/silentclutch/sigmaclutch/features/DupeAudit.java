package ee.silentclutch.sigmaclutch.features;

import com.google.gson.JsonObject;
import ee.silentclutch.sigmaclutch.config.JsonFiles;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class DupeAudit {
    private final JavaPlugin plugin;
    private final boolean enabled;
    private final boolean console;
    private final long maxBytes;
    private final Path file;
    private final ExecutorService writer;

    public DupeAudit(JavaPlugin plugin, JsonObject config, boolean enabledByMainConfig) {
        this.plugin = plugin;
        this.enabled = enabledByMainConfig && JsonFiles.bool(config, "enabled", true);
        this.console = JsonFiles.bool(config, "console", false);
        long mb = 5;
        try { mb = Math.max(1, Math.min(100, config.get("max_file_size_mb").getAsLong())); } catch (RuntimeException ignored) {}
        this.maxBytes = mb * 1024L * 1024L;
        this.file = plugin.getDataFolder().toPath().resolve("logs/audit.log");
        this.writer = enabled ? Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "SigmaClutch-DupeAudit");
            thread.setDaemon(true);
            return thread;
        }) : null;
    }

    public void record(UUID playerId, String playerName, String module, String world,
                       String result, String item, int requested, int granted, String detail) {
        if (!enabled) return;
        String safeName = clean(playerName == null ? "unknown" : playerName);
        String line = Instant.now() + " | player=" + safeName + " | uuid=" +
                (playerId == null ? "unknown" : playerId) + " | world=" + clean(world) +
                " | module=" + clean(module) + " | result=" + clean(result) +
                " | item=" + clean(item) + " | requested_extra=" + requested +
                " | granted_extra=" + granted + " | detail=" + clean(detail) + System.lineSeparator();
        try {
            writer.execute(() -> writeLine(line));
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Could not queue dupe audit event: " + ex.getMessage());
        }
    }

    private synchronized void writeLine(String line) {
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file) && Files.size(file) + line.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
                Path backup = file.resolveSibling("audit.log.1");
                Files.deleteIfExists(backup);
                Files.move(file, backup);
            }
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (console) plugin.getLogger().info("[DupeAudit] " + line.strip());
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not write dupe audit log: " + ex.getMessage());
        }
    }

    private static String clean(String value) {
        return value == null ? "unknown" : value.replace('\n', ' ').replace('\r', ' ').replace('|', '/');
    }

    public boolean isEnabled() { return enabled; }

    public void shutdown() {
        if (!enabled) return;
        writer.shutdown();
        try {
            if (!writer.awaitTermination(3, TimeUnit.SECONDS)) writer.shutdownNow();
        } catch (InterruptedException ex) {
            writer.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
