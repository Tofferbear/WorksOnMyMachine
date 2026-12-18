package com.toffsoft.npccraft.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.mojang.authlib.properties.Property;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * Manages reusable Mojang-signed skin presets stored in {@code config/npccraft/skins.json}
 * and imports custom skins from MineSkin (by MineSkin URL/ID or direct PNG URL).
 */
public final class NpcSkinLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type PRESET_MAP_TYPE = new TypeToken<Map<String, SkinEntry>>() {}.getType();

    private static final String USER_AGENT = "NPCCraft-MinecraftMod/1.1.5";
    private static final Pattern MINESKIN_PAGE_PATTERN =
        Pattern.compile("^https?://(?:www\\.)?(?:mineskin\\.org/skins/|minesk\\.in/)([a-zA-Z0-9-]+).*$");
    private static final Pattern RAW_ID_PATTERN = Pattern.compile("^[a-fA-F0-9-]{8,36}$");

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private static final Map<String, SkinEntry> PRESETS = new ConcurrentHashMap<>();

    public static final class SkinEntry {
        public String value;
        public String signature;

        public SkinEntry() {}

        public SkinEntry(String value, String signature) {
            this.value = value;
            this.signature = signature;
        }
    }

    private NpcSkinLibrary() {}

    public static Path getConfigFile() {
        return FMLPaths.CONFIGDIR.get().resolve("npccraft").resolve("skins.json");
    }

    public static synchronized int load() {
        Path file = getConfigFile();
        PRESETS.clear();

        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    writer.write("{}\n");
                }
                LOGGER.info("Created empty NPCCraft skin library at {}", file);
                return 0;
            }

            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, SkinEntry> loaded = GSON.fromJson(reader, PRESET_MAP_TYPE);
                if (loaded != null) {
                    for (Map.Entry<String, SkinEntry> entry : loaded.entrySet()) {
                        String key = normalizeKey(entry.getKey());
                        SkinEntry val = entry.getValue();
                        if (!key.isEmpty() && val != null && val.value != null && !val.value.isBlank()) {
                            PRESETS.put(key, val);
                        }
                    }
                }
            }
            LOGGER.info("Loaded {} NPCCraft skin preset(s) from {}", PRESETS.size(), file);
            return PRESETS.size();
        } catch (Exception e) {
            LOGGER.error("Failed to load NPCCraft skin library from {}: {}", file, e.getMessage(), e);
            return 0;
        }
    }

    public static Optional<Property> getPreset(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        SkinEntry entry = PRESETS.get(normalizeKey(name));
        if (entry == null || entry.value == null || entry.value.isBlank()) {
            return Optional.empty();
        }
        Property prop = (entry.signature != null && !entry.signature.isBlank())
            ? new Property("textures", entry.value, entry.signature)
            : new Property("textures", entry.value);
        return Optional.of(prop);
    }

    public static synchronized boolean savePreset(String name, Property textures) {
        String key = normalizeKey(name);
        if (key.isEmpty() || textures == null || textures.value() == null || textures.value().isBlank()) {
            return false;
        }
        PRESETS.put(key, new SkinEntry(textures.value(), textures.signature()));
        return writeToDisk();
    }

    public static synchronized boolean deletePreset(String name) {
        String key = normalizeKey(name);
        if (PRESETS.remove(key) == null) {
            return false;
        }
        return writeToDisk();
    }

    public static List<String> listPresets() {
        List<String> keys = new ArrayList<>(PRESETS.keySet());
        Collections.sort(keys);
        return keys;
    }

    public static String stripQuotes(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        if (trimmed.length() >= 2
            && ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
                || (trimmed.startsWith("'") && trimmed.endsWith("'")))) {
            return trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    public static boolean isMineSkinInput(String input) {
        String trimmed = stripQuotes(input);
        if (trimmed.isEmpty()) {
            return false;
        }
        return trimmed.startsWith("http://")
            || trimmed.startsWith("https://")
            || MINESKIN_PAGE_PATTERN.matcher(trimmed).matches()
            || (trimmed.length() >= 32 && RAW_ID_PATTERN.matcher(trimmed).matches());
    }

    /**
     * Fetches a Mojang-signed {@link Property} ("textures") from MineSkin.
     * Accepts:
     *  - A MineSkin page URL (e.g., https://mineskin.org/skins/<id> or https://minesk.in/<id>)
     *  - A MineSkin skin UUID / short ID
     *  - A direct HTTP(S) image URL to a skin PNG (uploaded via MineSkin generate endpoint)
     */
    public static Optional<Property> fetchFromMineSkin(String urlOrId) {
        String input = stripQuotes(urlOrId);
        if (input.isEmpty()) {
            return Optional.empty();
        }

        Matcher pageMatcher = MINESKIN_PAGE_PATTERN.matcher(input);
        if (pageMatcher.matches()) {
            return fetchMineSkinById(pageMatcher.group(1));
        }

        if (RAW_ID_PATTERN.matcher(input).matches()) {
            return fetchMineSkinById(input);
        }

        if (input.startsWith("http://") || input.startsWith("https://")) {
            return generateMineSkinFromImageUrl(input);
        }

        LOGGER.warn("Unrecognized MineSkin input '{}'. Expected a MineSkin URL/ID or direct PNG URL.", input);
        return Optional.empty();
    }

    private static Optional<Property> fetchMineSkinById(String skinId) {
        String cleanId = skinId.replace("-", "");

        // Try MineSkin v2 first
        Optional<Property> v2 = sendGetAndExtract("https://api.mineskin.org/v2/skins/" + cleanId);
        if (v2.isPresent()) {
            return v2;
        }

        // Fallback to MineSkin v1 endpoint
        return sendGetAndExtract("https://api.mineskin.org/get/uuid/" + cleanId);
    }

    private static Optional<Property> generateMineSkinFromImageUrl(String imageUrl) {
        JsonObject payload = new JsonObject();
        payload.addProperty("url", imageUrl);
        String body = GSON.toJson(payload);

        // Try MineSkin v1 generate/url (works without an API key for occasional imports)
        Optional<Property> v1 = sendPostAndExtract("https://api.mineskin.org/generate/url", body);
        if (v1.isPresent()) {
            return v1;
        }

        // Fallback to v2 generate endpoint
        return sendPostAndExtract("https://api.mineskin.org/v2/generate", body);
    }

    private static Optional<Property> sendGetAndExtract(String endpoint) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOGGER.warn("MineSkin GET {} returned HTTP {}", endpoint, response.statusCode());
                return Optional.empty();
            }
            return extractTextureProperty(response.body());
        } catch (Exception e) {
            LOGGER.warn("MineSkin GET {} failed: {}", endpoint, e.getMessage());
            return Optional.empty();
        }
    }

    private static Optional<Property> sendPostAndExtract(String endpoint, String jsonBody) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOGGER.warn("MineSkin POST {} returned HTTP {}", endpoint, response.statusCode());
                return Optional.empty();
            }
            return extractTextureProperty(response.body());
        } catch (Exception e) {
            LOGGER.warn("MineSkin POST {} failed: {}", endpoint, e.getMessage());
            return Optional.empty();
        }
    }

    private static Optional<Property> extractTextureProperty(String json) {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject root = parsed.getAsJsonObject();

            // MineSkin v2 format: { "skin": { "texture": { "data": { "value": "...", "signature": "..." } } } }
            JsonObject texObj = navigate(root, "skin", "texture", "data");
            if (texObj == null) {
                // MineSkin v1 format: { "data": { "texture": { "value": "...", "signature": "..." } } }
                texObj = navigate(root, "data", "texture");
            }
            if (texObj == null) {
                return Optional.empty();
            }

            String value = getStringOrNull(texObj, "value");
            String signature = getStringOrNull(texObj, "signature");
            if (value == null || value.isBlank()) {
                return Optional.empty();
            }

            Property prop = (signature != null && !signature.isBlank())
                ? new Property("textures", value, signature)
                : new Property("textures", value);
            return Optional.of(prop);
        } catch (Exception e) {
            LOGGER.warn("Failed to parse MineSkin response JSON: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static JsonObject navigate(JsonObject root, String... path) {
        JsonObject current = root;
        for (String key : path) {
            if (current == null || !current.has(key) || !current.get(key).isJsonObject()) {
                return null;
            }
            current = current.getAsJsonObject(key);
        }
        return current;
    }

    private static String getStringOrNull(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        return obj.get(key).getAsString();
    }

    private static boolean writeToDisk() {
        Path file = getConfigFile();
        try {
            Files.createDirectories(file.getParent());
            Map<String, SkinEntry> sorted = new LinkedHashMap<>();
            listPresets().forEach(k -> sorted.put(k, PRESETS.get(k)));
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(sorted, writer);
                writer.write('\n');
            }
            return true;
        } catch (IOException e) {
            LOGGER.error("Failed to save NPCCraft skin library to {}: {}", file, e.getMessage(), e);
            return false;
        }
    }

    private static String normalizeKey(String name) {
        if (name == null) {
            return "";
        }
        return name.trim().toLowerCase(Locale.ROOT);
    }
}
