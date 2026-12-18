using MCMaps.Shared;

namespace MCMaps.Engine;

/// <summary>
/// Generates a realistic synthetic Overworld, Nether, and End dataset on first boot (when DemoMode is enabled)
/// so the Google Maps-style Blazor UI can be explored immediately before connecting a live Forge server.
/// </summary>
public static class DemoWorldSeeder
{
    public static async Task SeedIfEmptyAsync(MapDatabase db, TileRenderer renderer, CancellationToken ct = default)
    {
        if (db.HasAnyChunks()) return;

        await SeedOverworldAsync(db, renderer, ct);
        await SeedNetherAsync(db, renderer, ct);
        await SeedEndAsync(db, renderer, ct);

        // Seed Google Maps-style Points of Interest
        var pins = new[]
        {
            new MapPinDto { Name = "Spawn Town Plaza", Description = "Central town square with cobblestone roads and market stalls.", Dimension = "minecraft:overworld", X = 0, Y = 69, Z = 0, Color = "#EA4335", Category = "town" },
            new MapPinDto { Name = "Cherry Ridge Overlook", Description = "Scenic cherry grove overlooking the river valley.", Dimension = "minecraft:overworld", X = 148, Y = 92, Z = -112, Color = "#F472B6", Category = "landmark" },
            new MapPinDto { Name = "Snowpeak Observatory", Description = "High-altitude alpine ridge.", Dimension = "minecraft:overworld", X = -196, Y = 128, Z = -164, Color = "#3B82F6", Category = "landmark" },
            new MapPinDto { Name = "River Port & Bridge", Description = "Main bridge crossing the east-west river.", Dimension = "minecraft:overworld", X = 88, Y = 65, Z = 64, Color = "#10B981", Category = "portal" },
            new MapPinDto { Name = "Nether Hub Portal", Description = "Main Overworld <-> Nether hub (0, 0).", Dimension = "minecraft:the_nether", X = 0, Y = 64, Z = 0, Color = "#F97316", Category = "portal" },
            new MapPinDto { Name = "Central End Island", Description = "Obsidian pillars and exit fountain.", Dimension = "minecraft:the_end", X = 0, Y = 62, Z = 0, Color = "#A855F7", Category = "landmark" },
        };

        foreach (var pin in pins)
            await db.AddPinAsync(pin, ct);
    }

    private static async Task SeedOverworldAsync(MapDatabase db, TileRenderer renderer, CancellationToken ct)
    {
        var blockPalette = new List<string>
        {
            "minecraft:grass_block",     // 0
            "minecraft:water",           // 1
            "minecraft:sand",            // 2
            "minecraft:stone",           // 3
            "minecraft:snow_block",      // 4
            "minecraft:oak_leaves",      // 5
            "minecraft:spruce_leaves",   // 6
            "minecraft:cherry_leaves",   // 7
            "minecraft:cobblestone",     // 8
            "minecraft:oak_planks",      // 9
            "minecraft:bricks",          // 10
            "minecraft:wheat",           // 11
            "minecraft:lantern",         // 12
            "minecraft:dirt_path",       // 13
            "minecraft:dark_oak_planks"  // 14
        };

        var biomePalette = new List<string>
        {
            "minecraft:plains",       // 0
            "minecraft:forest",       // 1
            "minecraft:taiga",        // 2
            "minecraft:snowy_slopes", // 3
            "minecraft:cherry_grove", // 4
            "minecraft:river",        // 5
            "minecraft:beach",        // 6
            "minecraft:ocean"         // 7
        };

        var batch = new ChunkBatchRequest
        {
            Dimension = "minecraft:overworld",
            BlockPalette = blockPalette,
            BiomePalette = biomePalette
        };

        // -16..15 chunks = 512x512 blocks (2x2 native tiles around spawn)
        for (int cz = -16; cz < 16; cz++)
        {
            for (int cx = -16; cx < 16; cx++)
            {
                var snap = new ChunkSnapshotDto { ChunkX = cx, ChunkZ = cz };
                for (int lz = 0; lz < 16; lz++)
                {
                    for (int lx = 0; lx < 16; lx++)
                    {
                        int wx = cx * 16 + lx;
                        int wz = cz * 16 + lz;
                        int idx = lz * 16 + lx;

                        float n1 = Fbm(wx * 0.006f, wz * 0.006f);
                        float n2 = Fbm(wx * 0.022f + 13.7f, wz * 0.022f - 7.1f);
                        float mountain = MathF.Max(0, Fbm((wx + 190) * 0.008f, (wz + 160) * 0.008f) - 0.1f);

                        // Winding river passing south-east of spawn
                        float riverCenter = MathF.Sin(wx * 0.015f) * 38f + 72f;
                        float distRiver = MathF.Abs(wz - riverCenter);
                        float riverCarve = distRiver < 18f ? (1f - distRiver / 18f) * 16f : 0f;

                        // Gentle flat plateau around Spawn Town (0,0)
                        float distSpawn = MathF.Sqrt(wx * wx + wz * wz);
                        float townFlatten = distSpawn < 56f ? Math.Clamp(1f - distSpawn / 56f, 0f, 1f) : 0f;

                        float rawY = 66f + n1 * 26f + n2 * 8f + mountain * 68f - riverCarve;
                        short y = (short)MathF.Round(rawY * (1f - townFlatten) + 69f * townFlatten);

                        byte waterDepth = 0;
                        ushort blockId = 0;
                        ushort biomeId = 0;
                        byte light = 3;

                        if (y < 62)
                        {
                            waterDepth = (byte)Math.Clamp(62 - y, 1, 24);
                            blockId = 1; // water
                            biomeId = distRiver < 22f ? (ushort)5 : (ushort)7;
                            y = 62;
                        }
                        else if (y <= 64 && distRiver < 24f)
                        {
                            blockId = 2; // sand beach
                            biomeId = 6;
                        }
                        else if (y >= 112)
                        {
                            blockId = 4; // snow_block
                            biomeId = 3;
                        }
                        else if (y >= 98)
                        {
                            blockId = 3; // stone
                            biomeId = 2;
                        }
                        else
                        {
                            // Cherry grove in NE quadrant
                            if (wx > 70 && wz < -30 && n2 > -0.15f)
                            {
                                biomeId = 4;
                                blockId = Hash(wx, wz) % 9 == 0 ? (ushort)7 : (ushort)0;
                                if (blockId == 7) y += 4;
                            }
                            else if (wx < -60 && wz < -40)
                            {
                                biomeId = 2;
                                blockId = Hash(wx, wz) % 7 == 0 ? (ushort)6 : (ushort)0;
                                if (blockId == 6) y += 5;
                            }
                            else if (n2 > 0.12f && distSpawn > 54f)
                            {
                                biomeId = 1;
                                blockId = Hash(wx, wz) % 6 == 0 ? (ushort)5 : (ushort)0;
                                if (blockId == 5) y += 4;
                            }
                            else
                            {
                                biomeId = 0;
                                blockId = 0;
                            }
                        }

                        // Spawn Town roads, houses, farms, and warm street lanterns!
                        if (distSpawn < 54f && waterDepth == 0)
                        {
                            bool onMainRoad = Math.Abs(wx) <= 2 || Math.Abs(wz) <= 2;
                            bool onPlaza = Math.Abs(wx) <= 8 && Math.Abs(wz) <= 8;
                            if (onPlaza)
                            {
                                blockId = ((wx + wz) & 1) == 0 ? (ushort)8 : (ushort)13;
                                y = 69;
                                light = 13;
                                if (Math.Abs(wx) == 6 && Math.Abs(wz) == 6)
                                {
                                    blockId = 12; // lantern
                                    y = 72;
                                    light = 15;
                                }
                            }
                            else if (onMainRoad)
                            {
                                blockId = 8; // cobble road
                                y = 69;
                                light = 10;
                                if ((Math.Abs(wx) == 2 && Math.Abs(wz) % 10 == 0) || (Math.Abs(wz) == 2 && Math.Abs(wx) % 10 == 0))
                                {
                                    blockId = 12;
                                    y = 72;
                                    light = 15;
                                }
                            }
                            else
                            {
                                // Cozy town houses on 4 quadrants
                                int bx = Math.Abs(wx);
                                int bz = Math.Abs(wz);
                                if (bx >= 12 && bx <= 26 && bz >= 12 && bz <= 24)
                                {
                                    bool roofEdge = bx == 12 || bx == 26 || bz == 12 || bz == 24;
                                    blockId = roofEdge ? (ushort)14 : (wx > 0 ? (ushort)10 : (ushort)9);
                                    y = (short)(75 - Math.Abs(bz - 18) / 2);
                                    light = 11;
                                }
                                else if (bx >= 30 && bx <= 44 && bz >= 10 && bz <= 24 && wx > 0 && wz > 0)
                                {
                                    // Wheat farm
                                    blockId = bx == 37 ? (ushort)1 : (ushort)11;
                                    waterDepth = bx == 37 ? (byte)1 : (byte)0;
                                    y = 69;
                                    light = 9;
                                }
                            }
                        }

                        // Wooden bridge across the river at wx = 86..90
                        if (wx >= 86 && wx <= 90 && distRiver < 20f)
                        {
                            blockId = 9;
                            waterDepth = 0;
                            y = 65;
                            light = 12;
                        }

                        snap.BlockIds[idx] = blockId;
                        snap.Heights[idx] = y;
                        snap.BiomeIds[idx] = biomeId;
                        snap.WaterDepth[idx] = waterDepth;
                        snap.LightLevels[idx] = light;
                    }
                }
                batch.Chunks.Add(snap);
            }
        }

        var dirty = await db.UpsertChunkBatchAsync(batch, ct);
        await renderer.RenderDirtyTilesAsync(batch.Dimension, dirty, ct);
    }

    private static async Task SeedNetherAsync(MapDatabase db, TileRenderer renderer, CancellationToken ct)
    {
        var blockPalette = new List<string>
        {
            "minecraft:netherrack",     // 0
            "minecraft:lava",           // 1
            "minecraft:crimson_nylium", // 2
            "minecraft:warped_nylium",  // 3
            "minecraft:basalt",         // 4
            "minecraft:nether_bricks",  // 5
            "minecraft:glowstone",      // 6
            "minecraft:soul_sand"       // 7
        };
        var biomePalette = new List<string>
        {
            "minecraft:nether_wastes",
            "minecraft:crimson_forest",
            "minecraft:warped_forest",
            "minecraft:basalt_deltas"
        };

        var batch = new ChunkBatchRequest
        {
            Dimension = "minecraft:the_nether",
            BlockPalette = blockPalette,
            BiomePalette = biomePalette
        };

        for (int cz = -8; cz < 8; cz++)
        {
            for (int cx = -8; cx < 8; cx++)
            {
                var snap = new ChunkSnapshotDto { ChunkX = cx, ChunkZ = cz };
                for (int lz = 0; lz < 16; lz++)
                {
                    for (int lx = 0; lx < 16; lx++)
                    {
                        int wx = cx * 16 + lx;
                        int wz = cz * 16 + lz;
                        int idx = lz * 16 + lx;

                        float n = Fbm(wx * 0.015f, wz * 0.015f);
                        short y = (short)(52 + n * 34f);
                        ushort blockId = 0;
                        ushort biomeId = 0;
                        byte light = 6;

                        if (y < 42)
                        {
                            blockId = 1; // lava
                            y = 42;
                            light = 15;
                        }
                        else if (wx > 20 && wz < 0)
                        {
                            blockId = 2; // crimson
                            biomeId = 1;
                            light = 8;
                        }
                        else if (wx < -20 && wz > 0)
                        {
                            blockId = 3; // warped
                            biomeId = 2;
                            light = 9;
                        }
                        else if (wx < -20 && wz < -20)
                        {
                            blockId = 4; // basalt
                            biomeId = 3;
                        }

                        // Nether Hub Highway along X and Z axes
                        if (Math.Abs(wx) <= 2 || Math.Abs(wz) <= 2)
                        {
                            blockId = 5; // nether_bricks
                            y = 64;
                            light = 12;
                            if (Math.Abs(wx) <= 1 && Math.Abs(wz) <= 1)
                            {
                                blockId = 6; // glowstone center
                                light = 15;
                            }
                        }

                        snap.BlockIds[idx] = blockId;
                        snap.Heights[idx] = y;
                        snap.BiomeIds[idx] = biomeId;
                        snap.WaterDepth[idx] = 0;
                        snap.LightLevels[idx] = light;
                    }
                }
                batch.Chunks.Add(snap);
            }
        }

        var dirty = await db.UpsertChunkBatchAsync(batch, ct);
        await renderer.RenderDirtyTilesAsync(batch.Dimension, dirty, ct);
    }

    private static async Task SeedEndAsync(MapDatabase db, TileRenderer renderer, CancellationToken ct)
    {
        var blockPalette = new List<string>
        {
            "minecraft:void_air",     // 0
            "minecraft:end_stone",    // 1
            "minecraft:obsidian",     // 2
            "minecraft:purpur_block", // 3
            "minecraft:end_stone_bricks" // 4
        };
        var biomePalette = new List<string> { "minecraft:the_end" };

        var batch = new ChunkBatchRequest
        {
            Dimension = "minecraft:the_end",
            BlockPalette = blockPalette,
            BiomePalette = biomePalette
        };

        for (int cz = -8; cz < 8; cz++)
        {
            for (int cx = -8; cx < 8; cx++)
            {
                var snap = new ChunkSnapshotDto { ChunkX = cx, ChunkZ = cz };
                for (int lz = 0; lz < 16; lz++)
                {
                    for (int lx = 0; lx < 16; lx++)
                    {
                        int wx = cx * 16 + lx;
                        int wz = cz * 16 + lz;
                        int idx = lz * 16 + lx;

                        float d = MathF.Sqrt(wx * wx + wz * wz);
                        float edgeNoise = Fbm(wx * 0.04f, wz * 0.04f) * 14f;
                        ushort blockId = 0;
                        short y = 0;
                        byte light = 2;

                        if (d < 62f + edgeNoise)
                        {
                            blockId = 1;
                            y = (short)(58 + (1f - d / 76f) * 8f + Fbm(wx * 0.06f, wz * 0.06f) * 3f);
                            light = 9;

                            // Ring of obsidian pillars
                            for (int p = 0; p < 8; p++)
                            {
                                float ang = p * MathF.PI * 2f / 8f;
                                float px = MathF.Cos(ang) * 36f;
                                float pz = MathF.Sin(ang) * 36f;
                                if (MathF.Sqrt((wx - px) * (wx - px) + (wz - pz) * (wz - pz)) < 3.2f)
                                {
                                    blockId = 2;
                                    y = (short)(80 + (p % 4) * 6);
                                    light = 12;
                                }
                            }
                        }
                        else if (d > 92f)
                        {
                            // Outer end islands
                            float island = Fbm(wx * 0.03f + 40f, wz * 0.03f - 20f);
                            if (island > 0.25f)
                            {
                                blockId = 1;
                                y = (short)(56 + island * 16f);
                                light = 8;
                            }
                        }

                        snap.BlockIds[idx] = blockId;
                        snap.Heights[idx] = y;
                        snap.BiomeIds[idx] = 0;
                        snap.WaterDepth[idx] = 0;
                        snap.LightLevels[idx] = light;
                    }
                }
                batch.Chunks.Add(snap);
            }
        }

        var dirty = await db.UpsertChunkBatchAsync(batch, ct);
        await renderer.RenderDirtyTilesAsync(batch.Dimension, dirty, ct);
    }

    private static float Fbm(float x, float y)
    {
        float value = 0f;
        float amp = 0.5f;
        for (int i = 0; i < 4; i++)
        {
            value += amp * ValueNoise(x, y);
            x *= 2.02f;
            y *= 2.02f;
            amp *= 0.5f;
        }
        return value;
    }

    private static float ValueNoise(float x, float y)
    {
        int x0 = (int)MathF.Floor(x);
        int y0 = (int)MathF.Floor(y);
        float fx = x - x0;
        float fy = y - y0;
        float u = fx * fx * (3f - 2f * fx);
        float v = fy * fy * (3f - 2f * fy);

        float a = HashFloat(x0, y0);
        float b = HashFloat(x0 + 1, y0);
        float c = HashFloat(x0, y0 + 1);
        float d = HashFloat(x0 + 1, y0 + 1);

        return (a + (b - a) * u) * (1f - v) + (c + (d - c) * u) * v;
    }

    private static float HashFloat(int x, int y) => ((Hash(x, y) & 0xFFFF) / 32767.5f) - 1f;

    private static uint Hash(int x, int y)
    {
        unchecked
        {
            uint h = (uint)(x * 374761393 + y * 668265263);
            h = (h ^ (h >> 13)) * 1274126177u;
            return h ^ (h >> 16);
        }
    }
}
