package com.toffsoft.npccraft.npc;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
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
        if (event.getLevel().isClientSide()) {
            return false;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }

        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return false;
        }

        event.setCancellationResult(InteractionResult.SUCCESS);

        Player player = event.getEntity();
        String npcName = NpcManager.getNpcName(target);
        String dialogue = NpcManager.getNextDialogue(target, player.getUUID());

        Component message = Component.literal("[" + npcName + "] ")
            .withStyle(ChatFormatting.GOLD)
            .append(Component.literal(dialogue).withStyle(ChatFormatting.WHITE));
        player.sendSystemMessage(message);
        return true;
    }*/
    //?} else if >=1.21.6 {
    /*@SubscribeEvent
    public boolean onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) {
            return false;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return false;
        }

        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return false;
        }

        event.setCancellationResult(InteractionResult.SUCCESS);

        Player player = event.getEntity();
        String npcName = NpcManager.getNpcName(target);
        String dialogue = NpcManager.getNextDialogue(target, player.getUUID());

        Component message = Component.literal("[" + npcName + "] ")
            .withStyle(ChatFormatting.GOLD)
            .append(Component.literal(dialogue).withStyle(ChatFormatting.WHITE));
        player.displayClientMessage(message, false);
        return true;
    }*/
    //?} else {
    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        Entity target = event.getTarget();
        if (!NpcManager.isNpc(target)) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);

        Player player = event.getEntity();
        String npcName = NpcManager.getNpcName(target);
        String dialogue = NpcManager.getNextDialogue(target, player.getUUID());

        Component message = Component.literal("[" + npcName + "] ")
            .withStyle(ChatFormatting.GOLD)
            .append(Component.literal(dialogue).withStyle(ChatFormatting.WHITE));
        player.displayClientMessage(message, false);
    }
    //?}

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
