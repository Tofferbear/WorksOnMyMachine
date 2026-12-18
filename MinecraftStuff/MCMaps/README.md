# MC Maps

A modern, Google Maps-inspired Minecraft web map powered by **.NET 10 Blazor** + **SignalR** + **SkiaSharp WebP tiles** + a lightweight **Forge 55.1.18 (MC 1.21.5)** server-side mod.

## Quick Start (Single-File Self-Hosted Binary)

Download `mcmaps-web-win-x64.exe` (Windows) or `mcmaps-web-linux-x64` (Linux) from GitHub Releases—no `.NET` runtime install or extra files required:

```powershell
.\mcmaps-web-win-x64.exe --port 5000 --api-key "your-secret" --demo false --server-name "My Server"
```

On first launch, a starter `mcmaps.json` config and `data/` folder (`mcmaps.db` + keys) are created next to the executable. Run `--help` to see all CLI options.

To build the single-file binaries locally (requires .NET 10 SDK):

```powershell
cd MCMaps\web
.\publish-web.ps1
```

## Quick Start (From Source)

```powershell
cd MCMaps\web\MCMaps.Web
dotnet run
```

## Hosting on Azure App Service (Free F1 Linux)

`MCMaps.Web` automatically detects Azure App Service (`WEBSITE_INSTANCE_ID`), persists `mcmaps.db` and Data Protection keys under `/home/site/data`, switches SQLite to SMB-safe `DELETE` journal mode, and enables forwarded HTTPS headers.

Configure these Azure App Settings (`Settings -> Environment variables`):
- `MCMaps__ApiKey`: shared secret matching `apiKey` in `mcmaps-server.toml`
- `MCMaps__DemoMode`: `false` (or `true` to seed a synthetic demo world)
- `MCMaps__ServerName`: display name for your server
- `MCMaps__DatabasePath`: `/home/site/data/mcmaps.db`

For automatic CI/CD via `.github/workflows/mcmaps-azure-deploy.yml`, download the App Service Publish Profile from Azure and save it as the `AZURE_MCMAPS_PUBLISH_PROFILE` GitHub Actions secret.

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
