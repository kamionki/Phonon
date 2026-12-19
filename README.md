# Phonon

Client-side sound mixer and audio controller for **Minecraft 1.21.11** (Fabric, Java 21, Official Mojang Mappings).

Phonon lets you control vanilla sounds, modded sounds, resource pack audio and unregistered custom sounds sent dynamically by multiplayer servers (crate animations, boss plugins, lobby effects, etc.)

## Features

- **Universal sound discovery** – Picks up vanilla registries, resource pack `sounds.json` entries and live server sound packets at runtime.
- **Nearby & Recent tabs**
  - **Nearby & Active:** Lists sounds currently playing around you with instance counts and distance (`14x • ~6m`) for quick muting around farms or grinders.
  - **Recent (15s):** Rolling log of short sounds so brief chimes or alerts don't disappear before you open the menu.
- **Volume scaling, 1-click muffle, and >100% boost** – 1 click muffle to a configurable target (e.g. `0%` or `10%`) plus `0%–200%` sliders that boost gain without stretching vanilla `16 * volume` hearing radius.
- **Pitch softening** – Clamp max pitch or shift frequency down on harsh sounds (endermen, glass, XP orbs, crate dings) instead of muting them completely
- **Glob rules** – Match whole sound groups (`minecraft:entity.zombie.*`, `minecraft:block.piston.*`, `custom:crate_*`) to mute all related sounds at once.
- **Spam throttling** – Per sound cooldowns (`ms`) and concurrent instance limits (`maxConcurrent`) to keep feedback audible without starving OpenAL channels. Includes a live channel meter in the header (`Channels: 38/255 | Blocked: 140/s`).
- **Subtitle sync** – Optionally hides vanilla subtitles for sounds muted to `0%`.
- **Spatial coordinate anchors** – Define zones (3D sphere or full height, sky to bedrock column) so farm mutes only apply inside your base and lift when you leave. Supports anchor mutes, "In Anchors Only" rule tags, optional enter/leave alerts (action bar, chat or off) and an in-world 3D preview.
- **Unfocused / AFK window mode** – Drops audio to `0%` when Minecraft loses focus with a passthrough whitelist (TNT prime, explosions, ender pearls, player combat) that stays at full volume.
- **Visual cue highlights** – Directional crosshair HUD indicator and optional chat distance ping for chosen alerts, gated to vanilla audible distance.
- **Shareable presets** – Copy/import single anchors or full server preset bundles as text codes (`PHONON1:...`).
- **UI & Mod Menu integration** – Light and dark themes, configurable mute/preview button placement, GUI blacklist to hide irrelevant sounds and optional **Mod Menu v17** support. Hold **Right-Click** on the inventory speaker button to drag it around the inventory frame (or hide it and use keybinds).

## Default Keybinds

Configurable under **Options > Controls > Key Binds > Phonon Sound Control**:

- `P` — Open Phonon Mixerasdasdsadas
- *(Unbound)* — Toggle Panic Silence (temporary global `0%` override)
- *(Unbound)* — Quick-Muffle Nearest / Last Sound (muffles the latest nearby non UI sound)

## Configuration & Technical Notes

- **Compact JSON:** Plain volume overrides serialize as `"namespace:path": 0.25` and only expand into full objects when throttling, pitch, or anchor tags are set.
- **>100% gain boost:** Uses LWJGL OpenAL Soft's `AL_SOFT_gain_clamp_ex` extension (`AL_MAX_GAIN = 2.0f`).
- **Preset format:** `PHONON1:...` strings are GZIP-compressed Base64 payloads.