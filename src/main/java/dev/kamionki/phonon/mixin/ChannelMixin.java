package dev.kamionki.phonon.mixin;

import com.mojang.blaze3d.audio.Channel;
import dev.kamionki.phonon.engine.OpenAlBoostSupport;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Channel.class)
public abstract class ChannelMixin {

    @Shadow
    @Final
    private int source;

    @ModifyVariable(method = "setVolume", at = @At("HEAD"), argsOnly = true)
    private float phonon$unlockAndClampOpenAlGain(float volume) {
        return OpenAlBoostSupport.prepareSourceForGain(this.source, volume);
    }
}
