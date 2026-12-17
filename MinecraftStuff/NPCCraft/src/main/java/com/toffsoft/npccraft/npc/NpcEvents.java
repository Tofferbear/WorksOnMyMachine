package com.toffsoft.npccraft.npc;

import java.net.URI;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
//? if >=1.21.6 {
/*import net.minecraftforge.eventbus.api.listener.SubscribeEvent;*/
//?} else {
import net.minecraftforge.eventbus.api.SubscribeEvent;
//?}

public final class NpcEvents {

    @SubscribeEvent
    public void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && NpcManager.isNpc(event.getEntity())) {
            NpcRegistry.applyPendingUpdatesIfAny(event.getEntity());
        }
    }

    @SubscribeEvent
    public void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && NpcManager.isPlayerNpc(event.getTarget())) {
            NpcRegistry.applyPendingUpdatesIfAny(event.getTarget());
            NpcManager.sendSpawnPackets(viewer, event.getTarget());
        }
    }

    @SubscribeEvent
    public void onStopTracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && NpcManager.isPlayerNpc(event.getTarget())) {
            NpcManager.sendDespawnPackets(viewer, event.getTarget());
        }
    }

    //? if >=26.1 {
    /*@SubscribeEvent
    public boolean onEntityInteract(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }
        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return false;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        sendNpcInteraction(event.getEntity(), target);
        return true;
    }*/
    //?} else if >=1.21.6 {
    /*@SubscribeEvent
    public boolean onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }
        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return false;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        sendNpcInteraction(event.getEntity(), target);
        return true;
    }*/
    //?} else {
    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        sendNpcInteraction(event.getEntity(), target);
    }
    //?}

    private static void sendNpcInteraction(Player player, Entity target) {
        String npcName = NpcManager.getNpcName(target);
        String npcId = NpcManager.getNpcId(target);
        String dialogue = NpcManager.getNextDialogue(target, player.getUUID());

        Component message = Component.literal("[" + npcName + "] ")
            .withStyle(ChatFormatting.GOLD)
            .append(Component.literal(dialogue).withStyle(ChatFormatting.WHITE));
        sendChat(player, message);

        List<NpcManager.NpcAction> actions = NpcManager.getActions(target);
        if (!actions.isEmpty()) {
            MutableComponent buttonBar = Component.literal("  ");
            for (int i = 0; i < actions.size(); i++) {
                if (i > 0) {
                    buttonBar.append(Component.literal("  "));
                }
                NpcManager.NpcAction action = actions.get(i);
                int oneBased = i + 1;
                buttonBar.append(buildActionButton(npcId, oneBased, action));
            }
            sendChat(player, buttonBar);
        }

        NpcQuestManager.sendQuestUi(player, target);
    }

    private static MutableComponent buildActionButton(String npcId, int index, NpcManager.NpcAction action) {
        if ("url".equalsIgnoreCase(action.type())) {
            try {
                URI uri = URI.create(action.value());
                return Component.literal("[" + action.label() + "]")
                    .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(uri))
                        .withHoverEvent(new HoverEvent.ShowText(
                            Component.literal("Open link: " + action.value()).withStyle(ChatFormatting.GRAY)
                        ))
                    );
            } catch (IllegalArgumentException ignored) {
                // Fall through to plain button if URL is malformed
            }
        }

        String clickCmd = "/npc click " + npcId + " " + index;
        String hoverText = "cmd".equalsIgnoreCase(action.type())
            ? "Click to accept / trigger"
            : "Click to ask";

        return Component.literal("[" + action.label() + "]")
            .withStyle(Style.EMPTY
                .withColor(ChatFormatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(clickCmd))
                .withHoverEvent(new HoverEvent.ShowText(
                    Component.literal(hoverText).withStyle(ChatFormatting.GRAY)
                ))
            );
    }

    public static void sendChat(Player player, Component message) {
        //? if >=26.1 {
        /*player.sendSystemMessage(message);*/
        //?} else {
        player.displayClientMessage(message, false);
        //?}
    }

    //? if >=1.21.9 {
    /*@SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent.Post event) {
        if (event.level() instanceof ServerLevel serverLevel) {
            NpcRoamController.tickLevel(serverLevel);
        }
    }*/
    //?} else if >=1.21.6 {
    /*@SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent.Post event) {
        if (event.level instanceof ServerLevel serverLevel) {
            NpcRoamController.tickLevel(serverLevel);
        }
    }*/
    //?} else {
    @SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel serverLevel) {
            NpcRoamController.tickLevel(serverLevel);
        }
    }
    //?}

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        NpcManager.clearCache();
    }
}
