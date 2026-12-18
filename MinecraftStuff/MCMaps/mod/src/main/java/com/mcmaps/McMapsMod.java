package com.mcmaps;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(McMapsMod.MOD_ID)
public class McMapsMod {
    public static final String MOD_ID = "mcmaps";
    public static final Logger LOGGER = LogUtils.getLogger();

    private final McMapsHttpClient httpClient = new McMapsHttpClient();
    private final ChunkCaptureManager chunkCapture = new ChunkCaptureManager(httpClient);
    private final PlayerStatusTracker playerTracker = new PlayerStatusTracker(httpClient);

    public McMapsMod(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, McMapsConfig.SPEC, "mcmaps-server.toml");

        MinecraftForge.EVENT_BUS.register(chunkCapture);
        MinecraftForge.EVENT_BUS.register(playerTracker);
        MinecraftForge.EVENT_BUS.register(new McMapsCommands(chunkCapture, httpClient));

        LOGGER.info("MC Maps server-side streamer initialized for Forge 1.21.5.");
    }
}
