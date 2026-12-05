package ee.silentclutch.sigmaclutch.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class JsonFiles {
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    private JsonFiles() {}

    public static JsonObject load(JavaPlugin plugin, String relativePath, String defaults) {
        Path path = plugin.getDataFolder().toPath().resolve(relativePath);
        try {
            Files.createDirectories(path.getParent());
            if (Files.notExists(path)) {
                Files.writeString(path, defaults + System.lineSeparator(), StandardCharsets.UTF_8);
            }
            JsonElement parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            if (parsed.isJsonObject()) return parsed.getAsJsonObject();
            plugin.getLogger().warning(relativePath + " is not a JSON object; using safe defaults in memory.");
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not read " + relativePath + ": " + ex.getMessage() + ". Using safe defaults in memory.");
        }
        return JsonParser.parseString(defaults).getAsJsonObject();
    }

    public static void save(JavaPlugin plugin, String relativePath, JsonObject config) throws IOException {
        Path path = plugin.getDataFolder().toPath().resolve(relativePath);
        Files.createDirectories(path.getParent());
        Files.writeString(path, PRETTY_GSON.toJson(config) + System.lineSeparator(), StandardCharsets.UTF_8);
    }

    public static boolean bool(JsonObject object, String key, boolean fallback) {
        try { return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsBoolean() : fallback; }
        catch (RuntimeException ex) { return fallback; }
    }

    public static int integer(JsonObject object, String key, int fallback, int min, int max) {
        try { return Math.max(min, Math.min(max, object.get(key).getAsInt())); }
        catch (RuntimeException ex) { return fallback; }
    }

    public static double decimal(JsonObject object, String key, double fallback, double min, double max) {
        try {
            double value = object.get(key).getAsDouble();
            if (!Double.isFinite(value)) return fallback;
            return Math.max(min, Math.min(max, value));
        } catch (RuntimeException ex) { return fallback; }
    }

    public static String string(JsonObject object, String key, String fallback) {
        try { return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback; }
        catch (RuntimeException ex) { return fallback; }
    }
}
