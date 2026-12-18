using SkiaSharp;

namespace MCMaps.Engine;

public readonly record struct BlockVisual(byte R, byte G, byte B, bool IsGrassTinted = false, bool IsFoliageTinted = false, bool IsWater = false, bool IsEmissive = false);
public readonly record struct BiomeVisual(byte GrassR, byte GrassG, byte GrassB, byte FoliageR, byte FoliageG, byte FoliageB, byte WaterR, byte WaterG, byte WaterB, byte MapR, byte MapG, byte MapB);

/// <summary>
/// Minecraft 1.21.5 block and biome color tables with smart heuristics for modded/unlisted blocks.
/// </summary>
public static class BlockPalette
{
    private static readonly Dictionary<string, BlockVisual> Blocks = new(StringComparer.OrdinalIgnoreCase)
    {
        // Terrain & Nature
        ["minecraft:grass_block"] = new(124, 189, 107, IsGrassTinted: true),
        ["minecraft:short_grass"] = new(124, 189, 107, IsGrassTinted: true),
        ["minecraft:tall_grass"] = new(124, 189, 107, IsGrassTinted: true),
        ["minecraft:dirt"] = new(134, 96, 67),
        ["minecraft:coarse_dirt"] = new(119, 85, 59),
        ["minecraft:podzol"] = new(106, 76, 46),
        ["minecraft:mycelium"] = new(111, 99, 105),
        ["minecraft:dirt_path"] = new(148, 121, 65),
        ["minecraft:farmland"] = new(102, 66, 39),
        ["minecraft:mud"] = new(60, 57, 60),
        ["minecraft:sand"] = new(219, 207, 163),
        ["minecraft:red_sand"] = new(190, 102, 33),
        ["minecraft:sandstone"] = new(216, 203, 155),
        ["minecraft:gravel"] = new(131, 127, 126),
        ["minecraft:clay"] = new(160, 166, 179),
        ["minecraft:snow"] = new(244, 248, 250),
        ["minecraft:snow_block"] = new(244, 248, 250),
        ["minecraft:powder_snow"] = new(248, 253, 253),
        ["minecraft:ice"] = new(145, 183, 253),
        ["minecraft:packed_ice"] = new(141, 180, 250),
        ["minecraft:blue_ice"] = new(116, 167, 253),

        // Water & Lava
        ["minecraft:water"] = new(63, 118, 228, IsWater: true),
        ["minecraft:lava"] = new(226, 98, 22, IsEmissive: true),

        // Stone & Ores
        ["minecraft:stone"] = new(125, 125, 125),
        ["minecraft:cobblestone"] = new(115, 115, 115),
        ["minecraft:mossy_cobblestone"] = new(105, 118, 98),
        ["minecraft:stone_bricks"] = new(122, 122, 122),
        ["minecraft:deepslate"] = new(78, 78, 84),
        ["minecraft:granite"] = new(149, 103, 85),
        ["minecraft:diorite"] = new(188, 188, 188),
        ["minecraft:andesite"] = new(136, 136, 136),
        ["minecraft:tuff"] = new(108, 109, 102),
        ["minecraft:calcite"] = new(223, 224, 220),
        ["minecraft:terracotta"] = new(152, 94, 67),
        ["minecraft:red_terracotta"] = new(143, 61, 46),
        ["minecraft:orange_terracotta"] = new(161, 83, 37),
        ["minecraft:yellow_terracotta"] = new(186, 133, 35),
        ["minecraft:white_terracotta"] = new(209, 178, 161),
        ["minecraft:obsidian"] = new(20, 18, 29),
        ["minecraft:bedrock"] = new(52, 52, 52),

        // Leaves & Wood
        ["minecraft:oak_leaves"] = new(76, 136, 48, IsFoliageTinted: true),
        ["minecraft:birch_leaves"] = new(110, 152, 74),
        ["minecraft:spruce_leaves"] = new(61, 97, 61),
        ["minecraft:jungle_leaves"] = new(68, 150, 44, IsFoliageTinted: true),
        ["minecraft:acacia_leaves"] = new(105, 130, 52, IsFoliageTinted: true),
        ["minecraft:dark_oak_leaves"] = new(62, 110, 40, IsFoliageTinted: true),
        ["minecraft:cherry_leaves"] = new(242, 173, 200),
        ["minecraft:pale_oak_leaves"] = new(121, 130, 124),
        ["minecraft:azalea_leaves"] = new(96, 132, 56),
        ["minecraft:oak_log"] = new(109, 85, 50),
        ["minecraft:spruce_log"] = new(58, 37, 16),
        ["minecraft:birch_log"] = new(216, 215, 210),
        ["minecraft:cherry_log"] = new(54, 33, 44),
        ["minecraft:pale_oak_log"] = new(90, 82, 78),
        ["minecraft:oak_planks"] = new(162, 130, 78),
        ["minecraft:spruce_planks"] = new(114, 84, 48),
        ["minecraft:birch_planks"] = new(192, 175, 121),
        ["minecraft:dark_oak_planks"] = new(66, 43, 20),
        ["minecraft:cherry_planks"] = new(226, 178, 172),

        // Crops & Lights
        ["minecraft:wheat"] = new(216, 184, 72),
        ["minecraft:hay_block"] = new(186, 151, 44),
        ["minecraft:torch"] = new(255, 224, 122, IsEmissive: true),
        ["minecraft:lantern"] = new(255, 212, 112, IsEmissive: true),
        ["minecraft:glowstone"] = new(235, 198, 108, IsEmissive: true),
        ["minecraft:sea_lantern"] = new(172, 216, 214, IsEmissive: true),
        ["minecraft:shroomlight"] = new(244, 156, 72, IsEmissive: true),
        ["minecraft:campfire"] = new(244, 148, 52, IsEmissive: true),
        ["minecraft:bricks"] = new(150, 97, 83),
        ["minecraft:glass"] = new(195, 220, 232),
        ["minecraft:red_wool"] = new(161, 39, 34),
        ["minecraft:blue_wool"] = new(53, 57, 157),
        ["minecraft:white_wool"] = new(233, 236, 236),

        // Nether
        ["minecraft:netherrack"] = new(97, 38, 38),
        ["minecraft:nether_bricks"] = new(44, 21, 26),
        ["minecraft:crimson_nylium"] = new(130, 31, 31),
        ["minecraft:warped_nylium"] = new(43, 114, 101),
        ["minecraft:crimson_wart_block"] = new(114, 2, 2),
        ["minecraft:warped_wart_block"] = new(22, 119, 121),
        ["minecraft:soul_sand"] = new(81, 62, 50),
        ["minecraft:soul_soil"] = new(75, 57, 46),
        ["minecraft:basalt"] = new(73, 72, 77),
        ["minecraft:blackstone"] = new(42, 36, 41),
        ["minecraft:magma_block"] = new(142, 63, 31, IsEmissive: true),

        // End
        ["minecraft:end_stone"] = new(219, 222, 158),
        ["minecraft:end_stone_bricks"] = new(218, 224, 162),
        ["minecraft:purpur_block"] = new(169, 125, 169),
        ["minecraft:chorus_plant"] = new(93, 57, 93),
        ["minecraft:air"] = new(14, 16, 22),
        ["minecraft:void_air"] = new(10, 12, 18),
    };

    private static readonly Dictionary<string, BiomeVisual> Biomes = new(StringComparer.OrdinalIgnoreCase)
    {
        ["minecraft:plains"] = new(145, 189, 89, 119, 171, 47, 63, 118, 228, 141, 179, 96),
        ["minecraft:forest"] = new(121, 192, 90, 89, 174, 48, 63, 118, 228, 5, 102, 33),
        ["minecraft:birch_forest"] = new(136, 187, 103, 107, 169, 65, 63, 118, 228, 48, 116, 68),
        ["minecraft:taiga"] = new(134, 183, 131, 104, 164, 100, 63, 118, 228, 11, 102, 89),
        ["minecraft:snowy_plains"] = new(128, 180, 151, 96, 161, 123, 61, 87, 214, 255, 255, 255),
        ["minecraft:snowy_slopes"] = new(128, 180, 151, 96, 161, 123, 61, 87, 214, 220, 232, 240),
        ["minecraft:desert"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 250, 148, 24),
        ["minecraft:savanna"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 189, 178, 95),
        ["minecraft:jungle"] = new(89, 201, 60, 48, 187, 11, 63, 118, 228, 83, 123, 9),
        ["minecraft:swamp"] = new(106, 112, 57, 106, 112, 57, 97, 123, 100, 7, 249, 178),
        ["minecraft:cherry_grove"] = new(182, 219, 97, 182, 219, 97, 93, 183, 239, 247, 185, 208),
        ["minecraft:pale_garden"] = new(119, 130, 114, 135, 141, 118, 118, 136, 157, 110, 116, 112),
        ["minecraft:river"] = new(145, 189, 89, 119, 171, 47, 63, 118, 228, 0, 0, 255),
        ["minecraft:ocean"] = new(145, 189, 89, 119, 171, 47, 63, 118, 228, 0, 0, 112),
        ["minecraft:warm_ocean"] = new(145, 189, 89, 119, 171, 47, 67, 213, 238, 0, 150, 200),
        ["minecraft:beach"] = new(145, 189, 89, 119, 171, 47, 63, 118, 228, 250, 222, 85),
        ["minecraft:badlands"] = new(144, 129, 77, 158, 129, 77, 63, 118, 228, 217, 69, 21),
        ["minecraft:nether_wastes"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 191, 59, 59),
        ["minecraft:crimson_forest"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 221, 8, 8),
        ["minecraft:warped_forest"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 73, 144, 123),
        ["minecraft:basalt_deltas"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 64, 54, 54),
        ["minecraft:soul_sand_valley"] = new(191, 183, 85, 174, 164, 42, 63, 118, 228, 94, 56, 48),
        ["minecraft:the_end"] = new(145, 189, 89, 119, 171, 47, 63, 118, 228, 128, 128, 255),
    };

    private static readonly BiomeVisual DefaultBiome = Biomes["minecraft:plains"];

    public static BlockVisual GetBlock(string blockId)
    {
        if (Blocks.TryGetValue(blockId, out var vis))
            return vis;

        // Heuristic fallback for modded/unlisted 1.21.5 variants
        var id = blockId.ToLowerInvariant();
        if (id.Contains("water")) return Blocks["minecraft:water"];
        if (id.Contains("lava")) return Blocks["minecraft:lava"];
        if (id.Contains("leaves")) return Blocks["minecraft:oak_leaves"];
        if (id.Contains("grass")) return Blocks["minecraft:grass_block"];
        if (id.Contains("snow")) return Blocks["minecraft:snow_block"];
        if (id.Contains("ice")) return Blocks["minecraft:ice"];
        if (id.Contains("sand")) return Blocks["minecraft:sand"];
        if (id.Contains("plank") || id.Contains("stairs") || id.Contains("slab") || id.Contains("fence"))
            return id.Contains("stone") || id.Contains("cobble") || id.Contains("brick")
                ? Blocks["minecraft:stone_bricks"]
                : Blocks["minecraft:oak_planks"];
        if (id.Contains("log") || id.Contains("wood")) return Blocks["minecraft:oak_log"];
        if (id.Contains("deepslate")) return Blocks["minecraft:deepslate"];
        if (id.Contains("stone") || id.Contains("ore")) return Blocks["minecraft:stone"];
        if (id.Contains("copper")) return new(192, 107, 79);
        if (id.Contains("amethyst")) return new(133, 97, 191);
        if (id.Contains("flower") || id.Contains("poppy") || id.Contains("rose")) return new(214, 68, 68);
        if (id.Contains("dandelion") || id.Contains("sunflower")) return new(235, 206, 62);
        if (id.Contains("lantern") || id.Contains("torch") || id.Contains("glow")) return Blocks["minecraft:lantern"];
        if (id.Contains("air")) return Blocks["minecraft:air"];

        return new(138, 138, 142);
    }

    public static BiomeVisual GetBiome(string biomeId)
    {
        if (Biomes.TryGetValue(biomeId, out var vis))
            return vis;

        var id = biomeId.ToLowerInvariant();
        if (id.Contains("snow") || id.Contains("frozen") || id.Contains("ice")) return Biomes["minecraft:snowy_plains"];
        if (id.Contains("desert")) return Biomes["minecraft:desert"];
        if (id.Contains("jungle")) return Biomes["minecraft:jungle"];
        if (id.Contains("taiga")) return Biomes["minecraft:taiga"];
        if (id.Contains("swamp") || id.Contains("mangrove")) return Biomes["minecraft:swamp"];
        if (id.Contains("cherry")) return Biomes["minecraft:cherry_grove"];
        if (id.Contains("ocean")) return Biomes["minecraft:ocean"];
        if (id.Contains("river")) return Biomes["minecraft:river"];
        if (id.Contains("forest")) return Biomes["minecraft:forest"];
        if (id.Contains("nether")) return Biomes["minecraft:nether_wastes"];
        if (id.Contains("end")) return Biomes["minecraft:the_end"];
        return DefaultBiome;
    }

    /// <summary>
    /// Topographic elevation color ramp (used for the Elevation map layer).
    /// </summary>
    public static SKColor ElevationColor(short y, byte waterDepth)
    {
        if (waterDepth > 0)
        {
            float d = Math.Clamp(waterDepth / 24f, 0f, 1f);
            byte r = (byte)(64 - d * 48);
            byte g = (byte)(156 - d * 100);
            byte b = (byte)(220 - d * 90);
            return new SKColor(r, g, b);
        }

        // Contour line every 16 blocks for that crisp Google Maps Terrain feel
        bool contour = Math.Abs(y) % 16 == 0;
        float t = Math.Clamp((y - 50f) / 140f, 0f, 1f);
        byte cr, cg, cb;
        if (t < 0.25f)
        {
            float u = t / 0.25f;
            cr = (byte)(86 + u * 64);
            cg = (byte)(168 + u * 34);
            cb = (byte)(94 - u * 18);
        }
        else if (t < 0.55f)
        {
            float u = (t - 0.25f) / 0.30f;
            cr = (byte)(150 + u * 62);
            cg = (byte)(202 - u * 44);
            cb = (byte)(76 - u * 10);
        }
        else if (t < 0.80f)
        {
            float u = (t - 0.55f) / 0.25f;
            cr = (byte)(212 - u * 48);
            cg = (byte)(158 - u * 42);
            cb = (byte)(66 + u * 34);
        }
        else
        {
            float u = (t - 0.80f) / 0.20f;
            cr = (byte)(164 + u * 84);
            cg = (byte)(116 + u * 132);
            cb = (byte)(100 + u * 150);
        }

        if (contour)
        {
            cr = (byte)(cr * 0.82f);
            cg = (byte)(cg * 0.82f);
            cb = (byte)(cb * 0.82f);
        }

        return new SKColor(cr, cg, cb);
    }
}
