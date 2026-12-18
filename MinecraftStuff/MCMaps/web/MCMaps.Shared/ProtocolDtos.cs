namespace MCMaps.Shared;

/// <summary>
/// Batch of topological chunk snapshots pushed by the Forge server-side mod.
/// </summary>
public sealed class ChunkBatchRequest
{
    public string Dimension { get; set; } = "minecraft:overworld";
    public List<string> BlockPalette { get; set; } = [];
    public List<string> BiomePalette { get; set; } = [];
    public List<ChunkSnapshotDto> Chunks { get; set; } = [];
}

/// <summary>
/// Compact 16x16 (256 entries, row-major: index = localZ * 16 + localX) surface topology for one chunk.
/// </summary>
public sealed class ChunkSnapshotDto
{
    public int ChunkX { get; set; }
    public int ChunkZ { get; set; }

    /// <summary>Indices into ChunkBatchRequest.BlockPalette (length 256).</summary>
    public ushort[] BlockIds { get; set; } = new ushort[256];

    /// <summary>Surface Y coordinate per column (length 256).</summary>
    public short[] Heights { get; set; } = new short[256];

    /// <summary>Indices into ChunkBatchRequest.BiomePalette (length 256).</summary>
    public ushort[] BiomeIds { get; set; } = new ushort[256];

    /// <summary>Water depth above the ocean/river floor (0 if not water, length 256).</summary>
    public int[] WaterDepth { get; set; } = new int[256];

    /// <summary>Combined light level 0..15 at surface (length 256).</summary>
    public int[] LightLevels { get; set; } = new int[256];
}

public sealed class PlayerUpdateBatch
{
    public List<PlayerStateDto> Players { get; set; } = [];
}

public sealed class PlayerStateDto
{
    public string Uuid { get; set; } = "";
    public string Name { get; set; } = "";
    public string Dimension { get; set; } = "minecraft:overworld";
    public double X { get; set; }
    public double Y { get; set; }
    public double Z { get; set; }
    public float Yaw { get; set; }
    public float Pitch { get; set; }
    public float Health { get; set; } = 20f;
    public float MaxHealth { get; set; } = 20f;
    public string GameMode { get; set; } = "survival";
}

public sealed class WorldStatusDto
{
    public string ServerName { get; set; } = "MC Maps Server";
    public long DayTime { get; set; }
    public long GameTime { get; set; }
    public bool IsRaining { get; set; }
    public bool IsThundering { get; set; }
    public int OnlinePlayers { get; set; }
    public double Tps { get; set; } = 20.0;
    public bool IsDemoMode { get; set; }
    public DateTimeOffset UpdatedAt { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class MapPinDto
{
    public long Id { get; set; }
    public string Name { get; set; } = "";
    public string Description { get; set; } = "";
    public string Dimension { get; set; } = "minecraft:overworld";
    public int X { get; set; }
    public int Y { get; set; } = 64;
    public int Z { get; set; }
    public string Color { get; set; } = "#EA4335";
    public string Category { get; set; } = "waypoint";
    public DateTimeOffset CreatedAt { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class BlockInfoDto
{
    public string Dimension { get; set; } = "minecraft:overworld";
    public int X { get; set; }
    public int Y { get; set; }
    public int Z { get; set; }
    public string BlockId { get; set; } = "minecraft:air";
    public string BiomeId { get; set; } = "minecraft:plains";
    public byte WaterDepth { get; set; }
    public byte LightLevel { get; set; }
    public bool Found { get; set; }
}

public sealed class TileUpdateNotification
{
    public string Dimension { get; set; } = "minecraft:overworld";
    public string Layer { get; set; } = "surface";
    public int Zoom { get; set; }
    public int TileX { get; set; }
    public int TileZ { get; set; }
    public long Version { get; set; }
}

public sealed class SearchResultDto
{
    public string Kind { get; set; } = "pin"; // "player", "pin", "coords"
    public string Title { get; set; } = "";
    public string Subtitle { get; set; } = "";
    public string Dimension { get; set; } = "minecraft:overworld";
    public double X { get; set; }
    public double Y { get; set; }
    public double Z { get; set; }
    public string? Color { get; set; }
}

public static class MapLayers
{
    public const string Surface = "surface";
    public const string Elevation = "elevation";
    public const string Biome = "biome";
    public const string Night = "night";

    public static readonly string[] All = [Surface, Elevation, Biome, Night];

    public static bool IsValid(string layer) =>
        layer is Surface or Elevation or Biome or Night;
}
