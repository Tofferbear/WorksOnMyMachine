package com.toffsoft.npccraft;

import com.mojang.logging.LogUtils;
import com.toffsoft.npccraft.npc.NpcCommands;
import com.toffsoft.npccraft.npc.NpcEvents;
import com.toffsoft.npccraft.npc.NpcPermissions;
import com.toffsoft.npccraft.npc.NpcQuestManager;
import com.toffsoft.npccraft.npc.NpcRegistry;
import com.toffsoft.npccraft.npc.NpcSkinLibrary;
//? if <26.3 {
import net.minecraftforge.common.MinecraftForge;
//?}
import net.minecraftforge.event.server.ServerStartingEvent;
//? if >=1.21.6 {
/*import net.minecraftforge.eventbus.api.listener.SubscribeEvent;*/
//?} else {
import net.minecraftforge.eventbus.api.SubscribeEvent;
//?}
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

@Mod(NPCCraft.MODID)
public class NPCCraft {
    public static final String MODID = "npccraft";
    private static final Logger LOGGER = LogUtils.getLogger();

    public NPCCraft() {
        NpcCommands commands = new NpcCommands();
        NpcEvents events = new NpcEvents();
        //? if >=26.3 {
        /*ServerStartingEvent.BUS.addListener(this::onServerStarting);
        net.minecraftforge.event.RegisterCommandsEvent.BUS.addListener(commands::onRegisterCommands);
        net.minecraftforge.event.entity.EntityJoinLevelEvent.BUS.addListener(events::onEntityJoinLevel);
        net.minecraftforge.event.entity.player.PlayerEvent.StartTracking.BUS.addListener(events::onStartTracking);
        net.minecraftforge.event.entity.player.PlayerEvent.StopTracking.BUS.addListener(events::onStopTracking);
        net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific.BUS.addListener(events::onEntityInteract);
        net.minecraftforge.event.TickEvent.LevelTickEvent.Post.BUS.addListener(events::onLevelTick);
        net.minecraftforge.event.server.ServerStoppingEvent.BUS.addListener(events::onServerStopping);*/
        //?} else {
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(commands);
        MinecraftForge.EVENT_BUS.register(events);
        //?}
    }

    public static String getModVersion() {
        String version = NPCCraft.class.getPackage().getImplementationVersion();
        return version != null ? version : "dev";
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("NPC Craft (server-side) version: {} starting...", getModVersion());
        NpcSkinLibrary.load();
        NpcRegistry.load();
        NpcPermissions.load();
        NpcQuestManager.load();
    }
}
