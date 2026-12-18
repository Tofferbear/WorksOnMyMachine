# MC Maps Wire Protocol

All ingestion endpoints live on the ASP.NET Core host (`MCMaps.Web`) and require the header:

```http
X-MCMaps-Key: <configured-api-key>
```

Bodies may optionally be `Content-Encoding: gzip` for large chunk batches.

## 1. Push Chunk Topology Batch
`POST /api/ingest/chunks`

```json
{
  "dimension": "minecraft:overworld",
  "blockPalette": ["minecraft:grass_block", "minecraft:water", "minecraft:stone"],
  "biomePalette": ["minecraft:plains", "minecraft:river"],
  "chunks": [
    {
      "chunkX": 0,
      "chunkZ": 0,
      "blockIds": [0, 0, ...],
      "heights": [64, 65, ...],
      "biomeIds": [0, 0, ...],
      "waterDepth": [0, 0, ...],
      "lightLevels": [15, 15, ...]
    }
  ]
}
```

Each array in a chunk has length `256` (`localZ * 16 + localX`, where `0 <= localX, localZ < 16`).

## 2. Push Live Player Positions
`POST /api/ingest/players`

```json
{
  "players": [
    {
      "uuid": "069a79f4-44e9-4726-a5be-fca90e38aaf5",
      "name": "Steve",
      "dimension": "minecraft:overworld",
      "x": 12.5,
      "y": 64.0,
      "z": -34.2,
      "yaw": 180.0,
      "pitch": 0.0,
      "health": 20.0,
      "maxHealth": 20.0,
      "gameMode": "survival"
    }
  ]
}
```

## 3. Push World Status
`POST /api/ingest/world`

```json
{
  "serverName": "My Forge 1.21.5 Server",
  "dayTime": 6000,
  "gameTime": 124000,
  "isRaining": false,
  "isThundering": false,
  "onlinePlayers": 3,
  "tps": 20.0
}
```

## 4. Tile Endpoint
`GET /api/tiles/{dimensionSlug}/{layer}/{z}/{x}/{y}.webp`

- `dimensionSlug`: `overworld`, `the_nether`, `the_end`
- `layer`: `surface`, `elevation`, `biome`, `night`
- `z`: `0..4` (native zoom `4` = 1 block/px; browser upscales `5..8` with nearest-neighbor for crisp street-level zoom)
- Returns `200 OK` (`image/webp`) or `204 No Content` if no chunks exist in that tile yet.

## 5. SignalR Hub (`/hubs/map`)
Server-to-client events:
- `TileUpdated(TileUpdateNotification)`
- `PlayersUpdated(List<PlayerStateDto>)`
- `WorldStatusUpdated(WorldStatusDto)`
- `PinChanged()`
