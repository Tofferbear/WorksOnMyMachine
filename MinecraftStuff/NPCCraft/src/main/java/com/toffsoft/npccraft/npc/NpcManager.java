package com.toffsoft.npccraft.npc;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Server-side manager for vanilla-backed NPCs.
 *
 * Uses vanilla entities (currently Villager) with persistent NBT data and tags so
 * unmodded vanilla clients can connect, see, and interact with NPCs without requiring
 * any client-side mod installation.
 */
public final class NpcManager {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String NPC_ENTITY_TAG = "npccraft_npc";
    private static final String NBT_ROOT = "npccraft";
    private static final String KEY_ID = "id";
    private static final String KEY_NAME = "name";
    private static final String KEY_DIALOGUE = "dialogue";

    private static final String DEFAULT_DIALOGUE = "Hello, traveler!";

    private NpcManager() {}

    public static boolean isNpc(@Nullable Entity entity) {
        return entity != null && entity.getTags().contains(NPC_ENTITY_TAG);
    }

    public static String getNpcId(Entity entity) {
        CompoundTag data = getNpcTag(entity);
        return data.getStringOr(KEY_ID, entity.getStringUUID());
    }

    public static String getNpcName(Entity entity) {
        CompoundTag data = getNpcTag(entity);
        String stored = data.getStringOr(KEY_NAME, "");
        if (!stored.isEmpty()) {
            return stored;
        }
        return entity.hasCustomName() && entity.getCustomName() != null
            ? entity.getCustomName().getString()
            : "NPC";
    }

    public static String getDialogue(Entity entity) {
        CompoundTag data = getNpcTag(entity);
        return data.getStringOr(KEY_DIALOGUE, DEFAULT_DIALOGUE);
    }

    public static void setDialogue(Entity entity, String dialogue) {
        CompoundTag persistent = entity.getPersistentData();
        CompoundTag data = persistent.getCompoundOrEmpty(NBT_ROOT);
        data.putString(KEY_DIALOGUE, dialogue);
        persistent.put(NBT_ROOT, data);
    }

    public static Optional<Villager> spawnNpc(
        ServerLevel level,
        Vec3 pos,
        float yRot,
        float xRot,
        String displayName,
        @Nullable String professionName
    ) {
        Villager villager = EntityType.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) {
            LOGGER.warn("Failed to create vanilla Villager entity for NPC '{}' at {}", displayName, pos);
            return Optional.empty();
        }

        villager.setPos(pos.x, pos.y, pos.z);
        villager.setYRot(yRot);
        villager.setXRot(xRot);
        villager.setYHeadRot(yRot);
        villager.setYBodyRot(yRot);

        villager.setCustomName(Component.literal(displayName));
        villager.setCustomNameVisible(true);
        villager.setInvulnerable(true);
        villager.setSilent(true);
        villager.setNoAi(true);
        villager.setPersistenceRequired();

        if (professionName != null && !professionName.isBlank()) {
            ResourceLocation profLoc = professionName.contains(":")
                ? ResourceLocation.tryParse(professionName)
                : ResourceLocation.withDefaultNamespace(professionName.toLowerCase(Locale.ROOT));
            if (profLoc != null) {
                Optional<Holder.Reference<VillagerProfession>> profession =
                    BuiltInRegistries.VILLAGER_PROFESSION.get(profLoc);
                if (profession.isPresent()) {
                    villager.setVillagerData(villager.getVillagerData().withProfession(profession.get()));
                } else {
                    LOGGER.warn("Unknown villager profession '{}' for NPC '{}'", professionName, displayName);
                }
            }
        }

        String id = makeUniqueId(level, displayName);
        villager.addTag(NPC_ENTITY_TAG);

        CompoundTag data = new CompoundTag();
        data.putString(KEY_ID, id);
        data.putString(KEY_NAME, displayName);
        data.putString(KEY_DIALOGUE, DEFAULT_DIALOGUE);
        villager.getPersistentData().put(NBT_ROOT, data);

        if (!level.addFreshEntity(villager)) {
            LOGGER.warn("Failed to add NPC '{}' ({}) to level at {}", displayName, id, BlockPos.containing(pos));
            return Optional.empty();
        }

        LOGGER.info("Spawned server-side NPC '{}' (id={}) at {}", displayName, id, pos);
        return Optional.of(villager);
    }

    public static List<Entity> listNpcs(ServerLevel level) {
        List<Entity> result = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (isNpc(entity)) {
                result.add(entity);
            }
        }
        return result;
    }

    public static Optional<Entity> findNpc(ServerLevel level, String query) {
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        for (Entity entity : level.getAllEntities()) {
            if (!isNpc(entity)) {
                continue;
            }
            if (getNpcId(entity).equalsIgnoreCase(normalized)
                || getNpcName(entity).equalsIgnoreCase(normalized)
                || entity.getStringUUID().equalsIgnoreCase(normalized)) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

    public static void moveNpc(Entity entity, Vec3 pos, float yRot, float xRot) {
        entity.setPos(pos.x, pos.y, pos.z);
        entity.setYRot(yRot);
        entity.setXRot(xRot);
        entity.setYHeadRot(yRot);
        entity.setYBodyRot(yRot);
    }

    public static void removeNpc(Entity entity) {
        entity.discard();
    }

    private static CompoundTag getNpcTag(Entity entity) {
        return entity.getPersistentData().getCompoundOrEmpty(NBT_ROOT);
    }

    private static String makeUniqueId(ServerLevel level, String displayName) {
        String base = displayName.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
        base = base.replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "npc";
        }
        if (findNpc(level, base).isEmpty()) {
            return base;
        }
        int suffix = 2;
        while (findNpc(level, base + "_" + suffix).isPresent()) {
            suffix++;
        }
        return base + "_" + suffix;
    }
}
