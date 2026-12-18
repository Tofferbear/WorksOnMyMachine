using MCMaps.Shared;

namespace MCMaps.Web.Services;

/// <summary>
/// Thread-safe in-memory store for real-time player positions and world status.
/// </summary>
public sealed class LiveWorldState
{
    private readonly object _lock = new();
    private List<PlayerStateDto> _players = [];
    private WorldStatusDto _worldStatus = new();
    private DateTimeOffset _lastRealIngest = DateTimeOffset.MinValue;

    public event Action? StateChanged;

    public bool HasRecentRealServer => (DateTimeOffset.UtcNow - _lastRealIngest) < TimeSpan.FromSeconds(15);

    public IReadOnlyList<PlayerStateDto> GetPlayers()
    {
        lock (_lock) return [.. _players];
    }

    public WorldStatusDto GetWorldStatus()
    {
        lock (_lock) return _worldStatus;
    }

    public void UpdatePlayers(List<PlayerStateDto> players, bool isRealServer)
    {
        lock (_lock)
        {
            if (isRealServer) _lastRealIngest = DateTimeOffset.UtcNow;
            _players = players;
            _worldStatus.OnlinePlayers = players.Count;
        }
        StateChanged?.Invoke();
    }

    public void UpdateWorldStatus(WorldStatusDto status, bool isRealServer)
    {
        lock (_lock)
        {
            if (isRealServer) _lastRealIngest = DateTimeOffset.UtcNow;
            status.UpdatedAt = DateTimeOffset.UtcNow;
            _worldStatus = status;
        }
        StateChanged?.Invoke();
    }
}
