# NPC Craft Changelog

## 1.2.3
- Added Minecraft item tag support for quest requirements (`"#wool"` or `tag:wool`, `"#planks"`, `"#logs"`, `"#flowers"`, etc.) so players can turn in any matching variant or mix of colors

## 1.2.2
- Fixed roaming NPCs getting stuck in tight corners if their bounding box was already touching a wall (added automatic un-wedge / corner-escape logic and tuned player half-width to `0.28` for narrow 1-block paths and doorways)

## 1.2.1
- Added built-in fetch quest system (no datapacks required!) via `/npc quest <npc> set "<title>" <need_item> <need_count> <reward_item> <reward_count> [repeatable]`
- Players see clickable `[Accept Quest]`, live inventory progress, and `[Complete Quest]` buttons when right-clicking quest NPCs, with automatic item turn-in, reward delivery, level-up chime, and per-player persistence in `config/npccraft/quests.json`

## 1.2.0
- Improved roaming collision: NPCs now check their full player footprint (`0.64 x 0.64`) against walls and slide smoothly around corners instead of clipping halfway into walls
- Added clickable dialogue actions & quest hooks (`/npc action <npc> add "<label>" cmd|url|reply <value>`) rendered as clickable chat buttons for vanilla clients, with safe server-side execution via `/npc click`
- Added OP + builder whitelist permissions (`config/npccraft/whitelist.json`) via `/npc allow <player>`, `/npc disallow <player>`, and `/npc whitelist`

## 1.1.13
- Server-side only Forge mod compatible with unmodded vanilla clients (hidden from the TAB list)
- Player-model NPCs with full outer skin layers
- Custom skins via Minecraft usernames, MineSkin URLs/IDs, direct PNG URLs, or reusable local presets (`config/npccraft/skins.json`)
- Multi-line right-click dialogue with `random` and `sequence` playback modes
- Configurable 3D roaming areas (`pos1`/`pos2`, explicit cube, or `radius`) with smooth slab/stair traversal and automatic wooden door & fence gate opening/closing
- Persistent NPC registry (`config/npccraft/npcs.json`) supporting `/npc list`, `/npc tp`, and `/npc summon` even across unloaded chunks
- Multi-version Forge support via Stonecutter (`1.21.5`–`1.21.11`, `26.1.2`–`26.4`)
