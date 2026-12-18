# MC Maps

A modern, Google Maps-inspired Minecraft web map powered by **.NET 10 Blazor** + **SignalR** + **SkiaSharp WebP tiles** + a lightweight **Forge 55.1.18 (MC 1.21.5)** server-side mod.

## Quick Start (Blazor Web App)

```powershell
cd MCMaps\web\MCMaps.Web
dotnet run
```

Open the printed URL (e.g. `http://localhost:5000`). On first launch with `DemoMode: true` in `appsettings.json`, MC Maps seeds a synthetic Overworld, Nether, and End plus simulated players so you can immediately explore:
- Smooth pan & zoom from world overview down to crisp **Street Level** (`8x` block-level zoom with block/chunk grid overlay)
- Live cursor inspector (`X, Y, Z`, block name, biome)
- **4 Map Layers:** Default (hillshaded surface), Terrain (elevation + contours), Biomes, Night (light-level glow)
- **Multi-Dimension:** Overworld, The Nether, The End
- **Google Maps Tools:** Floating search (players, pins, or coordinates like `148, -112`), right-click context menu (drop pins, measure distance with walk/elytra ETA, copy coords, Overworld ↔ Nether portal calculator, shareable URLs)

## Connecting Your Forge 1.21.5 Server

1. Build the server-side mod (requires Java 21):
   ```powershell
   cd MCMaps\mod
   gradle build
   ```
   *(Vanilla/unmodded clients do **not** need the mod installed—`displayTest="IGNORE_ALL_VERSION"` is set.)*
2. Drop the built JAR from `MCMaps\mod\build\libs\` into your Forge `1.21.5-55.1.18` server's `mods/` folder.
3. Configure `world/serverconfig/mcmaps-server.toml`:
   ```toml
   [connection]
   endpointUrl = "http://your-blazor-host:5000"
   apiKey = "dev-secret-change-me"
   serverName = "My Forge 1.21.5 Server"
   ```
4. Set `MCMaps:DemoMode` to `false` (and update `MCMaps:ApiKey`) in `MCMaps\web\MCMaps.Web\appsettings.json`.
5. In-game admin commands:
   - `/mcmaps status` — check connection & queued chunks
   - `/mcmaps scan 12` — backfill loaded chunks within a 12-chunk radius
