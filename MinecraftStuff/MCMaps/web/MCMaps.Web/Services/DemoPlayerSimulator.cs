using MCMaps.Shared;
using MCMaps.Web.Hubs;
using Microsoft.AspNetCore.SignalR;

namespace MCMaps.Web.Services;

/// <summary>
/// When DemoMode is enabled and no live Forge server is connected, simulates 3 players exploring
/// the demo world so SignalR player tracking and click-to-follow can be tested immediately.
/// </summary>
public sealed class DemoPlayerSimulator : BackgroundService
{
    private readonly LiveWorldState _state;
    private readonly IHubContext<MapHub> _hub;
    private readonly IConfiguration _config;

    public DemoPlayerSimulator(LiveWorldState state, IHubContext<MapHub> hub, IConfiguration config)
    {
        _state = state;
        _hub = hub;
        _config = config;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        if (!_config.GetValue("MCMaps:DemoMode", true))
            return;

        double t = 0;
        long dayTime = 4500;

        while (!stoppingToken.IsCancellationRequested)
        {
            if (!_state.HasRecentRealServer)
            {
                t += 0.04;
                dayTime = (dayTime + 15) % 24000;

                // Player 1: Walking around Spawn Town loop
                double p1x = Math.Cos(t * 0.7) * 32;
                double p1z = Math.Sin(t * 0.7) * 32;
                float p1Yaw = (float)(Math.Atan2(-Math.Cos(t * 0.7), -Math.Sin(t * 0.7)) * 180.0 / Math.PI);

                // Player 2: Exploring Cherry Ridge & River Bridge
                double p2x = 88 + Math.Sin(t * 0.45) * 68;
                double p2z = -24 + Math.Cos(t * 0.45) * 92;
                float p2Yaw = (float)(Math.Atan2(Math.Cos(t * 0.45) * 68, -Math.Sin(t * 0.45) * 92) * 180.0 / Math.PI);

                // Player 3: Cruising the Nether Hub highway
                double p3x = Math.Sin(t * 0.5) * 75;
                double p3z = 0;
                float p3Yaw = Math.Cos(t * 0.5) >= 0 ? -90f : 90f;

                var players = new List<PlayerStateDto>
                {
                    new() { Uuid = "demo-steve", Name = "Steve", Dimension = "minecraft:overworld", X = p1x, Y = 69, Z = p1z, Yaw = p1Yaw, Health = 20, MaxHealth = 20, GameMode = "survival" },
                    new() { Uuid = "demo-alex", Name = "Alex", Dimension = "minecraft:overworld", X = p2x, Y = 74, Z = p2z, Yaw = p2Yaw, Health = 18, MaxHealth = 20, GameMode = "survival" },
                    new() { Uuid = "demo-nether", Name = "NetherScout", Dimension = "minecraft:the_nether", X = p3x, Y = 64, Z = p3z, Yaw = p3Yaw, Health = 16, MaxHealth = 20, GameMode = "survival" }
                };

                var status = new WorldStatusDto
                {
                    ServerName = _config.GetValue("MCMaps:ServerName", "MC Maps Demo") ?? "MC Maps Demo",
                    DayTime = dayTime,
                    GameTime = dayTime,
                    OnlinePlayers = players.Count,
                    Tps = 20.0,
                    IsDemoMode = true
                };

                _state.UpdatePlayers(players, isRealServer: false);
                _state.UpdateWorldStatus(status, isRealServer: false);

                await _hub.Clients.All.SendAsync("PlayersUpdated", players, stoppingToken);
                await _hub.Clients.All.SendAsync("WorldStatusUpdated", status, stoppingToken);
            }

            await Task.Delay(500, stoppingToken);
        }
    }
}
