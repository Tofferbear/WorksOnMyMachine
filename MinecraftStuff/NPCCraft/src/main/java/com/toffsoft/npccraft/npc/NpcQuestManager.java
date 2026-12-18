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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * Built-in server-side fetch quest system for NPCCraft (no datapacks required).
 *
 * Quest definitions are stored directly on each NPC's persistent NBT under {@code quest},
 * while per-player quest progress/completions are persisted in {@code config/npccraft/quests.json}.
 */
public final class NpcQuestManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type PROGRESS_MAP_TYPE =
        new TypeToken<Map<String, Map<String, PlayerQuestState>>>() {}.getType();

    private static final String KEY_QUEST = "quest";
    private static final String KEY_TITLE = "title";
    private static final String KEY_NEED_ITEM = "need_item";
    private static final String KEY_NEED_COUNT = "need_count";
    private static final String KEY_REWARD_ITEM = "reward_item";
    private static final String KEY_REWARD_COUNT = "reward_count";
    private static final String KEY_REPEATABLE = "repeatable";
    private static final String KEY_PROMPT = "prompt";
    private static final String KEY_COMPLETE_MSG = "complete_msg";

    private static final String STATUS_ACCEPTED = "ACCEPTED";
    private static final String STATUS_COMPLETED = "COMPLETED";

    // playerUuid -> (npcUuid -> PlayerQuestState)
    private static final Map<String, Map<String, PlayerQuestState>> PROGRESS = new ConcurrentHashMap<>();

    public record QuestDef(
        String title,
        String needItemId,
        int needCount,
        String rewardItemId,
        int rewardCount,
        boolean repeatable,
        String prompt,
        String completeMsg
    ) {}

    public static final class PlayerQuestState {
        public String status;
        public int completions;

        public PlayerQuestState() {}

        public PlayerQuestState(String status, int completions) {
            this.status = status;
            this.completions = completions;
        }
    }

    private NpcQuestManager() {}

    public static Path getConfigFile() {
        return FMLPaths.CONFIGDIR.get().resolve("npccraft").resolve("quests.json");
    }

    public static synchronized int load() {
        Path file = getConfigFile();
        PROGRESS.clear();

        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                    writer.write("{}\n");
                }
                return 0;
            }

            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Map<String, Map<String, PlayerQuestState>> loaded = GSON.fromJson(reader, PROGRESS_MAP_TYPE);
                if (loaded != null) {
                    for (Map.Entry<String, Map<String, PlayerQuestState>> entry : loaded.entrySet()) {
                        if (entry.getKey() != null && entry.getValue() != null) {
                            PROGRESS.put(entry.getKey(), new ConcurrentHashMap<>(entry.getValue()));
                        }
                    }
                }
            }
            LOGGER.info("Loaded NPCCraft quest progress for {} player(s) from {}", PROGRESS.size(), file);
            return PROGRESS.size();
        } catch (Exception e) {
            LOGGER.error("Failed to load NPCCraft quests from {}: {}", file, e.getMessage(), e);
            return 0;
        }
    }

    public static Optional<QuestDef> getQuest(Entity npc) {
        CompoundTag data = NpcManager.getOrCreateNpcTag(npc);
        CompoundTag q = data.getCompoundOrEmpty(KEY_QUEST);
        String title = q.getStringOr(KEY_TITLE, "");
        String needItem = q.getStringOr(KEY_NEED_ITEM, "");
        int needCount = q.getIntOr(KEY_NEED_COUNT, 0);
        String rewardItem = q.getStringOr(KEY_REWARD_ITEM, "");
        int rewardCount = q.getIntOr(KEY_REWARD_COUNT, 0);
        if (title.isEmpty() || needItem.isEmpty() || needCount <= 0 || rewardItem.isEmpty() || rewardCount <= 0) {
            return Optional.empty();
        }
        boolean repeatable = q.getBooleanOr(KEY_REPEATABLE, false);
        String prompt = q.getStringOr(KEY_PROMPT, "");
        String completeMsg = q.getStringOr(KEY_COMPLETE_MSG, "");
        return Optional.of(new QuestDef(title, needItem, needCount, rewardItem, rewardCount, repeatable, prompt, completeMsg));
    }

    public static void setQuest(Entity npc, QuestDef quest) {
        CompoundTag data = NpcManager.getOrCreateNpcTag(npc);
        CompoundTag q = new CompoundTag();
        q.putString(KEY_TITLE, quest.title());
        q.putString(KEY_NEED_ITEM, quest.needItemId());
        q.putInt(KEY_NEED_COUNT, quest.needCount());
        q.putString(KEY_REWARD_ITEM, quest.rewardItemId());
        q.putInt(KEY_REWARD_COUNT, quest.rewardCount());
        q.putBoolean(KEY_REPEATABLE, quest.repeatable());
        if (!quest.prompt().isEmpty()) {
            q.putString(KEY_PROMPT, quest.prompt());
        }
        if (!quest.completeMsg().isEmpty()) {
            q.putString(KEY_COMPLETE_MSG, quest.completeMsg());
        }
        data.put(KEY_QUEST, q);
        NpcManager.saveNpcTag(npc, data);
    }

    public static boolean setPrompt(Entity npc, String prompt) {
        Optional<QuestDef> existing = getQuest(npc);
        if (existing.isEmpty()) {
            return false;
        }
        QuestDef q = existing.get();
        setQuest(npc, new QuestDef(
            q.title(), q.needItemId(), q.needCount(), q.rewardItemId(), q.rewardCount(),
            q.repeatable(), NpcSkinLibrary.stripQuotes(prompt), q.completeMsg()
        ));
        return true;
    }

    public static boolean setCompleteMessage(Entity npc, String completeMsg) {
        Optional<QuestDef> existing = getQuest(npc);
        if (existing.isEmpty()) {
            return false;
        }
        QuestDef q = existing.get();
        setQuest(npc, new QuestDef(
            q.title(), q.needItemId(), q.needCount(), q.rewardItemId(), q.rewardCount(),
            q.repeatable(), q.prompt(), NpcSkinLibrary.stripQuotes(completeMsg)
        ));
        return true;
    }

    public static void clearQuest(Entity npc) {
        CompoundTag data = NpcManager.getOrCreateNpcTag(npc);
        data.remove(KEY_QUEST);
        NpcManager.saveNpcTag(npc, data);
    }

    public static boolean isItemTag(String rawId) {
        String cleaned = NpcSkinLibrary.stripQuotes(rawId).toLowerCase(Locale.ROOT);
        return cleaned.startsWith("#") || cleaned.startsWith("tag:");
    }

    public static Optional<TagKey<Item>> resolveItemTag(String rawId) {
        String cleaned = NpcSkinLibrary.stripQuotes(rawId).toLowerCase(Locale.ROOT);
        String body;
        if (cleaned.startsWith("#")) {
            body = cleaned.substring(1);
        } else if (cleaned.startsWith("tag:")) {
            body = cleaned.substring(4);
        } else {
            return Optional.empty();
        }
        String normalized = body.contains(":") ? body : "minecraft:" + body;
        //? if >=1.21.11 {
        /*var id = net.minecraft.resources.Identifier.tryParse(normalized);*/
        //?} else {
        var id = net.minecraft.resources.ResourceLocation.tryParse(normalized);
        //?}
        if (id == null) {
            return Optional.empty();
        }
        TagKey<Item> tag = TagKey.create(Registries.ITEM, id);
        // Verify at least one item belongs to this tag so typos are caught on /npc quest set
        if (BuiltInRegistries.ITEM.get(tag).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(tag);
    }

    public static boolean isValidRequirement(String rawId) {
        return isItemTag(rawId) ? resolveItemTag(rawId).isPresent() : resolveItem(rawId).isPresent();
    }

    public static String normalizeRequirementId(String rawId) {
        String cleaned = NpcSkinLibrary.stripQuotes(rawId).toLowerCase(Locale.ROOT);
        if (cleaned.startsWith("#")) {
            String body = cleaned.substring(1);
            return "#" + (body.contains(":") ? body : "minecraft:" + body);
        }
        if (cleaned.startsWith("tag:")) {
            String body = cleaned.substring(4);
            return "#" + (body.contains(":") ? body : "minecraft:" + body);
        }
        return normalizeItemId(cleaned);
    }

    public static Optional<Item> resolveItem(String rawId) {
        String normalized = normalizeItemId(rawId);
        //? if >=1.21.11 {
        /*var id = net.minecraft.resources.Identifier.tryParse(normalized);
        if (id == null) {
            return Optional.empty();
        }
        Optional<Holder.Reference<Item>> holder = BuiltInRegistries.ITEM.get(id);*/
        //?} else {
        var id = net.minecraft.resources.ResourceLocation.tryParse(normalized);
        if (id == null) {
            return Optional.empty();
        }
        Optional<Holder.Reference<Item>> holder = BuiltInRegistries.ITEM.get(id);
        //?}
        if (holder.isEmpty() || holder.get().value() == Items.AIR) {
            return Optional.empty();
        }
        return Optional.of(holder.get().value());
    }

    public static String normalizeItemId(String rawId) {
        String cleaned = NpcSkinLibrary.stripQuotes(rawId).toLowerCase(Locale.ROOT);
        return cleaned.contains(":") ? cleaned : "minecraft:" + cleaned;
    }

    public static String getItemDisplayName(String itemId) {
        if (isItemTag(itemId)) {
            String body = itemId.startsWith("#") ? itemId.substring(1) : itemId.substring(4);
            int colon = body.indexOf(':');
            String path = colon >= 0 ? body.substring(colon + 1) : body;
            String[] parts = path.replace('/', ' ').split("_");
            StringBuilder pretty = new StringBuilder();
            for (String p : parts) {
                if (p.isEmpty()) {
                    continue;
                }
                if (pretty.length() > 0) {
                    pretty.append(' ');
                }
                pretty.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
            }
            return pretty + " (any)";
        }
        return resolveItem(itemId)
            .map(item -> new ItemStack(item).getHoverName().getString())
            .orElse(itemId);
    }

    /**
     * Sends quest status, progress, or clickable Accept/Complete buttons when a player interacts with an NPC.
     */
    public static void sendQuestUi(Player player, Entity npc) {
        Optional<QuestDef> questOpt = getQuest(npc);
        if (questOpt.isEmpty()) {
            return;
        }

        QuestDef quest = questOpt.get();
        String npcId = NpcManager.getNpcId(npc);
        PlayerQuestState state = getPlayerState(player.getUUID(), npc.getUUID());
        String needName = getItemDisplayName(quest.needItemId());
        String rewardName = getItemDisplayName(quest.rewardItemId());

        // Case 1: Completed one-time quest
        if (state != null && STATUS_COMPLETED.equals(state.status) && !quest.repeatable()) {
            NpcEvents.sendChat(
                player,
                Component.literal("  ✓ Quest '" + quest.title() + "' completed.").withStyle(ChatFormatting.DARK_GRAY)
            );
            return;
        }

        // Case 2: In progress (accepted)
        if (state != null && STATUS_ACCEPTED.equals(state.status)) {
            int have = countMatching(player.getInventory(), quest.needItemId());

            if (have >= quest.needCount()) {
                MutableComponent btn = Component.literal("  [Complete Quest: Turn in " + quest.needCount() + "x " + needName + "]")
                    .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.GOLD)
                        .withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/npc questclick " + npcId + " complete"))
                        .withHoverEvent(new HoverEvent.ShowText(
                            Component.literal("Reward: " + quest.rewardCount() + "x " + rewardName).withStyle(ChatFormatting.GREEN)
                        ))
                    );
                NpcEvents.sendChat(player, btn);
            } else {
                NpcEvents.sendChat(
                    player,
                    Component.literal("  [Quest: " + quest.title() + "] ")
                        .withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal("Progress: " + have + "/" + quest.needCount() + " " + needName + ".")
                            .withStyle(ChatFormatting.GRAY))
                );
            }
            return;
        }

        // Case 3: Available to accept
        String pitch = !quest.prompt().isEmpty()
            ? quest.prompt()
            : "Bring me " + quest.needCount() + "x " + needName + " for " + quest.rewardCount() + "x " + rewardName + ".";

        NpcEvents.sendChat(
            player,
            Component.literal("  [Quest: " + quest.title() + "] ")
                .withStyle(ChatFormatting.GOLD)
                .append(Component.literal(pitch).withStyle(ChatFormatting.WHITE))
        );

        MutableComponent acceptBtn = Component.literal("  [Accept Quest]")
            .withStyle(Style.EMPTY
                .withColor(ChatFormatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand("/npc questclick " + npcId + " accept"))
                .withHoverEvent(new HoverEvent.ShowText(
                    Component.literal("Bring " + quest.needCount() + "x " + needName + " -> Reward: " + quest.rewardCount() + "x " + rewardName)
                        .withStyle(ChatFormatting.GRAY)
                ))
            );
        NpcEvents.sendChat(player, acceptBtn);
    }

    public static void handleAccept(ServerPlayer player, Entity npc) {
        Optional<QuestDef> questOpt = getQuest(npc);
        if (questOpt.isEmpty()) {
            return;
        }
        QuestDef quest = questOpt.get();
        PlayerQuestState existing = getPlayerState(player.getUUID(), npc.getUUID());
        if (existing != null && STATUS_COMPLETED.equals(existing.status) && !quest.repeatable()) {
            NpcEvents.sendChat(player, Component.literal("You have already completed '" + quest.title() + "'.").withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (existing != null && STATUS_ACCEPTED.equals(existing.status)) {
            NpcEvents.sendChat(player, Component.literal("You have already accepted '" + quest.title() + "'.").withStyle(ChatFormatting.YELLOW));
            return;
        }

        int priorCompletions = existing != null ? existing.completions : 0;
        setPlayerState(player.getUUID(), npc.getUUID(), new PlayerQuestState(STATUS_ACCEPTED, priorCompletions));

        String needName = getItemDisplayName(quest.needItemId());
        NpcEvents.sendChat(
            player,
            Component.literal("Quest accepted: '" + quest.title() + "'! ")
                .withStyle(ChatFormatting.GREEN)
                .append(Component.literal("Bring " + quest.needCount() + "x " + needName + " back to " + NpcManager.getNpcName(npc) + ".")
                    .withStyle(ChatFormatting.WHITE))
        );
    }

    public static void handleComplete(ServerPlayer player, Entity npc) {
        Optional<QuestDef> questOpt = getQuest(npc);
        if (questOpt.isEmpty()) {
            return;
        }
        QuestDef quest = questOpt.get();
        PlayerQuestState existing = getPlayerState(player.getUUID(), npc.getUUID());
        if (existing == null || !STATUS_ACCEPTED.equals(existing.status)) {
            NpcEvents.sendChat(player, Component.literal("Accept the quest first!").withStyle(ChatFormatting.YELLOW));
            return;
        }

        Optional<Item> rewardItemOpt = resolveItem(quest.rewardItemId());
        if (!isValidRequirement(quest.needItemId()) || rewardItemOpt.isEmpty()) {
            NpcEvents.sendChat(player, Component.literal("Quest item configuration is invalid.").withStyle(ChatFormatting.RED));
            return;
        }

        int have = countMatching(player.getInventory(), quest.needItemId());
        if (have < quest.needCount()) {
            String needName = getItemDisplayName(quest.needItemId());
            NpcEvents.sendChat(
                player,
                Component.literal("You need " + quest.needCount() + "x " + needName + " (you have " + have + ").")
                    .withStyle(ChatFormatting.RED)
            );
            return;
        }

        // Take required items (supports both exact items and #tags like #minecraft:wool)
        removeMatching(player.getInventory(), quest.needItemId(), quest.needCount());

        // Grant reward items (splitting by maxStackSize and dropping overflow at player's feet)
        Item rewardItem = rewardItemOpt.get();
        giveItem(player, rewardItem, quest.rewardCount());

        // Mark completed and persist
        setPlayerState(player.getUUID(), npc.getUUID(), new PlayerQuestState(STATUS_COMPLETED, existing.completions + 1));

        // Celebratory feedback
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8F, 1.0F);
        String npcName = NpcManager.getNpcName(npc);
        String thanks = !quest.completeMsg().isEmpty()
            ? quest.completeMsg()
            : "Thank you! Here is your reward.";
        String rewardName = getItemDisplayName(quest.rewardItemId());

        NpcEvents.sendChat(
            player,
            Component.literal("[" + npcName + "] ")
                .withStyle(ChatFormatting.GOLD)
                .append(Component.literal(thanks).withStyle(ChatFormatting.WHITE))
        );
        NpcEvents.sendChat(
            player,
            Component.literal("  ✓ Quest '" + quest.title() + "' completed! Received " + quest.rewardCount() + "x " + rewardName + ".")
                .withStyle(ChatFormatting.GREEN)
        );
    }

    private static int countMatching(Inventory inv, String requirementId) {
        if (isItemTag(requirementId)) {
            Optional<TagKey<Item>> tagOpt = resolveItemTag(requirementId);
            if (tagOpt.isEmpty()) {
                return 0;
            }
            TagKey<Item> tag = tagOpt.get();
            int total = 0;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (!stack.isEmpty() && stack.is(tag)) {
                    total += stack.getCount();
                }
            }
            return total;
        }
        return resolveItem(requirementId).map(item -> countItem(inv, item)).orElse(0);
    }

    private static void removeMatching(Inventory inv, String requirementId, int amount) {
        if (isItemTag(requirementId)) {
            Optional<TagKey<Item>> tagOpt = resolveItemTag(requirementId);
            if (tagOpt.isEmpty()) {
                return;
            }
            TagKey<Item> tag = tagOpt.get();
            int remaining = amount;
            for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
                ItemStack stack = inv.getItem(i);
                if (!stack.isEmpty() && stack.is(tag)) {
                    int take = Math.min(remaining, stack.getCount());
                    stack.shrink(take);
                    remaining -= take;
                }
            }
            inv.setChanged();
            return;
        }
        resolveItem(requirementId).ifPresent(item -> removeItem(inv, item, amount));
    }

    private static int countItem(Inventory inv, Item target) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(target)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static void removeItem(Inventory inv, Item target, int amount) {
        int remaining = amount;
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(target)) {
                int take = Math.min(remaining, stack.getCount());
                stack.shrink(take);
                remaining -= take;
            }
        }
        inv.setChanged();
    }

    private static void giveItem(ServerPlayer player, Item item, int count) {
        int remaining = count;
        int maxStack = Math.max(1, item.getDefaultMaxStackSize());
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            ItemStack stack = new ItemStack(item, batch);
            if (!player.getInventory().add(stack) && !stack.isEmpty()) {
                ItemEntity dropped = new ItemEntity(
                    player.level(),
                    player.getX(),
                    player.getY() + 0.5,
                    player.getZ(),
                    stack
                );
                player.level().addFreshEntity(dropped);
            }
            remaining -= batch;
        }
    }

    private static PlayerQuestState getPlayerState(UUID playerUuid, UUID npcUuid) {
        Map<String, PlayerQuestState> byNpc = PROGRESS.get(playerUuid.toString());
        return byNpc != null ? byNpc.get(npcUuid.toString()) : null;
    }

    private static synchronized void setPlayerState(UUID playerUuid, UUID npcUuid, PlayerQuestState state) {
        PROGRESS.computeIfAbsent(playerUuid.toString(), k -> new ConcurrentHashMap<>())
            .put(npcUuid.toString(), state);
        saveToDisk();
    }

    private static synchronized void saveToDisk() {
        Path file = getConfigFile();
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(PROGRESS, writer);
                writer.write('\n');
            }
        } catch (IOException e) {
            LOGGER.error("Failed to save NPCCraft quests to {}: {}", file, e.getMessage(), e);
        }
    }
}
