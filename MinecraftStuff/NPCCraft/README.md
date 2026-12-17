# NPC Craft

**NPC Craft** is a **100% server-side** Forge mod for creating persistent, player-model NPCs that work seamlessly with **unmodded vanilla clients** — players don't need to install anything to see and interact with your NPCs.

## Features

- **Vanilla Client Compatible** — Only needs to be installed on the server. NPCs render as full player models (including outer skin layers like hats, jackets, sleeves, and capes) while staying hidden from the TAB player list.
- **Flexible Custom Skins** — Apply skins from:
  - Any Minecraft username
  - MineSkin URLs or skin IDs
  - Direct skin PNG URLs (automatically signed via MineSkin)
  - Reusable local skin presets stored in `config/npccraft/skins.json` (offline-safe & instant)
- **Multi-Line Interactive Dialogue** — Right-click an NPC to chat. Add multiple lines per NPC and switch between **random** (never repeats the same line twice in a row) or **sequential** playback, tracked per player.
- **Autonomous Roaming** — Keep NPCs stationary or define a 3D roam area (by radius, two walked corners, or coordinates). Roaming NPCs stroll smoothly, step up slabs/stairs/1-block ledges, and automatically open and close wooden doors and fence gates behind them.
- **Persistent & Chunk-Aware** — NPCs persist across server restarts and are tracked in a server registry, allowing you to list, teleport/summon, or update roam zones even if an NPC's chunk is currently unloaded.

## Installation

1. Install **Minecraft Forge** for **Minecraft 1.21.5** on your server.
2. Drop the `npccraft` `.jar` into your server's `mods/` folder.
3. Start the server — vanilla and modded clients can join without installing the mod.

## Commands

All commands require operator permissions (permission level 2). NPCs can be referenced by **ID**, **display name**, or **UUID** (use quotes for names with spaces).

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

### Dialogue
| Command | Description |
| :--- | :--- |
| `/npc dialogue <npc> add <message>` | Add a dialogue line to an NPC (shorthand: `/npc dialogue <npc> <message>`). |
| `/npc dialogue <npc> set <message>` | Replace all dialogue with a single line. |
| `/npc dialogue <npc> list` | Show all dialogue lines and current playback mode. |
| `/npc dialogue <npc> remove <index>` | Remove a specific dialogue line by number. |
| `/npc dialogue <npc> clear` | Clear custom dialogue (reverts to default greeting). |
| `/npc dialogue <npc> mode <random\|sequence>` | Switch between random and sequential dialogue playback. |

### Roaming
| Command | Description |
| :--- | :--- |
| `/npc roam <npc> radius <1-64>` | Set a roam area around the NPC's current position. |
| `/npc roam <npc> pos1` / `pos2` | Stand at two opposite corners to define a 3D roam box. |
| `/npc roam <npc> <x1 y1 z1> <x2 y2 z2>` | Define a 3D roam box using exact coordinates. |
| `/npc roam <npc> off` (or `clear`) | Disable roaming and make the NPC stationary. |

## Support & Bug Reports

Have a question, suggestion, or bug report? Join the **Toffsoft Apps** Discord server:
[Join Toffsoft Apps on Discord](https://discord.gg/e5Tdpr65J4)

## License

All Rights Reserved. You are free to use this mod on your Minecraft server and include it in modpacks hosted on Modrinth/CurseForge, but redistribution of modified versions is not permitted.
