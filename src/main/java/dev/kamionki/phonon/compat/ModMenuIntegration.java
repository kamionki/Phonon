package dev.kamionki.phonon.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.kamionki.phonon.ui.PhononScreen;

/**
 * Optional soft-dependency integration for Mod Menu v17 on Minecraft 1.21.11.
 * Loaded by Fabric Loader only when Mod Menu is installed.
 */
public final class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return PhononScreen::new;
    }
}
