package dev.kamionki.phonon.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kamionki.phonon.PhononClient;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Registers and polls Phonon's client keybinds:
 * - Open Phonon Mixer (Default: P)
 * - Toggle Panic Silence (Default: Unbound)
 * - Quick-Muffle Nearest / Last Sound (Default: Unbound)
 */
public final class PhononKeybinds {
    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("phonon", "general"));

    private static KeyMapping openMixerKey;
    private static KeyMapping panicSilenceKey;
    private static KeyMapping quickMuffleKey;

    private PhononKeybinds() {
    }

    public static void register() {
        openMixerKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.phonon.open_mixer",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_P,
                CATEGORY
        ));
        panicSilenceKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.phonon.panic_silence",
                InputConstants.Type.KEYSYM,
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
        quickMuffleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.phonon.quick_muffle",
                InputConstants.Type.KEYSYM,
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
    }

    public static void onClientTick(Minecraft client) {
        if (openMixerKey != null) {
            while (openMixerKey.consumeClick()) {
                if (!(client.screen instanceof PhononScreen)) {
                    client.setScreen(new PhononScreen(client.screen));
                }
            }
        }
        if (panicSilenceKey != null) {
            while (panicSilenceKey.consumeClick()) {
                PhononClient.togglePanicSilence(client);
            }
        }
        if (quickMuffleKey != null) {
            while (quickMuffleKey.consumeClick()) {
                PhononClient.quickMuffleLatestSound(client);
            }
        }
    }
}
