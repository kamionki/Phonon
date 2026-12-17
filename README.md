# Phonon

**Phonon** is a lightweight, zero-bloat client-side sound mixer and audio engine controller for **Minecraft 1.21.11** on **Fabric (Java 21)**, built on Official Mojang Mappings.

It gives players full control over every vanilla sound, modded sound, resource-pack effect, and unregistered custom sound sent dynamically by multiplayer servers (such as crate animations, boss plugins, and lobby effects).

---

## Features

- **Universal Sound Coverage:** Automatically discovers vanilla registries, resource pack `sounds.json` definitions, and live runtime server sound packets.
- **Nearby & Recent Sound Discovery:**
  - **Nearby & Active Tab:** Shows sounds actively playing or triggered around you right now with instance counts and distance (`14x • ~6m`) so muting noisy grinders takes 1 second.
  - **Recent (15s) Tab:** Rolling feed of transient one-shot sounds so short server crate/plugin chimes don't vanish before you open the menu.
- **1-Click Mute, Scaling & True >100% Volume Boosting:**
  - Instant 1-click muffle (configurable target, e.g., `0%` or `10%`).
  - `0%–200%` sliders that unlock `AL_MAX_GAIN = 2.0f` via LWJGL OpenAL Soft's `AL_SOFT_gain_clamp_ex` extension **without** distorting vanilla's `16 * volume` 3D hearing distance.
- **Per-Sound Pitch Softening:** Clamp maximum pitch or shift frequency down on piercing sounds (e.g., endermen, glass, XP orbs, crate dings) instead of completely silencing them.
- **Wildcard & Group Rules:** Silence entire sound families with fast glob rules (`minecraft:entity.zombie.*`, `minecraft:block.piston.*`, `custom:crate_*`) with automatic literal-specificity tie-breaking.
- **Polyphony & Rate-Limiting (Spam Throttling):** Set per-sound cooldowns (`ms`) and max overlapping instances (`maxConcurrent`) to preserve farm audio feedback while rescuing OpenAL channels from starvation.
- **Live OpenAL Channel Meter:** Real-time header readout (`Channels: 38/255 | Blocked: 140/s`).
- **Subtitle Sync:** Optionally hides vanilla closed captions/subtitles for sounds muted to `0%`.
- **Per-Server Profiles & Clean JSON (`config/phonon.json`):** Global defaults plus automatic per-server/per-world isolation. Simple volume edits serialize cleanly as `"namespace:path": 0.25`, promoting to full JSON objects only when throttling, pitch, or anchor tags are configured.
- **Spatial Coordinate Anchors & 3D Boundary Preview:**
  - Define dimension-aware base zones (3D Sphere or Full-Y Sky-to-Bedrock Column) so grinder mutes apply automatically inside your base and lift the moment you leave to roam or raid.
  - Supports both **Per-Anchor Mutes** and **"In Anchors Only"** rule tags, toggleable non-intrusive enter/leave alerts (`ACTION_BAR`, `CHAT`, or `OFF`), and an in-world **3D Wireframe Boundary Preview**.
- **Shareable Team Presets (`PHONON1:...`):** 1-click copy/import of compressed GZIP+Base64 preset codes for single base Anchors or full Server Preset Bundles.
- **Unfocused / AFK Window Mode:** Drops background audio to `0%` when Minecraft loses window focus while letting your **Raid Passthrough Whitelist** (TNT prime, explosions, ender pearls, player combat) play at full volume.
- **Fair-Play Audio-to-Visual Cue Highlights:** Directional crosshair HUD indicator + optional chat distance ping for configured alerts (strictly gated to vanilla audible hearing distance).
- **Ergonomic UI, Right-Click Draggable Inventory Button & Mod Menu v17:**
  - Dark & Light studio themes, left/right mute & preview button placement, and a GUI Blacklist to hide irrelevant sounds.
  - Hold **Right-Click** on the inventory speaker button to drag it anywhere around your inventory frame (or hide it in favor of keybinds).
  - Soft-dependency integration with **Mod Menu v17** (works with or without Mod Menu installed).

---

## Default Keybinds

Configurable under **Options → Controls → Key Binds → Phonon Sound Control**:
- **Open Phonon Mixer:** `P`
- **Toggle Panic Silence:** *(Unbound by default)* — Temporary global `0%` mute override.
- **Quick-Muffle Nearest / Last Sound:** *(Unbound by default)* — Instantly muffles the latest nearby non-UI sound.

---

## Building from Source

Requires **JDK 21**:

```powershell
./gradlew test
./gradlew build
```

The remapped Fabric mod JAR is output to `build/libs/phonon-1.0.0.jar`.
