package dev.kamionki.phonon.ui.theme;

/**
 * Studio-mixer inspired Dark and Light theme tokens for Phonon's custom GuiGraphics screens.
 */
public record PhononTheme(
        boolean dark,
        int scrimBg,
        int panelBg,
        int headerBg,
        int rowBg,
        int rowAltBg,
        int rowHoverBg,
        int drawerBg,
        int border,
        int accent,
        int accentHover,
        int boostAmber,
        int dangerRed,
        int successGreen,
        int sliderTrack,
        int textPrimary,
        int textSecondary,
        int textMuted,
        int buttonBg,
        int buttonHoverBg
) {
    public static final PhononTheme DARK = new PhononTheme(
            true,
            0xB8080B11,
            0xF4121620,
            0xFF171C29,
            0xFF1B2231,
            0xFF181E2C,
            0xFF242D42,
            0xFF131824,
            0xFF2C364D,
            0xFF4DA3FF,
            0xFF70B6FF,
            0xFFFF9F43,
            0xFFFF5C6C,
            0xFF3DDC97,
            0xFF0E121B,
            0xFFF1F5F9,
            0xFF94A3B8,
            0xFF64748B,
            0xFF232B3E,
            0xFF2F3A53
    );

    public static final PhononTheme LIGHT = new PhononTheme(
            false,
            0x881E293B,
            0xF8F4F6FA,
            0xFFE7ECF4,
            0xFFFFFFFF,
            0xFFF8FAFC,
            0xFFE6EFFB,
            0xFFEEF2F8,
            0xFFCBD5E1,
            0xFF2563EB,
            0xFF1D4ED8,
            0xFFD97706,
            0xFFDC2626,
            0xFF059669,
            0xFFD6DEE9,
            0xFF0F172A,
            0xFF475569,
            0xFF64748B,
            0xFFE2E8F0,
            0xFFCBD5E1
    );

    public static PhononTheme of(boolean darkMode) {
        return darkMode ? DARK : LIGHT;
    }
}
