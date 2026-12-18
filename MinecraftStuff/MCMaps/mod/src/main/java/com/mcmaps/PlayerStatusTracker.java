package com.mcmaps;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Periodically streams live player positions and world clock/weather to the MC Maps web backend.
 */
public final class PlayerStatusTracker {
    private final McMapsHttpClient httpClient;
    private int tickCounter = 0;
    private int worldTickCounter = 0;

    public PlayerStatusTracker(McMapsHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();

        tickCounter++;
        if (tickCounter >= McMapsConfig.PLAYER_UPDATE_INTERVAL_TICKS.get()) {
            tickCounter = 0;
            pushPlayers(server);
        }

        worldTickCounter++;
        if (worldTickCounter >= 100) { // Every 5 seconds
            worldTickCounter = 0;
            pushWorldStatus(server);
        }
    }

    private void pushPlayers(MinecraftServer server) {
        List<Map<String, Object>> players = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Map<String, Object> dto = new HashMap<>();
            dto.put("uuid", player.getStringUUID());
            dto.put("name", player.getGameProfile().getName());
            dto.put("dimension", player.serverLevel().dimension().location().toString());
            dto.put("x", player.getX());
            dto.put("y", player.getY());
            dto.put("z", player.getZ());
            dto.put("yaw", player.getYRot());
            dto.put("pitch", player.getXRot());
            dto.put("health", player.getHealth());
            dto.put("maxHealth", player.getMaxHealth());
            dto.put("gameMode", player.gameMode.getGameModeForPlayer().getName());
            players.add(dto);
        }

        Map<String, Object> batch = new HashMap<>();
        batch.put("players", players);
        httpClient.postAsync("/api/ingest/players", batch, 0);
    }

    private void pushWorldStatus(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        Map<String, Object> status = new HashMap<>();
        status.put("serverName", McMapsConfig.SERVER_NAME.get());
        status.put("dayTime", overworld.getDayTime());
        status.put("gameTime", overworld.getGameTime());
        status.put("isRaining", overworld.isRaining());
        status.put("isThundering", overworld.isThundering());
        status.put("onlinePlayers", server.getPlayerCount());
        status.put("tps", 20.0);
        httpClient.postAsync("/api/ingest/world", status, 0);
    }
}
