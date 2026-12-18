using System.Text.Json;
using System.Text.RegularExpressions;
using MCMaps.Engine;
using MCMaps.Shared;
using MCMaps.Web.Components;
using MCMaps.Web.Hubs;
using MCMaps.Web.Services;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.HttpOverrides;
using Microsoft.AspNetCore.SignalR;
using Microsoft.Extensions.FileProviders;

if (args.Any(a => a is "-h" or "--help"))
{
    Console.WriteLine("""
        MC Maps Web Server

        Usage:
          mcmaps-web [options]

        Options:
          --port <number>       HTTP port to listen on (default: 5000, or Port in mcmaps.json)
          --api-key <secret>    Shared API key for the MC Maps Forge mod (X-MCMaps-Key)
          --demo <true|false>   Enable or disable synthetic demo world (default: true)
          --server-name <name>  Display name shown in the web map header
          --data-dir <path>     Directory for mcmaps.db and data protection keys
          -h, --help            Show this help message
        """);
    return;
}

var cliOverrides = new Dictionary<string, string?>(StringComparer.OrdinalIgnoreCase);
string? cliDataDir = null;
int? cliPort = null;

for (int i = 0; i < args.Length; i++)
{
    string? NextVal() => i + 1 < args.Length ? args[++i] : null;
    switch (args[i])
    {
        case "--port":
            if (int.TryParse(NextVal(), out var p) && p is > 0 and <= 65535) cliPort = p;
            break;
        case "--api-key":
            cliOverrides["MCMaps:ApiKey"] = NextVal();
            break;
        case "--demo":
            cliOverrides["MCMaps:DemoMode"] = NextVal();
            break;
        case "--server-name":
            cliOverrides["MCMaps:ServerName"] = NextVal();
            break;
        case "--data-dir":
            cliDataDir = NextVal();
            break;
    }
}

var isAzureAppService = !string.IsNullOrEmpty(Environment.GetEnvironmentVariable("WEBSITE_INSTANCE_ID"));

var builder = WebApplication.CreateBuilder(args);

var baseDir = builder.Environment.IsDevelopment()
    ? builder.Environment.ContentRootPath
    : AppContext.BaseDirectory;

// For standalone self-hosted runs, auto-create and load mcmaps.json next to the executable
if (!isAzureAppService && !builder.Environment.IsDevelopment())
{
    var userConfigPath = Path.Combine(baseDir, "mcmaps.json");
    if (!File.Exists(userConfigPath))
    {
        var starterConfig = new
        {
            Port = 5000,
            MCMaps = new
            {
                ApiKey = "dev-secret-change-me",
                DatabasePath = "data/mcmaps.db",
                DemoMode = true,
                ServerName = "MC Maps Server"
            }
        };
        File.WriteAllText(userConfigPath, JsonSerializer.Serialize(starterConfig, new JsonSerializerOptions { WriteIndented = true }));
    }

    builder.Configuration.AddJsonFile(userConfigPath, optional: true, reloadOnChange: true);
}

if (cliOverrides.Count > 0)
    builder.Configuration.AddInMemoryCollection(cliOverrides);

if (!isAzureAppService && string.IsNullOrEmpty(Environment.GetEnvironmentVariable("ASPNETCORE_URLS")) && !args.Any(a => a.StartsWith("--urls", StringComparison.OrdinalIgnoreCase)))
{
    var configuredPort = cliPort ?? builder.Configuration.GetValue<int?>("Port");
    if (configuredPort is > 0 and <= 65535)
    {
        builder.WebHost.UseUrls($"http://0.0.0.0:{configuredPort}");
    }
}

var defaultDataRoot = isAzureAppService
    ? Path.Combine(Environment.GetEnvironmentVariable("HOME") ?? "/home", "site", "data")
    : Path.Combine(baseDir, "data");

var dataRoot = !string.IsNullOrWhiteSpace(cliDataDir)
    ? Path.GetFullPath(cliDataDir)
    : defaultDataRoot;

var keysDir = Path.Combine(dataRoot, "keys");
Directory.CreateDirectory(keysDir);
builder.Services.AddDataProtection().PersistKeysToFileSystem(new DirectoryInfo(keysDir));

builder.Services.Configure<ForwardedHeadersOptions>(options =>
{
    options.ForwardedHeaders = ForwardedHeaders.XForwardedFor | ForwardedHeaders.XForwardedProto;
    options.KnownIPNetworks.Clear();
    options.KnownProxies.Clear();
});

builder.Services.AddRazorComponents()
    .AddInteractiveServerComponents(options =>
    {
        options.DetailedErrors = builder.Environment.IsDevelopment();
    });

builder.Services.AddSignalR();
builder.Services.AddRequestDecompression();

var dbPath = builder.Configuration.GetValue<string>("MCMaps:DatabasePath");
var fullDbPath = string.IsNullOrWhiteSpace(dbPath)
    ? Path.Combine(dataRoot, "mcmaps.db")
    : !string.IsNullOrWhiteSpace(cliDataDir)
        ? Path.Combine(dataRoot, Path.GetFileName(dbPath))
        : Path.IsPathRooted(dbPath)
            ? dbPath
            : isAzureAppService
                ? Path.Combine(dataRoot, Path.GetFileName(dbPath))
                : Path.Combine(baseDir, dbPath);

builder.Services.AddSingleton(new MapDatabase(fullDbPath, useWal: !isAzureAppService));
builder.Services.AddSingleton<TileRenderer>();
builder.Services.AddSingleton<TopologyGridBuilder>();
builder.Services.AddSingleton<LiveWorldState>();
builder.Services.AddHostedService<DemoPlayerSimulator>();

var app = builder.Build();

// Seed synthetic demo world on first boot when DemoMode is enabled
if (app.Configuration.GetValue("MCMaps:DemoMode", true))
{
    var db = app.Services.GetRequiredService<MapDatabase>();
    var renderer = app.Services.GetRequiredService<TileRenderer>();
    await DemoWorldSeeder.SeedIfEmptyAsync(db, renderer);
}

app.UseForwardedHeaders();

if (!app.Environment.IsDevelopment())
{
    app.UseExceptionHandler("/Error", createScopeForErrors: true);
}

app.UseRequestDecompression();

var embeddedWwwRoot = new ManifestEmbeddedFileProvider(typeof(Program).Assembly, "wwwroot");
IFileProvider staticFileProvider = app.Environment.WebRootFileProvider is not NullFileProvider
    ? new CompositeFileProvider(app.Environment.WebRootFileProvider, embeddedWwwRoot)
    : embeddedWwwRoot;

app.UseStaticFiles(new StaticFileOptions { FileProvider = staticFileProvider });

var staticAssetsManifest = Path.Combine(AppContext.BaseDirectory, $"{typeof(Program).Assembly.GetName().Name}.staticwebassets.endpoints.json");
if (File.Exists(staticAssetsManifest))
{
    app.MapStaticAssets();
}

app.UseAntiforgery();

app.MapGet("/health", () => Results.Ok(new { status = "ok" }));

var configuredApiKey = app.Configuration.GetValue<string>("MCMaps:ApiKey") ?? "dev-secret-change-me";

bool IsAuthorizedMod(HttpRequest req) =>
    req.Headers.TryGetValue("X-MCMaps-Key", out var provided) &&
    string.Equals(provided.ToString(), configuredApiKey, StringComparison.Ordinal);

// --- Mod Ingestion Endpoints ---

app.MapPost("/api/ingest/chunks", async (
    HttpRequest req,
    ChunkBatchRequest batch,
    MapDatabase db,
    TileRenderer renderer,
    IHubContext<MapHub> hub,
    CancellationToken ct) =>
{
    if (!IsAuthorizedMod(req)) return Results.Unauthorized();

    var dirtyTiles = await db.UpsertChunkBatchAsync(batch, ct);
    var updates = await renderer.RenderDirtyTilesAsync(batch.Dimension, dirtyTiles, ct);

    foreach (var update in updates)
        await hub.Clients.All.SendAsync("TileUpdated", update, ct);

    return Results.Ok(new { chunks = batch.Chunks.Count, tilesRendered = updates.Count });
});

app.MapPost("/api/ingest/players", async (
    HttpRequest req,
    PlayerUpdateBatch batch,
    LiveWorldState liveState,
    IHubContext<MapHub> hub,
    CancellationToken ct) =>
{
    if (!IsAuthorizedMod(req)) return Results.Unauthorized();

    foreach (var p in batch.Players)
        p.Dimension = MapMath.NormalizeDimension(p.Dimension);

    liveState.UpdatePlayers(batch.Players, isRealServer: true);
    await hub.Clients.All.SendAsync("PlayersUpdated", batch.Players, ct);
    return Results.Ok();
});

app.MapPost("/api/ingest/world", async (
    HttpRequest req,
    WorldStatusDto status,
    LiveWorldState liveState,
    IHubContext<MapHub> hub,
    CancellationToken ct) =>
{
    if (!IsAuthorizedMod(req)) return Results.Unauthorized();

    status.IsDemoMode = false;
    liveState.UpdateWorldStatus(status, isRealServer: true);
    await hub.Clients.All.SendAsync("WorldStatusUpdated", status, ct);
    return Results.Ok();
});

// --- Public Map & Tile Endpoints ---

app.MapGet("/api/tiles/{dimension}/{layer}/{z:int}/{x:int}/{y:int}.webp", (
    string dimension, string layer, int z, int x, int y,
    MapDatabase db, HttpResponse response) =>
{
    if (!MapLayers.IsValid(layer) || z < MapMath.MinZoom || z > MapMath.MaxNativeZoom)
        return Results.BadRequest();

    var tile = db.GetTile(dimension, layer, z, x, y);
    if (tile is null)
        return Results.NoContent();

    response.Headers.ETag = $"\"{tile.Value.Version}\"";
    response.Headers.CacheControl = "public, max-age=10";
    return Results.File(tile.Value.Webp, "image/webp");
});

app.MapGet("/api/inspect/{dimension}/{x:int}/{z:int}", (string dimension, int x, int z, MapDatabase db) =>
{
    return Results.Ok(db.InspectBlock(dimension, x, z));
});

app.MapGet("/api/topology/{dimension}", (
    string dimension, int x, int z, int? radius, string? layer,
    TopologyGridBuilder gridBuilder) =>
{
    var chosenLayer = !string.IsNullOrWhiteSpace(layer) && MapLayers.IsValid(layer) ? layer : MapLayers.Surface;
    return Results.Ok(gridBuilder.Build(dimension, x, z, radius ?? 72, chosenLayer));
});

app.MapGet("/api/pins", (string? dim, MapDatabase db) => Results.Ok(db.GetPins(dim)));

app.MapPost("/api/pins", async (MapPinDto pin, MapDatabase db, IHubContext<MapHub> hub, CancellationToken ct) =>
{
    if (string.IsNullOrWhiteSpace(pin.Name)) return Results.BadRequest("Pin name is required.");
    var saved = await db.AddPinAsync(pin, ct);
    await hub.Clients.All.SendAsync("PinChanged", ct);
    return Results.Ok(saved);
});

app.MapDelete("/api/pins/{id:long}", async (long id, MapDatabase db, IHubContext<MapHub> hub, CancellationToken ct) =>
{
    await db.DeletePinAsync(id, ct);
    await hub.Clients.All.SendAsync("PinChanged", ct);
    return Results.NoContent();
});

app.MapGet("/api/search", (string? q, string? dim, MapDatabase db, LiveWorldState liveState) =>
{
    var results = new List<SearchResultDto>();
    var query = (q ?? "").Trim();
    if (string.IsNullOrEmpty(query)) return Results.Ok(results);

    var activeDim = MapMath.NormalizeDimension(string.IsNullOrWhiteSpace(dim) ? "minecraft:overworld" : dim);

    // 1. Direct coordinate jump (e.g. "120, -450" or "120 -450" or "x=120 z=-450")
    var coordMatch = Regex.Match(query, @"(-?\d+)\s*[,\s]\s*(-?\d+)");
    if (coordMatch.Success &&
        int.TryParse(coordMatch.Groups[1].Value, out int cx) &&
        int.TryParse(coordMatch.Groups[2].Value, out int cz))
    {
        results.Add(new SearchResultDto
        {
            Kind = "coords",
            Title = $"Go to ({cx}, {cz})",
            Subtitle = $"Coordinates in {MapMath.DimensionDisplayName(activeDim)}",
            Dimension = activeDim,
            X = cx,
            Y = 70,
            Z = cz,
            Color = "#4285F4"
        });
    }

    // 2. Online players
    foreach (var p in liveState.GetPlayers())
    {
        if (p.Name.Contains(query, StringComparison.OrdinalIgnoreCase))
        {
            results.Add(new SearchResultDto
            {
                Kind = "player",
                Title = p.Name,
                Subtitle = $"Player • {MapMath.DimensionDisplayName(p.Dimension)} ({(int)p.X}, {(int)p.Y}, {(int)p.Z})",
                Dimension = p.Dimension,
                X = p.X,
                Y = p.Y,
                Z = p.Z,
                Color = "#34A853"
            });
        }
    }

    // 3. Saved Pins
    foreach (var pin in db.GetPins())
    {
        if (pin.Name.Contains(query, StringComparison.OrdinalIgnoreCase) ||
            pin.Description.Contains(query, StringComparison.OrdinalIgnoreCase) ||
            pin.Category.Contains(query, StringComparison.OrdinalIgnoreCase))
        {
            results.Add(new SearchResultDto
            {
                Kind = "pin",
                Title = pin.Name,
                Subtitle = $"{MapMath.DimensionDisplayName(pin.Dimension)} • ({pin.X}, {pin.Y}, {pin.Z})",
                Dimension = pin.Dimension,
                X = pin.X,
                Y = pin.Y,
                Z = pin.Z,
                Color = pin.Color
            });
        }
    }

    return Results.Ok(results.Take(12));
});

app.MapGet("/api/players", (LiveWorldState liveState) => Results.Ok(liveState.GetPlayers()));
app.MapGet("/api/status", (LiveWorldState liveState, MapDatabase db) =>
    Results.Ok(new { status = liveState.GetWorldStatus(), chunkCount = db.GetChunkCount() }));

app.MapHub<MapHub>(MapHub.HubPath);

app.MapRazorComponents<App>()
    .AddInteractiveServerRenderMode();

app.Run();
