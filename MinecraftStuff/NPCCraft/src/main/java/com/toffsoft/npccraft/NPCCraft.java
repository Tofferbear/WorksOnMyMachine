package com.toffsoft.npccraft;

import com.mojang.logging.LogUtils;
import com.toffsoft.npccraft.npc.NpcCommands;
import com.toffsoft.npccraft.npc.NpcEvents;
import com.toffsoft.npccraft.npc.NpcRegistry;
import com.toffsoft.npccraft.npc.NpcSkinLibrary;
import net.minecraftforge.common.MinecraftForge;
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
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new NpcCommands());
        MinecraftForge.EVENT_BUS.register(new NpcEvents());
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
    }
}
