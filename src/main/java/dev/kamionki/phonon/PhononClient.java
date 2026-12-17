package dev.kamionki.phonon;

import dev.kamionki.phonon.config.ConfigManager;
import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.ProfileData;
import dev.kamionki.phonon.config.ServerContextResolver;
import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.cue.VisualCueManager;
import dev.kamionki.phonon.engine.GlobMatcher;
import dev.kamionki.phonon.engine.PhononSoundEngineAccess;
import dev.kamionki.phonon.engine.RuleEngine;
import dev.kamionki.phonon.engine.SoundDecision;
import dev.kamionki.phonon.engine.SoundTelemetry;
import dev.kamionki.phonon.engine.ThrottleTracker;
import dev.kamionki.phonon.spatial.AnchorManager;
import dev.kamionki.phonon.spatial.AnchorPreviewRenderer;
import dev.kamionki.phonon.ui.PhononKeybinds;
import dev.kamionki.phonon.ui.VisualCueHudOverlay;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Main client entrypoint and service coordinator for Phonon.
 */
public final class PhononClient implements ClientModInitializer {
    public static final String MOD_ID = "phonon";
    private static final Logger LOGGER = LoggerFactory.getLogger("Phonon");

    private static volatile boolean initialized = false;
    private static ConfigManager configManager;
    private static final RuleEngine RULE_ENGINE = new RuleEngine();
    private static final ThrottleTracker THROTTLE_TRACKER = new ThrottleTracker();
    private static final SoundTelemetry TELEMETRY = new SoundTelemetry();
    private static final AnchorManager ANCHOR_MANAGER = new AnchorManager();
    private static final VisualCueManager VISUAL_CUE_MANAGER = new VisualCueManager();

    private static volatile PhononSoundEngineAccess boundSoundEngine;
    private static volatile String activeServerKey = null;
    private static volatile boolean panicSilence = false;
    private static volatile boolean lastWindowFocused = true;
    private static volatile String previewBypassSoundId = null;
    private static volatile String previewAuditionMutedId = null;

    private int clientTickCounter = 0;

    @Override
    public void onInitializeClient() {
        Path cfgPath = FabricLoader.getInstance().getConfigDir().resolve("phonon.json");
        configManager = new ConfigManager(cfgPath);
        PhononConfig cfg = configManager.load();

        VISUAL_CUE_MANAGER.rebuild(cfg);
        RULE_ENGINE.rebuild(cfg, null, List.of(), false, true);

        PhononKeybinds.register();
        VisualCueHudOverlay.register();
        AnchorPreviewRenderer.register();

        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            lastWindowFocused = client.isWindowActive();
            refreshSoundCatalog();
            rebuildAndSyncAudio();
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (configManager != null) {
                configManager.saveNow();
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            activeServerKey = ServerContextResolver.resolveActiveServerKey(client);
            ANCHOR_MANAGER.updatePlayerPosition(client, config(), activeServerKey, false);
            refreshSoundCatalog();
            rebuildAndSyncAudio();
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            activeServerKey = null;
            ANCHOR_MANAGER.reset();
            THROTTLE_TRACKER.clearAll();
            VISUAL_CUE_MANAGER.clear();
            TELEMETRY.clearRuntimeActivity();
            rebuildAndSyncAudio();
            configManager.saveNow();
        });

        ClientTickEvents.END_CLIENT_TICK.register(this::onEndClientTick);

        initialized = true;
        LOGGER.info("Phonon initialized (config: {}).", cfgPath);
    }

    private void onEndClientTick(Minecraft client) {
        clientTickCounter++;
        PhononKeybinds.onClientTick(client);
        configManager.flushIfDue(System.currentTimeMillis());

        boolean needAudioRebuild = false;

        boolean focused = client.isWindowActive();
        if (focused != lastWindowFocused) {
            lastWindowFocused = focused;
            if (config().uiSettings.unfocusedAfkMute) {
                needAudioRebuild = true;
            }
        }

        String resolvedServer = ServerContextResolver.resolveActiveServerKey(client);
        if (!Objects.equals(resolvedServer, activeServerKey)) {
            activeServerKey = resolvedServer;
            ANCHOR_MANAGER.updatePlayerPosition(client, config(), activeServerKey, false);
            needAudioRebuild = true;
        } else if ((clientTickCounter % 5) == 0 && client.level != null && client.player != null) {
            if (ANCHOR_MANAGER.updatePlayerPosition(client, config(), activeServerKey, true)) {
                needAudioRebuild = true;
            }
        }

        if (needAudioRebuild) {
            rebuildAndSyncAudio();
        }
    }

    public static boolean isInitialized() {
        return initialized && configManager != null;
    }

    public static ConfigManager configManager() {
        return configManager;
    }

    public static PhononConfig config() {
        return configManager.config();
    }

    public static RuleEngine ruleEngine() {
        return RULE_ENGINE;
    }

    public static ThrottleTracker throttleTracker() {
        return THROTTLE_TRACKER;
    }

    public static SoundTelemetry telemetry() {
        return TELEMETRY;
    }

    public static AnchorManager anchorManager() {
        return ANCHOR_MANAGER;
    }

    public static VisualCueManager visualCueManager() {
        return VISUAL_CUE_MANAGER;
    }

    public static String activeServerKey() {
        return activeServerKey;
    }

    public static boolean isPanicSilence() {
        return panicSilence;
    }

    public static void bindSoundEngine(PhononSoundEngineAccess access) {
        boundSoundEngine = access;
    }

    public static void rebuildAndSyncAudio() {
        if (!isInitialized()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean windowFocused = client == null || client.isWindowActive();
        PhononConfig cfg = config();
        VISUAL_CUE_MANAGER.rebuild(cfg);
        RULE_ENGINE.rebuild(
                cfg,
                activeServerKey,
                ANCHOR_MANAGER.activeAnchors(),
                panicSilence,
                windowFocused
        );
        PhononSoundEngineAccess engine = boundSoundEngine;
        if (engine != null) {
            engine.phonon$syncActiveChannelsNow();
        }
    }

    public static void onRuleOrSettingChanged() {
        configManager.markDirty();
        rebuildAndSyncAudio();
    }

    public static void refreshSoundCatalog() {
        List<String> ids = new ArrayList<>();
        for (Identifier id : BuiltInRegistries.SOUND_EVENT.keySet()) {
            ids.add(id.toString());
        }
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.getSoundManager() != null) {
            try {
                for (Identifier id : client.getSoundManager().getAvailableSounds()) {
                    ids.add(id.toString());
                }
            } catch (RuntimeException ignored) {
            }
        }
        TELEMETRY.registerCatalogSounds(ids);
    }

    public static void togglePanicSilence(Minecraft client) {
        panicSilence = !panicSilence;
        rebuildAndSyncAudio();
        if (client != null && client.player != null) {
            Component msg = panicSilence
                    ? Component.literal("Phonon: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal("PANIC SILENCE ENABLED (0%)").withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                    : Component.literal("Phonon: ").withStyle(ChatFormatting.AQUA)
                        .append(Component.literal("Panic Silence Disabled — audio restored").withStyle(ChatFormatting.GREEN));
            client.player.displayClientMessage(msg, true);
        }
    }

    public static void quickMuffleLatestSound(Minecraft client) {
        if (!isInitialized()) {
            return;
        }
        PhononConfig cfg = config();
        ProfileData targetProfile = (activeServerKey != null)
                ? cfg.getOrCreateServerProfile(activeServerKey)
                : cfg.global;

        Set<String> alreadyMuted = new HashSet<>();
        float muffleTarget = cfg.uiSettings.defaultMuffleVolume;
        for (var entry : targetProfile.sounds.entrySet()) {
            if (entry.getValue().volume() <= muffleTarget + 0.01f) {
                alreadyMuted.add(entry.getKey());
            }
        }

        String candidate = TELEMETRY.findQuickMuffleCandidate(System.currentTimeMillis(), alreadyMuted);
        if (candidate == null) {
            if (client != null && client.player != null) {
                client.player.displayClientMessage(
                        Component.literal("Phonon: ").withStyle(ChatFormatting.AQUA)
                                .append(Component.literal("No recent unmuted sound found to muffle.").withStyle(ChatFormatting.GRAY)),
                        true
                );
            }
            return;
        }

        SoundRule existing = targetProfile.sounds.getOrDefault(candidate, SoundRule.DEFAULT);
        targetProfile.sounds.put(candidate, existing.withVolume(muffleTarget));
        onRuleOrSettingChanged();

        if (client != null && client.player != null) {
            int pct = Math.round(muffleTarget * 100.0f);
            client.player.displayClientMessage(
                    Component.literal("Phonon: ").withStyle(ChatFormatting.AQUA)
                            .append(Component.literal("Muffled ").withStyle(ChatFormatting.WHITE))
                            .append(Component.literal(candidate).withStyle(ChatFormatting.YELLOW))
                            .append(Component.literal(" → " + pct + "%").withStyle(ChatFormatting.GRAY)),
                    true
            );
        }
    }

    public static void previewSound(String rawSoundId) {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }
        String norm = GlobMatcher.normalizeSoundId(rawSoundId);
        Identifier id = Identifier.tryParse(norm);
        if (id == null) {
            return;
        }
        SoundDecision decision = RULE_ENGINE.evaluate(norm);
        previewBypassSoundId = norm;
        previewAuditionMutedId = decision.isEffectivelyZeroVolume() ? norm : null;
        try {
            client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), 1.0f, 1.0f));
        } finally {
            previewBypassSoundId = null;
            previewAuditionMutedId = null;
        }
    }

    public static boolean consumePreviewBypass(String normalizedSoundId) {
        return normalizedSoundId != null && normalizedSoundId.equals(previewBypassSoundId);
    }

    public static boolean isPreviewAuditioningMuted(String rawSoundId) {
        String target = previewAuditionMutedId;
        return target != null && target.equals(GlobMatcher.normalizeSoundId(rawSoundId));
    }
}
