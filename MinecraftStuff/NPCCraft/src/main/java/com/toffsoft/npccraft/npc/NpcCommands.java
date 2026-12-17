package com.toffsoft.npccraft.npc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
//? if >=1.21.6 {
/*import net.minecraftforge.eventbus.api.listener.SubscribeEvent;*/
//?} else {
import net.minecraftforge.eventbus.api.SubscribeEvent;
//?}

public final class NpcCommands {

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(
            Commands.literal("npc")
                //? if >=1.21.11 {
                /*.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))*/
                //?} else {
                .requires(source -> source.hasPermission(2))
                //?}
                .then(Commands.literal("spawn")
                    .then(Commands.argument("name", StringArgumentType.string())
                        .executes(ctx -> executeSpawn(
                            ctx,
                            StringArgumentType.getString(ctx, "name"),
                            null
                        ))
                        .then(Commands.argument("skin", StringArgumentType.greedyString())
                            .executes(ctx -> executeSpawn(
                                ctx,
                                StringArgumentType.getString(ctx, "name"),
                                StringArgumentType.getString(ctx, "skin")
                            ))
                        )
                    )
                )
                .then(Commands.literal("skin")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .then(Commands.argument("skin", StringArgumentType.greedyString())
                            .executes(this::executeSkin)
                        )
                    )
                )
                .then(Commands.literal("skinurl")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .then(Commands.argument("urlOrId", StringArgumentType.string())
                            .executes(ctx -> executeSkinUrl(
                                ctx,
                                StringArgumentType.getString(ctx, "npc"),
                                StringArgumentType.getString(ctx, "urlOrId"),
                                null
                            ))
                            .then(Commands.argument("saveAsPreset", StringArgumentType.word())
                                .executes(ctx -> executeSkinUrl(
                                    ctx,
                                    StringArgumentType.getString(ctx, "npc"),
                                    StringArgumentType.getString(ctx, "urlOrId"),
                                    StringArgumentType.getString(ctx, "saveAsPreset")
                                ))
                            )
                        )
                    )
                )
                .then(Commands.literal("skins")
                    .then(Commands.literal("list")
                        .executes(this::executeSkinsList)
                    )
                    .then(Commands.literal("reload")
                        .executes(this::executeSkinsReload)
                    )
                    .then(Commands.literal("save")
                        .then(Commands.argument("preset", StringArgumentType.word())
                            .then(Commands.argument("urlOrId", StringArgumentType.greedyString())
                                .executes(this::executeSkinsSave)
                            )
                        )
                    )
                    .then(Commands.literal("delete")
                        .then(Commands.argument("preset", StringArgumentType.word())
                            .executes(this::executeSkinsDelete)
                        )
                    )
                )
                .then(Commands.literal("list")
                    .executes(this::executeList)
                )
                .then(Commands.literal("dialogue")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .then(Commands.literal("list")
                            .executes(this::executeDialogueList)
                        )
                        .then(Commands.literal("clear")
                            .executes(this::executeDialogueClear)
                        )
                        .then(Commands.literal("add")
                            .then(Commands.argument("message", StringArgumentType.greedyString())
                                .executes(this::executeDialogueAdd)
                            )
                        )
                        .then(Commands.literal("set")
                            .then(Commands.argument("message", StringArgumentType.greedyString())
                                .executes(this::executeDialogueSet)
                            )
                        )
                        .then(Commands.literal("remove")
                            .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                .executes(this::executeDialogueRemove)
                            )
                        )
                        .then(Commands.literal("mode")
                            .then(Commands.literal("random")
                                .executes(ctx -> executeDialogueMode(ctx, "random"))
                            )
                            .then(Commands.literal("sequence")
                                .executes(ctx -> executeDialogueMode(ctx, "sequence"))
                            )
                        )
                        .then(Commands.argument("message", StringArgumentType.greedyString())
                            .executes(this::executeDialogueAdd)
                        )
                    )
                )
                .then(Commands.literal("move")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .executes(this::executeMove)
                    )
                )
                .then(Commands.literal("tp")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .executes(this::executeMove)
                    )
                )
                .then(Commands.literal("summon")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .executes(this::executeMove)
                    )
                )
                .then(Commands.literal("roam")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .then(Commands.literal("pos1")
                            .executes(ctx -> executeRoamCorner(ctx, 1))
                        )
                        .then(Commands.literal("pos2")
                            .executes(ctx -> executeRoamCorner(ctx, 2))
                        )
                        .then(Commands.literal("off")
                            .executes(this::executeRoamOff)
                        )
                        .then(Commands.literal("clear")
                            .executes(this::executeRoamOff)
                        )
                        .then(Commands.literal("radius")
                            .then(Commands.argument("blocks", IntegerArgumentType.integer(1, 64))
                                .executes(this::executeRoamRadius)
                            )
                        )
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                            .then(Commands.argument("to", BlockPosArgument.blockPos())
                                .executes(this::executeRoamCube)
                            )
                        )
                    )
                )
                .then(Commands.literal("remove")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .executes(this::executeRemove)
                    )
                )
        );

        // Shorthand command preserved from initial prototype
        dispatcher.register(
            Commands.literal("spawnnpc")
                //? if >=1.21.11 {
                /*.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))*/
                //?} else {
                .requires(source -> source.hasPermission(2))
                //?}
                .executes(ctx -> executeSpawn(ctx, "NPC", null))
                .then(Commands.argument("name", StringArgumentType.string())
                    .executes(ctx -> executeSpawn(ctx, StringArgumentType.getString(ctx, "name"), null))
                )
        );
    }

    private int executeSpawn(CommandContext<CommandSourceStack> ctx, String name, @Nullable String skinUsername) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();
        Vec2 rot = source.getRotation();

        Optional<Interaction> spawned = NpcManager.spawnNpc(level, pos, rot.y, rot.x, name, skinUsername);
        if (spawned.isEmpty()) {
            source.sendFailure(Component.literal("Failed to spawn NPC '" + name + "'."));
            return 0;
        }

        Entity npc = spawned.get();
        String id = NpcManager.getNpcId(npc);
        String skinSuffix = skinUsername != null ? " (loading skin: " + skinUsername + ")" : "";
        source.sendSuccess(
            () -> Component.literal("Spawned player NPC '" + name + "' (id: " + id + ")" + skinSuffix)
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeSkin(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        String skin = StringArgumentType.getString(ctx, "skin");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        String npcName = NpcManager.getNpcName(npc);
        boolean isLocalPreset = NpcSkinLibrary.getPreset(skin).isPresent();
        if (!isLocalPreset) {
            source.sendSuccess(
                () -> Component.literal("Fetching skin '" + skin + "' for NPC '" + npcName + "'..."),
                false
            );
        }

        NpcManager.applySkinAsync(source.getLevel(), npc, skin, success -> {
            if (success) {
                source.sendSuccess(
                    () -> Component.literal("Applied skin '" + skin + "' to NPC '" + npcName + "'.")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
            } else {
                source.sendFailure(
                    Component.literal("Could not find skin preset or Minecraft username '" + skin + "'.")
                );
            }
        });
        return 1;
    }

    private int executeSkinUrl(
        CommandContext<CommandSourceStack> ctx,
        String query,
        String urlOrId,
        @Nullable String saveAsPreset
    ) {
        CommandSourceStack source = ctx.getSource();
        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        String npcName = NpcManager.getNpcName(npc);
        source.sendSuccess(
            () -> Component.literal("Importing skin from MineSkin for NPC '" + npcName + "'..."),
            false
        );

        NpcManager.applySkinFromMineSkinAsync(source.getLevel(), npc, urlOrId, saveAsPreset, success -> {
            if (success) {
                String savedNote = (saveAsPreset != null && !saveAsPreset.isBlank())
                    ? " and saved as preset '" + saveAsPreset + "'"
                    : "";
                source.sendSuccess(
                    () -> Component.literal("Applied MineSkin texture to NPC '" + npcName + "'" + savedNote + ".")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
            } else {
                source.sendFailure(
                    Component.literal("Failed to fetch skin from MineSkin for '" + urlOrId + "'. Check server log for details.")
                );
            }
        });
        return 1;
    }

    private int executeSkinsList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<String> presets = NpcSkinLibrary.listPresets();
        if (presets.isEmpty()) {
            source.sendSuccess(
                () -> Component.literal("No saved skin presets in config/npccraft/skins.json."),
                false
            );
            return 0;
        }

        source.sendSuccess(
            () -> Component.literal("Saved skin presets (" + presets.size() + "): " + String.join(", ", presets))
                .withStyle(ChatFormatting.GOLD),
            false
        );
        return presets.size();
    }

    private int executeSkinsReload(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        int count = NpcSkinLibrary.load();
        source.sendSuccess(
            () -> Component.literal("Reloaded " + count + " skin preset(s) from config/npccraft/skins.json.")
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return count;
    }

    private int executeSkinsSave(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String preset = StringArgumentType.getString(ctx, "preset");
        String urlOrId = StringArgumentType.getString(ctx, "urlOrId");

        source.sendSuccess(
            () -> Component.literal("Importing MineSkin texture to save as preset '" + preset + "'..."),
            false
        );

        var server = source.getServer();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> NpcSkinLibrary.fetchFromMineSkin(urlOrId))
            .whenComplete((optionalProp, throwable) -> server.execute(() -> {
                if (throwable != null || optionalProp.isEmpty()) {
                    source.sendFailure(
                        Component.literal("Failed to import MineSkin texture from '" + urlOrId + "'. Check server log for details.")
                    );
                    return;
                }
                if (NpcSkinLibrary.savePreset(preset, optionalProp.get())) {
                    source.sendSuccess(
                        () -> Component.literal("Saved skin preset '" + preset + "' to config/npccraft/skins.json.")
                            .withStyle(ChatFormatting.GREEN),
                        true
                    );
                } else {
                    source.sendFailure(Component.literal("Failed to write preset '" + preset + "' to disk."));
                }
            }));
        return 1;
    }

    private int executeSkinsDelete(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String preset = StringArgumentType.getString(ctx, "preset");
        if (NpcSkinLibrary.deletePreset(preset)) {
            source.sendSuccess(
                () -> Component.literal("Deleted skin preset '" + preset + "'.").withStyle(ChatFormatting.YELLOW),
                true
            );
            return 1;
        }
        source.sendFailure(Component.literal("No skin preset named '" + preset + "'."));
        return 0;
    }

    private int executeList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        List<Entity> loadedNpcs = NpcManager.listNpcs(level);
        java.util.Set<java.util.UUID> seenUuids = new java.util.HashSet<>();

        List<String> lines = new java.util.ArrayList<>();
        for (Entity npc : loadedNpcs) {
            seenUuids.add(npc.getUUID());
            NpcRegistry.registerOrUpdate(npc);
            BlockPos pos = npc.blockPosition();
            String roamInfo = NpcRoamController.getRoamBounds(npc)
                .map(b -> " [roam: " + b.format() + "]")
                .orElse(" [stationary]");
            lines.add(String.format(
                " - %s (id: %s) @ [%d, %d, %d]%s",
                NpcManager.getNpcName(npc),
                NpcManager.getNpcId(npc),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                roamInfo
            ));
        }

        // Also include known NPCs from NpcRegistry whose chunks are currently unloaded
        //? if >=1.21.11 {
        /*String currentDim = level.dimension().identifier().toString();*/
        //?} else {
        String currentDim = level.dimension().location().toString();
        //?}
        for (NpcRegistry.NpcEntry entry : NpcRegistry.listEntries()) {
            if (seenUuids.contains(entry.getUuid())) {
                continue;
            }
            if (entry.dimension != null && !entry.dimension.equals(currentDim)) {
                continue;
            }
            String pendingInfo = "";
            if (entry.pendingRoam != null) {
                pendingInfo = entry.pendingRoam.clear
                    ? " [queued: stationary]"
                    : String.format(
                        " [queued roam: [%d, %d, %d] to [%d, %d, %d]]",
                        entry.pendingRoam.minX, entry.pendingRoam.minY, entry.pendingRoam.minZ,
                        entry.pendingRoam.maxX, entry.pendingRoam.maxY, entry.pendingRoam.maxZ
                    );
            }
            lines.add(String.format(
                " - %s (id: %s) @ [%d, %d, %d] [unloaded]%s",
                entry.name,
                entry.id,
                entry.x,
                entry.y,
                entry.z,
                pendingInfo
            ));
        }

        if (lines.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No NPCs registered in this dimension."), false);
            return 0;
        }

        source.sendSuccess(
            () -> Component.literal("NPCs (" + lines.size() + "):").withStyle(ChatFormatting.GOLD),
            false
        );
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return lines.size();
    }

    private int executeDialogueAdd(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        String message = StringArgumentType.getString(ctx, "message");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        int total = NpcManager.addDialogue(npc, message);
        source.sendSuccess(
            () -> Component.literal("Added dialogue #" + total + " for '" + NpcManager.getNpcName(npc) + "' (" + total + " total).")
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeDialogueSet(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        String message = StringArgumentType.getString(ctx, "message");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        NpcManager.setDialogue(npc, message);
        source.sendSuccess(
            () -> Component.literal("Replaced dialogue for '" + NpcManager.getNpcName(npc) + "' with 1 line.")
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeDialogueList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        String npcName = NpcManager.getNpcName(npc);
        List<String> lines = NpcManager.getDialogues(npc);
        String mode = NpcManager.getDialogueMode(npc);

        if (lines.isEmpty()) {
            source.sendSuccess(
                () -> Component.literal("'" + npcName + "' has no custom dialogue lines (using default greeting)."),
                false
            );
            return 0;
        }

        source.sendSuccess(
            () -> Component.literal("Dialogue for '" + npcName + "' (" + lines.size() + " lines, mode: " + mode + "):")
                .withStyle(ChatFormatting.GOLD),
            false
        );
        for (int i = 0; i < lines.size(); i++) {
            int num = i + 1;
            String line = lines.get(i);
            source.sendSuccess(() -> Component.literal(" " + num + ". " + line), false);
        }
        return lines.size();
    }

    private int executeDialogueRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        int index = IntegerArgumentType.getInteger(ctx, "index");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        Optional<String> removed = NpcManager.removeDialogueAt(npc, index);
        if (removed.isEmpty()) {
            source.sendFailure(Component.literal("No dialogue line #" + index + " for '" + NpcManager.getNpcName(npc) + "'."));
            return 0;
        }

        source.sendSuccess(
            () -> Component.literal("Removed dialogue #" + index + " from '" + NpcManager.getNpcName(npc) + "'.")
                .withStyle(ChatFormatting.YELLOW),
            true
        );
        return 1;
    }

    private int executeDialogueClear(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        NpcManager.clearDialogues(npc);
        source.sendSuccess(
            () -> Component.literal("Cleared all custom dialogue for '" + NpcManager.getNpcName(npc) + "'.")
                .withStyle(ChatFormatting.YELLOW),
            true
        );
        return 1;
    }

    private int executeDialogueMode(CommandContext<CommandSourceStack> ctx, String mode) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        NpcManager.setDialogueMode(npc, mode);
        source.sendSuccess(
            () -> Component.literal("Set dialogue mode for '" + NpcManager.getNpcName(npc) + "' to " + mode + ".")
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeMove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        String query = StringArgumentType.getString(ctx, "npc");
        Vec3 destPos = source.getPosition();
        Vec2 rot = source.getRotation();

        Optional<Entity> found = NpcManager.findNpc(level, query);
        if (found.isPresent()) {
            Entity npc = found.get();
            NpcManager.moveNpc(level, npc, destPos, rot.y, rot.x);
            source.sendSuccess(
                () -> Component.literal("Teleported NPC '" + NpcManager.getNpcName(npc) + "' to your position.")
                    .withStyle(ChatFormatting.GREEN),
                true
            );
            return 1;
        }

        // Fallback: NPC is in an unloaded chunk — look up in NpcRegistry and pull it in
        Optional<NpcRegistry.NpcEntry> entryOpt = NpcRegistry.findEntry(query);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.literal("No NPC matching '" + query + "'."));
            return 0;
        }

        NpcRegistry.NpcEntry entry = entryOpt.get();
        //? if >=1.21.11 {
        /*String currentDim = level.dimension().identifier().toString();*/
        //?} else {
        String currentDim = level.dimension().location().toString();
        //?}
        if (entry.dimension != null && !entry.dimension.equals(currentDim)) {
            source.sendFailure(
                Component.literal("NPC '" + entry.name + "' is in dimension " + entry.dimension + " (not " + currentDim + ").")
            );
            return 0;
        }

        // Check if already retrievable by UUID after touching the chunk, otherwise queue + force-load briefly
        Entity byUuid = level.getEntity(entry.getUuid());
        if (byUuid != null && NpcManager.isNpc(byUuid)) {
            NpcManager.moveNpc(level, byUuid, destPos, rot.y, rot.x);
            source.sendSuccess(
                () -> Component.literal("Teleported NPC '" + entry.name + "' to your position.")
                    .withStyle(ChatFormatting.GREEN),
                true
            );
            return 1;
        }

        NpcRegistry.queuePendingTeleport(level, entry.getUuid(), destPos, rot.y, rot.x);
        source.sendSuccess(
            () -> Component.literal("Summoning '" + entry.name + "' from unloaded chunk [" + entry.x + ", " + entry.y + ", " + entry.z + "]...")
                .withStyle(ChatFormatting.AQUA),
            true
        );
        return 1;
    }

    private int executeRoamCorner(CommandContext<CommandSourceStack> ctx, int cornerIndex) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        BlockPos pos = BlockPos.containing(source.getPosition());

        Optional<Entity> foundLoaded = NpcManager.findNpc(source.getLevel(), query);
        if (foundLoaded.isPresent()) {
            Entity npc = foundLoaded.get();
            NpcRegistry.registerOrUpdate(npc);
            String npcName = NpcManager.getNpcName(npc);
            String npcId = NpcManager.getNpcId(npc);

            Optional<NpcRoamController.RoamBounds> activated = (cornerIndex == 1)
                ? NpcRoamController.setCorner1(npc, pos)
                : NpcRoamController.setCorner2(npc, pos);

            if (activated.isPresent()) {
                String boundsStr = activated.get().format();
                source.sendSuccess(
                    () -> Component.literal("Set corner " + cornerIndex + " and activated roam area for '" + npcName + "': " + boundsStr)
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
            } else {
                int other = (cornerIndex == 1) ? 2 : 1;
                String posStr = String.format("[%d, %d, %d]", pos.getX(), pos.getY(), pos.getZ());
                source.sendSuccess(
                    () -> Component.literal(
                        "Set roam corner " + cornerIndex + " for '" + npcName + "' to " + posStr
                            + ". Walk to the opposite corner and run /npc roam " + npcId + " pos" + other
                    ).withStyle(ChatFormatting.AQUA),
                    false
                );
            }
            return 1;
        }

        // Fallback to persistent NpcRegistry when the NPC's chunk has unloaded
        Optional<NpcRegistry.NpcEntry> entryOpt = NpcRegistry.findEntry(query);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.literal("No NPC matching '" + query + "'."));
            return 0;
        }

        NpcRegistry.NpcEntry entry = entryOpt.get();
        Optional<NpcRoamController.RoamBounds> completed = (cornerIndex == 1)
            ? NpcRoamController.recordCorner1(entry.getUuid(), pos)
            : NpcRoamController.recordCorner2(entry.getUuid(), pos);

        if (completed.isPresent()) {
            NpcRegistry.queuePendingRoam(entry.getUuid(), completed.get());
            String boundsStr = completed.get().format();
            source.sendSuccess(
                () -> Component.literal(
                    "Set corner " + cornerIndex + " and queued roam area for '" + entry.name + "': " + boundsStr
                        + " (will activate as soon as its chunk loads)"
                ).withStyle(ChatFormatting.GREEN),
                true
            );
        } else {
            int other = (cornerIndex == 1) ? 2 : 1;
            String posStr = String.format("[%d, %d, %d]", pos.getX(), pos.getY(), pos.getZ());
            source.sendSuccess(
                () -> Component.literal(
                    "Set roam corner " + cornerIndex + " for '" + entry.name + "' to " + posStr
                        + ". Walk to the opposite corner and run /npc roam " + entry.id + " pos" + other
                ).withStyle(ChatFormatting.AQUA),
                false
            );
        }
        return 1;
    }

    private int executeRoamCube(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        BlockPos from = BlockPosArgument.getBlockPos(ctx, "from");
        BlockPos to = BlockPosArgument.getBlockPos(ctx, "to");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isPresent()) {
            Entity npc = found.get();
            NpcRoamController.setRoamArea(npc, from, to);
            String boundsStr = NpcRoamController.getRoamBounds(npc)
                .map(NpcRoamController.RoamBounds::format)
                .orElse("");
            source.sendSuccess(
                () -> Component.literal("Set roam area for '" + NpcManager.getNpcName(npc) + "' to " + boundsStr)
                    .withStyle(ChatFormatting.GREEN),
                true
            );
            return 1;
        }

        Optional<NpcRegistry.NpcEntry> entryOpt = NpcRegistry.findEntry(query);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.literal("No NPC matching '" + query + "'."));
            return 0;
        }

        NpcRegistry.NpcEntry entry = entryOpt.get();
        NpcRoamController.RoamBounds bounds = NpcRoamController.makeBounds(from, to);
        NpcRegistry.queuePendingRoam(entry.getUuid(), bounds);
        source.sendSuccess(
            () -> Component.literal("Queued roam area for '" + entry.name + "' to " + bounds.format() + " (will activate when chunk loads)")
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeRoamRadius(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");
        int radius = IntegerArgumentType.getInteger(ctx, "blocks");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        BlockPos center = npc.blockPosition();
        BlockPos from = center.offset(-radius, -2, -radius);
        BlockPos to = center.offset(radius, 2, radius);
        NpcRoamController.setRoamArea(npc, from, to);
        String boundsStr = NpcRoamController.getRoamBounds(npc)
            .map(NpcRoamController.RoamBounds::format)
            .orElse("");
        source.sendSuccess(
            () -> Component.literal("Set roam area for '" + NpcManager.getNpcName(npc) + "' (radius " + radius + "): " + boundsStr)
                .withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeRoamOff(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isPresent()) {
            Entity npc = found.get();
            NpcRoamController.clearRoamArea(npc);
            source.sendSuccess(
                () -> Component.literal("Disabled roaming for '" + NpcManager.getNpcName(npc) + "' (now stationary).")
                    .withStyle(ChatFormatting.YELLOW),
                true
            );
            return 1;
        }

        Optional<NpcRegistry.NpcEntry> entryOpt = NpcRegistry.findEntry(query);
        if (entryOpt.isEmpty()) {
            source.sendFailure(Component.literal("No NPC matching '" + query + "'."));
            return 0;
        }

        NpcRegistry.NpcEntry entry = entryOpt.get();
        NpcRegistry.queuePendingRoamClear(entry.getUuid());
        source.sendSuccess(
            () -> Component.literal("Queued roaming disable for '" + entry.name + "' (will apply when chunk loads).")
                .withStyle(ChatFormatting.YELLOW),
            true
        );
        return 1;
    }

    private int executeRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        String name = NpcManager.getNpcName(npc);
        NpcManager.removeNpc(source.getLevel(), npc);
        source.sendSuccess(
            () -> Component.literal("Removed NPC '" + name + "'.").withStyle(ChatFormatting.YELLOW),
            true
        );
        return 1;
    }
}
