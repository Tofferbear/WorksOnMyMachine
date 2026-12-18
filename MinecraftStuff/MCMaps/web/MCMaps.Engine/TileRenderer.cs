using MCMaps.Shared;
using SkiaSharp;

namespace MCMaps.Engine;

/// <summary>
/// Renders 256x256 WebP tiles from stored Minecraft chunk topology using SkiaSharp
/// and maintains the downsampled zoom pyramid (zoom 4 -> 3 -> 2 -> 1 -> 0).
/// </summary>
public sealed class TileRenderer
{
    private readonly MapDatabase _db;

    public TileRenderer(MapDatabase db)
    {
        _db = db;
    }

    public async Task<List<TileUpdateNotification>> RenderDirtyTilesAsync(
        string dimension,
        IEnumerable<(int TileX, int TileZ)> nativeTiles,
        CancellationToken ct = default)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        var notifications = new List<TileUpdateNotification>();
        var parentQueues = new Dictionary<int, HashSet<(int TileX, int TileZ)>>();
        for (int z = MapMath.MaxNativeZoom - 1; z >= MapMath.MinZoom; z--)
            parentQueues[z] = [];

        foreach (var (tx, tz) in nativeTiles)
        {
            ct.ThrowIfCancellationRequested();
            bool renderedAny = await RenderNativeTileAllLayersAsync(dimension, tx, tz, notifications, ct);
            if (renderedAny)
            {
                int px = tx, pz = tz;
                for (int z = MapMath.MaxNativeZoom - 1; z >= MapMath.MinZoom; z--)
                {
                    px = MapMath.TileToParent(px);
                    pz = MapMath.TileToParent(pz);
                    parentQueues[z].Add((px, pz));
                }
            }
        }

        // Cascade downsampled pyramid from zoom 3 down to zoom 0
        for (int z = MapMath.MaxNativeZoom - 1; z >= MapMath.MinZoom; z--)
        {
            foreach (var (tx, tz) in parentQueues[z])
            {
                ct.ThrowIfCancellationRequested();
                foreach (var layer in MapLayers.All)
                {
                    var notif = await RenderPyramidTileAsync(dimension, layer, z, tx, tz, ct);
                    if (notif is not null)
                        notifications.Add(notif);
                }
            }
        }

        return notifications;
    }

    private async Task<bool> RenderNativeTileAllLayersAsync(
        string dimension, int tileX, int tileZ, List<TileUpdateNotification> notifications, CancellationToken ct)
    {
        int startChunkX = tileX * MapMath.ChunksPerNativeTile;
        int startChunkZ = tileZ * MapMath.ChunksPerNativeTile;
        int endChunkX = startChunkX + MapMath.ChunksPerNativeTile - 1;
        int endChunkZ = startChunkZ + MapMath.ChunksPerNativeTile - 1;

        // Fetch 1-chunk west/north border for seamless NW directional hillshading across tile edges
        var chunks = _db.GetChunksInRange(dimension, startChunkX - 1, endChunkX, startChunkZ - 1, endChunkZ);

        // Verify at least one chunk exists inside this tile itself
        bool hasInterior = false;
        foreach (var key in chunks.Keys)
        {
            if (key.ChunkX >= startChunkX && key.ChunkX <= endChunkX &&
                key.ChunkZ >= startChunkZ && key.ChunkZ <= endChunkZ)
            {
                hasInterior = true;
                break;
            }
        }
        if (!hasInterior) return false;

        using var surfaceBmp = new SKBitmap(MapMath.TileSize, MapMath.TileSize, SKColorType.Rgba8888, SKAlphaType.Premul);
        using var elevBmp = new SKBitmap(MapMath.TileSize, MapMath.TileSize, SKColorType.Rgba8888, SKAlphaType.Premul);
        using var biomeBmp = new SKBitmap(MapMath.TileSize, MapMath.TileSize, SKColorType.Rgba8888, SKAlphaType.Premul);
        using var nightBmp = new SKBitmap(MapMath.TileSize, MapMath.TileSize, SKColorType.Rgba8888, SKAlphaType.Premul);

        surfaceBmp.Erase(SKColors.Transparent);
        elevBmp.Erase(SKColors.Transparent);
        biomeBmp.Erase(SKColors.Transparent);
        nightBmp.Erase(SKColors.Transparent);

        var surfacePixels = new SKColor[MapMath.TileSize * MapMath.TileSize];
        var elevPixels = new SKColor[MapMath.TileSize * MapMath.TileSize];
        var biomePixels = new SKColor[MapMath.TileSize * MapMath.TileSize];
        var nightPixels = new SKColor[MapMath.TileSize * MapMath.TileSize];

        for (int cz = startChunkZ; cz <= endChunkZ; cz++)
        {
            for (int cx = startChunkX; cx <= endChunkX; cx++)
            {
                if (!chunks.TryGetValue((cx, cz), out var chunk))
                    continue;

                chunks.TryGetValue((cx, cz - 1), out var northChunk);
                chunks.TryGetValue((cx - 1, cz), out var westChunk);

                int basePx = (cx - startChunkX) * 16;
                int basePz = (cz - startChunkZ) * 16;

                for (int lz = 0; lz < 16; lz++)
                {
                    for (int lx = 0; lx < 16; lx++)
                    {
                        int idx = lz * 16 + lx;
                        short y = chunk.Heights[idx];
                        byte waterDepth = chunk.WaterDepth[idx];
                        byte light = chunk.LightLevels[idx];

                        short yNorth = lz > 0
                            ? chunk.Heights[(lz - 1) * 16 + lx]
                            : (northChunk.Heights is not null ? northChunk.Heights[15 * 16 + lx] : y);
                        short yWest = lx > 0
                            ? chunk.Heights[lz * 16 + (lx - 1)]
                            : (westChunk.Heights is not null ? westChunk.Heights[lz * 16 + 15] : y);

                        // NW directional hillshading for crisp 3D depth
                        int slopeN = y - yNorth;
                        int slopeW = y - yWest;
                        float shade = 1.0f + Math.Clamp((slopeN * 0.65f + slopeW * 0.45f) * 0.055f, -0.34f, 0.28f);

                        // Subtle checkerboard block micro-contrast for crisp street-level readability
                        if (((basePx + lx + basePz + lz) & 1) == 0)
                            shade *= 0.985f;

                        string blockName = _db.GetBlockName(chunk.BlockIds[idx]);
                        string biomeName = _db.GetBiomeName(chunk.BiomeIds[idx]);
                        var blockVis = BlockPalette.GetBlock(blockName);
                        var biomeVis = BlockPalette.GetBiome(biomeName);

                        // 1. Surface layer
                        float r, g, b;
                        if (blockVis.IsWater || waterDepth > 0)
                        {
                            // Blend shallow turquoise into deeper biome water
                            float depthFactor = Math.Clamp(waterDepth / 18f, 0f, 1f);
                            r = Lerp(biomeVis.WaterR * 1.15f, biomeVis.WaterR * 0.36f, depthFactor);
                            g = Lerp(biomeVis.WaterG * 1.18f, biomeVis.WaterG * 0.42f, depthFactor);
                            b = Lerp(biomeVis.WaterB * 1.08f, biomeVis.WaterB * 0.56f, depthFactor);
                            // Gentle shimmer on water
                            float waterShade = 0.96f + (depthFactor < 0.15f ? 0.06f : 0f);
                            r *= waterShade;
                            g *= waterShade;
                            b *= waterShade;
                        }
                        else if (blockVis.IsGrassTinted)
                        {
                            r = biomeVis.GrassR * shade;
                            g = biomeVis.GrassG * shade;
                            b = biomeVis.GrassB * shade;
                        }
                        else if (blockVis.IsFoliageTinted)
                        {
                            r = biomeVis.FoliageR * shade;
                            g = biomeVis.FoliageG * shade;
                            b = biomeVis.FoliageB * shade;
                        }
                        else
                        {
                            r = blockVis.R * shade;
                            g = blockVis.G * shade;
                            b = blockVis.B * shade;
                        }

                        var surfCol = new SKColor(ClampByte(r), ClampByte(g), ClampByte(b));
                        int pIdx = (basePz + lz) * MapMath.TileSize + (basePx + lx);
                        surfacePixels[pIdx] = surfCol;

                        // 2. Elevation layer
                        var elCol = BlockPalette.ElevationColor(y, waterDepth);
                        elevPixels[pIdx] = new SKColor(
                            ClampByte(elCol.Red * shade),
                            ClampByte(elCol.Green * shade),
                            ClampByte(elCol.Blue * shade));

                        // 3. Biome layer
                        float bShade = 0.85f + (shade - 1.0f) * 0.6f;
                        biomePixels[pIdx] = new SKColor(
                            ClampByte(biomeVis.MapR * bShade),
                            ClampByte(biomeVis.MapG * bShade),
                            ClampByte(biomeVis.MapB * bShade));

                        // 4. Night layer (moonlit blue tint + warm light-level glow)
                        float glow = blockVis.IsEmissive ? 1.0f : Math.Clamp((light - 4) / 11f, 0f, 1f);
                        float nr = surfCol.Red * (0.16f + 0.84f * glow) + (glow > 0.35f ? glow * 32f : 0f);
                        float ng = surfCol.Green * (0.20f + 0.78f * glow) + (glow > 0.35f ? glow * 16f : 0f);
                        float nb = surfCol.Blue * (0.34f + 0.56f * glow);
                        nightPixels[pIdx] = new SKColor(ClampByte(nr), ClampByte(ng), ClampByte(nb));
                    }
                }
            }
        }

        surfaceBmp.Pixels = surfacePixels;
        elevBmp.Pixels = elevPixels;
        biomeBmp.Pixels = biomePixels;
        nightBmp.Pixels = nightPixels;

        await SaveEncodedTileAsync(dimension, MapLayers.Surface, MapMath.MaxNativeZoom, tileX, tileZ, surfaceBmp, notifications, ct);
        await SaveEncodedTileAsync(dimension, MapLayers.Elevation, MapMath.MaxNativeZoom, tileX, tileZ, elevBmp, notifications, ct);
        await SaveEncodedTileAsync(dimension, MapLayers.Biome, MapMath.MaxNativeZoom, tileX, tileZ, biomeBmp, notifications, ct);
        await SaveEncodedTileAsync(dimension, MapLayers.Night, MapMath.MaxNativeZoom, tileX, tileZ, nightBmp, notifications, ct);

        return true;
    }

    private async Task<TileUpdateNotification?> RenderPyramidTileAsync(
        string dimension, string layer, int zoom, int tileX, int tileZ, CancellationToken ct)
    {
        int childZoom = zoom + 1;
        int c0x = tileX * 2;
        int c0z = tileZ * 2;

        var c00 = _db.GetTile(dimension, layer, childZoom, c0x, c0z);
        var c10 = _db.GetTile(dimension, layer, childZoom, c0x + 1, c0z);
        var c01 = _db.GetTile(dimension, layer, childZoom, c0x, c0z + 1);
        var c11 = _db.GetTile(dimension, layer, childZoom, c0x + 1, c0z + 1);

        if (c00 is null && c10 is null && c01 is null && c11 is null)
            return null;

        using var surface = SKSurface.Create(new SKImageInfo(MapMath.TileSize, MapMath.TileSize, SKColorType.Rgba8888, SKAlphaType.Premul));
        var canvas = surface.Canvas;
        canvas.Clear(SKColors.Transparent);

        int half = MapMath.TileSize / 2;
        var sampling = new SKSamplingOptions(SKFilterMode.Linear, SKMipmapMode.Linear);

        DrawChild(canvas, c00?.Webp, new SKRect(0, 0, half, half), sampling);
        DrawChild(canvas, c10?.Webp, new SKRect(half, 0, MapMath.TileSize, half), sampling);
        DrawChild(canvas, c01?.Webp, new SKRect(0, half, half, MapMath.TileSize), sampling);
        DrawChild(canvas, c11?.Webp, new SKRect(half, half, MapMath.TileSize, MapMath.TileSize), sampling);

        using var snapshot = surface.Snapshot();
        using var data = snapshot.Encode(SKEncodedImageFormat.Webp, 88);
        byte[] bytes = data.ToArray();
        long ver = await _db.SaveTileAsync(dimension, layer, zoom, tileX, tileZ, bytes, ct);

        return new TileUpdateNotification
        {
            Dimension = dimension,
            Layer = layer,
            Zoom = zoom,
            TileX = tileX,
            TileZ = tileZ,
            Version = ver
        };
    }

    private static void DrawChild(SKCanvas canvas, byte[]? webp, SKRect dest, SKSamplingOptions sampling)
    {
        if (webp is null) return;
        using var img = SKImage.FromEncodedData(webp);
        if (img is not null)
            canvas.DrawImage(img, dest, sampling);
    }

    private async Task SaveEncodedTileAsync(
        string dimension, string layer, int zoom, int tileX, int tileZ, SKBitmap bmp,
        List<TileUpdateNotification> notifications, CancellationToken ct)
    {
        using var img = SKImage.FromBitmap(bmp);
        using var data = img.Encode(SKEncodedImageFormat.Webp, 92);
        byte[] bytes = data.ToArray();
        long ver = await _db.SaveTileAsync(dimension, layer, zoom, tileX, tileZ, bytes, ct);

        notifications.Add(new TileUpdateNotification
        {
            Dimension = dimension,
            Layer = layer,
            Zoom = zoom,
            TileX = tileX,
            TileZ = tileZ,
            Version = ver
        });
    }

    private static float Lerp(float a, float b, float t) => a + (b - a) * t;
    private static byte ClampByte(float v) => (byte)Math.Clamp((int)MathF.Round(v), 0, 255);
}
