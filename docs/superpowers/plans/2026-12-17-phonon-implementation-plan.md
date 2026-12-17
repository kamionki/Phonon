# Phonon Implementation Plan

> **Spec Reference:** `docs/superpowers/specs/2026-12-17-phonon-design.md`
> **Target:** Minecraft `1.21.11` | Fabric Loader `0.20.1` | Fabric API `0.141.7+1.21.11` | Fabric Loom (`net.fabricmc.fabric-loom-remap`) `1.20.2` | Official Mojang Mappings | Mod Menu `17.0.1` (`modCompileOnly`) | Java `21` (`temurin-21.0.13.1`)

---

## Milestone 1: Toolchain, Config & Core Audio Engine

### Task 1.1 — Project Scaffold & Gradle Build
- Download official Gradle `9.8.2` wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle-wrapper.properties`).
- Create `.gitignore`, `settings.gradle` (`rootProject.name = 'phonon'`), `gradle.properties`, and `build.gradle`:
  - `net.fabricmc.fabric-loom-remap` `1.20.2`
  - `minecraft "com.mojang:minecraft:1.21.11"` + `mappings loom.officialMojangMappings()`
  - `modImplementation "net.fabricmc:fabric-loader:0.20.1"`
  - `modImplementation "net.fabricmc.fabric-api:fabric-api:0.141.7+1.21.11"`
  - `modCompileOnly "com.terraformersmc:modmenu:17.0.1"` (`https://maven.terraformersmc.com/releases`)
  - JUnit 5 (`org.junit.jupiter:junit-jupiter:5.11.4` + `junit-platform-launcher`) with `useJUnitPlatform()`.
- Create `src/main/resources/fabric.mod.json`, `src/main/resources/phonon.mixins.json`, `src/main/resources/assets/phonon/lang/en_us.json`, and `assets/phonon/icon.png`.
- Verify project resolves Minecraft `1.21.11` and Official Mojang Mappings cleanly so exact 1.21.11 method descriptors in `SoundEngine`, `Channel`, `Library`, `SubtitleOverlay`, and `Screen` can be inspected directly before writing Mixins.

### Task 1.2 — Pure-Java Rule Engine, Glob Matcher, Throttling & Config Persistence (TDD)
- Write JUnit 5 tests first (`GlobMatcherTest`, `SoundRuleTypeAdapterTest`, `ThrottleTrackerTest`, `RuleEngineTest`).
- Implement `GlobMatcher`: compiles `*` and `?` patterns, computes literal-character specificity score, deterministic tie-breaking.
- Implement `SoundRule`, `SoundRuleTypeAdapter` (bare float when only `volume` is non-default; full JSON object when `cooldownMs`, `maxConcurrent`, `minPitch`, `maxPitch`, `pitchShift`, or `onlyInAnyAnchor` is active), `ProfileData`, `UiSettings`, `PhononConfig`, and `ConfigManager` (atomic save via `.tmp` rename, 300ms debounce, `.bak` corrupt-file recovery).
- Implement `ThrottleTracker`: monotonic `nanoTime()` cooldown check + active concurrent polyphony counter per sound ID.
- Implement `RuleEngine`: 6-tier priority stack (`Panic Silence` → `Unfocused AFK / Raid Passthrough` → `Named Anchor` → `Any-Anchor Rule` → `Server Exact/Glob` → `Global Exact/Glob`).
- Run `./gradlew test` and verify green.

### Task 1.3 — OpenAL `>100%` Boost, Telemetry & Core Audio Mixins
- Inspect decompiled/mapped 1.21.11 `SoundEngine`, `Channel`, `Library`, and `SubtitleOverlay` signatures to ensure 100% accurate Mixin descriptors.
- Implement `OpenAlBoostSupport`: detects `AL_SOFT_gain_clamp_ex` on OpenAL context init/reload and unlocks `AL_MAX_GAIN = 2.0f` when gain `> 1.0f`.
- Implement `SoundTelemetry`: maintains discovered sound catalog (Registry + `SoundManager` + live runtime packets), Nearby & Active emitter tracker (count + distance), Recent (~15s) ring buffer, and 1-second rolling `Blocked/s` counter.
- Implement `LibraryAccessor`, `ChannelMixin`, `SoundEngineMixin` (pre-play gatekeeper, post-attenuation gain/pitch multiplier, looping sound `0.0f` keep-alive, dirty-flag live channel recalculation), and `SubtitleOverlayMixin` (Subtitle Sync suppression).

---

## Milestone 2: Custom Mixer GUI, Inventory Button, Keybinds & Mod Menu v17

### Task 2.1 — Theme System & Tabbed `PhononScreen`
- Implement `PhononTheme` (Dark Mode & Light Mode palettes).
- Implement `PhononScreen` (`Screen` subclass):
  - Header bar: Search field, `SoundSource` category cycle filter, Profile toggle (`Server` vs `Global`), Panic Silence pill, Theme toggle, and Live OpenAL Channel Meter (`Active: X/Y | Blocked: Z/s`).
  - Virtualized scrollable sound row list supporting configurable Left/Right `1-Click Muffle` + `Preview (▶)`, `0%–200%` volume slider with `100%` notch & right-click reset, and inline `⚙` advanced drawer (`Cooldown ms`, `Max Concurrent`, `Max Pitch`, `Pitch Shift`, `Only in Any Anchor`, `Create Wildcard`, `Blacklist/Hide`).
  - Views for **Nearby & Active**, **Recent (~15s)**, **All Sounds** (with `"Show Blacklisted"` toggle), and **Wildcards & Rules** (with pattern creator).

### Task 2.2 — Draggable Inventory Button, Keybinds & Mod Menu Soft-Dep
- Implement `InventoryButtonController` + `AbstractContainerScreenMixin`: renders compact speaker icon, left-click opens `PhononScreen`, hold right-click drags smoothly around viewport and persists normalized offsets, toggleable in settings.
- Implement `PhononKeybinds`: `Open Phonon Mixer` (`P`), `Toggle Panic Silence`, and `Quick-Muffle Nearest/Last Sound` (with action-bar feedback).
- Implement `ModMenuIntegration` (`ModMenuApi#getModConfigScreenFactory`).

---

## Milestone 3: Server Profiles, Coordinate Anchors, 3D Preview & Team Presets

### Task 3.1 — Server Context, Coordinate Anchors & Preset Codec (TDD)
- Write JUnit 5 tests (`CoordinateAnchorTest`, `PresetCodecTest`).
- Implement `ServerContextResolver` (multiplayer host normalization, Realms, `local:<worldFolder>`).
- Implement `CoordinateAnchor` (sphere vs. `fullVerticalColumn`, dimension check, per-anchor `sounds` & `wildcards`) and `AnchorManager` (5-tick containment polling, `ACTION_BAR` / `CHAT` / `OFF` enter/leave notifications, dirty-flag audio sync).
- Implement `PresetCodec` (`PHONON1:` GZIP + URL-safe Base64 encode/decode for single Anchor or Server Bundle, strict 64 KB decompression cap).
- Run `./gradlew test` and verify green.

### Task 3.2 — 3D Anchor Boundary Preview & Anchors/Presets GUI Tab
- Implement `AnchorPreviewRenderer` hooking Fabric `WorldRenderEvents` to draw translucent wireframe circles/columns for any Anchor with `previewWireframe` enabled.
- Complete the **Anchors & Presets** tab in `PhononScreen` (`Create at My Position`, radius/column controls, edit Anchor rules, toggle 3D wireframe, 1-click Copy & Import `PHONON1:` clipboard preset with inline status message).

---

## Milestone 4: Unfocused AFK Mode, Fair-Play Visual Cues & Final Verification

### Task 4.1 — Unfocused AFK Watcher & Fair-Play Visual Cues
- Hook window-focus state transitions in `PhononClient` tick loop to trigger instant live channel sync when `uiSettings.unfocusedAfkMute` is enabled (allowing `raidPassthrough` matches through at normal/configured volume).
- Implement `VisualCueRule`, `ActiveVisualCue`, `VisualCueManager` (fair-play vanilla audible distance check `distance <= 16 * max(1.0, instanceVolume)`, 1.5s chat ping anti-flood cooldown), and `VisualCueHudOverlay` (crosshair directional chevron rotating with player camera yaw + distance badge).
- Complete the **AFK, Cues & Settings** tab in `PhononScreen` (Unfocused AFK toggle, Raid Passthrough pattern editor, Visual Cue rule editor, Default Muffle `%` slider, Left/Right button side toggle, Subtitle Sync toggle, Anchor Alert mode, Inventory Button toggle).

### Task 4.2 — End-to-End Verification & Git Hygiene
- Run full `./gradlew test` and `./gradlew build` under JDK 21 (`temurin-21.0.13.1`).
- Verify `build/libs/phonon-1.0.0.jar` contents (`fabric.mod.json`, `phonon.mixins.json`, remapped Mixin refmap/annotations, zero stray hard dependencies on Mod Menu).
- Update `README.md` with clear user documentation & feature guide, and commit clean milestone commits.
