package com.toffsoft.npccraft.npc;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
//? if >=26.3 {
/*import com.mojang.authlib.services.ProfileResult;*/
//?} else {
import com.mojang.authlib.yggdrasil.ProfileResult;
//?}
import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Server-side manager for player-model NPCs compatible with unmodded vanilla clients.
 *
 * Each NPC is persisted in the world as an invisible vanilla {@link Interaction} entity
 * (0.6 x 1.8 player-sized hitbox) holding the NPC's NBT metadata. Visual rendering is sent
 * to tracking clients via standard vanilla player packets (EntityType.PLAYER + GameProfile
 * textures), with the entry unlisted from the TAB player list.
 */
public final class NpcManager {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String NPC_ENTITY_TAG = "npccraft_npc";
    private static final String NBT_ROOT = "npccraft";
    private static final String KEY_ID = "id";
    private static final String KEY_NAME = "name";
    private static final String KEY_DIALOGUE = "dialogue";
    private static final String KEY_DIALOGUES = "dialogues";
    private static final String KEY_DIALOGUE_MODE = "dialogue_mode";
    private static final String KEY_ACTIONS = "actions";
    private static final String KEY_ACTION_LABEL = "label";
    private static final String KEY_ACTION_TYPE = "type";
    private static final String KEY_ACTION_VALUE = "value";

    public record NpcAction(String label, String type, String value) {}
    private static final String KEY_YAW = "yaw";
    private static final String KEY_PITCH = "pitch";
    private static final String KEY_SKIN_NAME = "skin_name";
    private static final String KEY_SKIN_VALUE = "skin_value";
    private static final String KEY_SKIN_SIGNATURE = "skin_signature";

    private static final String DEFAULT_DIALOGUE = "Hello, traveler!";

    // Enable all outer skin layers (cape, jacket, sleeves, pants, hat)
    private static final ClientInformation FULL_SKIN_CLIENT_INFO = new ClientInformation(
        "en_us",
        8,
        ChatVisiblity.FULL,
        true,
        0x7F,
        HumanoidArm.RIGHT,
        false,
        false,
        ParticleStatus.ALL
    );

    private static final Map<UUID, ServerPlayer> FAKE_PLAYERS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> DIALOGUE_CURSORS = new ConcurrentHashMap<>();
    private static final java.util.Random DIALOGUE_RANDOM = new java.util.Random();

    private NpcManager() {}

    public static void clearCache() {
        FAKE_PLAYERS.clear();
        DIALOGUE_CURSORS.clear();
        NpcRoamController.clearState();
    }

    public static boolean isNpc(@Nullable Entity entity) {
        //? if >=26.1 {
        /*return entity != null && entity.entityTags().contains(NPC_ENTITY_TAG);*/
        //?} else {
        return entity != null && entity.getTags().contains(NPC_ENTITY_TAG);
        //?}
    }

    public static boolean isPlayerNpc(@Nullable Entity entity) {
        return entity instanceof Interaction && isNpc(entity);
    }

    public static String getNpcId(Entity entity) {
        return getNpcTag(entity).getStringOr(KEY_ID, entity.getStringUUID());
    }

    public static String getNpcName(Entity entity) {
        String stored = getNpcTag(entity).getStringOr(KEY_NAME, "");
        if (!stored.isEmpty()) {
            return stored;
        }
        return entity.hasCustomName() && entity.getCustomName() != null
            ? entity.getCustomName().getString()
            : "NPC";
    }

    public static List<String> getDialogues(Entity entity) {
        CompoundTag data = getNpcTag(entity);
        ListTag list = data.getListOrEmpty(KEY_DIALOGUES);
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            String line = list.getStringOr(i, "");
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        // Backwards compatibility with older single-string "dialogue" NBT
        if (lines.isEmpty()) {
            String legacy = data.getStringOr(KEY_DIALOGUE, "");
            if (!legacy.isEmpty() && !legacy.equals(DEFAULT_DIALOGUE)) {
                lines.add(legacy);
            }
        }
        return lines;
    }

    public static String getDialogueMode(Entity entity) {
        String mode = getNpcTag(entity).getStringOr(KEY_DIALOGUE_MODE, "random");
        return "sequence".equalsIgnoreCase(mode) ? "sequence" : "random";
    }

    public static void setDialogueMode(Entity entity, String mode) {
        String normalized = "sequence".equalsIgnoreCase(mode) ? "sequence" : "random";
        CompoundTag data = getOrCreateNpcTag(entity);
        data.putString(KEY_DIALOGUE_MODE, normalized);
        saveNpcTag(entity, data);
    }

    public static String getNextDialogue(Entity entity, @Nullable UUID playerUuid) {
        List<String> lines = getDialogues(entity);
        if (lines.isEmpty()) {
            return DEFAULT_DIALOGUE;
        }
        if (lines.size() == 1) {
            return lines.get(0);
        }

        String cursorKey = entity.getUUID() + ":" + (playerUuid != null ? playerUuid : "global");
        int lastIndex = DIALOGUE_CURSORS.getOrDefault(cursorKey, -1);
        int nextIndex;

        if ("sequence".equals(getDialogueMode(entity))) {
            nextIndex = (lastIndex + 1) % lines.size();
        } else {
            // Random mode: avoid repeating the same line twice in a row
            nextIndex = DIALOGUE_RANDOM.nextInt(lines.size());
            if (nextIndex == lastIndex) {
                nextIndex = (nextIndex + 1 + DIALOGUE_RANDOM.nextInt(lines.size() - 1)) % lines.size();
            }
        }

        DIALOGUE_CURSORS.put(cursorKey, nextIndex);
        return lines.get(nextIndex);
    }

    public static String getDialogue(Entity entity) {
        return getNextDialogue(entity, null);
    }

    public static int addDialogue(Entity entity, String dialogue) {
        String cleaned = NpcSkinLibrary.stripQuotes(dialogue);
        List<String> lines = getDialogues(entity);
        lines.add(cleaned);
        saveDialogues(entity, lines);
        return lines.size();
    }

    public static void setDialogue(Entity entity, String dialogue) {
        String cleaned = NpcSkinLibrary.stripQuotes(dialogue);
        List<String> lines = new ArrayList<>();
        if (!cleaned.isEmpty()) {
            lines.add(cleaned);
        }
        saveDialogues(entity, lines);
    }

    public static Optional<String> removeDialogueAt(Entity entity, int oneBasedIndex) {
        List<String> lines = getDialogues(entity);
        int idx = oneBasedIndex - 1;
        if (idx < 0 || idx >= lines.size()) {
            return Optional.empty();
        }
        String removed = lines.remove(idx);
        saveDialogues(entity, lines);
        return Optional.of(removed);
    }

    public static void clearDialogues(Entity entity) {
        saveDialogues(entity, List.of());
    }

    public static List<NpcAction> getActions(Entity entity) {
        CompoundTag data = getNpcTag(entity);
        ListTag list = data.getListOrEmpty(KEY_ACTIONS);
        List<NpcAction> actions = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompoundOrEmpty(i);
            String label = tag.getStringOr(KEY_ACTION_LABEL, "");
            String type = tag.getStringOr(KEY_ACTION_TYPE, "");
            String value = tag.getStringOr(KEY_ACTION_VALUE, "");
            if (!label.isEmpty() && !type.isEmpty() && !value.isEmpty()) {
                actions.add(new NpcAction(label, type, value));
            }
        }
        return actions;
    }

    public static int addAction(Entity entity, String label, String type, String value) {
        String cleanLabel = NpcSkinLibrary.stripQuotes(label);
        String cleanType = type.trim().toLowerCase(Locale.ROOT);
        String cleanValue = NpcSkinLibrary.stripQuotes(value);
        List<NpcAction> actions = getActions(entity);
        actions.add(new NpcAction(cleanLabel, cleanType, cleanValue));
        saveActions(entity, actions);
        return actions.size();
    }

    public static Optional<NpcAction> removeActionAt(Entity entity, int oneBasedIndex) {
        List<NpcAction> actions = getActions(entity);
        int idx = oneBasedIndex - 1;
        if (idx < 0 || idx >= actions.size()) {
            return Optional.empty();
        }
        NpcAction removed = actions.remove(idx);
        saveActions(entity, actions);
        return Optional.of(removed);
    }

    public static void clearActions(Entity entity) {
        saveActions(entity, List.of());
    }

    private static void saveActions(Entity entity, List<NpcAction> actions) {
        CompoundTag data = getOrCreateNpcTag(entity);
        ListTag list = new ListTag();
        for (NpcAction action : actions) {
            CompoundTag tag = new CompoundTag();
            tag.putString(KEY_ACTION_LABEL, action.label());
            tag.putString(KEY_ACTION_TYPE, action.type());
            tag.putString(KEY_ACTION_VALUE, action.value());
            list.add(tag);
        }
        data.put(KEY_ACTIONS, list);
        saveNpcTag(entity, data);
    }

    private static void saveDialogues(Entity entity, List<String> lines) {
        CompoundTag data = getOrCreateNpcTag(entity);
        ListTag list = new ListTag();
        for (String line : lines) {
            list.add(StringTag.valueOf(line));
        }
        data.put(KEY_DIALOGUES, list);
        data.remove(KEY_DIALOGUE);
        saveNpcTag(entity, data);
    }

    public static Optional<Interaction> spawnNpc(
        ServerLevel level,
        Vec3 pos,
        float yRot,
        float xRot,
        String displayName,
        @Nullable String skinUsername
    ) {
        //? if >=26.2 {
        /*Interaction anchor = net.minecraft.world.entity.EntityTypes.INTERACTION.create(level, EntitySpawnReason.COMMAND);*/
        //?} else {
        Interaction anchor = EntityType.INTERACTION.create(level, EntitySpawnReason.COMMAND);
        //?}
        if (anchor == null) {
            LOGGER.warn("Failed to create Interaction anchor for NPC '{}' at {}", displayName, pos);
            return Optional.empty();
        }

        // Configure player-sized hitbox (0.6 x 1.8) and response=true via vanilla NBT load
        //? if >=1.21.6 {
        /*CompoundTag anchorNbt = new CompoundTag();
        anchorNbt.putFloat("width", 0.6F);
        anchorNbt.putFloat("height", 1.8F);
        anchorNbt.putBoolean("response", true);
        anchor.load(net.minecraft.world.level.storage.TagValueInput.create(
            net.minecraft.util.ProblemReporter.DISCARDING,
            level.registryAccess(),
            anchorNbt
        ));*/
        //?} else {
        CompoundTag anchorNbt = anchor.saveWithoutId(new CompoundTag());
        anchorNbt.putFloat("width", 0.6F);
        anchorNbt.putFloat("height", 1.8F);
        anchorNbt.putBoolean("response", true);
        anchor.load(anchorNbt);
        //?}

        anchor.setPos(pos.x, pos.y, pos.z);
        anchor.setYRot(yRot);
        anchor.setXRot(xRot);

        String id = makeUniqueId(level, displayName);
        anchor.addTag(NPC_ENTITY_TAG);

        CompoundTag data = new CompoundTag();
        data.putString(KEY_ID, id);
        data.putString(KEY_NAME, displayName);
        data.putString(KEY_DIALOGUE, DEFAULT_DIALOGUE);
        data.putFloat(KEY_YAW, yRot);
        data.putFloat(KEY_PITCH, xRot);
        anchor.getPersistentData().put(NBT_ROOT, data);

        // Pre-create fake player before adding to level so StartTracking immediately finds it
        getOrCreateFakePlayer(level, anchor);

        if (!level.addFreshEntity(anchor)) {
            FAKE_PLAYERS.remove(anchor.getUUID());
            LOGGER.warn("Failed to add NPC '{}' ({}) to level at {}", displayName, id, BlockPos.containing(pos));
            return Optional.empty();
        }

        LOGGER.info("Spawned player-model NPC '{}' (id={}) at {}", displayName, id, pos);
        NpcRegistry.registerOrUpdate(anchor);

        if (skinUsername != null && !skinUsername.isBlank()) {
            applySkinAsync(level, anchor, skinUsername, null);
        }

        return Optional.of(anchor);
    }

    public static void applySkinAsync(
        ServerLevel level,
        Entity anchor,
        String skinNameOrPreset,
        @Nullable Consumer<Boolean> onComplete
    ) {
        String trimmed = NpcSkinLibrary.stripQuotes(skinNameOrPreset);

        // 1. Check local config/npccraft/skins.json presets first (instant, offline-safe)
        Optional<Property> preset = NpcSkinLibrary.getPreset(trimmed);
        if (preset.isPresent()) {
            applySkinProperty(level, anchor, trimmed, preset.get());
            if (onComplete != null) {
                onComplete.accept(true);
            }
            return;
        }

        // 2. Auto-detect MineSkin URLs or raw MineSkin hex IDs
        if (NpcSkinLibrary.isMineSkinInput(trimmed)) {
            applySkinFromMineSkinAsync(level, anchor, trimmed, null, onComplete);
            return;
        }

        // 3. Fallback to Mojang username lookup
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> fetchSkinProperty(server, trimmed))
            .whenComplete((optionalProp, throwable) -> server.execute(() -> {
                if (throwable != null) {
                    LOGGER.warn("Error fetching skin for '{}': {}", trimmed, throwable.getMessage());
                    if (onComplete != null) {
                        onComplete.accept(false);
                    }
                    return;
                }
                if (optionalProp.isEmpty() || anchor.isRemoved()) {
                    if (onComplete != null) {
                        onComplete.accept(false);
                    }
                    return;
                }

                applySkinProperty(level, anchor, trimmed, optionalProp.get());
                if (onComplete != null) {
                    onComplete.accept(true);
                }
            }));
    }

    public static void applySkinFromMineSkinAsync(
        ServerLevel level,
        Entity anchor,
        String urlOrId,
        @Nullable String saveAsPreset,
        @Nullable Consumer<Boolean> onComplete
    ) {
        MinecraftServer server = level.getServer();
        String trimmed = NpcSkinLibrary.stripQuotes(urlOrId);

        CompletableFuture.supplyAsync(() -> NpcSkinLibrary.fetchFromMineSkin(trimmed))
            .whenComplete((optionalProp, throwable) -> server.execute(() -> {
                if (throwable != null) {
                    LOGGER.warn("Error fetching MineSkin '{}': {}", trimmed, throwable.getMessage());
                    if (onComplete != null) {
                        onComplete.accept(false);
                    }
                    return;
                }
                if (optionalProp.isEmpty() || anchor.isRemoved()) {
                    if (onComplete != null) {
                        onComplete.accept(false);
                    }
                    return;
                }

                Property textures = optionalProp.get();
                String label = (saveAsPreset != null && !saveAsPreset.isBlank()) ? saveAsPreset.trim() : trimmed;
                if (saveAsPreset != null && !saveAsPreset.isBlank()) {
                    NpcSkinLibrary.savePreset(saveAsPreset, textures);
                }

                applySkinProperty(level, anchor, label, textures);
                if (onComplete != null) {
                    onComplete.accept(true);
                }
            }));
    }

    private static void applySkinProperty(ServerLevel level, Entity anchor, String skinLabel, Property textures) {
        CompoundTag persistent = anchor.getPersistentData();
        CompoundTag data = persistent.getCompoundOrEmpty(NBT_ROOT);
        data.putString(KEY_SKIN_NAME, skinLabel);
        data.putString(KEY_SKIN_VALUE, textures.value());
        if (textures.hasSignature() && textures.signature() != null) {
            data.putString(KEY_SKIN_SIGNATURE, textures.signature());
        } else {
            data.remove(KEY_SKIN_SIGNATURE);
        }
        persistent.put(NBT_ROOT, data);

        refreshNpcVisuals(level, anchor);
    }

    public static void sendSpawnPackets(ServerPlayer viewer, Entity anchor) {
        if (!isPlayerNpc(anchor) || !(anchor.level() instanceof ServerLevel level)) {
            return;
        }
        ServerPlayer fakePlayer = getOrCreateFakePlayer(level, anchor);
        syncFakeTransformFromAnchor(fakePlayer, anchor);

        // 1. Add player profile (ADD_PLAYER only -> unlisted from TAB list!)
        viewer.connection.send(
            new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, fakePlayer)
        );

        // 2. Spawn the player entity visually
        viewer.connection.send(new ClientboundAddEntityPacket(
            fakePlayer.getId(),
            fakePlayer.getUUID(),
            fakePlayer.getX(),
            fakePlayer.getY(),
            fakePlayer.getZ(),
            fakePlayer.getXRot(),
            fakePlayer.getYRot(),
            //? if >=26.2 {
            /*net.minecraft.world.entity.EntityTypes.PLAYER,*/
            //?} else {
            EntityType.PLAYER,
            //?}
            0,
            Vec3.ZERO,
            fakePlayer.getYHeadRot()
        ));

        // 3. Send entity metadata (enables outer skin layers: hat, jacket, sleeves, pants, cape)
        List<SynchedEntityData.DataValue<?>> meta = fakePlayer.getEntityData().getNonDefaultValues();
        if (meta != null && !meta.isEmpty()) {
            viewer.connection.send(new ClientboundSetEntityDataPacket(fakePlayer.getId(), meta));
        }

        // 4. Send head rotation explicitly so head doesn't face south (0 deg)
        byte headYaw = (byte) Mth.floor(fakePlayer.getYHeadRot() * 256.0F / 360.0F);
        viewer.connection.send(new ClientboundRotateHeadPacket(fakePlayer, headYaw));
    }

    public static void sendDespawnPackets(ServerPlayer viewer, Entity anchor) {
        if (!isPlayerNpc(anchor)) {
            return;
        }
        ServerPlayer fakePlayer = FAKE_PLAYERS.get(anchor.getUUID());
        if (fakePlayer != null) {
            viewer.connection.send(new ClientboundRemoveEntitiesPacket(fakePlayer.getId()));
        }
        viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(getVisualUuid(anchor))));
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

    public static void moveNpc(ServerLevel level, Entity anchor, Vec3 pos, float yRot, float xRot) {
        anchor.setPos(pos.x, pos.y, pos.z);
        anchor.setYRot(yRot);
        anchor.setXRot(xRot);

        CompoundTag persistent = anchor.getPersistentData();
        CompoundTag data = persistent.getCompoundOrEmpty(NBT_ROOT);
        data.putFloat(KEY_YAW, yRot);
        data.putFloat(KEY_PITCH, xRot);
        persistent.put(NBT_ROOT, data);

        NpcRoamController.resetTarget(anchor.getUUID());
        NpcRegistry.registerOrUpdate(anchor);

        if (isPlayerNpc(anchor)) {
            ServerPlayer fakePlayer = getOrCreateFakePlayer(level, anchor);
            syncFakeTransformFromAnchor(fakePlayer, anchor);

            ClientboundEntityPositionSyncPacket posPacket = ClientboundEntityPositionSyncPacket.of(fakePlayer);
            byte headYaw = (byte) Mth.floor(yRot * 256.0F / 360.0F);
            ClientboundRotateHeadPacket headPacket = new ClientboundRotateHeadPacket(fakePlayer, headYaw);

            for (ServerPlayer viewer : level.players()) {
                viewer.connection.send(posPacket);
                viewer.connection.send(headPacket);
            }
        } else {
            anchor.setYHeadRot(yRot);
            anchor.setYBodyRot(yRot);
        }
    }

    public static void removeNpc(ServerLevel level, Entity anchor) {
        if (isPlayerNpc(anchor)) {
            for (ServerPlayer viewer : level.players()) {
                sendDespawnPackets(viewer, anchor);
            }
            FAKE_PLAYERS.remove(anchor.getUUID());
            NpcRoamController.removeState(anchor.getUUID());
        }
        NpcRegistry.unregister(anchor.getUUID());
        anchor.discard();
    }

    private static void refreshNpcVisuals(ServerLevel level, Entity anchor) {
        if (!isPlayerNpc(anchor)) {
            return;
        }
        ServerPlayer oldFake = FAKE_PLAYERS.remove(anchor.getUUID());
        for (ServerPlayer viewer : level.players()) {
            if (oldFake != null) {
                viewer.connection.send(new ClientboundRemoveEntitiesPacket(oldFake.getId()));
            }
            viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(getVisualUuid(anchor))));
        }

        // Rebuild with updated profile/skin and re-send to players in the dimension
        getOrCreateFakePlayer(level, anchor);
        for (ServerPlayer viewer : level.players()) {
            sendSpawnPackets(viewer, anchor);
        }
    }

    static ServerPlayer getOrCreateFakePlayer(ServerLevel level, Entity anchor) {
        return FAKE_PLAYERS.computeIfAbsent(anchor.getUUID(), uuid -> buildFakePlayer(level, anchor));
    }

    static CompoundTag getOrCreateNpcTag(Entity entity) {
        return entity.getPersistentData().getCompoundOrEmpty(NBT_ROOT);
    }

    static void saveNpcTag(Entity entity, CompoundTag data) {
        entity.getPersistentData().put(NBT_ROOT, data);
    }

    static void updateStoredRotation(Entity anchor, float yRot, float xRot) {
        CompoundTag data = getOrCreateNpcTag(anchor);
        data.putFloat(KEY_YAW, yRot);
        data.putFloat(KEY_PITCH, xRot);
        saveNpcTag(anchor, data);
    }

    private static UUID getVisualUuid(Entity anchor) {
        return UUID.nameUUIDFromBytes(("npccraft:visual:" + anchor.getUUID()).getBytes(StandardCharsets.UTF_8));
    }

    private static ServerPlayer buildFakePlayer(ServerLevel level, Entity anchor) {
        String displayName = clampProfileName(getNpcName(anchor));
        CompoundTag data = getNpcTag(anchor);
        String skinValue = data.getStringOr(KEY_SKIN_VALUE, "");

        //? if >=1.21.9 {
        /*com.google.common.collect.LinkedHashMultimap<String, Property> props =
            com.google.common.collect.LinkedHashMultimap.create();
        if (!skinValue.isEmpty()) {
            String skinSignature = data.getStringOr(KEY_SKIN_SIGNATURE, "");
            Property prop = skinSignature.isEmpty()
                ? new Property("textures", skinValue)
                : new Property("textures", skinValue, skinSignature);
            props.put("textures", prop);
        }
        GameProfile profile = new GameProfile(
            getVisualUuid(anchor),
            displayName,
            new com.mojang.authlib.properties.PropertyMap(props)
        );*/
        //?} else {
        GameProfile profile = new GameProfile(getVisualUuid(anchor), displayName);
        if (!skinValue.isEmpty()) {
            String skinSignature = data.getStringOr(KEY_SKIN_SIGNATURE, "");
            Property prop = skinSignature.isEmpty()
                ? new Property("textures", skinValue)
                : new Property("textures", skinValue, skinSignature);
            profile.getProperties().put("textures", prop);
        }
        //?}

        ServerPlayer fakePlayer = new ServerPlayer(level.getServer(), level, profile, FULL_SKIN_CLIENT_INFO);
        // Attach a dummy connection so ClientboundPlayerInfoUpdatePacket can safely read latency()
        fakePlayer.connection = new ServerGamePacketListenerImpl(
            level.getServer(),
            new Connection(PacketFlow.SERVERBOUND),
            fakePlayer,
            CommonListenerCookie.createInitial(profile, false)
        );
        syncFakeTransformFromAnchor(fakePlayer, anchor);
        return fakePlayer;
    }

    private static void syncFakeTransformFromAnchor(ServerPlayer fakePlayer, Entity anchor) {
        CompoundTag data = getNpcTag(anchor);
        float yRot = data.getFloatOr(KEY_YAW, anchor.getYRot());
        float xRot = data.getFloatOr(KEY_PITCH, anchor.getXRot());
        fakePlayer.setPos(anchor.getX(), anchor.getY(), anchor.getZ());
        fakePlayer.setYRot(yRot);
        fakePlayer.setXRot(xRot);
        fakePlayer.setYHeadRot(yRot);
        fakePlayer.setYBodyRot(yRot);
    }

    private static Optional<Property> fetchSkinProperty(MinecraftServer server, String username) {
        //? if >=1.21.9 {
        /*var cached = server.services().nameToIdCache().get(username);
        if (cached.isEmpty()) {
            LOGGER.warn("Could not resolve Minecraft username '{}' for NPC skin", username);
            return Optional.empty();
        }

        ProfileResult result = server.services().sessionService().fetchProfile(cached.get().id(), true);
        if (result == null) {
            LOGGER.warn("Mojang session service returned no profile for '{}'", username);
            return Optional.empty();
        }

        Property textures = server.services().sessionService().getPackedTextures(result.profile());
        if (textures == null) {
            LOGGER.warn("No texture property found for Minecraft username '{}'", username);
            return Optional.empty();
        }
        return Optional.of(textures);*/
        //?} else {
        var profileCache = server.getProfileCache();
        if (profileCache == null) {
            return Optional.empty();
        }
        Optional<GameProfile> cached = profileCache.get(username);
        if (cached.isEmpty()) {
            LOGGER.warn("Could not resolve Minecraft username '{}' for NPC skin", username);
            return Optional.empty();
        }

        ProfileResult result = server.getSessionService().fetchProfile(cached.get().getId(), true);
        if (result == null) {
            LOGGER.warn("Mojang session service returned no profile for '{}'", username);
            return Optional.empty();
        }

        Property textures = server.getSessionService().getPackedTextures(result.profile());
        if (textures == null) {
            LOGGER.warn("No texture property found for Minecraft username '{}'", username);
            return Optional.empty();
        }
        return Optional.of(textures);
        //?}
    }

    private static String clampProfileName(String name) {
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return "NPC";
        }
        return trimmed.length() > 16 ? trimmed.substring(0, 16) : trimmed;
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
