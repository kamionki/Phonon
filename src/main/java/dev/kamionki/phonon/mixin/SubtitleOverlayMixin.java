package dev.kamionki.phonon.mixin;

import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.engine.SoundDecision;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SubtitleOverlay.class)
public abstract class SubtitleOverlayMixin {

    @Inject(method = "onPlaySound", at = @At("HEAD"), cancellable = true)
    private void phonon$suppressMutedSubtitles(
            SoundInstance soundInstance,
            WeighedSoundEvents soundEvents,
            float range,
            CallbackInfo ci
    ) {
        if (soundInstance == null || !PhononClient.isInitialized()) {
            return;
        }
        if (!PhononClient.config().uiSettings.hideMutedSubtitles) {
            return;
        }
        SoundDecision decision = PhononClient.ruleEngine().evaluate(soundInstance.getIdentifier().toString());
        if (decision.isEffectivelyZeroVolume()) {
            ci.cancel();
        }
    }
}
