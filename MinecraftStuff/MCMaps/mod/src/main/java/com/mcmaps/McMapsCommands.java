package com.mcmaps;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Admin commands:
 *  /mcmaps status
 *  /mcmaps scan <radiusChunks>
 */
public final class McMapsCommands {
    private final ChunkCaptureManager capture;
    private final McMapsHttpClient httpClient;

    public McMapsCommands(ChunkCaptureManager capture, McMapsHttpClient httpClient) {
        this.capture = capture;
        this.httpClient = httpClient;
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("mcmaps")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("status").executes(ctx -> {
                            String msg = String.format(
                                    "[MC Maps] Endpoint: %s | Queued chunks: %d | Total pushed: %d | Failed: %d",
                                    McMapsConfig.ENDPOINT_URL.get(),
                                    capture.getPendingCount(),
                                    httpClient.getTotalChunksPushed(),
                                    httpClient.getFailedRequests()
                            );
                            ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                            return 1;
                        }))
                        .then(Commands.literal("scan")
                                .then(Commands.argument("radiusChunks", IntegerArgumentType.integer(1, 32))
                                        .executes(ctx -> {
                                            int radius = IntegerArgumentType.getInteger(ctx, "radiusChunks");
                                            ServerLevel level = ctx.getSource().getLevel();
                                            var pos = ctx.getSource().getPosition();
                                            int cx = ((int) Math.floor(pos.x)) >> 4;
                                            int cz = ((int) Math.floor(pos.z)) >> 4;
                                            int queued = capture.queueRadius(level, cx, cz, radius);
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.literal("[MC Maps] Queued " + queued + " loaded chunks for streaming."),
                                                    true);
                                            return queued;
                                        })))
        );
    }
}
