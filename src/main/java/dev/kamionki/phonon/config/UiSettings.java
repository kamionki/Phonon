package dev.kamionki.phonon.config;

public final class UiSettings {
    public enum AnchorAlertMode {
        ACTION_BAR,
        CHAT,
        OFF;

        public AnchorAlertMode next() {
            AnchorAlertMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    public static final class InventoryButtonSettings {
        public boolean enabled = true;
        /**
         * Offset relative to the inventory container's top-right corner (in pixels),
         * clamped dynamically to screen bounds so window resizes never clip it.
         */
        public int relX = 4;
        public int relY = 0;

        public InventoryButtonSettings() {
        }

        public InventoryButtonSettings(boolean enabled, int relX, int relY) {
            this.enabled = enabled;
            this.relX = relX;
            this.relY = relY;
        }
    }

    public boolean darkMode = true;
    public float defaultMuffleVolume = 0.0f;
    public boolean controlsOnLeft = true;
    public boolean hideMutedSubtitles = true;
    public boolean unfocusedAfkMute = false;
    public AnchorAlertMode anchorAlertMode = AnchorAlertMode.ACTION_BAR;
    public InventoryButtonSettings inventoryButton = new InventoryButtonSettings();

    public void sanitize() {
        defaultMuffleVolume = Math.max(0.0f, Math.min(1.0f, Float.isFinite(defaultMuffleVolume) ? defaultMuffleVolume : 0.0f));
        if (anchorAlertMode == null) {
            anchorAlertMode = AnchorAlertMode.ACTION_BAR;
        }
        if (inventoryButton == null) {
            inventoryButton = new InventoryButtonSettings();
        }
        inventoryButton.relX = Math.max(-2000, Math.min(2000, inventoryButton.relX));
        inventoryButton.relY = Math.max(-2000, Math.min(2000, inventoryButton.relY));
    }
}
