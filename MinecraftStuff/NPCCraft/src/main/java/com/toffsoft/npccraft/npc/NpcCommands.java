package com.toffsoft.npccraft.npc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class NpcCommands {

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(
            Commands.literal("npc")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("spawn")
                    .then(Commands.argument("name", StringArgumentType.string())
                        .executes(ctx -> executeSpawn(
                            ctx,
                            StringArgumentType.getString(ctx, "name"),
                            null
                        ))
                        .then(Commands.argument("profession", StringArgumentType.word())
                            .executes(ctx -> executeSpawn(
                                ctx,
                                StringArgumentType.getString(ctx, "name"),
                                StringArgumentType.getString(ctx, "profession")
                            ))
                        )
                    )
                )
                .then(Commands.literal("list")
                    .executes(this::executeList)
                )
                .then(Commands.literal("dialogue")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .then(Commands.argument("message", StringArgumentType.greedyString())
                            .executes(this::executeDialogue)
                        )
                    )
                )
                .then(Commands.literal("move")
                    .then(Commands.argument("npc", StringArgumentType.string())
                        .executes(this::executeMove)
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
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> executeSpawn(ctx, "NPC", null))
                .then(Commands.argument("name", StringArgumentType.string())
                    .executes(ctx -> executeSpawn(ctx, StringArgumentType.getString(ctx, "name"), null))
                )
        );
    }

    private int executeSpawn(CommandContext<CommandSourceStack> ctx, String name, @Nullable String profession) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();
        Vec2 rot = source.getRotation();

        Optional<Villager> spawned = NpcManager.spawnNpc(level, pos, rot.y, rot.x, name, profession);
        if (spawned.isEmpty()) {
            source.sendFailure(Component.literal("Failed to spawn NPC '" + name + "'."));
            return 0;
        }

        Entity npc = spawned.get();
        String id = NpcManager.getNpcId(npc);
        source.sendSuccess(
            () -> Component.literal("Spawned NPC '" + name + "' (id: " + id + ")").withStyle(ChatFormatting.GREEN),
            true
        );
        return 1;
    }

    private int executeList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<Entity> npcs = NpcManager.listNpcs(source.getLevel());
        if (npcs.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No loaded NPCs in this dimension."), false);
            return 0;
        }

        source.sendSuccess(
            () -> Component.literal("Loaded NPCs (" + npcs.size() + "):").withStyle(ChatFormatting.GOLD),
            false
        );
        for (Entity npc : npcs) {
            BlockPos pos = npc.blockPosition();
            String line = String.format(
                " - %s (id: %s) @ [%d, %d, %d]",
                NpcManager.getNpcName(npc),
                NpcManager.getNpcId(npc),
                pos.getX(),
                pos.getY(),
                pos.getZ()
            );
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return npcs.size();
    }

    private int executeDialogue(CommandContext<CommandSourceStack> ctx) {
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
            () -> Component.literal("Updated dialogue for '" + NpcManager.getNpcName(npc) + "'."),
            true
        );
        return 1;
    }

    private int executeMove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String query = StringArgumentType.getString(ctx, "npc");

        Optional<Entity> found = NpcManager.findNpc(source.getLevel(), query);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("No loaded NPC matching '" + query + "'."));
            return 0;
        }

        Entity npc = found.get();
        Vec2 rot = source.getRotation();
        NpcManager.moveNpc(npc, source.getPosition(), rot.y, rot.x);
        source.sendSuccess(
            () -> Component.literal("Moved NPC '" + NpcManager.getNpcName(npc) + "' to your position."),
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
        NpcManager.removeNpc(npc);
        source.sendSuccess(
            () -> Component.literal("Removed NPC '" + name + "'.").withStyle(ChatFormatting.YELLOW),
            true
        );
        return 1;
    }
}
