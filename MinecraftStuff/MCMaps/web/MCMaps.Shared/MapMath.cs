namespace MCMaps.Shared;

/// <summary>
/// Coordinate conversion utilities between Minecraft Blocks, Chunks, and Web Map Tiles.
///
/// Tile Pyramid Design:
/// - TileSize = 256 pixels
/// - NativeZoom (MaxNativeZoom) = 4: 1 pixel = 1 block, 1 tile = 256x256 blocks = 16x16 chunks
/// - Zoom 3: 1 pixel = 2 blocks (512 blocks/tile)
/// - Zoom 2: 1 pixel = 4 blocks (1024 blocks/tile)
/// - Zoom 1: 1 pixel = 8 blocks (2048 blocks/tile)
/// - Zoom 0: 1 pixel = 16 blocks (4096 blocks/tile)
/// - Zoom 5..8 ("Street Level"): Leaflet upscales zoom-4 tiles with nearest-neighbor pixel rendering
///   so individual blocks stay razor sharp (up to 16x16 screen pixels per block at zoom 8).
/// </summary>
public static class MapMath
{
    public const int ChunkSize = 16;
    public const int TileSize = 256;
    public const int ChunksPerNativeTile = TileSize / ChunkSize; // 16
    public const int MinZoom = 0;
    public const int MaxNativeZoom = 4;
    public const int MaxStreetZoom = 8;

    public static int BlockToChunk(int blockCoord) => blockCoord >> 4;

    public static int ChunkToNativeTile(int chunkCoord) => chunkCoord >> 4;

    public static int BlockToTile(int blockCoord, int zoom)
    {
        int shift = MaxNativeZoom - zoom;
        int blocksPerTile = TileSize << shift;
        return FloorDiv(blockCoord, blocksPerTile);
    }

    public static int TileToParent(int tileCoord) => tileCoord >> 1;

    public static int FloorDiv(int a, int b)
    {
        int q = a / b;
        int r = a % b;
        if (r != 0 && ((a ^ b) < 0)) q--;
        return q;
    }

    public static int FloorMod(int a, int b)
    {
        int r = a % b;
        return r < 0 ? r + b : r;
    }

    /// <summary>
    /// Converts Overworld coordinates to Nether coordinates (divide X and Z by 8).
    /// </summary>
    public static (int X, int Z) OverworldToNether(int x, int z) => (FloorDiv(x, 8), FloorDiv(z, 8));

    /// <summary>
    /// Converts Nether coordinates to Overworld coordinates (multiply X and Z by 8).
    /// </summary>
    public static (int X, int Z) NetherToOverworld(int x, int z) => (x * 8, z * 8);

    /// <summary>
    /// Euclidean horizontal distance between two blocks.
    /// </summary>
    public static double HorizontalDistance(double x1, double z1, double x2, double z2)
    {
        double dx = x2 - x1;
        double dz = z2 - z1;
        return Math.Sqrt(dx * dx + dz * dz);
    }

    public static string NormalizeDimension(string dimension)
    {
        return dimension.Trim().ToLowerInvariant() switch
        {
            "overworld" or "minecraft:overworld" or "0" => "minecraft:overworld",
            "nether" or "the_nether" or "minecraft:the_nether" or "-1" => "minecraft:the_nether",
            "end" or "the_end" or "minecraft:the_end" or "1" => "minecraft:the_end",
            var other => other
        };
    }

    public static string DimensionSlug(string dimension)
    {
        return NormalizeDimension(dimension) switch
        {
            "minecraft:overworld" => "overworld",
            "minecraft:the_nether" => "the_nether",
            "minecraft:the_end" => "the_end",
            var other => other.Replace(":", "_")
        };
    }

    public static string DimensionDisplayName(string dimension)
    {
        return NormalizeDimension(dimension) switch
        {
            "minecraft:overworld" => "Overworld",
            "minecraft:the_nether" => "The Nether",
            "minecraft:the_end" => "The End",
            var other => other
        };
    }
}
