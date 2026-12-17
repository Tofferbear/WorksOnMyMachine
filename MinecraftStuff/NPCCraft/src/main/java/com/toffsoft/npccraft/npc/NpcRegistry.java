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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * Persistent server-side index of known NPCCraft NPCs stored in {@code config/npccraft/npcs.json}.
 *
 * Allows commands like {@code /npc roam <npc> pos1/pos2} to target an NPC even if the player
 * walks far enough away that the NPC's chunk unloads. Any roam updates made while unloaded are
 * queued here and automatically applied to the entity's NBT when its chunk reloads.
 */
public final class NpcRegistry {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ENTRY_MAP_TYPE = new TypeToken<Map<String, NpcEntry>>() {}.getType();

    private static final Map<UUID, NpcEntry> ENTRIES = new ConcurrentHashMap<>();

    public static final class PendingRoam {
        public boolean clear;
        public int minX;
        public int minY;
        public int minZ;
        public int maxX;
        public int maxY;
        public int maxZ;

        public PendingRoam() {}

        public static PendingRoam ofBounds(NpcRoamController.RoamBounds bounds) {
            PendingRoam p = new PendingRoam();
            p.clear = false;
            p.minX = bounds.minX();
            p.minY = bounds.minY();
            p.minZ = bounds.minZ();
            p.maxX = bounds.maxX();
            p.maxY = bounds.maxY();
            p.maxZ = bounds.maxZ();
            return p;
        }

        public static PendingRoam ofClear() {
            PendingRoam p = new PendingRoam();
            p.clear = true;
            return p;
        }
    }

    public static final class PendingTeleport {
        public double x;
        public double y;
        public double z;
        public float yRot;
        public float xRot;
        public int forcedChunkX;
        public int forcedChunkZ;
        public boolean hasForcedChunk;

        public PendingTeleport() {}

        public PendingTeleport(double x, double y, double z, float yRot, float xRot, int chunkX, int chunkZ, boolean forced) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yRot = yRot;
            this.xRot = xRot;
            this.forcedChunkX = chunkX;
            this.forcedChunkZ = chunkZ;
            this.hasForcedChunk = forced;
        }
    }

    public static final class NpcEntry {
        public String uuid;
        public String id;
        public String name;
        public String dimension;
        public int x;
        public int y;
        public int z;
        @Nullable public PendingRoam pendingRoam;
        @Nullable public PendingTeleport pendingTeleport;

        public UUID getUuid() {
            return UUID.fromString(uuid);
        }
    }

    private NpcRegistry() {}

    public static Path getConfigFile() {
        return FMLPaths.CONFIGDIR.get().resolve("npccraft").resolve("npcs.json");
    }

    public static synchronized int load() {
        Path file = getConfigFile();
        ENTRIES.clear();

        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    writer.write("{}\n");
                }
                return 0;
            }

            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, NpcEntry> loaded = GSON.fromJson(reader, ENTRY_MAP_TYPE);
                if (loaded != null) {
                    for (Map.Entry<String, NpcEntry> kv : loaded.entrySet()) {
                        NpcEntry entry = kv.getValue();
                        if (entry != null && entry.uuid != null) {
                            try {
                                UUID uuid = UUID.fromString(entry.uuid);
                                ENTRIES.put(uuid, entry);
                            } catch (IllegalArgumentException ignored) {
                                // Skip malformed entry
                            }
                        }
                    }
                }
            }
            LOGGER.info("Loaded {} NPCCraft registry entry(ies) from {}", ENTRIES.size(), file);
            return ENTRIES.size();
        } catch (Exception e) {
            LOGGER.error("Failed to load NPCCraft registry from {}: {}", file, e.getMessage(), e);
            return 0;
        }
    }

    public static void registerOrUpdate(Entity anchor) {
        if (!NpcManager.isNpc(anchor)) {
            return;
        }
        UUID uuid = anchor.getUUID();
        String id = NpcManager.getNpcId(anchor);
        String name = NpcManager.getNpcName(anchor);
        //? if >=1.21.11 {
        /*String dim = anchor.level().dimension().identifier().toString();*/
        //?} else {
        String dim = anchor.level().dimension().location().toString();
        //?}
        BlockPos pos = anchor.blockPosition();

        NpcEntry existing = ENTRIES.get(uuid);
        boolean changed = existing == null
            || !id.equals(existing.id)
            || !name.equals(existing.name)
            || !dim.equals(existing.dimension)
            || Math.abs(existing.x - pos.getX()) > 16
            || Math.abs(existing.z - pos.getZ()) > 16;

        NpcEntry entry = existing != null ? existing : new NpcEntry();
        entry.uuid = uuid.toString();
        entry.id = id;
        entry.name = name;
        entry.dimension = dim;
        entry.x = pos.getX();
        entry.y = pos.getY();
        entry.z = pos.getZ();
        ENTRIES.put(uuid, entry);

        if (changed) {
            saveToDisk();
        }
    }

    public static void unregister(UUID uuid) {
        if (ENTRIES.remove(uuid) != null) {
            saveToDisk();
        }
    }

    public static Optional<NpcEntry> findEntry(String query) {
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        for (NpcEntry entry : ENTRIES.values()) {
            if ((entry.id != null && entry.id.equalsIgnoreCase(normalized))
                || (entry.name != null && entry.name.equalsIgnoreCase(normalized))
                || (entry.uuid != null && entry.uuid.equalsIgnoreCase(normalized))) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    public static List<NpcEntry> listEntries() {
        return new ArrayList<>(ENTRIES.values());
    }

    public static void queuePendingRoam(UUID uuid, NpcRoamController.RoamBounds bounds) {
        NpcEntry entry = ENTRIES.get(uuid);
        if (entry != null) {
            entry.pendingRoam = PendingRoam.ofBounds(bounds);
            saveToDisk();
        }
    }

    public static void queuePendingRoamClear(UUID uuid) {
        NpcEntry entry = ENTRIES.get(uuid);
        if (entry != null) {
            entry.pendingRoam = PendingRoam.ofClear();
            saveToDisk();
        }
    }

    public static void queuePendingTeleport(
        ServerLevel level,
        UUID uuid,
        Vec3 destPos,
        float yRot,
        float xRot
    ) {
        NpcEntry entry = ENTRIES.get(uuid);
        if (entry == null) {
            return;
        }
        int chunkX = entry.x >> 4;
        int chunkZ = entry.z >> 4;
        boolean forcedByUs = level.setChunkForced(chunkX, chunkZ, true);
        entry.pendingTeleport = new PendingTeleport(
            destPos.x, destPos.y, destPos.z, yRot, xRot, chunkX, chunkZ, forcedByUs
        );
        saveToDisk();
    }

    public static void applyPendingUpdatesIfAny(Entity anchor) {
        if (!NpcManager.isNpc(anchor)) {
            return;
        }
        registerOrUpdate(anchor);

        NpcEntry entry = ENTRIES.get(anchor.getUUID());
        if (entry == null) {
            return;
        }

        boolean dirty = false;
        if (entry.pendingRoam != null) {
            PendingRoam pending = entry.pendingRoam;
            entry.pendingRoam = null;
            if (pending.clear) {
                NpcRoamController.clearRoamArea(anchor);
                LOGGER.info("Applied queued roam clear to NPC '{}'", entry.name);
            } else {
                NpcRoamController.setRoamArea(
                    anchor,
                    new BlockPos(pending.minX, pending.minY, pending.minZ),
                    new BlockPos(pending.maxX, pending.maxY, pending.maxZ)
                );
                LOGGER.info("Applied queued roam area to NPC '{}'", entry.name);
            }
            dirty = true;
        }

        if (entry.pendingTeleport != null && anchor.level() instanceof ServerLevel serverLevel) {
            PendingTeleport tp = entry.pendingTeleport;
            entry.pendingTeleport = null;
            NpcManager.moveNpc(serverLevel, anchor, new Vec3(tp.x, tp.y, tp.z), tp.yRot, tp.xRot);
            if (tp.hasForcedChunk) {
                serverLevel.setChunkForced(tp.forcedChunkX, tp.forcedChunkZ, false);
            }
            LOGGER.info("Applied queued teleport for NPC '{}' to ({}, {}, {})", entry.name, tp.x, tp.y, tp.z);
            dirty = true;
        }

        if (dirty) {
            saveToDisk();
        }
    }

    private static synchronized void saveToDisk() {
        Path file = getConfigFile();
        try {
            Files.createDirectories(file.getParent());
            Map<String, NpcEntry> out = new java.util.LinkedHashMap<>();
            for (Map.Entry<UUID, NpcEntry> kv : ENTRIES.entrySet()) {
                out.put(kv.getKey().toString(), kv.getValue());
            }
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(out, writer);
                writer.write('\n');
            }
        } catch (IOException e) {
            LOGGER.error("Failed to save NPCCraft registry to {}: {}", file, e.getMessage(), e);
        }
    }
}
