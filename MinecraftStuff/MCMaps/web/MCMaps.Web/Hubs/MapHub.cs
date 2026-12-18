using MCMaps.Shared;
using Microsoft.AspNetCore.SignalR;

namespace MCMaps.Web.Hubs;

public sealed class MapHub : Hub
{
    public const string HubPath = "/hubs/map";
}
