package com.mcmaps;

import net.minecraftforge.common.ForgeConfigSpec;

public final class McMapsConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.ConfigValue<String> ENDPOINT_URL;
    public static final ForgeConfigSpec.ConfigValue<String> API_KEY;
    public static final ForgeConfigSpec.ConfigValue<String> SERVER_NAME;
    public static final ForgeConfigSpec.IntValue CHUNK_FLUSH_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue PLAYER_UPDATE_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue MAX_CHUNKS_PER_BATCH;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("MC Maps Blazor Web Backend Connection").push("connection");
        ENDPOINT_URL = builder
                .comment("Base URL of your MC Maps Blazor web app (no trailing slash).")
                .define("endpointUrl", "http://localhost:5000");
        API_KEY = builder
                .comment("Must match MCMaps:ApiKey in the web app's appsettings.json.")
                .define("apiKey", "dev-secret-change-me");
        SERVER_NAME = builder
                .comment("Display name shown in the MC Maps web header.")
                .define("serverName", "My Forge 1.21.5 Server");
        builder.pop();

        builder.comment("Streaming & Performance Tuning").push("streaming");
        CHUNK_FLUSH_INTERVAL_TICKS = builder
                .comment("Ticks between flushing dirty chunk batches (20 ticks = 1 second).")
                .defineInRange("chunkFlushIntervalTicks", 40, 10, 600);
        PLAYER_UPDATE_INTERVAL_TICKS = builder
                .comment("Ticks between live player position pushes (10 ticks = 0.5 seconds).")
                .defineInRange("playerUpdateIntervalTicks", 10, 4, 200);
        MAX_CHUNKS_PER_BATCH = builder
                .comment("Maximum chunks serialized per HTTP batch to keep server ticks fast.")
                .defineInRange("maxChunksPerBatch", 24, 1, 128);
        builder.pop();

        SPEC = builder.build();
    }

    private McMapsConfig() {}
}
