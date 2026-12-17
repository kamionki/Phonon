# Phonon — Client-Side Sound Control Mod Design Specification

- **Project Name:** Phonon
- **Mod ID:** `phonon`
- **Root Package:** `dev.kamionki.phonon`
- **Environment:** Client-side only (`fabric.mod.json` → `"environment": "client"`)
- **Target Version:** Minecraft `1.21.11`
- **Toolchain:** Java `21`, Fabric Loom `1.14+`, Fabric Loader, Fabric API, Official Mojang Mappings (`loom.officialMojangMappings()`)
- **Optional Soft Dependency:** Mod Menu `v17` (`com.terraformersmc:modmenu:17.0.0` via `modCompileOnly`)
- **Configuration Path:** `config/phonon.json` (serialized with bundled Gson)

---

## 1. Goals & Scope

Phonon gives Minecraft 1.21.11 players complete, low-friction control over every sound on the client—including vanilla sounds, modded sounds, resource pack additions, and unregistered custom sound IDs dispatched dynamically by multiplayer server plugins (e.g., crate animations, custom bosses, lobby effects).

Beyond basic per-sound volume sliders, Phonon prevents OpenAL channel starvation in heavy farms/grinders, unlocks true `>100%` volume boosting without distorting 3D distance attenuation, automates base-only muting through spatial Coordinate Anchors, supports team sharing via compressed preset strings, protects AFK players with an Unfocused Raid Passthrough mode, and provides fair-play Audio-to-Visual directional cues.

### Non-Goals
- Server-side installation, network protocol changes, or custom server packets.
- Exposing inaudible sounds beyond vanilla's normal hearing distance (Audio-to-Visual cues strictly respect vanilla audible range).
- Bundling heavyweight third-party config GUI libraries at runtime (zero required runtime dependencies beyond Fabric Loader and Fabric API).

---

## 2. System Architecture & Package Boundaries

Phonon uses a **Dual-Layer `SoundEngine` Gatekeeper + OpenAL `Channel` Amplifier** architecture. Business logic is isolated from Minecraft rendering and Mixin glue so core evaluation, glob matching, throttling, spatial math, and serialization can be unit-tested directly under JUnit 5.

```text
dev.kamionki.phonon
├── PhononClient.java                 # ClientModInitializer entrypoint, tick & lifecycle wiring
├── engine/
│   ├── SoundDecision.java            # Immutable evaluation output (play/block, gain, pitch, subtitle)
│   ├── RuleEngine.java               # 6-tier deterministic rule priority evaluator
│   ├── GlobMatcher.java              # Compiled '*' and '?' glob matcher with specificity scoring
│   ├── ThrottleTracker.java          # Per-sound cooldown (ms) and concurrent polyphony tracker
│   ├── OpenAlBoostSupport.java       # Detects & applies AL_SOFT_gain_clamp_ex (AL_MAX_GAIN = 2.0f)
│   └── SoundTelemetry.java           # Catalog, Nearby/Active tracker, Recent (~15s) ring, Blocked/s meter
├── config/
│   ├── PhononConfig.java             # Root schema model (schemaVersion = 1)
│   ├── SoundRule.java                # Rule model (volume, mute, cooldown, polyphony, pitch, anchor flag)
│   ├── SoundRuleTypeAdapter.java     # Hybrid Gson adapter: bare float OR full rule JSON object
│   ├── ProfileData.java              # Exact rules, wildcard rules, anchors
│   ├── UiSettings.java               # Theme, default muffle %, button side, inventory button pos, toggles
│   ├── ConfigManager.java            # Atomic save, 300ms debounce, corrupt-file backup recovery
│   ├── ServerContextResolver.java    # Resolves current server key ("host" or "local:<folder>")
│   └── PresetCodec.java              # PHONON1:<base64url(gzip(json))> encoder/decoder with 64 KB cap
├── spatial/
│   ├── CoordinateAnchor.java         # Dimension-bound sphere or full-Y column zone + rule overrides
│   ├── AnchorManager.java            # Tracks player containment on tick, fires enter/leave alerts
│   └── AnchorPreviewRenderer.java    # Optional client-side 3D wireframe boundary renderer
├── cue/
│   ├── VisualCueRule.java            # Sound pattern, label, ARGB color, HUD toggle, chat ping toggle
│   ├── ActiveVisualCue.java          # Live fading cue instance with world coordinates
│   └── VisualCueManager.java         # Audible-range fair-play gate + HUD/chat dispatch
├── ui/
│   ├── theme/PhononTheme.java        # Dark & Light color palettes and layout constants
│   ├── PhononScreen.java             # Main tabbed Sound Mixer GUI
│   ├── InventoryButtonController.java# Right-click draggable inventory button overlay & persistence
│   ├── VisualCueHudOverlay.java      # Crosshair directional arc/chevron + distance badge renderer
│   └── PhononKeybinds.java           # Open Mixer, Panic Silence toggle, Quick-Muffle Last/Nearest
├── compat/
│   └── ModMenuIntegration.java       # Isolated ModMenuApi soft-dependency entrypoint
└── mixin/
    ├── SoundEngineMixin.java         # Pre-play gatekeeper, post-attenuation gain/pitch, live channel sync
    ├── ChannelMixin.java             # Applies AL_MAX_GAIN = 2.0f when gain > 1.0f
    ├── LibraryAccessor.java          # Reads active & max OpenAL static/streaming channel counts
    ├── SubtitleOverlayMixin.java     # Optional Subtitle Sync suppression for 0%-muted sounds
    └── AbstractContainerScreenMixin.java # Hooks render & mouse drag/click for inventory button
```

---

## 3. Core Audio Pipeline & Engine Mechanics

### 3.1 Universal Sound Discovery
Phonon populates its sound catalog from three combined sources:
1. **Static Registry:** All `BuiltInRegistries.SOUND_EVENT` keys on client startup.
2. **Resource Pack Definitions:** All keys loaded by `SoundManager` during resource reloads (`F3+T`).
3. **Runtime Interception:** Every `SoundInstance#getLocation()` passed to `SoundEngine#play`, capturing unregistered `ResourceLocation` IDs sent via `ClientboundSoundPacket` by server plugins or custom packs.

### 3.2 Deterministic 6-Tier Rule Priority Stack
For any `SoundInstance` with identifier `id`, `RuleEngine` evaluates volume, pitch, throttling, and subtitle flags using the following precedence (highest priority first):

1. **Panic Silence Override:** If temporary Panic Silence is toggled ON → effective volume is `0.0f`.
2. **Unfocused / AFK Window Mode:** When enabled and `!Minecraft.getInstance().isWindowActive()`:
   - If `id` matches the **Raid Passthrough Whitelist** (exact or glob), evaluation continues normally (or plays at configured passthrough minimum, default `100%`).
   - Otherwise → effective volume is `0.0f`.
3. **Named Coordinate Anchor Override:** If the player is currently inside one or more enabled `CoordinateAnchor` zones in the active server profile and dimension:
   - Exact rule in the nearest active Anchor's `sounds` map, else highest-specificity wildcard rule in active Anchor's `wildcards` map.
4. **"Any Anchor" Tagged Rules:** Rules in the active Server Profile (then Global Profile) flagged with `onlyInAnyAnchor = true` are eligible *only* when the player is inside at least one active Anchor; when active, they take precedence over non-anchor profile rules.
5. **Active Per-Server Profile:**
   - Exact match in `servers[currentServer].sounds`
   - Highest-specificity wildcard match in `servers[currentServer].wildcards`
6. **Global Default Profile:**
   - Exact match in `global.sounds`
   - Highest-specificity wildcard match in `global.wildcards`
   - Fallback default: `volume = 1.0f`, no pitch clamp, no throttling.

**Wildcard Specificity Tie-Breaker:** Patterns support `*` (zero or more characters) and `?` (single character). When multiple wildcards in the same tier match `id`, the pattern with the **highest count of literal (non-wildcard) characters** wins; ties break lexicographically for determinism.

### 3.3 Spam Throttling (Rate-Limiting & Polyphony)
Evaluated after rule lookup and before OpenAL channel allocation:
- **Cooldown (`cooldownMs > 0`):** Tracks last accepted timestamp per `ResourceLocation` using monotonic `System.nanoTime()`. Calls arriving earlier than `lastPlayed + cooldownMs` are rejected.
- **Polyphony Cap (`maxConcurrent > 0`):** Tracks currently playing `SoundInstance` handles per `ResourceLocation`. If active instances `>= maxConcurrent`, new instances are rejected until an active channel finishes or stops.
- Every sound rejected by `cooldownMs`, `maxConcurrent`, or `0%` non-looping hard mute increments `SoundTelemetry`'s rolling 1-second `Blocked/s` counter without touching LWJGL's OpenAL source pool.

### 3.4 True Volume Boosting (`>100%` up to `200%`) & Pitch Softening
- **Preserving 3D Distance Falloff:** Vanilla uses `SoundInstance#getVolume()` to compute 3D attenuation distance (`16.0f * max(1.0f, volume)`), then clamps final channel gain to `[0.0f, 1.0f]`. Phonon leaves attenuation range untouched and applies its `0.0f–2.0f` volume multiplier **after** distance attenuation is calculated.
- **Unlocking OpenAL Gain (`AL_SOFT_gain_clamp_ex`):** Standard OpenAL clamps `AL_GAIN` against per-source `AL_MAX_GAIN` (default `1.0f`). On `SoundEngine` initialization and reload, `OpenAlBoostSupport` checks `AL10.alIsExtensionPresent("AL_SOFT_gain_clamp_ex")`. When supported and target gain `> 1.0f`, `ChannelMixin` invokes `AL10.alSourcef(sourceId, AL10.AL_MAX_GAIN, 2.0f)` prior to setting `AL_GAIN`. If an audio driver lacks the extension, gain safely clamps to `1.0f`.
- **Pitch Softening:** Each `SoundRule` optionally defines `pitchShift` (`-0.5f` to `+0.5f`) and `maxPitch` / `minPitch` (`0.5f` to `2.0f`). Final pitch is computed as `clamp(vanillaPitch + pitchShift, minPitch, maxPitch)`, taming piercing high-frequency sounds without muting them.

### 3.5 Live Active-Channel Recalculation & Looping Sound Handling
- **Tickable / Looping Sounds:** Sounds that implement `TickableSoundInstance` or loop (`isLooping() == true`, such as minecarts, Elytra wind, beacon hum, guardian beams, or looping crate music) are **not** dropped when muted to `0%`; instead they play at `0.0f` OpenAL gain so they recover instantaneously when unmuted.
- **Dirty-Flag Live Sync:** Moving a GUI slider, toggling Panic Silence, entering/leaving a Coordinate Anchor, or alt-tabbing into/out of the Minecraft window sets a dirty flag on `SoundEngineMixin`. On the immediate next tick (or GUI callback), Phonon iterates active `instanceToChannel` entries and pushes updated gain and pitch directly to their OpenAL channels.

### 3.6 Subtitle Sync
In `SubtitleOverlayMixin#onPlaySound`, if `uiSettings.hideMutedSubtitles` is enabled and `RuleEngine` resolves effective volume for the `SoundInstance` to `0.0f` (or the instance was throttled), subtitle addition is cancelled so silenced grinders do not flood closed captions.

---

## 4. Configuration, Profiles, Anchors & Team Presets

### 4.1 `config/phonon.json` Schema & Hybrid `SoundRule` Serialization
Simple volume rules serialize as compact floats (`"namespace:path": 0.1`), while rules with throttling, pitch softening, or anchor flags serialize as objects. `SoundRuleTypeAdapter` reads both transparently.

```json
{
  "schemaVersion": 1,
  "uiSettings": {
    "darkMode": true,
    "defaultMuffleVolume": 0.0,
    "controlsOnLeft": true,
    "hideMutedSubtitles": true,
    "unfocusedAfkMute": false,
    "anchorAlertMode": "ACTION_BAR",
    "inventoryButton": {
      "enabled": true,
      "offsetX": 0.04,
      "offsetY": -0.42
    }
  },
  "guiBlacklist": [
    "minecraft:ui.button.click"
  ],
  "raidPassthrough": [
    "minecraft:entity.tnt.primed",
    "minecraft:entity.generic.explode",
    "minecraft:entity.ender_pearl.throw",
    "minecraft:entity.player.teleport",
    "minecraft:entity.player.*"
  ],
  "visualCues": [
    {
      "pattern": "minecraft:entity.tnt.primed",
      "label": "TNT Prime",
      "color": "#FF5555",
      "hudIndicator": true,
      "chatPing": true
    },
    {
      "pattern": "minecraft:entity.ender_pearl.throw",
      "label": "Ender Pearl",
      "color": "#AA55FF",
      "hudIndicator": true,
      "chatPing": false
    }
  ],
  "global": {
    "sounds": {
      "minecraft:block.portal.trigger": 0.25
    },
    "wildcards": {
      "minecraft:entity.bat.*": 0.0
    }
  },
  "servers": {
    "play.example.net": {
      "sounds": {
        "custom:crate_roulette": 0.15,
        "minecraft:entity.blaze.hurt": {
          "volume": 0.2,
          "cooldownMs": 400,
          "maxConcurrent": 2,
          "maxPitch": 0.85,
          "onlyInAnyAnchor": true
        }
      },
      "wildcards": {
        "custom:crate_*": 0.2
      },
      "anchors": [
        {
          "id": "a1b2c3d4",
          "name": "Main Grinder Base",
          "dimension": "minecraft:overworld",
          "x": 1240,
          "y": 68,
          "z": -410,
          "radius": 48,
          "fullVerticalColumn": true,
          "enabled": true,
          "previewWireframe": false,
          "sounds": {},
          "wildcards": {
            "minecraft:block.piston.*": 0.0,
            "minecraft:entity.zombie.*": 0.05
          }
        }
      ]
    }
  }
}
```

### 4.2 Per-Server Context Resolution
`ServerContextResolver` determines the active server profile key automatically:
- **Multiplayer Server:** Normalized lowercase `ServerData#ip` with default port stripped (e.g., `play.example.net`).
- **Realms:** `realms:<serverNameOrId>`.
- **Singleplayer / Integrated Server:** `local:<levelDirectoryName>`.
- **Main Menu (no world loaded):** Edits target the `global` profile (with a dropdown allowing offline editing of any saved server profile).

### 4.3 Spatial Coordinate Anchors & 3D Wireframe Preview
- **Containment Check (`AnchorManager`):** Evaluated once every 5 client ticks (4x/second) using the player's current dimension and block/eye position:
  - `fullVerticalColumn == false`: 3D sphere check `dx² + dy² + dz² <= radius²`.
  - `fullVerticalColumn == true`: 2D horizontal circle check `dx² + dz² <= radius²` across all `Y` levels (ideal for sky-to-bedrock bases).
- **Transition Alerts:** Entering or leaving active Anchor coverage triggers a configurable notification (`ACTION_BAR` subtle colored message `"Phonon: Entered [Main Grinder Base]"`, client-only `CHAT` message, or `OFF`) and marks `SoundEngine` channels dirty for immediate gain sync.
- **3D Boundary Preview (`AnchorPreviewRenderer`):** Any Anchor with `previewWireframe == true` renders a subtle translucent client-side wireframe boundary (32-segment horizontal ring + vertical pillars / latitude rings) via Fabric `WorldRenderEvents` so players can verify base coverage visually.

### 4.4 Shareable Team Presets (`PHONON1:...`)
- **Payload Types:** Supports exporting either a **Single Coordinate Anchor** (coordinates, dimension, radius, overrides) or a **Full Server Bundle** (server sounds, server wildcards, and anchors).
- **Encoding:** Compact JSON → UTF-8 bytes → `GZIPOutputStream` → `Base64.getUrlEncoder().withoutPadding()` → prefixed with `PHONON1:`.
- **Import Validation:** Verifies `PHONON1:` prefix, caps compressed length at 32 KB and streamed GZIP output at 64 KB, validates `ResourceLocation` syntax, clamps volumes to `[0.0, 2.0]` and radii to `[1, 512]`, and merges cleanly into the active server profile.

---

## 5. User Interface, Controls & HUD Overlays

### 5.1 Phonon Sound Mixer Screen (`PhononScreen`)
Built natively on `Screen` and `GuiGraphics` with Dark Mode (deep slate `#14161A` / accent `#4DA3FF`) and Light Mode (warm stone `#F2F3F5` / accent `#2563EB`):

- **Header Bar:**
  - Instant search input (matches namespace, path, category, or active values)
  - `SoundSource` category filter pill (`All`, `Blocks`, `Hostile`, `Players`, `Ambient`, etc.)
  - Profile selector toggle (`Editing: Server (play.example.net)` ⇄ `Editing: Global`)
  - **Panic Silence** quick-toggle pill + Dark/Light theme button
  - **Live OpenAL Channel Meter:** Compact bar & readout (`Active Channels: 38/255 | Blocked: 140/s`) querying LWJGL pool counts via `LibraryAccessor`.
- **6 Navigation Tabs:**
  1. **Nearby & Active** *(default when opened in-world)*: Lists sounds currently active or emitted within hearing range of the player in the last 3 seconds, displaying active count and approximate distance (`minecraft:block.piston.extend • 14x • ~6m`).
  2. **Recent (~15s)**: Chronological feed of transient one-shot sounds played in the last 15 seconds with relative age (`2.4s ago`), allowing effortless muting of brief server crate/plugin sounds.
  3. **All Sounds**: Virtualized scrollable list of all discovered sound IDs, filtering out `guiBlacklist` entries unless `"Show Hidden"` is toggled.
  4. **Wildcards & Rules**: Dedicated list & quick-builder for glob patterns (`minecraft:entity.zombie.*`, `custom:crate_*`) and customized rules.
  5. **Anchors & Presets**: Create Anchor at player position, edit center/radius/column mode, toggle 3D wireframe preview, edit per-Anchor sound rules, and 1-click **Copy / Import `PHONON1:` Preset**.
  6. **AFK, Cues & Settings**: Toggle Unfocused AFK Mode + manage Raid Passthrough patterns; add/edit Audio-to-Visual Cue rules; configure UI preferences (default 1-click muffle `%`, Left vs. Right mute/preview controls, Subtitle Sync, Anchor alert style, Inventory Button toggle).
- **Sound Row Ergonomics:**
  - Respects `controlsOnLeft` setting (places **1-Click Mute/Muffle** and **Preview `▶`** buttons on either the left or right edge of each row).
  - **1-Click Muffle:** Toggles rule volume between `1.0f` (`100%`) and `uiSettings.defaultMuffleVolume` (configurable, e.g., `0%` or `10%`).
  - **0%–200% Slider:** Smooth drag with a visual `100%` center notch (Shift-click or right-click resets slider to `100%`).
  - **Inline `⚙` Expand Drawer:** Expands a compact sub-row for `Cooldown (ms)`, `Max Overlapping`, `Max Pitch / Pitch Shift`, `"Only in Any Anchor"` checkbox, `"Create Wildcard Group..."` shortcut, and `"Hide (Blacklist)"`.

### 5.2 Draggable Inventory Button, Keybinds & Mod Menu v17
- **Inventory Button (`InventoryButtonController`):** Rendered on `AbstractContainerScreen` using relative offset from the container frame (clamped to `[4, screenWidth - 24]` and `[4, screenHeight - 24]`).
  - **Left-Click:** Opens `PhononScreen` (with current screen as parent so `Esc` returns cleanly).
  - **Hold Right-Click + Drag:** Repositions the button anywhere around the inventory or screen edges and saves normalized coordinates on mouse release.
- **Keybinds (`PhononKeybinds`):**
  1. `key.phonon.open_mixer` (Default: `P`) — Opens `PhononScreen`.
  2. `key.phonon.panic_silence` (Default: Unbound) — Toggles temporary global `0%` Panic Silence with an action-bar indicator.
  3. `key.phonon.quick_muffle` (Default: Unbound) — Applies `defaultMuffleVolume` to the most recent nearby unmuted non-UI sound in the active profile and displays `"Phonon: Muffled <sound_id> (press again or open Mixer to adjust)"`.
- **Mod Menu v17 (`ModMenuIntegration`):** Registered under `"entrypoints": { "modmenu": [ "dev.kamionki.phonon.compat.ModMenuIntegration" ] }`. Loaded by Fabric Loader *only* when Mod Menu is present.

### 5.3 Fair-Play Audio-to-Visual Cue Highlights
- **Fair-Play Audible Gate:** When a sound matches a `VisualCueRule`, `VisualCueManager` computes Euclidean distance from the local player to `(sound.getX(), sound.getY(), sound.getZ())` and compares it against vanilla's audible radius (`16.0 * max(1.0, sound.getVolume())` for `LINEAR` attenuated sounds). Sounds outside vanilla hearing range are ignored.
- **HUD Directional Indicator (`VisualCueHudOverlay`):** Renders a crisp colored directional chevron/arc on a `42px` radius ring around the crosshair pointing toward the sound's world coordinates relative to the player's live camera yaw, paired with a compact fading label (`TNT Prime • 11m`, 2.5-second fade).
- **Optional Chat Ping:** If `chatPing == true` on the cue rule (throttled to max 1 chat line per 1.5s per pattern to prevent chat flood), posts a client-side formatted message: `[Phonon] ⚠ TNT Prime detected (~11m NE)`.

---

## 6. Error Handling & Lifecycle Safety

- **Corrupt JSON Recovery:** If `config/phonon.json` fails Gson parsing, `ConfigManager` copies it to `config/phonon.json.bak`, logs the parse error via SLF4J, and boots with safe defaults.
- **Atomic Debounced Saves:** UI edits mark `ConfigManager` dirty; disk writes flush after 300ms of inactivity (and immediately on `PhononScreen#removed` and `ClientLifecycleEvents.CLIENT_STOPPING`) via temporary file rename.
- **Reload & Disconnect Hygiene:** On `SoundEngine#reload` (`F3+T`) or `ClientPlayConnectionEvents.DISCONNECT`, Phonon clears active polyphony handles, resets OpenAL capability cache, and refreshes active Anchor state.
- **Preset Safety:** All clipboard imports enforce the `PHONON1:` header, bounded 64 KB GZIP stream reading, null-safe field validation, and non-crashing UI feedback.

---

## 7. Testing Strategy

1. **Pure-Java JUnit 5 Suite (`./gradlew test`):**
   - `GlobMatcherTest`: Exact matches, prefix/suffix/infix `*` and `?` globs, literal-count specificity ordering.
   - `RuleEngineTest`: Full 6-tier precedence matrix (Panic Silence, Unfocused AFK + Raid Passthrough, Named Anchor, Any-Anchor flag, Server Exact/Glob, Global Exact/Glob).
   - `ThrottleTrackerTest`: Cooldown window rejection/expiry and concurrent polyphony slot release.
   - `SoundRuleTypeAdapterTest`: Bare float (`0.0`, `1.75`) vs. full JSON object serialization/deserialization round-trips and corrupt/missing field defaults.
   - `CoordinateAnchorTest`: 3D sphere vs. full-Y vertical column containment and dimension isolation.
   - `PresetCodecTest`: `PHONON1:` round-trip compression, invalid prefix handling, and >64 KB decompression cap enforcement.
2. **Compilation & Mixin Verification (`./gradlew build`):**
   - Full compile against Minecraft `1.21.11` with Official Mojang Mappings, Fabric Loader, Fabric API, and `modCompileOnly` Mod Menu `17.0.0` on Java `21`.

---

## 8. Four-Milestone Implementation Roadmap

- **Milestone 1 — Toolchain & Core Audio Engine:** Scaffold Gradle/Loom 1.14+ (`1.21.11`, Mojang mappings, Java 21), `config/phonon.json` hybrid persistence, `GlobMatcher`, `RuleEngine`, `ThrottleTracker`, `OpenAlBoostSupport` (`>100%` boost), pitch softening, live channel recalculation, `SoundTelemetry` (Catalog, Nearby, Recent, OpenAL meter), `SubtitleOverlayMixin`, and core JUnit 5 tests.
- **Milestone 2 — Custom Mixer GUI, Inventory Button & Mod Menu v17:** `PhononTheme` (Dark/Light), `PhononScreen` (Nearby, Recent ~15s, All Sounds, Wildcards, OpenAL status bar, left/right controls, inline `⚙` drawer, GUI Blacklist), right-click draggable inventory button, keybinds (`Open`, `Panic Silence`, `Quick-Muffle`), and Mod Menu v17 soft-dependency.
- **Milestone 3 — Server Profiles, Coordinate Anchors, 3D Preview & Presets:** `ServerContextResolver`, `AnchorManager` (tick containment + enter/leave notifications), `AnchorPreviewRenderer` 3D wireframe, Anchors & Presets GUI tab, `PresetCodec` (`PHONON1:` import/export), and Anchor/Preset JUnit 5 tests.
- **Milestone 4 — Unfocused AFK Mode & Audio-to-Visual Cues:** Window-focus watcher + Raid Passthrough Whitelist integration, `VisualCueManager` fair-play audible-range check, `VisualCueHudOverlay` crosshair directional indicator + optional chat distance ping, AFK/Cues/Settings GUI tab, and final end-to-end verification.
