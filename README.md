# Light Level Overlay (`lightoverlay`)

> **日本語の解説・使い方ドキュメント**: [README.ja.md](README.ja.md)

A lightweight, high-performance Fabric mod for **Minecraft 26.x** (Java 25) that renders **ground light levels and hostile mob spawn safety** directly on top of default block textures — with **elevated block edge rims** so you can spot unsafe ledges even when looking up from below.

## Key Features
- **Two Display Modes (switchable via Mod Menu)**:
  - **Spawn Safety Mode (`○ / ×`)**: Green `○` (safe, hostile mobs cannot spawn), Yellow `×` (spawnable at night / thunderstorms), Red `×` (always spawnable day & night).
  - **Light Level Number Mode (`0–15`)**: Displays exact block light levels directly over spawnable surfaces, color-coded for instant readability.
- **Elevated Block Colored Edge Rims**: Blocks above eye level display a colored rim along exposed upper edges (plus a subtle downward lip), letting you tell safe vs. spawnable ledges apart when looking up from below.
- **MC 26.3+ Vanilla Spawn & Light Compliance**: Follows dimension-specific `monsterSpawnBlockLightLimit` and `hasSkyLight` rules (Overworld `blockLight == 0`, Nether `blockLight <= 11`, End `blockLight == 0`) and vanilla `isValidSpawn` / `NaturalSpawner.isValidEmptySpawnBlock` checks (excluding water, bottom slabs, glass, torches, etc.).
- **Conflict-Free Toggle Shortcut (`Alt + L`)**: Uses `Alt + L` by default (unreserved in vanilla and major mods) without triggering Advancements (`L`). Both the primary key (Controls) and modifier key (`Alt` / `Ctrl` / `Shift` / `None`, Mod Menu) are configurable.
- **Large Range, Smooth FPS**: Supports up to **64-block horizontal radius** and **±32-block vertical range** using a zero-GC bit-packed chunk cache, time-budgeted incremental scanning (`<= 2.5ms/tick`), frustum culling, and single-batch rendering via vanilla `SubmitNodeCollector` (Sodium & Iris compatible).
- **Client & Dedicated Server Compatible (`environment: "*"`)**: Works cleanly when installed on clients alone, singleplayer, or installed on multiplayer dedicated servers (strict server/client source-set separation with zero client references on the server side).

## Requirements
- **Minecraft**: `26.3` – `26.x` (`>=26.3 <27.0`; verified on `26.3` and `26.4.1`)
- **Mod Loader**: Fabric Loader `>=0.18.4`
- **Dependencies**: Fabric API (Mod Menu optional, recommended for in-game mode & settings UI)
- **Java**: Java 25+

## Controls & Mod Menu
- **Toggle Overlay ON/OFF**: `Alt + L` (default; change modifier in Mod Menu or `config/lightoverlay.json`, change key in Minecraft Controls)
- **Change Display Mode & Settings**: Open **Mods → Light Level Overlay → Configure** in **Mod Menu** (no Cloth Config required).

## Commands (OP / Gamemaster Required)
- `/lightoverlay` or `/lightoverlay status` — Displays active config settings.
- `/lightoverlay reload` — Validates and reloads `config/lightoverlay.json`.

## Configuration
Generated automatically at `config/lightoverlay.json` (`configVersion: 1`) with validated `.bak` backup (`config/lightoverlay.json.bak`), atomic writes, boot-time recovery, and safe bounds clamping.

## Building & Verification
```bash
./gradlew clean build
```
Runs compilation, `verifyLogic` (config lifecycle, MC 26.3+ dimension light rules, 64-bit cache packing, modifier matching, Brigadier command/permission checks, language parity, and version range verification), and builds `build/libs/lightoverlay-<version>+mc26.x.jar`.

## AI Assistance Disclosure
This mod was designed, specified, reviewed, and tested by **yatztaki** with coding, documentation, and icon/atlas assistance from AI tools. All gameplay requirements, MC 26.3+ cross-version bytecode audits, mod coexistence checks, and in-game verification were directed and validated by the author.

## License
MIT License — see [LICENSE](LICENSE).
