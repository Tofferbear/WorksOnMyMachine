using System.Collections.Concurrent;
using System.IO.Compression;
using MCMaps.Shared;
using Microsoft.Data.Sqlite;

namespace MCMaps.Engine;

public readonly record struct StoredChunk(
    int ChunkX,
    int ChunkZ,
    ushort[] BlockIds,
    short[] Heights,
    ushort[] BiomeIds,
    byte[] WaterDepth,
    byte[] LightLevels);

public sealed class MapDatabase
{
    private readonly string _connectionString;
    private readonly string _journalMode;
    private readonly SemaphoreSlim _writeLock = new(1, 1);

    private readonly ConcurrentDictionary<string, ushort> _blockNameToId = new(StringComparer.OrdinalIgnoreCase);
    private readonly ConcurrentDictionary<ushort, string> _blockIdToName = new();
    private readonly ConcurrentDictionary<string, ushort> _biomeNameToId = new(StringComparer.OrdinalIgnoreCase);
    private readonly ConcurrentDictionary<ushort, string> _biomeIdToName = new();

    public MapDatabase(string dbPath, bool useWal = true)
    {
        var dir = Path.GetDirectoryName(dbPath);
        if (!string.IsNullOrEmpty(dir))
            Directory.CreateDirectory(dir);

        _journalMode = useWal ? "WAL" : "DELETE";
        _connectionString = new SqliteConnectionStringBuilder
        {
            DataSource = dbPath,
            Mode = SqliteOpenMode.ReadWriteCreate,
            Cache = SqliteCacheMode.Shared
        }.ToString();

        InitializeSchema();
        LoadPalettes();
    }

    private SqliteConnection OpenConnection()
    {
        var conn = new SqliteConnection(_connectionString);
        conn.Open();
        using var pragma = conn.CreateCommand();
        pragma.CommandText = $"PRAGMA journal_mode={_journalMode}; PRAGMA synchronous=NORMAL; PRAGMA busy_timeout=5000;";
        pragma.ExecuteNonQuery();
        return conn;
    }

    private void InitializeSchema()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            CREATE TABLE IF NOT EXISTS block_palette (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE
            );
            CREATE TABLE IF NOT EXISTS biome_palette (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE
            );
            CREATE TABLE IF NOT EXISTS chunks (
                dimension TEXT NOT NULL,
                chunk_x INTEGER NOT NULL,
                chunk_z INTEGER NOT NULL,
                data BLOB NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (dimension, chunk_x, chunk_z)
            );
            CREATE TABLE IF NOT EXISTS tiles (
                dimension TEXT NOT NULL,
                layer TEXT NOT NULL,
                zoom INTEGER NOT NULL,
                tile_x INTEGER NOT NULL,
                tile_z INTEGER NOT NULL,
                version INTEGER NOT NULL,
                webp BLOB NOT NULL,
                PRIMARY KEY (dimension, layer, zoom, tile_x, tile_z)
            );
            CREATE TABLE IF NOT EXISTS pins (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                dimension TEXT NOT NULL,
                x INTEGER NOT NULL,
                y INTEGER NOT NULL,
                z INTEGER NOT NULL,
                color TEXT NOT NULL DEFAULT '#EA4335',
                category TEXT NOT NULL DEFAULT 'waypoint',
                created_at TEXT NOT NULL
            );
            """;
        cmd.ExecuteNonQuery();
    }

    private void LoadPalettes()
    {
        using var conn = OpenConnection();

        using (var cmd = conn.CreateCommand())
        {
            cmd.CommandText = "SELECT id, name FROM block_palette";
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                ushort id = (ushort)reader.GetInt32(0);
                string name = reader.GetString(1);
                _blockNameToId[name] = id;
                _blockIdToName[id] = name;
            }
        }

        using (var cmd = conn.CreateCommand())
        {
            cmd.CommandText = "SELECT id, name FROM biome_palette";
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                ushort id = (ushort)reader.GetInt32(0);
                string name = reader.GetString(1);
                _biomeNameToId[name] = id;
                _biomeIdToName[id] = name;
            }
        }
    }

    public string GetBlockName(ushort globalId) =>
        _blockIdToName.TryGetValue(globalId, out var name) ? name : "minecraft:air";

    public string GetBiomeName(ushort globalId) =>
        _biomeIdToName.TryGetValue(globalId, out var name) ? name : "minecraft:plains";

    private ushort EnsurePaletteId(SqliteConnection conn, SqliteTransaction tx, bool isBlock, string name)
    {
        var map = isBlock ? _blockNameToId : _biomeNameToId;
        if (map.TryGetValue(name, out var existing))
            return existing;

        string table = isBlock ? "block_palette" : "biome_palette";
        using (var insert = conn.CreateCommand())
        {
            insert.Transaction = tx;
            insert.CommandText = $"INSERT OR IGNORE INTO {table} (name) VALUES ($name)";
            insert.Parameters.AddWithValue("$name", name);
            insert.ExecuteNonQuery();
        }

        using (var select = conn.CreateCommand())
        {
            select.Transaction = tx;
            select.CommandText = $"SELECT id FROM {table} WHERE name = $name";
            select.Parameters.AddWithValue("$name", name);
            ushort id = (ushort)Convert.ToInt32(select.ExecuteScalar());
            map[name] = id;
            (isBlock ? _blockIdToName : _biomeIdToName)[id] = name;
            return id;
        }
    }

    public async Task<HashSet<(int TileX, int TileZ)>> UpsertChunkBatchAsync(ChunkBatchRequest batch, CancellationToken ct = default)
    {
        var dimension = MapMath.NormalizeDimension(batch.Dimension);
        var dirtyTiles = new HashSet<(int TileX, int TileZ)>();
        if (batch.Chunks.Count == 0) return dirtyTiles;

        await _writeLock.WaitAsync(ct);
        try
        {
            using var conn = OpenConnection();
            using var tx = conn.BeginTransaction();

            // Map batch-local palette indices to global SQLite palette IDs
            var blockRemap = new ushort[batch.BlockPalette.Count];
            for (int i = 0; i < batch.BlockPalette.Count; i++)
                blockRemap[i] = EnsurePaletteId(conn, tx, isBlock: true, batch.BlockPalette[i]);

            var biomeRemap = new ushort[batch.BiomePalette.Count];
            for (int i = 0; i < batch.BiomePalette.Count; i++)
                biomeRemap[i] = EnsurePaletteId(conn, tx, isBlock: false, batch.BiomePalette[i]);

            using var upsert = conn.CreateCommand();
            upsert.Transaction = tx;
            upsert.CommandText = """
                INSERT INTO chunks (dimension, chunk_x, chunk_z, data, updated_at)
                VALUES ($dim, $cx, $cz, $data, $ts)
                ON CONFLICT(dimension, chunk_x, chunk_z)
                DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at;
                """;
            var pDim = upsert.Parameters.Add("$dim", SqliteType.Text);
            var pCx = upsert.Parameters.Add("$cx", SqliteType.Integer);
            var pCz = upsert.Parameters.Add("$cz", SqliteType.Integer);
            var pData = upsert.Parameters.Add("$data", SqliteType.Blob);
            var pTs = upsert.Parameters.Add("$ts", SqliteType.Integer);

            long now = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
            var globalBlocks = new ushort[256];
            var globalBiomes = new ushort[256];

            foreach (var chunk in batch.Chunks)
            {
                for (int i = 0; i < 256; i++)
                {
                    ushort bIdx = i < chunk.BlockIds.Length ? chunk.BlockIds[i] : (ushort)0;
                    ushort biIdx = i < chunk.BiomeIds.Length ? chunk.BiomeIds[i] : (ushort)0;
                    globalBlocks[i] = bIdx < blockRemap.Length ? blockRemap[bIdx] : (ushort)0;
                    globalBiomes[i] = biIdx < biomeRemap.Length ? biomeRemap[biIdx] : (ushort)0;
                }

                byte[] blob = EncodeChunk(globalBlocks, chunk.Heights, globalBiomes, chunk.WaterDepth, chunk.LightLevels);
                pDim.Value = dimension;
                pCx.Value = chunk.ChunkX;
                pCz.Value = chunk.ChunkZ;
                pData.Value = blob;
                pTs.Value = now;
                upsert.ExecuteNonQuery();

                int tileX = MapMath.ChunkToNativeTile(chunk.ChunkX);
                int tileZ = MapMath.ChunkToNativeTile(chunk.ChunkZ);
                dirtyTiles.Add((tileX, tileZ));

                // Also mark adjacent east/south tiles dirty if chunk sits on a tile edge (for seamless hillshading)
                if (MapMath.FloorMod(chunk.ChunkX, MapMath.ChunksPerNativeTile) == MapMath.ChunksPerNativeTile - 1)
                    dirtyTiles.Add((tileX + 1, tileZ));
                if (MapMath.FloorMod(chunk.ChunkZ, MapMath.ChunksPerNativeTile) == MapMath.ChunksPerNativeTile - 1)
                    dirtyTiles.Add((tileX, tileZ + 1));
            }

            tx.Commit();
        }
        finally
        {
            _writeLock.Release();
        }

        return dirtyTiles;
    }

    public Dictionary<(int ChunkX, int ChunkZ), StoredChunk> GetChunksInRange(
        string dimension, int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        var result = new Dictionary<(int, int), StoredChunk>();

        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            SELECT chunk_x, chunk_z, data FROM chunks
            WHERE dimension = $dim
              AND chunk_x >= $minX AND chunk_x <= $maxX
              AND chunk_z >= $minZ AND chunk_z <= $maxZ;
            """;
        cmd.Parameters.AddWithValue("$dim", dimension);
        cmd.Parameters.AddWithValue("$minX", minChunkX);
        cmd.Parameters.AddWithValue("$maxX", maxChunkX);
        cmd.Parameters.AddWithValue("$minZ", minChunkZ);
        cmd.Parameters.AddWithValue("$maxZ", maxChunkZ);

        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            int cx = reader.GetInt32(0);
            int cz = reader.GetInt32(1);
            byte[] blob = (byte[])reader[2];
            result[(cx, cz)] = DecodeChunk(cx, cz, blob);
        }

        return result;
    }

    public BlockInfoDto InspectBlock(string dimension, int blockX, int blockZ)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        int cx = MapMath.BlockToChunk(blockX);
        int cz = MapMath.BlockToChunk(blockZ);
        int lx = MapMath.FloorMod(blockX, 16);
        int lz = MapMath.FloorMod(blockZ, 16);

        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT data FROM chunks WHERE dimension = $dim AND chunk_x = $cx AND chunk_z = $cz";
        cmd.Parameters.AddWithValue("$dim", dimension);
        cmd.Parameters.AddWithValue("$cx", cx);
        cmd.Parameters.AddWithValue("$cz", cz);

        var obj = cmd.ExecuteScalar();
        if (obj is not byte[] blob)
            return new BlockInfoDto { Dimension = dimension, X = blockX, Z = blockZ, Found = false };

        var chunk = DecodeChunk(cx, cz, blob);
        int idx = lz * 16 + lx;
        return new BlockInfoDto
        {
            Dimension = dimension,
            X = blockX,
            Y = chunk.Heights[idx],
            Z = blockZ,
            BlockId = GetBlockName(chunk.BlockIds[idx]),
            BiomeId = GetBiomeName(chunk.BiomeIds[idx]),
            WaterDepth = chunk.WaterDepth[idx],
            LightLevel = chunk.LightLevels[idx],
            Found = true
        };
    }

    public async Task<long> SaveTileAsync(string dimension, string layer, int zoom, int tileX, int tileZ, byte[] webp, CancellationToken ct = default)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        long version = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

        await _writeLock.WaitAsync(ct);
        try
        {
            using var conn = OpenConnection();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = """
                INSERT INTO tiles (dimension, layer, zoom, tile_x, tile_z, version, webp)
                VALUES ($dim, $layer, $z, $tx, $tz, $ver, $webp)
                ON CONFLICT(dimension, layer, zoom, tile_x, tile_z)
                DO UPDATE SET version = excluded.version, webp = excluded.webp;
                """;
            cmd.Parameters.AddWithValue("$dim", dimension);
            cmd.Parameters.AddWithValue("$layer", layer);
            cmd.Parameters.AddWithValue("$z", zoom);
            cmd.Parameters.AddWithValue("$tx", tileX);
            cmd.Parameters.AddWithValue("$tz", tileZ);
            cmd.Parameters.AddWithValue("$ver", version);
            cmd.Parameters.AddWithValue("$webp", webp);
            cmd.ExecuteNonQuery();
        }
        finally
        {
            _writeLock.Release();
        }

        return version;
    }

    public (byte[] Webp, long Version)? GetTile(string dimension, string layer, int zoom, int tileX, int tileZ)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = """
            SELECT webp, version FROM tiles
            WHERE dimension = $dim AND layer = $layer AND zoom = $z AND tile_x = $tx AND tile_z = $tz;
            """;
        cmd.Parameters.AddWithValue("$dim", dimension);
        cmd.Parameters.AddWithValue("$layer", layer);
        cmd.Parameters.AddWithValue("$z", zoom);
        cmd.Parameters.AddWithValue("$tx", tileX);
        cmd.Parameters.AddWithValue("$tz", tileZ);

        using var reader = cmd.ExecuteReader();
        if (!reader.Read()) return null;
        return ((byte[])reader[0], reader.GetInt64(1));
    }

    public bool HasAnyChunks()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT 1 FROM chunks LIMIT 1";
        return cmd.ExecuteScalar() is not null;
    }

    public long GetChunkCount()
    {
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT COUNT(*) FROM chunks";
        return Convert.ToInt64(cmd.ExecuteScalar());
    }

    public (int X, int Z)? GetDefaultCenter(string dimension)
    {
        dimension = MapMath.NormalizeDimension(dimension);
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        cmd.CommandText = "SELECT AVG(chunk_x), AVG(chunk_z) FROM chunks WHERE dimension = $dim";
        cmd.Parameters.AddWithValue("$dim", dimension);
        using var reader = cmd.ExecuteReader();
        if (!reader.Read() || reader.IsDBNull(0) || reader.IsDBNull(1))
            return null;

        int bx = (int)Math.Round(reader.GetDouble(0) * 16.0 + 8.0);
        int bz = (int)Math.Round(reader.GetDouble(1) * 16.0 + 8.0);
        return (bx, bz);
    }

    // --- Pins CRUD ---

    public List<MapPinDto> GetPins(string? dimension = null)
    {
        var pins = new List<MapPinDto>();
        using var conn = OpenConnection();
        using var cmd = conn.CreateCommand();
        if (string.IsNullOrWhiteSpace(dimension))
        {
            cmd.CommandText = "SELECT id, name, description, dimension, x, y, z, color, category, created_at FROM pins ORDER BY name";
        }
        else
        {
            cmd.CommandText = "SELECT id, name, description, dimension, x, y, z, color, category, created_at FROM pins WHERE dimension = $dim ORDER BY name";
            cmd.Parameters.AddWithValue("$dim", MapMath.NormalizeDimension(dimension));
        }

        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            pins.Add(new MapPinDto
            {
                Id = reader.GetInt64(0),
                Name = reader.GetString(1),
                Description = reader.GetString(2),
                Dimension = reader.GetString(3),
                X = reader.GetInt32(4),
                Y = reader.GetInt32(5),
                Z = reader.GetInt32(6),
                Color = reader.GetString(7),
                Category = reader.GetString(8),
                CreatedAt = DateTimeOffset.TryParse(reader.GetString(9), out var dt) ? dt : DateTimeOffset.UtcNow
            });
        }
        return pins;
    }

    public async Task<MapPinDto> AddPinAsync(MapPinDto pin, CancellationToken ct = default)
    {
        pin.Dimension = MapMath.NormalizeDimension(pin.Dimension);
        pin.CreatedAt = DateTimeOffset.UtcNow;

        await _writeLock.WaitAsync(ct);
        try
        {
            using var conn = OpenConnection();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = """
                INSERT INTO pins (name, description, dimension, x, y, z, color, category, created_at)
                VALUES ($name, $desc, $dim, $x, $y, $z, $color, $cat, $created);
                SELECT last_insert_rowid();
                """;
            cmd.Parameters.AddWithValue("$name", pin.Name);
            cmd.Parameters.AddWithValue("$desc", pin.Description);
            cmd.Parameters.AddWithValue("$dim", pin.Dimension);
            cmd.Parameters.AddWithValue("$x", pin.X);
            cmd.Parameters.AddWithValue("$y", pin.Y);
            cmd.Parameters.AddWithValue("$z", pin.Z);
            cmd.Parameters.AddWithValue("$color", pin.Color);
            cmd.Parameters.AddWithValue("$cat", pin.Category);
            cmd.Parameters.AddWithValue("$created", pin.CreatedAt.ToString("O"));
            pin.Id = Convert.ToInt64(cmd.ExecuteScalar());
        }
        finally
        {
            _writeLock.Release();
        }
        return pin;
    }

    public async Task DeletePinAsync(long id, CancellationToken ct = default)
    {
        await _writeLock.WaitAsync(ct);
        try
        {
            using var conn = OpenConnection();
            using var cmd = conn.CreateCommand();
            cmd.CommandText = "DELETE FROM pins WHERE id = $id";
            cmd.Parameters.AddWithValue("$id", id);
            cmd.ExecuteNonQuery();
        }
        finally
        {
            _writeLock.Release();
        }
    }

    // --- Compact Binary Chunk Serialization (2048 raw bytes -> gzipped) ---

    private static byte[] EncodeChunk(ushort[] blocks, short[] heights, ushort[] biomes, int[] waterDepth, int[] lightLevels)
    {
        using var ms = new MemoryStream(512);
        using (var gz = new GZipStream(ms, CompressionLevel.Fastest, leaveOpen: true))
        using (var bw = new BinaryWriter(gz))
        {
            for (int i = 0; i < 256; i++)
            {
                bw.Write(blocks[i]);
                bw.Write(i < heights.Length ? heights[i] : (short)64);
                bw.Write(biomes[i]);
                bw.Write(i < waterDepth.Length ? (byte)Math.Clamp(waterDepth[i], 0, 255) : (byte)0);
                bw.Write(i < lightLevels.Length ? (byte)Math.Clamp(lightLevels[i], 0, 15) : (byte)15);
            }
        }
        return ms.ToArray();
    }

    private static StoredChunk DecodeChunk(int cx, int cz, byte[] blob)
    {
        var blocks = new ushort[256];
        var heights = new short[256];
        var biomes = new ushort[256];
        var water = new byte[256];
        var light = new byte[256];

        using var ms = new MemoryStream(blob);
        using var gz = new GZipStream(ms, CompressionMode.Decompress);
        using var br = new BinaryReader(gz);
        for (int i = 0; i < 256; i++)
        {
            blocks[i] = br.ReadUInt16();
            heights[i] = br.ReadInt16();
            biomes[i] = br.ReadUInt16();
            water[i] = br.ReadByte();
            light[i] = br.ReadByte();
        }

        return new StoredChunk(cx, cz, blocks, heights, biomes, water, light);
    }
}
