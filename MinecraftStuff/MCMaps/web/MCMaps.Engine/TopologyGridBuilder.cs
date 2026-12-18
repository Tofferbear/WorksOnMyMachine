using MCMaps.Shared;

namespace MCMaps.Engine;

public sealed class TopologyGridDto
{
    public string Dimension { get; set; } = "minecraft:overworld";
    public string Layer { get; set; } = MapLayers.Surface;
    public int MinX { get; set; }
    public int MinZ { get; set; }
    public int Size { get; set; }
    public int BaseY { get; set; }

    /// <summary>Height per cell (Size * Size). short.MinValue means unexplored/void.</summary>
    public short[] Heights { get; set; } = [];

    /// <summary>Packed 0xRRGGBB color per cell (Size * Size).</summary>
    public int[] Colors { get; set; } = [];

    /// <summary>Water depth per cell (0 if dry).</summary>
    public int[] WaterDepth { get; set; } = [];

    /// <summary>Light level 0..15 per cell.</summary>
    public int[] LightLevels { get; set; } = [];
}

/// <summary>
/// Builds a compact square grid of surface columns around a world coordinate
/// for real-time 3D voxel terrain rendering in Three.js.
/// </summary>
public sealed class TopologyGridBuilder
{
    private readonly MapDatabase _db;

    public TopologyGridBuilder(MapDatabase db)
    {
        _db = db;
    }

    public TopologyGridDto Build(string dimension, int centerX, int centerZ, int radius, string layer)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        radius = Math.Clamp(radius, 16, 96);
        int size = radius * 2 + 1;
        int minX = centerX - radius;
        int minZ = centerZ - radius;
        int maxX = centerX + radius;
        int maxZ = centerZ + radius;

        int minChunkX = MapMath.BlockToChunk(minX);
        int maxChunkX = MapMath.BlockToChunk(maxX);
        int minChunkZ = MapMath.BlockToChunk(minZ);
        int maxChunkZ = MapMath.BlockToChunk(maxZ);

        var chunks = _db.GetChunksInRange(dimension, minChunkX, maxChunkX, minChunkZ, maxChunkZ);

        var heights = new short[size * size];
        var colors = new int[size * size];
        var waterDepth = new int[size * size];
        var lightLevels = new int[size * size];
        Array.Fill(heights, short.MinValue);

        long ySum = 0;
        int yCount = 0;

        for (int gz = 0; gz < size; gz++)
        {
            int wz = minZ + gz;
            int cz = MapMath.BlockToChunk(wz);
            int lz = MapMath.FloorMod(wz, 16);

            for (int gx = 0; gx < size; gx++)
            {
                int wx = minX + gx;
                int cx = MapMath.BlockToChunk(wx);
                if (!chunks.TryGetValue((cx, cz), out var chunk))
                    continue;

                int lx = MapMath.FloorMod(wx, 16);
                int cIdx = lz * 16 + lx;
                int outIdx = gz * size + gx;

                string blockName = _db.GetBlockName(chunk.BlockIds[cIdx]);
                if (blockName is "minecraft:air" or "minecraft:void_air")
                    continue;

                short y = chunk.Heights[cIdx];
                byte wd = chunk.WaterDepth[cIdx];
                byte light = chunk.LightLevels[cIdx];
                string biomeName = _db.GetBiomeName(chunk.BiomeIds[cIdx]);

                var blockVis = BlockPalette.GetBlock(blockName);
                var biomeVis = BlockPalette.GetBiome(biomeName);

                byte r, g, b;
                if (layer == MapLayers.Elevation)
                {
                    var el = BlockPalette.ElevationColor(y, wd);
                    r = el.Red; g = el.Green; b = el.Blue;
                }
                else if (layer == MapLayers.Biome)
                {
                    r = biomeVis.MapR; g = biomeVis.MapG; b = biomeVis.MapB;
                }
                else
                {
                    if (blockVis.IsWater || wd > 0)
                    {
                        float df = Math.Clamp(wd / 18f, 0f, 1f);
                        r = ClampByte(Lerp(biomeVis.WaterR * 1.15f, biomeVis.WaterR * 0.38f, df));
                        g = ClampByte(Lerp(biomeVis.WaterG * 1.18f, biomeVis.WaterG * 0.44f, df));
                        b = ClampByte(Lerp(biomeVis.WaterB * 1.08f, biomeVis.WaterB * 0.58f, df));
                    }
                    else if (blockVis.IsGrassTinted)
                    {
                        r = biomeVis.GrassR; g = biomeVis.GrassG; b = biomeVis.GrassB;
                    }
                    else if (blockVis.IsFoliageTinted)
                    {
                        r = biomeVis.FoliageR; g = biomeVis.FoliageG; b = biomeVis.FoliageB;
                    }
                    else
                    {
                        r = blockVis.R; g = blockVis.G; b = blockVis.B;
                    }

                    if (layer == MapLayers.Night)
                    {
                        float glow = blockVis.IsEmissive ? 1.0f : Math.Clamp((light - 4) / 11f, 0f, 1f);
                        r = ClampByte(r * (0.22f + 0.78f * glow) + (glow > 0.35f ? glow * 32f : 0f));
                        g = ClampByte(g * (0.26f + 0.74f * glow) + (glow > 0.35f ? glow * 16f : 0f));
                        b = ClampByte(b * (0.40f + 0.52f * glow));
                    }
                }

                heights[outIdx] = y;
                colors[outIdx] = (r << 16) | (g << 8) | b;
                waterDepth[outIdx] = blockVis.IsWater ? Math.Max(1, (int)wd) : wd;
                lightLevels[outIdx] = light;
                ySum += y;
                yCount++;
            }
        }

        return new TopologyGridDto
        {
            Dimension = dimension,
            Layer = layer,
            MinX = minX,
            MinZ = minZ,
            Size = size,
            BaseY = yCount > 0 ? (int)(ySum / yCount) : 64,
            Heights = heights,
            Colors = colors,
            WaterDepth = waterDepth,
            LightLevels = lightLevels
        };
    }

    private static float Lerp(float a, float b, float t) => a + (b - a) * t;
    private static byte ClampByte(float v) => (byte)Math.Clamp((int)MathF.Round(v), 0, 255);
}
