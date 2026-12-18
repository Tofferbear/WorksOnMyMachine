package com.toffsoft.npccraft.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * Manages OP and builder-whitelist access control for NPCCraft commands.
 *
 * Server OPs always have full access (including managing this whitelist and configuring
 * server-executed quest commands). Non-OP players added to {@code config/npccraft/whitelist.json}
 * via {@code /npc allow <player>} can create and manage NPCs without needing full OP.
 */
public final class NpcPermissions {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    // Lowercased usernames or UUID strings
    private static final Set<String> WHITELIST = ConcurrentHashMap.newKeySet();

    private NpcPermissions() {}

    public static Path getConfigFile() {
        return FMLPaths.CONFIGDIR.get().resolve("npccraft").resolve("whitelist.json");
    }

    public static boolean isOp(CommandSourceStack source) {
        //? if >=1.21.11 {
        /*return source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);*/
        //?} else {
        return source.hasPermission(2);
        //?}
    }

    public static boolean canManageNpcs(CommandSourceStack source) {
        if (isOp(source)) {
            return true;
        }
        if (source.getEntity() instanceof ServerPlayer player) {
            String name = player.getScoreboardName().toLowerCase(Locale.ROOT);
            String uuid = player.getStringUUID().toLowerCase(Locale.ROOT);
            return WHITELIST.contains(name) || WHITELIST.contains(uuid);
        }
        return false;
    }

    public static synchronized int load() {
        Path file = getConfigFile();
        WHITELIST.clear();

        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    writer.write("[]\n");
                }
                return 0;
            }

            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                List<String> loaded = GSON.fromJson(reader, STRING_LIST_TYPE);
                if (loaded != null) {
                    for (String entry : loaded) {
                        if (entry != null && !entry.isBlank()) {
                            WHITELIST.add(entry.trim().toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            LOGGER.info("Loaded {} NPCCraft builder whitelist entry(ies) from {}", WHITELIST.size(), file);
            return WHITELIST.size();
        } catch (Exception e) {
            LOGGER.error("Failed to load NPCCraft whitelist from {}: {}", file, e.getMessage(), e);
            return 0;
        }
    }

    public static synchronized boolean allow(String usernameOrUuid) {
        String key = usernameOrUuid.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return false;
        }
        boolean added = WHITELIST.add(key);
        if (added) {
            saveToDisk();
        }
        return added;
    }

    public static synchronized boolean disallow(String usernameOrUuid) {
        String key = usernameOrUuid.trim().toLowerCase(Locale.ROOT);
        boolean removed = WHITELIST.remove(key);
        if (removed) {
            saveToDisk();
        }
        return removed;
    }

    public static List<String> listAllowed() {
        List<String> sorted = new ArrayList<>(WHITELIST);
        Collections.sort(sorted);
        return sorted;
    }

    private static void saveToDisk() {
        Path file = getConfigFile();
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(listAllowed(), writer);
                writer.write('\n');
            }
        } catch (IOException e) {
            LOGGER.error("Failed to save NPCCraft whitelist to {}: {}", file, e.getMessage(), e);
        }
    }
}
