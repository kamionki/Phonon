package dev.kamionki.phonon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.audio.Library;
import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.engine.GlobMatcher;
import dev.kamionki.phonon.engine.OpenAlBoostSupport;
import dev.kamionki.phonon.engine.PhononSoundEngineAccess;
import dev.kamionki.phonon.engine.SoundDecision;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin implements PhononSoundEngineAccess {

    @Unique
    private static final float SILENT_KEEPALIVE_GAIN = 1.0e-5f;

    @Unique
    private static final Pattern LIBRARY_DEBUG_PATTERN =
            Pattern.compile("Sounds:\\s*(\\d+)/(\\d+)\\s*\\+\\s*(\\d+)/(\\d+)");

    @Shadow
    @Final
    private Library library;

    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    private int tickCount;

    @Shadow
    private float calculateVolume(SoundInstance instance) {
        throw new AssertionError();
    }

    @Shadow
    private float calculatePitch(SoundInstance instance) {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void phonon$onInit(CallbackInfo ci) {
        PhononClient.bindSoundEngine(this);
    }

    @Inject(method = "reload", at = @At("HEAD"))
    private void phonon$onReload(CallbackInfo ci) {
        PhononClient.bindSoundEngine(this);
        OpenAlBoostSupport.resetCapabilities();
        if (PhononClient.isInitialized()) {
            PhononClient.throttleTracker().clearAll();
            PhononClient.refreshSoundCatalog();
        }
    }

    @Inject(method = "stopAll", at = @At("RETURN"))
    private void phonon$onStopAll(CallbackInfo ci) {
        if (PhononClient.isInitialized()) {
            PhononClient.throttleTracker().clearAll();
        }
    }

    @Inject(method = "stop(Lnet/minecraft/client/resources/sounds/SoundInstance;)V", at = @At("RETURN"))
    private void phonon$onStopInstance(SoundInstance instance, CallbackInfo ci) {
        if (instance != null && PhononClient.isInitialized()) {
            PhononClient.throttleTracker().release(instance);
        }
    }

    @Inject(method = "play", at = @At("HEAD"))
    private void phonon$catalogSoundIdAtHead(SoundInstance soundInstance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        if (soundInstance == null || !PhononClient.isInitialized()) {
            return;
        }
        if (soundInstance.getIdentifier() != null) {
            PhononClient.telemetry().registerCatalogSounds(java.util.List.of(soundInstance.getIdentifier().toString()));
        }
    }

    @Inject(
            method = "play",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/resources/sounds/SoundInstance;getVolume()F"
            ),
            cancellable = true
    )
    private void phonon$prePlayGatekeeper(SoundInstance soundInstance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        if (soundInstance == null || !PhononClient.isInitialized()) {
            return;
        }
        String soundId = GlobMatcher.normalizeSoundId(soundInstance.getIdentifier().toString());
        if (soundId.isEmpty()) {
            return;
        }

        if (PhononClient.consumePreviewBypass(soundId)) {
            return;
        }

        long nowMs = System.currentTimeMillis();
        Minecraft client = Minecraft.getInstance();
        double dist = computeDistanceToPlayer(client, soundInstance);
        String catName = soundInstance.getSource() != null ? soundInstance.getSource().getName() : "master";

        // 1. Trigger Fair-Play Audio-to-Visual Cues (soundInstance.resolve() has already run, so sound is non-null!)
        PhononClient.visualCueManager().onSoundTriggered(client, soundInstance, soundId, nowMs);

        // 2. Evaluate 6-Tier RuleEngine
        SoundDecision decision = PhononClient.ruleEngine().evaluate(soundId);
        SoundRule rule = decision.rule();

        // 3. Enforce Rate-Limiting (cooldownMs) and Polyphony (maxConcurrent)
        boolean allowedByThrottle = PhononClient.throttleTracker().tryAcquire(
                soundId,
                soundInstance,
                rule.cooldownMs(),
                rule.maxConcurrent(),
                System.nanoTime()
        );
        if (!allowedByThrottle) {
            PhononClient.telemetry().recordSoundEvent(soundId, catName, dist, true, nowMs);
            cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
            return;
        }

        boolean zeroMutedOneShot = decision.isEffectivelyZeroVolume() && !isPersistentOrLooping(soundInstance);
        PhononClient.telemetry().recordSoundEvent(soundId, catName, dist, zeroMutedOneShot, nowMs);
    }

    @WrapOperation(
            method = "play",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"
            )
    )
    private float phonon$applyVolumeDuringPlay(
            SoundEngine instance,
            float rawVolume,
            SoundSource source,
            Operation<Float> original,
            SoundInstance soundInstance
    ) {
        float baseGain = original.call(instance, rawVolume, source);
        return phonon$scaleGainForInstance(soundInstance, baseGain);
    }

    @Inject(
            method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("RETURN"),
            cancellable = true
    )
    private void phonon$applyVolumeOnRecalculate(SoundInstance soundInstance, CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(phonon$scaleGainForInstance(soundInstance, cir.getReturnValueF()));
    }

    @Inject(method = "calculatePitch", at = @At("RETURN"), cancellable = true)
    private void phonon$applyPitchSoftening(SoundInstance soundInstance, CallbackInfoReturnable<Float> cir) {
        if (soundInstance == null || !PhononClient.isInitialized()) {
            return;
        }
        SoundDecision decision = PhononClient.ruleEngine().evaluate(soundInstance.getIdentifier().toString());
        if (decision.rule().hasPitchModification()) {
            cir.setReturnValue(decision.computePitch(cir.getReturnValueF()));
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void phonon$onEngineTick(boolean paused, CallbackInfo ci) {
        if (!PhononClient.isInitialized()) {
            return;
        }
        // Refresh OpenAL channel stats & active nearby playing counts 4x/second
        if ((this.tickCount % 5) == 0) {
            phonon$refreshTelemetryAndPolyphony();
        }
    }

    @Override
    public void phonon$syncActiveChannelsNow() {
        if (this.instanceToChannel == null || this.instanceToChannel.isEmpty()) {
            return;
        }
        for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : this.instanceToChannel.entrySet()) {
            SoundInstance soundInstance = entry.getKey();
            ChannelAccess.ChannelHandle handle = entry.getValue();
            if (soundInstance == null || handle == null || handle.isStopped() || soundInstance.getSound() == null) {
                continue;
            }
            float newVol = this.calculateVolume(soundInstance);
            float newPitch = this.calculatePitch(soundInstance);
            handle.execute(channel -> {
                channel.setVolume(newVol);
                channel.setPitch(newPitch);
            });
        }
    }

    @Unique
    private float phonon$scaleGainForInstance(SoundInstance soundInstance, float vanillaBaseGain) {
        if (soundInstance == null || !PhononClient.isInitialized()) {
            return vanillaBaseGain;
        }
        if (vanillaBaseGain <= 0.0f) {
            return 0.0f;
        }
        String soundId = soundInstance.getIdentifier().toString();
        if (PhononClient.isPreviewAuditioningMuted(soundId)) {
            return Math.min(SoundRule.MAX_VOLUME, vanillaBaseGain * 0.65f);
        }
        SoundDecision decision = PhononClient.ruleEngine().evaluate(soundId);
        float scaled = Math.min(SoundRule.MAX_VOLUME, vanillaBaseGain * decision.effectiveVolume());
        if (scaled <= 1.0e-4f) {
            // Keep looping/tickable sounds alive at -100 dB so leaving an Anchor or unmuting restores them mid-loop!
            if (isPersistentOrLooping(soundInstance)) {
                return SILENT_KEEPALIVE_GAIN;
            }
            return 0.0f;
        }
        return scaled;
    }

    @Unique
    private void phonon$refreshTelemetryAndPolyphony() {
        // 1. Sweep finished polyphony handles
        PhononClient.throttleTracker().retainOnlyActive(this.instanceToChannel.keySet());

        // 2. Parse OpenAL pool usage from Library#getDebugString ("Sounds: %d/%d + %d/%d")
        if (this.library != null) {
            String debug = this.library.getDebugString();
            Matcher m = LIBRARY_DEBUG_PATTERN.matcher(debug);
            if (m.find()) {
                int used = Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3));
                int max = Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(4));
                PhononClient.telemetry().updateOpenAlChannelStats(used, max);
            }
        }

        // 3. Snapshot currently active channels & nearest distances for the "Nearby & Active" GUI tab
        Minecraft client = Minecraft.getInstance();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Double> nearest = new HashMap<>();
        for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : this.instanceToChannel.entrySet()) {
            SoundInstance inst = entry.getKey();
            ChannelAccess.ChannelHandle handle = entry.getValue();
            if (inst == null || handle == null || handle.isStopped()) {
                continue;
            }
            String id = GlobMatcher.normalizeSoundId(inst.getIdentifier().toString());
            counts.merge(id, 1, Integer::sum);
            double d = computeDistanceToPlayer(client, inst);
            if (d >= 0.0) {
                nearest.merge(id, d, Math::min);
            }
        }
        PhononClient.telemetry().updateActivePlayingCounts(counts, nearest, System.currentTimeMillis());
    }

    @Unique
    private static boolean isPersistentOrLooping(SoundInstance instance) {
        return instance.isLooping()
                || instance.canStartSilent()
                || instance instanceof TickableSoundInstance
                || instance.getSource() == SoundSource.MUSIC;
    }

    @Unique
    private static double computeDistanceToPlayer(Minecraft client, SoundInstance instance) {
        if (client == null || client.player == null || instance.isRelative()
                || instance.getAttenuation() == SoundInstance.Attenuation.NONE) {
            return -1.0;
        }
        LocalPlayer p = client.player;
        double dx = instance.getX() - p.getX();
        double dy = instance.getY() - p.getEyeY();
        double dz = instance.getZ() - p.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
