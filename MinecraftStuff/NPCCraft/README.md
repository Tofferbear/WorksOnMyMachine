# NPC Craft

**NPC Craft** is a **100% server-side** Forge mod for creating persistent, player-model NPCs that work seamlessly with **unmodded vanilla clients** — players don't need to install anything to see, talk to, or complete quests for your NPCs.

## Features

- **Vanilla Client Compatible** — Only needs to be installed on the server. NPCs render as full player models (including outer skin layers like hats, jackets, sleeves, and capes) while staying hidden from the TAB player list.
- **Flexible Custom Skins** — Apply skins from:
  - Any Minecraft username
  - MineSkin URLs or skin IDs
  - Direct skin PNG URLs (automatically signed via MineSkin)
  - Reusable local skin presets stored in `config/npccraft/skins.json` (offline-safe & instant)
- **Multi-Line Interactive Dialogue & Clickable Actions** — Right-click an NPC to chat. Add multiple lines per NPC with **random** (no back-to-back repeats) or **sequential** playback per player, plus clickable vanilla chat buttons for branching replies, web links, or server-side command triggers.
- **Built-In Fetch Quests (No Datapacks Needed)** — Attach one-time or repeatable item turn-in quests directly to any NPC! Supports both specific items (`iron_ingot`) and Minecraft item tags (`"#wool"` / `tag:wool`, `"#planks"`, `"#logs"`, `"#flowers"`, etc.). Players see clickable `[Accept Quest]`, live inventory progress, and `[Complete Quest]` buttons, with automatic item turn-in, reward delivery, level-up chime, and per-player persistence in `config/npccraft/quests.json`.
- **Autonomous Roaming** — Keep NPCs stationary or define a 3D roam area (by radius, two walked corners, or coordinates). Roaming NPCs check their full player footprint against walls, slide smoothly around corners, step up slabs/stairs/1-block ledges, and automatically open and close wooden doors and fence gates behind them.
- **OP & Builder Whitelist** — Restrict NPC creation and editing to server OPs plus trusted builders added to `config/npccraft/whitelist.json` via `/npc allow`, while keeping quest setup, server command actions, and whitelist management strictly OP-only.
- **Persistent & Chunk-Aware** — NPCs persist across server restarts and are tracked in a server registry (`config/npccraft/npcs.json`), allowing you to list, teleport/summon, or update roam zones even if an NPC's chunk is currently unloaded.

## Supported Versions

Built for **Minecraft Forge** across:
- **1.21.5 – 1.21.11** (Java 21)
- **26.1.2 – 26.4** (Java 25)

## Installation

1. Install **Minecraft Forge** for your server's Minecraft version.
2. Drop the matching `npccraft-<mc>-<version>.jar` into your server's `mods/` folder.
3. Start the server — vanilla and modded clients can join without installing the mod.

## Commands

NPC management commands require **OP** (permission level 2 / Gamemaster) or being added to the **builder whitelist** via `/npc allow`. Whitelist management, quest creation, and server-executed `cmd` actions are **OP-only**. NPCs can be referenced by **ID**, **display name**, or **UUID** (use quotes for names with spaces).

### Spawning & Managing NPCs
| Command | Description |
| :--- | :--- |
| `/npc spawn <name> [skin]` | Spawn an NPC at your position/facing, optionally with a skin (preset, username, or MineSkin URL/ID). |
| `/spawnnpc [name]` | Quick shorthand to spawn an NPC at your location. |
| `/npc list` | List all NPCs in your current dimension (including unloaded ones and their roam status). |
| `/npc move <npc>` | Move/teleport an NPC to your current position and facing. |
| `/npc tp <npc>` / `/npc summon <npc>` | Summon an NPC to your position (automatically recovers NPCs in unloaded chunks). |
| `/npc remove <npc>` | Permanently remove an NPC. |

### Skins & Skin Presets
| Command | Description |
| :--- | :--- |
| `/npc skin <npc> <preset\|username\|url>` | Apply a saved preset, Minecraft username, or MineSkin URL/ID. |
| `/npc skinurl <npc> <urlOrId> [saveAsPreset]` | Import a skin from MineSkin (page URL, ID, or direct PNG URL) and optionally save it as a reusable preset. |
| `/npc skins list` | List saved skin presets from `config/npccraft/skins.json`. |
| `/npc skins save <preset> <urlOrId>` | Import a MineSkin texture and save it as a preset. |
| `/npc skins delete <preset>` | Delete a saved skin preset. |
| `/npc skins reload` | Reload skin presets from disk. |

### Dialogue & Clickable Actions
| Command | Description |
| :--- | :--- |
| `/npc dialogue <npc> add <message>` | Add a dialogue line to an NPC (shorthand: `/npc dialogue <npc> <message>`). |
| `/npc dialogue <npc> set <message>` | Replace all dialogue with a single line. |
| `/npc dialogue <npc> list` | Show all dialogue lines and current playback mode. |
| `/npc dialogue <npc> remove <index>` | Remove a specific dialogue line by number. |
| `/npc dialogue <npc> clear` | Clear custom dialogue (reverts to default greeting). |
| `/npc dialogue <npc> mode <random\|sequence>` | Switch between random and sequential dialogue playback. |
| `/npc action <npc> add "<label>" reply <message>` | Add a clickable button that sends a follow-up NPC reply. |
| `/npc action <npc> add "<label>" url <https://...>` | Add a clickable web link button. |
| `/npc action <npc> add "<label>" cmd <command>` | *(OP-only)* Add a clickable button that runs a server command (supports `{player}`). |
| `/npc action <npc> list` / `remove <index>` / `clear` | View or remove clickable dialogue actions. |

### Built-In Fetch Quests
| Command | Description |
| :--- | :--- |
| `/npc quest <npc> set "<title>" <needItem> <needCount> <rewardItem> <rewardCount> [repeatable]` | *(OP-only)* Set a one-time or repeatable fetch quest. `<needItem>` accepts exact items (`iron_ingot`) or item tags (`"#wool"` / `tag:wool`). |
| `/npc quest <npc> prompt <message>` | *(OP-only)* Set custom quest pitch text shown before acceptance. |
| `/npc quest <npc> complete <message>` | *(OP-only)* Set custom thank-you message shown on completion. |
| `/npc quest <npc> info` | Show the NPC's configured quest details. |
| `/npc quest <npc> clear` | *(OP-only)* Remove the quest from the NPC. |

### Roaming
| Command | Description |
| :--- | :--- |
| `/npc roam <npc> radius <1-64>` | Set a roam area around the NPC's current position. |
| `/npc roam <npc> pos1` / `pos2` | Stand at two opposite corners to define a 3D roam box (works even if the NPC's chunk unloads). |
| `/npc roam <npc> <x1 y1 z1> <x2 y2 z2>` | Define a 3D roam box using exact coordinates. |
| `/npc roam <npc> off` (or `clear`) | Disable roaming and make the NPC stationary. |

### Access Control (OP-Only)
| Command | Description |
| :--- | :--- |
| `/npc allow <player>` | Add a non-OP player to the NPCCraft builder whitelist (`config/npccraft/whitelist.json`). |
| `/npc disallow <player>` | Remove a player from the builder whitelist. |
| `/npc whitelist` | List all whitelisted NPC builders. |

## Support & Bug Reports

Have a question, suggestion, or bug report? Join the **Toffsoft Apps** Discord server:
[Join Toffsoft Apps on Discord](https://discord.gg/e5Tdpr65J4)

## License

All Rights Reserved. You are free to use this mod on your Minecraft server and include it in modpacks hosted on Modrinth/CurseForge, but redistribution of modified versions is not permitted.
