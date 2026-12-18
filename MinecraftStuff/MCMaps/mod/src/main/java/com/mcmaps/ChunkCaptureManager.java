package com.mcmaps;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Captures compact 16x16 topological snapshots of loaded/modified chunks and streams them
 * in debounced batches to the MC Maps Blazor backend.
 */
public final class ChunkCaptureManager {
    private record ChunkKey(ResourceKey<Level> dimension, int chunkX, int chunkZ) {}

    private final McMapsHttpClient httpClient;
    private final Set<ChunkKey> dirtyChunks = ConcurrentHashMap.newKeySet();
    private int tickCounter = 0;

    public ChunkCaptureManager(McMapsHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public int getPendingCount() {
        return dirtyChunks.size();
    }

    public void queueChunk(ServerLevel level, int chunkX, int chunkZ) {
        dirtyChunks.add(new ChunkKey(level.dimension(), chunkX, chunkZ));
    }

    public int queueRadius(ServerLevel level, int centerChunkX, int centerChunkZ, int radiusChunks) {
        int count = 0;
        for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
            for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
                int cx = centerChunkX + dx;
                int cz = centerChunkZ + dz;
                if (level.hasChunk(cx, cz)) {
                    queueChunk(level, cx, cz);
                    count++;
                }
            }
        }
        return count;
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            ChunkPos pos = chunk.getPos();
            queueChunk(level, pos.x, pos.z);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            BlockPos p = event.getPos();
            queueChunk(level, p.getX() >> 4, p.getZ() >> 4);
        }
    }

    @SubscribeEvent
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            BlockPos p = event.getPos();
            queueChunk(level, p.getX() >> 4, p.getZ() >> 4);
        }
    }

    @SubscribeEvent
    public void onExplosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) {
            for (BlockPos p : event.getAffectedBlocks()) {
                queueChunk(level, p.getX() >> 4, p.getZ() >> 4);
            }
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tickCounter++;
        if (tickCounter < McMapsConfig.CHUNK_FLUSH_INTERVAL_TICKS.get()) return;
        tickCounter = 0;

        if (dirtyChunks.isEmpty()) return;
        flushBatch(event.getServer());
    }

    private void flushBatch(MinecraftServer server) {
        int maxPerBatch = McMapsConfig.MAX_CHUNKS_PER_BATCH.get();
        Map<ResourceKey<Level>, List<ChunkKey>> byDimension = new HashMap<>();

        int taken = 0;
        Iterator<ChunkKey> it = dirtyChunks.iterator();
        while (it.hasNext() && taken < maxPerBatch) {
            ChunkKey key = it.next();
            it.remove();
            byDimension.computeIfAbsent(key.dimension(), k -> new ArrayList<>()).add(key);
            taken++;
        }

        for (Map.Entry<ResourceKey<Level>, List<ChunkKey>> entry : byDimension.entrySet()) {
            ServerLevel level = server.getLevel(entry.getKey());
            if (level == null) continue;

            List<String> blockPalette = new ArrayList<>();
            Map<String, Integer> blockPaletteIndex = new HashMap<>();
            List<String> biomePalette = new ArrayList<>();
            Map<String, Integer> biomePaletteIndex = new HashMap<>();
            List<Map<String, Object>> snapshots = new ArrayList<>();

            boolean isNether = level.dimension() == Level.NETHER;

            for (ChunkKey key : entry.getValue()) {
                if (!level.hasChunk(key.chunkX(), key.chunkZ())) continue;
                LevelChunk chunk = level.getChunk(key.chunkX(), key.chunkZ());
                snapshots.add(captureChunk(level, chunk, isNether, blockPalette, blockPaletteIndex, biomePalette, biomePaletteIndex));
            }

            if (!snapshots.isEmpty()) {
                Map<String, Object> payload = new HashMap<>();
                payload.put("dimension", level.dimension().location().toString());
                payload.put("blockPalette", blockPalette);
                payload.put("biomePalette", biomePalette);
                payload.put("chunks", snapshots);
                httpClient.postAsync("/api/ingest/chunks", payload, snapshots.size());
            }
        }
    }

    private Map<String, Object> captureChunk(
            ServerLevel level,
            LevelChunk chunk,
            boolean isNether,
            List<String> blockPalette,
            Map<String, Integer> blockIdxMap,
            List<String> biomePalette,
            Map<String, Integer> biomeIdxMap) {

        int[] blockIds = new int[256];
        int[] heights = new int[256];
        int[] biomeIds = new int[256];
        int[] waterDepth = new int[256];
        int[] lightLevels = new int[256];

        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        int minY = level.getMinY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int idx = lz * 16 + lx;
                int wx = baseX + lx;
                int wz = baseZ + lz;

                int surfaceY;
                if (isNether) {
                    // Scan down below the Nether bedrock ceiling to find open caverns/terrain
                    surfaceY = findNetherSurface(chunk, lx, lz, minY, pos);
                } else {
                    surfaceY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                    if (surfaceY < minY) surfaceY = minY;
                }

                pos.set(wx, surfaceY, wz);
                BlockState state = chunk.getBlockState(pos);

                // Measure water depth if the surface is water
                int depth = 0;
                if (state.is(Blocks.WATER)) {
                    int yScan = surfaceY;
                    while (yScan > minY && depth < 32) {
                        pos.set(wx, yScan, wz);
                        if (!chunk.getBlockState(pos).is(Blocks.WATER)) break;
                        depth++;
                        yScan--;
                    }
                    pos.set(wx, surfaceY, wz);
                }

                String blockName = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                String biomeName = level.getBiome(pos).unwrapKey()
                        .map(k -> k.location().toString())
                        .orElse("minecraft:plains");

                int blockLight = level.getBrightness(LightLayer.BLOCK, pos.above());

                blockIds[idx] = blockIdxMap.computeIfAbsent(blockName, k -> {
                    int next = blockPalette.size();
                    blockPalette.add(k);
                    return next;
                });
                biomeIds[idx] = biomeIdxMap.computeIfAbsent(biomeName, k -> {
                    int next = biomePalette.size();
                    biomePalette.add(k);
                    return next;
                });
                heights[idx] = surfaceY;
                waterDepth[idx] = depth;
                lightLevels[idx] = blockLight;
            }
        }

        Map<String, Object> snap = new HashMap<>();
        snap.put("chunkX", chunk.getPos().x);
        snap.put("chunkZ", chunk.getPos().z);
        snap.put("blockIds", blockIds);
        snap.put("heights", heights);
        snap.put("biomeIds", biomeIds);
        snap.put("waterDepth", waterDepth);
        snap.put("lightLevels", lightLevels);
        return snap;
    }

    private static int findNetherSurface(LevelChunk chunk, int lx, int lz, int minY, BlockPos.MutableBlockPos pos) {
        boolean foundAir = false;
        int wx = chunk.getPos().getMinBlockX() + lx;
        int wz = chunk.getPos().getMinBlockZ() + lz;
        for (int y = 120; y >= minY; y--) {
            pos.set(wx, y, wz);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) {
                foundAir = true;
            } else if (foundAir) {
                return y;
            }
        }
        return 64;
    }
}
