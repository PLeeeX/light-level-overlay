# Changelog

All notable changes to **Light Level Overlay** (`lightoverlay`) are documented in this file.

## [1.0.3+mc26.x] - 2027-01-01
### Fixed
- Required the block directly above a spawnable surface (`groundPos.above()`) to be an air block (`isAir()`, including `cave_air`) and verified empty collision shape at head height (`groundPos.above(2)`), preventing overlays and edge rims from appearing underneath stair roofs, slabs, fences, and other non-full blocks.

## [1.0.2+mc26.x] - 2027-01-01
### Changed
- Halved the thickness of elevated block side edge rims, downward overhang lips, and exposed top-edge accent borders for cleaner visuals while preserving bottom-up readability.

## [1.0.1+mc26.x] - 2027-01-01
### Fixed
- Fixed in-game toggle shortcut (`Alt + L` / `Ctrl + L` / `Shift + L`) not triggering on Minecraft 26.3+ due to SDL3 modifier bitmasks (`MOD_ALT = 0x0300`, `MOD_CONTROL = 0x00C0`, `MOD_SHIFT = 0x0003`) replacing legacy GLFW modifier constants.
- Switched key matching to vanilla `KeyMapping.matches(KeyEvent)` and `KeyEvent.hasAltDown()` / `hasControlDown()` / `hasShiftDown()` with left/right modifier support and key-repeat suppression.

## [1.0.0+mc26.x] - 2027-01-01
### Added
- Ground light-level overlay rendered flat over default block textures with two display modes: **Spawn Safety (`○ / ×`)** (green `○` safe, yellow `×` night-spawnable, red `×` always-spawnable) and **Light Level Numbers (`0–15`)**.
- Elevated block colored edge rims (exposed upper side rim + downward lip) so ledges above eye level can be identified by color when looking up from below.
- MC 26.3+ vanilla-compliant hostile mob spawn and dimension light rules (Overworld `blockLight == 0`, Nether `blockLight <= 11`, End `blockLight == 0`, `isValidSpawn` and `NaturalSpawner.isValidEmptySpawnBlock` checks).
- High-performance zero-GC bit-packed chunk cache supporting **64-block horizontal radius** and **±32-block vertical range** with `<= 2.5ms/tick` time-budgeted scanning, frustum culling, immediate section-dirty invalidation, and single-batch rendering via vanilla `SubmitNodeCollector` (Sodium & Iris compatible).
- Conflict-free `Alt + L` toggle shortcut (intercepted before vanilla Advancements `L`), configurable modifier (`Alt` / `Ctrl` / `Shift` / `None`), and standalone **Mod Menu** configuration screen (no Cloth Config required).
- Dual client & dedicated server compatibility (`environment: "*"`) with versioned JSON config (`config/lightoverlay.json`, `configVersion: 1`, `.bak` recovery) and OP-only `/lightoverlay [status|reload]` commands (`en_us` / `ja_jp` + English fallback).
- Cross-version compatibility verified via Java 25 bytecode audit and fresh-world runtime verification on Minecraft `26.3` and `26.4.1` (`>=26.3 <27.0`).
