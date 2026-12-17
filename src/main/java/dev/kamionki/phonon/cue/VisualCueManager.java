package dev.kamionki.phonon.cue;

import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.engine.GlobMatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Evaluates fair-play Audio-to-Visual Cue rules, strictly gated by vanilla's
 * audible attenuation distance so out-of-earshot sounds never trigger cues.
 */
public final class VisualCueManager {
    public static final long CUE_DISPLAY_DURATION_MS = 2_600L;
    public static final long CHAT_PING_COOLDOWN_MS = 1_500L;
    public static final int MAX_ACTIVE_HUD_CUES = 6;

    private record CompiledCue(GlobMatcher matcher, VisualCueRule rule) {
    }

    private volatile List<CompiledCue> compiledCues = List.of();
    private final List<ActiveVisualCue> activeHudCues = new CopyOnWriteArrayList<>();
    private final Map<String, Long> lastChatPingMs = new ConcurrentHashMap<>();

    public void rebuild(PhononConfig config) {
        if (config == null || config.visualCues == null) {
            this.compiledCues = List.of();
            return;
        }
        List<CompiledCue> list = new ArrayList<>();
        for (VisualCueRule rule : config.visualCues) {
            if (rule != null && rule.enabled && (rule.hudIndicator || rule.chatPing)) {
                list.add(new CompiledCue(GlobMatcher.compile(rule.pattern), rule));
            }
        }
        this.compiledCues = List.copyOf(list);
    }

    public void onSoundTriggered(Minecraft client, SoundInstance soundInstance, String normalizedSoundId, long nowMs) {
        List<CompiledCue> cues = this.compiledCues;
        if (cues.isEmpty() || client == null || client.player == null || soundInstance == null) {
            return;
        }

        VisualCueRule matchedRule = null;
        for (CompiledCue cc : cues) {
            if (cc.matcher.matches(normalizedSoundId)) {
                matchedRule = cc.rule;
                break;
            }
        }
        if (matchedRule == null) {
            return;
        }

        LocalPlayer player = client.player;
        double distance = 0.0;

        // Fair-play check: enforce vanilla's audible distance limit
        if (!soundInstance.isRelative() && soundInstance.getAttenuation() == SoundInstance.Attenuation.LINEAR) {
            double dx = soundInstance.getX() - player.getX();
            double dy = soundInstance.getY() - player.getEyeY();
            double dz = soundInstance.getZ() - player.getZ();
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

            int baseAtten = 16;
            float instanceVolume = 1.0f;
            try {
                Sound resolvedSound = soundInstance.getSound();
                if (resolvedSound != null) {
                    baseAtten = resolvedSound.getAttenuationDistance();
                    instanceVolume = soundInstance.getVolume();
                }
            } catch (RuntimeException ignored) {
            }
            double vanillaAudibleRange = Math.max(1.0f, instanceVolume) * (double) baseAtten;
            if (distance > vanillaAudibleRange) {
                return;
            }
        }

        final VisualCueRule rule = matchedRule;
        if (rule.hudIndicator) {
            activeHudCues.removeIf(c -> c.isExpired(nowMs) || c.label().equals(rule.label));
            while (activeHudCues.size() >= MAX_ACTIVE_HUD_CUES) {
                activeHudCues.remove(0);
            }
            activeHudCues.add(new ActiveVisualCue(
                    matchedRule.label,
                    matchedRule.rgbColor(),
                    soundInstance.getX(),
                    soundInstance.getY(),
                    soundInstance.getZ(),
                    distance,
                    nowMs,
                    CUE_DISPLAY_DURATION_MS
            ));
        }

        if (matchedRule.chatPing) {
            Long lastPing = lastChatPingMs.get(matchedRule.pattern);
            if (lastPing == null || (nowMs - lastPing) >= CHAT_PING_COOLDOWN_MS) {
                lastChatPingMs.put(matchedRule.pattern, nowMs);
                String compass = cardinalDirection(player.getX(), player.getZ(), soundInstance.getX(), soundInstance.getZ());
                String distText = String.format("~%.0fm %s", distance, compass);

                Component msg = Component.literal("[Phonon] ")
                        .withStyle(ChatFormatting.DARK_AQUA)
                        .append(Component.literal("⚠ " + matchedRule.label)
                                .withStyle(Style.EMPTY.withColor(TextColor.fromRgb(matchedRule.rgbColor())).withBold(true)))
                        .append(Component.literal(" (" + distText + ")")
                                .withStyle(ChatFormatting.GRAY));
                player.displayClientMessage(msg, false);
            }
        }
    }

    public List<ActiveVisualCue> getActiveHudCues(long nowMs) {
        activeHudCues.removeIf(c -> c.isExpired(nowMs));
        return activeHudCues;
    }

    public void clear() {
        activeHudCues.clear();
        lastChatPingMs.clear();
    }

    private static String cardinalDirection(double px, double pz, double sx, double sz) {
        double dx = sx - px;
        double dz = sz - pz;
        if ((dx * dx + dz * dz) < 1.0) {
            return "HERE";
        }
        // Minecraft: -Z is North, +Z is South, +X is East, -X is West
        double angleDeg = Math.toDegrees(Math.atan2(dx, -dz));
        if (angleDeg < 0) {
            angleDeg += 360.0;
        }
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int index = (int) Math.round(angleDeg / 45.0) % 8;
        return dirs[index];
    }
}
