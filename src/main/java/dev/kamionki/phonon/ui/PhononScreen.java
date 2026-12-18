package dev.kamionki.phonon.ui;

import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.PresetCodec;
import dev.kamionki.phonon.config.ProfileData;
import dev.kamionki.phonon.config.ServerContextResolver;
import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.config.UiSettings;
import dev.kamionki.phonon.cue.VisualCueRule;
import dev.kamionki.phonon.engine.GlobMatcher;
import dev.kamionki.phonon.engine.SoundDecision;
import dev.kamionki.phonon.engine.SoundTelemetry;
import dev.kamionki.phonon.spatial.CoordinateAnchor;
import dev.kamionki.phonon.ui.theme.PhononTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Phonon's custom studio-inspired Sound Mixer GUI with zero external UI dependencies.
 */
public final class PhononScreen extends Screen {

    public enum Tab {
        NEARBY("Nearby"),
        RECENT("Recent"),
        ALL("All Sounds"),
        WILDCARDS("Wildcards"),
        ANCHORS("Anchors"),
        SETTINGS("AFK & Cues");

        public final String title;

        Tab(String title) {
            this.title = title;
        }
    }

    private static final String[] CATEGORIES = {
            "all", "blocks", "hostile", "players", "neutral", "ambient", "weather", "records", "music", "voice", "master"
    };
    private static final int[] COOLDOWN_PRESETS = {0, 100, 250, 500, 1000, 2000};
    private static final int[] POLYPHONY_PRESETS = {0, 1, 2, 3, 5, 8};
    private static final float[] MAX_PITCH_PRESETS = {2.0f, 1.25f, 1.0f, 0.85f, 0.7f};
    private static final float[] PITCH_SHIFT_PRESETS = {0.0f, -0.15f, -0.3f, 0.15f};
    private static final float[] MUFFLE_PRESETS = {0.0f, 0.05f, 0.10f, 0.15f, 0.25f};
    private static final String[] CUE_COLOR_PRESETS = {"#FF5555", "#FF9F43", "#B266FF", "#4DA3FF", "#3DDC97"};

    private record ClickZone(UiRect rect, boolean clippedToViewport, IntConsumer action) {
    }

    private record SliderBinding(UiRect rect, String key, boolean wildcard) {
    }

    private record DisplayRow(
            String key,
            boolean wildcard,
            String badgeText,
            boolean blockedFlag
    ) {
    }

    private final Screen parent;
    private Tab currentTab;
    private boolean editingGlobalProfile = false;
    private CoordinateAnchor editingAnchorScope = null;
    private CoordinateAnchor renamingAnchor = null;

    private int categoryIndex = 0;
    private boolean showBlacklisted = false;
    private String expandedDrawerKey = null;
    private double scrollOffset = 0.0;
    private int contentTotalHeight = 0;

    private boolean draggingScrollbar = false;
    private double scrollbarGrabOffsetY = 0.0;

    private List<DisplayRow> frozenLiveRows = null;
    private Tab frozenLiveTab = null;
    private boolean listOrderFrozen = false;

    private EditBox searchBox;
    private EditBox patternInputBox;
    private EditBox auxLabelInputBox;

    private final List<ClickZone> clickZones = new ArrayList<>();
    private final List<SliderBinding> sliderBindings = new ArrayList<>();
    private SliderBinding activeDraggedSlider = null;

    private String pendingTooltip = null;
    private String statusBannerText = null;
    private boolean statusBannerError = false;
    private long statusBannerExpiresMs = 0L;

    // Layout geometry updated on init/render
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int listTop;
    private int listBottom;

    public PhononScreen(Screen parent) {
        super(Component.translatable("phonon.screen.title"));
        this.parent = parent;
        boolean inWorld = Minecraft.getInstance().level != null;
        this.currentTab = inWorld ? Tab.NEARBY : Tab.ALL;
        this.editingGlobalProfile = (PhononClient.activeServerKey() == null);
    }

    @Override
    protected void init() {
        PhononClient.refreshSoundCatalog();

        this.panelW = Math.min(this.width - 16, 480);
        this.panelH = Math.min(this.height - 16, 330);
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = (this.height - this.panelH) / 2;
        this.listTop = this.panelY + 76;
        this.listBottom = this.panelY + this.panelH - 10;

        String prevSearch = searchBox != null ? searchBox.getValue() : "";
        String prevPattern = patternInputBox != null ? patternInputBox.getValue() : "";
        String prevAux = auxLabelInputBox != null ? auxLabelInputBox.getValue() : "";

        this.clearWidgets();

        this.searchBox = new EditBox(this.font, panelX + 8, panelY + 52, 186, 16, Component.literal("Search sounds..."));
        this.searchBox.setMaxLength(128);
        this.searchBox.setHint(Component.literal("Search sound ID or mod..."));
        this.searchBox.setValue(prevSearch);
        this.searchBox.setResponder(v -> {
            this.scrollOffset = 0.0;
            clearFrozenRows();
        });
        this.addRenderableWidget(this.searchBox);

        this.patternInputBox = new EditBox(this.font, panelX + 8, panelY + 52, 210, 16, Component.literal("Pattern"));
        this.patternInputBox.setMaxLength(128);
        this.patternInputBox.setValue(prevPattern);
        this.addRenderableWidget(this.patternInputBox);

        this.auxLabelInputBox = new EditBox(this.font, panelX + 222, panelY + 52, 110, 16, Component.literal("Label"));
        this.auxLabelInputBox.setMaxLength(48);
        this.auxLabelInputBox.setHint(Component.literal("Cue Label (e.g. TNT)"));
        this.auxLabelInputBox.setValue(prevAux);
        this.addRenderableWidget(this.auxLabelInputBox);

        syncEditBoxVisibility();
    }

    private void syncEditBoxVisibility() {
        if (searchBox == null || patternInputBox == null || auxLabelInputBox == null) {
            return;
        }
        boolean showSearch = (currentTab == Tab.NEARBY || currentTab == Tab.RECENT || currentTab == Tab.ALL);
        boolean showWildcardAdder = (currentTab == Tab.WILDCARDS);
        boolean showAnchorsInput = (currentTab == Tab.ANCHORS);
        boolean showSettingsAdder = (currentTab == Tab.SETTINGS);

        searchBox.setVisible(showSearch);
        searchBox.active = showSearch;

        patternInputBox.setVisible(showWildcardAdder || showAnchorsInput || showSettingsAdder);
        patternInputBox.active = showWildcardAdder || showAnchorsInput || showSettingsAdder;
        if (showWildcardAdder) {
            patternInputBox.setX(panelX + 8);
            patternInputBox.setY(panelY + 52);
            patternInputBox.setWidth(240);
            patternInputBox.setMaxLength(128);
            patternInputBox.setHint(Component.literal("e.g. minecraft:entity.zombie.* or custom:crate_*"));
        } else if (showAnchorsInput) {
            patternInputBox.setX(panelX + 8);
            patternInputBox.setY(panelY + 52);
            patternInputBox.setMaxLength(40);
            if (renamingAnchor != null) {
                patternInputBox.setWidth(210);
                patternInputBox.setHint(Component.literal("Enter new anchor name..."));
            } else {
                patternInputBox.setWidth(148);
                patternInputBox.setHint(Component.literal("New anchor name (optional)..."));
            }
        } else if (showSettingsAdder) {
            patternInputBox.setX(panelX + 8);
            patternInputBox.setY(panelY + 52);
            patternInputBox.setWidth(185);
            patternInputBox.setMaxLength(128);
            patternInputBox.setHint(Component.literal("Pattern (e.g. entity.tnt.primed)"));
        }

        auxLabelInputBox.setVisible(showSettingsAdder);
        auxLabelInputBox.active = showSettingsAdder;
        if (showSettingsAdder) {
            auxLabelInputBox.setX(panelX + 197);
            auxLabelInputBox.setY(panelY + 52);
            auxLabelInputBox.setWidth(104);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PhononConfig cfg = PhononClient.config();
        PhononTheme theme = PhononTheme.of(cfg.uiSettings.darkMode);

        this.clickZones.clear();
        this.sliderBindings.clear();
        this.pendingTooltip = null;

        // Backdrop scrim & outer mixer frame
        g.fill(0, 0, this.width, this.height, theme.scrimBg());
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, theme.panelBg());
        g.fill(panelX, panelY, panelX + panelW, panelY + 72, theme.headerBg());
        g.renderOutline(panelX, panelY, panelW, panelH, theme.border());
        g.hLine(panelX, panelX + panelW - 1, panelY + 72, theme.border());

        renderTopHeader(g, theme, mouseX, mouseY);
        renderTabsBar(g, theme, mouseX, mouseY);
        renderSubToolbar(g, theme, mouseX, mouseY);

        // Main clipped viewport
        int viewH = Math.max(10, listBottom - listTop);
        g.enableScissor(panelX + 2, listTop, panelX + panelW - 2, listBottom);

        if (currentTab == Tab.ANCHORS) {
            renderAnchorsTab(g, theme, mouseX, mouseY);
        } else if (currentTab == Tab.SETTINGS) {
            renderSettingsAndCuesTab(g, theme, mouseX, mouseY);
        } else {
            renderSoundRowsViewport(g, theme, mouseX, mouseY);
        }

        g.disableScissor();

        // Interactive click-and-drag scrollbar
        if (contentTotalHeight > viewH) {
            int trackX = panelX + panelW - 8;
            int trackW = 5;
            g.fill(trackX, listTop, trackX + trackW, listBottom, theme.sliderTrack());

            int thumbH = computeScrollbarThumbHeight(viewH);
            int thumbY = computeScrollbarThumbY(viewH, thumbH);
            boolean barHovered = draggingScrollbar || isInsideScrollbarHitbox(mouseX, mouseY);
            int thumbCol = barHovered ? theme.accentHover() : theme.accent();
            g.fill(trackX, thumbY, trackX + trackW, thumbY + thumbH, thumbCol);
            if (barHovered) {
                g.renderOutline(trackX, listTop, trackW, viewH, theme.border());
            }
        }

        // Status banner overlay if active
        long nowMs = System.currentTimeMillis();
        if (statusBannerText != null && nowMs < statusBannerExpiresMs) {
            int bw = Math.min(panelW - 24, font.width(statusBannerText) + 16);
            int bx = panelX + (panelW - bw) / 2;
            int by = panelY + panelH - 22;
            int borderCol = statusBannerError ? theme.dangerRed() : theme.successGreen();
            g.fill(bx, by, bx + bw, by + 16, theme.headerBg());
            g.renderOutline(bx, by, bw, 16, borderCol);
            g.drawCenteredString(font, statusBannerText, bx + bw / 2, by + 4, borderCol);
        }

        // Render EditBoxes on top of header surface
        super.render(g, mouseX, mouseY, partialTick);

        // Floating tooltip (e.g. Upload / Import Preset header icon)
        if (pendingTooltip != null) {
            int tw = font.width(pendingTooltip) + 10;
            int tx = Mth.clamp(mouseX - tw / 2, 4, this.width - tw - 4);
            int ty = Math.min(this.height - 18, mouseY + 14);
            g.fill(tx, ty, tx + tw, ty + 14, theme.panelBg());
            g.renderOutline(tx, ty, tw, 14, theme.accent());
            g.drawString(font, pendingTooltip, tx + 5, ty + 3, theme.textPrimary(), false);
        }
    }

    private void renderTopHeader(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        // Brand title
        g.drawString(font, "PHONON", panelX + 8, panelY + 7, theme.accent(), false);

        // Live OpenAL Channel Meter
        SoundTelemetry tel = PhononClient.telemetry();
        int usedCh = tel.activeOpenAlChannels();
        int maxCh = Math.max(1, tel.maxOpenAlChannels());
        int blockedPerSec = tel.getBlockedPerSecond(System.currentTimeMillis());

        String meterText = String.format("Channels: %d/%d | Blocked: %d/s", usedCh, maxCh, blockedPerSec);
        int meterX = panelX + 54;
        int meterW = font.width(meterText) + 10;
        g.fill(meterX, panelY + 4, meterX + meterW, panelY + 18, theme.sliderTrack());
        int barFill = Math.round(Mth.clamp((float) usedCh / (float) maxCh, 0.0f, 1.0f) * (meterW - 2));
        g.fill(meterX + 1, panelY + 16, meterX + 1 + barFill, panelY + 17, usedCh > (maxCh * 0.8) ? theme.dangerRed() : theme.successGreen());
        g.renderOutline(meterX, panelY + 4, meterW, 14, theme.border());
        g.drawString(font, meterText, meterX + 5, panelY + 7, theme.textSecondary(), false);

        // Right-aligned header controls: Close, Theme, Panic Mute, Upload/Import Icon, Profile Target
        int rx = panelX + panelW - 8;

        rx -= 18;
        registerZone(UiRect.drawButton(g, font, theme, rx, panelY + 4, 18, 14, "✕", mouseX, mouseY, false, 0),
                false, btn -> onClose());

        rx -= 42;
        String themeLabel = PhononClient.config().uiSettings.darkMode ? "Dark" : "Light";
        registerZone(UiRect.drawButton(g, font, theme, rx, panelY + 4, 38, 14, themeLabel, mouseX, mouseY, false, 0),
                false, btn -> {
                    PhononClient.config().uiSettings.darkMode = !PhononClient.config().uiSettings.darkMode;
                    PhononClient.onRuleOrSettingChanged();
                });

        rx -= 64;
        boolean panic = PhononClient.isPanicSilence();
        registerZone(UiRect.drawButton(
                        g, font, theme, rx, panelY + 4, 60, 14,
                        panic ? "PANIC ON" : "Panic Mute",
                        mouseX, mouseY, panic, panic ? theme.dangerRed() : 0),
                false, btn -> PhononClient.togglePanicSilence(this.minecraft));

        // Upload / Import Preset icon button directly to the left of Panic Mute
        rx -= 22;
        UiRect importRect = UiRect.drawUploadIconButton(g, theme, rx, panelY + 4, 18, 14, mouseX, mouseY);
        if (importRect.contains(mouseX, mouseY)) {
            this.pendingTooltip = "Import Preset from Clipboard (PHONON1:...)";
        }
        registerZone(importRect, false, btn -> importPresetFromClipboard());

        // Scope selector pill (Global vs Server vs Specific Anchor)
        String serverKey = PhononClient.activeServerKey();
        String scopeText;
        int scopeBorder = 0;
        if (editingAnchorScope != null) {
            scopeText = "Anchor: " + truncate(editingAnchorScope.name, 12) + " (✕)";
            scopeBorder = theme.successGreen();
        } else if (!editingGlobalProfile && serverKey != null) {
            scopeText = "Server: " + truncate(ServerContextResolver.displayLabel(serverKey), 13);
            scopeBorder = theme.accent();
        } else {
            scopeText = "Profile: Global";
        }
        int availW = rx - (meterX + meterW + 8);
        if (availW >= 54) {
            int sw = Math.min(availW, font.width(scopeText) + 10);
            int sx = rx - sw - 4;
            registerZone(UiRect.drawButton(g, font, theme, sx, panelY + 4, sw, 14, scopeText, mouseX, mouseY, false, scopeBorder),
                    false, btn -> {
                        if (editingAnchorScope != null) {
                            editingAnchorScope = null;
                            currentTab = Tab.ANCHORS;
                            syncEditBoxVisibility();
                        } else if (serverKey != null) {
                            editingGlobalProfile = !editingGlobalProfile;
                        } else {
                            showBanner("Join a server or world to edit a Per-Server profile.", false);
                        }
                    });
        }
    }

    private void renderTabsBar(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        Tab[] tabs = Tab.values();
        int gap = 3;
        int totalGap = gap * (tabs.length - 1);
        int tabW = (panelW - 16 - totalGap) / tabs.length;
        int tx = panelX + 8;
        int ty = panelY + 24;

        for (Tab tab : tabs) {
            boolean active = (this.currentTab == tab);
            UiRect rect = UiRect.drawButton(g, font, theme, tx, ty, tabW, 18, tab.title, mouseX, mouseY, active, 0);
            registerZone(rect, false, btn -> {
                if (this.currentTab != tab) {
                    this.renamingAnchor = null;
                    if (patternInputBox != null) {
                        patternInputBox.setValue("");
                    }
                }
                this.currentTab = tab;
                this.scrollOffset = 0.0;
                this.expandedDrawerKey = null;
                clearFrozenRows();
                syncEditBoxVisibility();
            });
            tx += tabW + gap;
        }
    }

    private void renderSubToolbar(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        int ty = panelY + 52;

        if (currentTab == Tab.NEARBY || currentTab == Tab.RECENT || currentTab == Tab.ALL) {
            int bx = panelX + 198;
            String catLabel = "Cat: " + CATEGORIES[categoryIndex].toUpperCase(Locale.ROOT);
            registerZone(UiRect.drawButton(g, font, theme, bx, ty, 88, 16, catLabel, mouseX, mouseY, categoryIndex != 0, 0),
                    false, btn -> {
                        if (btn == 1) {
                            categoryIndex = 0;
                        } else {
                            categoryIndex = (categoryIndex + 1) % CATEGORIES.length;
                        }
                        scrollOffset = 0.0;
                        clearFrozenRows();
                    });
            bx += 92;

            if (currentTab == Tab.ALL) {
                int hiddenCount = PhononClient.config().guiBlacklist.size();
                String blLabel = showBlacklisted ? "Showing Hidden (" + hiddenCount + ")" : "Hidden: " + hiddenCount;
                registerZone(UiRect.drawButton(g, font, theme, bx, ty, 108, 16, blLabel, mouseX, mouseY, showBlacklisted, 0),
                        false, btn -> {
                            showBlacklisted = !showBlacklisted;
                            scrollOffset = 0.0;
                        });
            } else {
                boolean insideAnchor = PhononClient.anchorManager().isInsideAnyAnchor();
                String anchorInfo = insideAnchor
                        ? "In Anchor: " + PhononClient.anchorManager().activeAnchors().get(0).name
                        : "Outside Anchors";
                g.drawString(font, anchorInfo, bx + 4, ty + 4,
                        insideAnchor ? theme.successGreen() : theme.textMuted(), false);
                if (listOrderFrozen) {
                    String frozenLabel = "⏸ Frozen";
                    int fw = font.width(frozenLabel);
                    g.drawString(font, frozenLabel, panelX + panelW - fw - 10, ty + 4, theme.boostAmber(), false);
                }
            }
        } else if (currentTab == Tab.WILDCARDS) {
            int bx = panelX + 252;
            registerZone(UiRect.drawButton(g, font, theme, bx, ty, 84, 16, "+ Add Pattern", mouseX, mouseY, true, 0),
                    false, btn -> addWildcardFromInput());

            if (editingAnchorScope != null) {
                registerZone(UiRect.drawButton(g, font, theme, bx + 88, ty, 110, 16, "← Back to Anchors", mouseX, mouseY, false, theme.successGreen()),
                        false, btn -> {
                            editingAnchorScope = null;
                            currentTab = Tab.ANCHORS;
                            syncEditBoxVisibility();
                        });
            }
        } else if (currentTab == Tab.ANCHORS) {
            if (renamingAnchor != null) {
                int bx = panelX + 222;
                registerZone(UiRect.drawButton(g, font, theme, bx, ty, 72, 16, "Save Name", mouseX, mouseY, true, 0),
                        false, btn -> commitAnchorRename());
                registerZone(UiRect.drawButton(g, font, theme, bx + 76, ty, 58, 16, "Cancel", mouseX, mouseY, false, 0),
                        false, btn -> cancelAnchorRename());
            } else {
                int bx = panelX + 160;
                registerZone(UiRect.drawButton(g, font, theme, bx, ty, 128, 16, "+ Anchor at My Position", mouseX, mouseY, true, 0),
                        false, btn -> createAnchorAtPlayer());
                bx += 132;

                registerZone(UiRect.drawButton(g, font, theme, bx, ty, 118, 16, "Copy Server Preset", mouseX, mouseY, false, 0),
                        false, btn -> copyServerBundleToClipboard());
            }
        } else if (currentTab == Tab.SETTINGS) {
            int bx = panelX + 305;
            registerZone(UiRect.drawButton(g, font, theme, bx, ty, 78, 16, "+ Passthrough", mouseX, mouseY, false, 0),
                    false, btn -> addRaidPassthroughFromInput());
            registerZone(UiRect.drawButton(g, font, theme, bx + 82, ty, 82, 16, "+ Visual Cue", mouseX, mouseY, true, 0),
                    false, btn -> addVisualCueFromInput());
        }
    }

    private void renderSoundRowsViewport(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        List<DisplayRow> freshRows = buildRowsForActiveSoundTab();
        List<DisplayRow> rows;
        if (shouldFreezeLiveRows(mouseX, mouseY)) {
            if (frozenLiveRows == null || frozenLiveTab != currentTab) {
                if (!freshRows.isEmpty()) {
                    frozenLiveRows = List.copyOf(freshRows);
                    frozenLiveTab = currentTab;
                }
            }
            rows = (frozenLiveRows != null) ? frozenLiveRows : freshRows;
            listOrderFrozen = (frozenLiveRows != null && !frozenLiveRows.isEmpty());
        } else {
            clearFrozenRows();
            rows = freshRows;
        }
        int viewH = Math.max(10, listBottom - listTop);

        if (rows.isEmpty()) {
            contentTotalHeight = viewH;
            String emptyHint = switch (currentTab) {
                case NEARBY -> "No active or nearby sounds right now. Move around or check 'Recent' / 'All Sounds'.";
                case RECENT -> "No sounds played in the last 15 seconds.";
                case WILDCARDS -> "No wildcard or custom rules yet. Enter a glob like 'entity.zombie.*' above!";
                default -> "No sounds matched your search / category filter.";
            };
            g.drawCenteredString(font, emptyHint, panelX + panelW / 2, listTop + 34, theme.textMuted());
            return;
        }

        int rowH = 22;
        int drawerH = 38;
        int gap = 2;

        int totalH = 4;
        for (DisplayRow r : rows) {
            totalH += rowH + gap;
            if (r.key.equals(expandedDrawerKey)) {
                totalH += drawerH + gap;
            }
        }
        this.contentTotalHeight = totalH;
        clampScroll(viewH);

        Map<String, SoundRule> exactMap = activeExactRulesMap();
        Map<String, SoundRule> wildcardMap = activeWildcardRulesMap();
        UiSettings ui = PhononClient.config().uiSettings;
        boolean leftControls = ui.controlsOnLeft;

        int curY = listTop + 2 - (int) Math.round(scrollOffset);
        int rowX = panelX + 8;
        int rowW = panelW - 22;

        for (int idx = 0; idx < rows.size(); idx++) {
            DisplayRow row = rows.get(idx);
            boolean drawerOpen = row.key.equals(expandedDrawerKey);
            int itemSpan = rowH + (drawerOpen ? (drawerH + gap) : 0);

            if (curY + itemSpan >= listTop && curY <= listBottom) {
                SoundRule explicitRule = row.wildcard ? wildcardMap.get(row.key) : exactMap.get(row.key);
                SoundDecision liveDecision = row.wildcard ? null : PhononClient.ruleEngine().evaluate(row.key);
                float displayVol = explicitRule != null
                        ? explicitRule.volume()
                        : (liveDecision != null ? liveDecision.effectiveVolume() : 1.0f);

                boolean hovered = mouseX >= rowX && mouseX < (rowX + rowW)
                        && mouseY >= curY && mouseY < (curY + rowH)
                        && mouseY >= listTop && mouseY <= listBottom;

                int bg = hovered ? theme.rowHoverBg() : ((idx % 2 == 0) ? theme.rowBg() : theme.rowAltBg());
                g.fill(rowX, curY, rowX + rowW, curY + rowH, bg);
                if (explicitRule != null) {
                    g.fill(rowX, curY, rowX + 2, curY + rowH, displayVol <= 0.001f ? theme.dangerRed() : theme.accent());
                }

                int muteX;
                int prevX;
                int labelX;
                int gearX = rowX + rowW - 20;
                int sliderW = 104;
                int sliderX;

                if (leftControls) {
                    muteX = rowX + 4;
                    prevX = rowX + 24;
                    labelX = rowX + (row.wildcard ? 26 : 44);
                    sliderX = gearX - sliderW - 4;
                } else {
                    labelX = rowX + 6;
                    muteX = gearX - (row.wildcard ? 22 : 42);
                    prevX = gearX - 20;
                    sliderX = muteX - sliderW - 4;
                }

                // 1-Click Mute / Muffle button
                boolean isMuffled = displayVol <= (ui.defaultMuffleVolume + 0.005f);
                UiRect muteRect = UiRect.drawButton(
                        g, font, theme, muteX, curY + 3, 18, 16,
                        isMuffled ? "M" : "🔊",
                        mouseX, mouseY, false, isMuffled ? theme.dangerRed() : 0
                );
                registerZone(muteRect, true, btn -> toggleOneClickMuffle(row.key, row.wildcard));

                // Preview (▶) button for exact sounds
                if (!row.wildcard) {
                    UiRect prevRect = UiRect.drawButton(g, font, theme, prevX, curY + 3, 18, 16, "▶", mouseX, mouseY, false, 0);
                    registerZone(prevRect, true, btn -> PhononClient.previewSound(row.key));
                }

                // Sound ID & badges
                int maxTextW = Math.max(40, sliderX - labelX - 6);
                renderSoundIdentifierAndBadges(g, theme, row, explicitRule, labelX, curY + 7, maxTextW);

                // 0% - 200% Studio Volume Slider
                boolean draggingThis = activeDraggedSlider != null
                        && activeDraggedSlider.key.equals(row.key)
                        && activeDraggedSlider.wildcard == row.wildcard;
                UiRect sRect = UiRect.drawVolumeSlider(
                        g, font, theme, sliderX, curY + 4, sliderW, 14,
                        displayVol, mouseX, mouseY, draggingThis
                );
                sliderBindings.add(new SliderBinding(sRect, row.key, row.wildcard));

                // Gear (⚙) drawer button
                UiRect gearRect = UiRect.drawButton(
                        g, font, theme, gearX, curY + 3, 16, 16,
                        "⚙", mouseX, mouseY, drawerOpen, 0
                );
                registerZone(gearRect, true, btn ->
                        expandedDrawerKey = drawerOpen ? null : row.key
                );

                if (drawerOpen) {
                    int dy = curY + rowH + gap;
                    renderInlineRuleDrawer(g, theme, row, explicitRule != null ? explicitRule : SoundRule.DEFAULT, rowX, dy, rowW, drawerH, mouseX, mouseY);
                }
            }

            curY += rowH + gap;
            if (drawerOpen) {
                curY += drawerH + gap;
            }
        }
    }

    private void renderSoundIdentifierAndBadges(
            GuiGraphics g,
            PhononTheme theme,
            DisplayRow row,
            SoundRule explicitRule,
            int x,
            int y,
            int maxWidth
    ) {
        String id = row.key;
        int colon = id.indexOf(':');
        String ns = colon >= 0 ? id.substring(0, colon + 1) : "";
        String path = colon >= 0 ? id.substring(colon + 1) : id;

        String suffix = "";
        if (row.badgeText != null && !row.badgeText.isEmpty()) {
            suffix = "  " + row.badgeText;
        }
        if (explicitRule != null) {
            if (explicitRule.cooldownMs() > 0 || explicitRule.maxConcurrent() > 0) {
                suffix += " [THROTTLED]";
            }
            if (explicitRule.onlyInAnyAnchor()) {
                suffix += " [ANCHOR]";
            }
        }

        int nsW = font.width(ns);
        int availForPath = Math.max(20, maxWidth - nsW - font.width(suffix));
        String clippedPath = font.plainSubstrByWidth(path, availForPath);
        if (clippedPath.length() < path.length() && clippedPath.length() > 2) {
            clippedPath = clippedPath.substring(0, clippedPath.length() - 1) + "…";
        }

        g.drawString(font, ns, x, y, theme.textMuted(), false);
        g.drawString(font, clippedPath, x + nsW, y, row.wildcard ? theme.boostAmber() : theme.textPrimary(), false);
        if (!suffix.isEmpty()) {
            int sx = x + nsW + font.width(clippedPath);
            if (sx + font.width(suffix) <= x + maxWidth + 4) {
                g.drawString(font, suffix, sx, y, row.blockedFlag ? theme.dangerRed() : theme.accent(), false);
            }
        }
    }

    private void renderInlineRuleDrawer(
            GuiGraphics g,
            PhononTheme theme,
            DisplayRow row,
            SoundRule rule,
            int x,
            int y,
            int w,
            int h,
            int mouseX,
            int mouseY
    ) {
        g.fill(x + 4, y, x + w, y + h, theme.drawerBg());
        g.renderOutline(x + 4, y, w - 4, h, theme.border());

        int bx = x + 8;
        int r1Y = y + 3;
        int r2Y = y + 20;

        String cdText = rule.cooldownMs() == 0 ? "Rate: Off" : ("Rate: " + rule.cooldownMs() + "ms");
        registerZone(UiRect.drawButton(g, font, theme, bx, r1Y, 82, 14, cdText, mouseX, mouseY, rule.cooldownMs() > 0, 0),
                true, btn -> updateRule(row.key, row.wildcard, r -> r.withCooldownMs(cycleInt(COOLDOWN_PRESETS, r.cooldownMs(), btn == 1))));
        bx += 86;

        String polyText = rule.maxConcurrent() == 0 ? "Overlap: ∞" : ("Max Overlap: " + rule.maxConcurrent());
        registerZone(UiRect.drawButton(g, font, theme, bx, r1Y, 92, 14, polyText, mouseX, mouseY, rule.maxConcurrent() > 0, 0),
                true, btn -> updateRule(row.key, row.wildcard, r -> r.withMaxConcurrent(cycleInt(POLYPHONY_PRESETS, r.maxConcurrent(), btn == 1))));
        bx += 96;

        String maxPText = rule.maxPitch() >= 1.99f ? "Pitch Cap: Off" : String.format("Max Pitch: %.2fx", rule.maxPitch());
        registerZone(UiRect.drawButton(g, font, theme, bx, r1Y, 96, 14, maxPText, mouseX, mouseY, rule.maxPitch() < 1.99f, 0),
                true, btn -> updateRule(row.key, row.wildcard, r -> {
                    float nextMax = cycleFloat(MAX_PITCH_PRESETS, r.maxPitch(), btn == 1);
                    return r.withPitchBounds(r.minPitch(), nextMax, r.pitchShift());
                }));
        bx += 100;

        String shiftText = Math.abs(rule.pitchShift()) < 0.01f ? "Shift: 0" : String.format("Shift: %+.2f", rule.pitchShift());
        registerZone(UiRect.drawButton(g, font, theme, bx, r1Y, 78, 14, shiftText, mouseX, mouseY, Math.abs(rule.pitchShift()) >= 0.01f, 0),
                true, btn -> updateRule(row.key, row.wildcard, r -> {
                    float nextShift = cycleFloat(PITCH_SHIFT_PRESETS, r.pitchShift(), btn == 1);
                    return r.withPitchBounds(r.minPitch(), r.maxPitch(), nextShift);
                }));

        int bx2 = x + 8;
        if (editingAnchorScope == null) {
            String ancText = rule.onlyInAnyAnchor() ? "In Anchors Only: YES" : "In Anchors Only: NO";
            registerZone(UiRect.drawButton(g, font, theme, bx2, r2Y, 118, 14, ancText, mouseX, mouseY, rule.onlyInAnyAnchor(), 0),
                    true, btn -> updateRule(row.key, row.wildcard, r -> r.withOnlyInAnyAnchor(!r.onlyInAnyAnchor())));
            bx2 += 122;
        }

        if (!row.wildcard) {
            String familyGlob = deriveFamilyWildcard(row.key);
            if (familyGlob != null) {
                String grpText = "Group: " + truncate(familyGlob, 18);
                registerZone(UiRect.drawButton(g, font, theme, bx2, r2Y, 128, 14, grpText, mouseX, mouseY, false, 0),
                        true, btn -> {
                            activeWildcardRulesMap().put(familyGlob, SoundRule.ofVolume(PhononClient.config().uiSettings.defaultMuffleVolume));
                            PhononClient.onRuleOrSettingChanged();
                            showBanner("Created wildcard rule: " + familyGlob, false);
                        });
                bx2 += 132;
            }

            boolean blacklisted = PhononClient.config().guiBlacklist.contains(row.key);
            registerZone(UiRect.drawButton(g, font, theme, bx2, r2Y, 68, 14, blacklisted ? "Unhide" : "Blacklist", mouseX, mouseY, blacklisted, 0),
                    true, btn -> {
                        if (blacklisted) {
                            PhononClient.config().guiBlacklist.remove(row.key);
                        } else {
                            PhononClient.config().guiBlacklist.add(row.key);
                            expandedDrawerKey = null;
                        }
                        PhononClient.onRuleOrSettingChanged();
                    });
        }

        registerZone(UiRect.drawButton(g, font, theme, x + w - 58, r2Y, 52, 14, row.wildcard ? "Delete" : "Reset", mouseX, mouseY, false, theme.dangerRed()),
                true, btn -> {
                    if (row.wildcard) {
                        activeWildcardRulesMap().remove(row.key);
                        expandedDrawerKey = null;
                    } else {
                        activeExactRulesMap().remove(row.key);
                    }
                    PhononClient.onRuleOrSettingChanged();
                });
    }

    private void renderAnchorsTab(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        int viewH = Math.max(10, listBottom - listTop);
        String serverKey = PhononClient.activeServerKey();

        if (serverKey == null) {
            contentTotalHeight = viewH;
            g.drawCenteredString(font, "Join a server or singleplayer world to manage spatial Coordinate Anchors.", panelX + panelW / 2, listTop + 34, theme.textMuted());
            return;
        }

        ProfileData serverProfile = PhononClient.config().getOrCreateServerProfile(serverKey);
        List<CoordinateAnchor> anchors = serverProfile.anchors;

        if (anchors.isEmpty()) {
            contentTotalHeight = viewH;
            g.drawCenteredString(font, "No Coordinate Anchors on '" + serverKey + "' yet.", panelX + panelW / 2, listTop + 28, theme.textSecondary());
            g.drawCenteredString(font, "Click '+ Anchor at My Position' above, or click the Upload icon (↑) to import a preset.", panelX + panelW / 2, listTop + 42, theme.textMuted());
            return;
        }

        int cardH = 44;
        int gap = 4;
        this.contentTotalHeight = anchors.size() * (cardH + gap) + 8;
        clampScroll(viewH);

        int curY = listTop + 4 - (int) Math.round(scrollOffset);
        int cardX = panelX + 8;
        int cardW = panelW - 22;

        List<CoordinateAnchor> activeNow = PhononClient.anchorManager().activeAnchors();

        for (int i = 0; i < anchors.size(); i++) {
            CoordinateAnchor anchor = anchors.get(i);
            if (curY + cardH >= listTop && curY <= listBottom) {
                boolean playerInside = activeNow.stream().anyMatch(a -> a.id.equals(anchor.id));
                boolean isRenamingThis = (renamingAnchor == anchor);

                g.fill(cardX, curY, cardX + cardW, curY + cardH, theme.rowBg());
                int outlineColor = isRenamingThis
                        ? theme.accent()
                        : (playerInside ? theme.successGreen() : theme.border());
                g.renderOutline(cardX, curY, cardW, cardH, outlineColor);

                String title = anchor.name + (playerInside ? "  [ACTIVE]" : "") + (isRenamingThis ? "  (Renaming...)" : "");
                g.drawString(font, title, cardX + 6, curY + 5, playerInside ? theme.successGreen() : theme.textPrimary(), false);

                String coords = String.format("(%d, %d, %d) • %s", anchor.x, anchor.y, anchor.z, anchor.dimension);
                g.drawString(font, coords, cardX + 6, curY + 16, theme.textMuted(), false);

                // Top-right: Rename, Copy Code, Delete
                registerZone(UiRect.drawButton(g, font, theme, cardX + cardW - 140, curY + 4, 50, 14, "Rename", mouseX, mouseY, isRenamingThis, 0),
                        true, btn -> beginAnchorRename(anchor));

                registerZone(UiRect.drawButton(g, font, theme, cardX + cardW - 86, curY + 4, 62, 14, "Copy Code", mouseX, mouseY, false, 0),
                        true, btn -> {
                            String code = PresetCodec.encodeAnchor(anchor);
                            Minecraft.getInstance().keyboardHandler.setClipboard(code);
                            showBanner("Copied Anchor PHONON1 preset code to clipboard!", false);
                        });

                registerZone(UiRect.drawButton(g, font, theme, cardX + cardW - 20, curY + 4, 16, 14, "✕", mouseX, mouseY, false, theme.dangerRed()),
                        true, btn -> {
                            anchors.remove(anchor);
                            if (editingAnchorScope == anchor) {
                                editingAnchorScope = null;
                            }
                            if (renamingAnchor == anchor) {
                                cancelAnchorRename();
                            }
                            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
                            PhononClient.onRuleOrSettingChanged();
                        });

                // Bottom row controls: ON/OFF, Radius -, Radius +, Sphere/Column, 3D Wireframe, Edit Rules
                int bx = cardX + 6;
                int by = curY + 27;

                registerZone(UiRect.drawButton(g, font, theme, bx, by, 40, 14, anchor.enabled ? "ON" : "OFF", mouseX, mouseY, anchor.enabled, 0),
                        true, btn -> {
                            anchor.enabled = !anchor.enabled;
                            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
                            PhononClient.onRuleOrSettingChanged();
                        });
                bx += 44;

                registerZone(UiRect.drawButton(g, font, theme, bx, by, 18, 14, "-", mouseX, mouseY, false, 0),
                        true, btn -> {
                            int step = (btn == 1) ? 1 : 8;
                            anchor.radius = Math.max(2, anchor.radius - step);
                            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
                            PhononClient.onRuleOrSettingChanged();
                        });
                bx += 20;

                String radLabel = "R:" + anchor.radius + "m";
                g.drawString(font, radLabel, bx + 2, by + 3, theme.textPrimary(), false);
                bx += font.width(radLabel) + 6;

                registerZone(UiRect.drawButton(g, font, theme, bx, by, 18, 14, "+", mouseX, mouseY, false, 0),
                        true, btn -> {
                            int step = (btn == 1) ? 1 : 8;
                            anchor.radius = Math.min(512, anchor.radius + step);
                            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
                            PhononClient.onRuleOrSettingChanged();
                        });
                bx += 22;

                String shapeLabel = anchor.fullVerticalColumn ? "Full-Y Col" : "3D Sphere";
                registerZone(UiRect.drawButton(g, font, theme, bx, by, 68, 14, shapeLabel, mouseX, mouseY, anchor.fullVerticalColumn, 0),
                        true, btn -> {
                            anchor.fullVerticalColumn = !anchor.fullVerticalColumn;
                            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
                            PhononClient.onRuleOrSettingChanged();
                        });
                bx += 72;

                registerZone(UiRect.drawButton(g, font, theme, bx, by, 76, 14, anchor.previewWireframe ? "3D Preview: ON" : "3D Preview", mouseX, mouseY, anchor.previewWireframe, 0),
                        true, btn -> {
                            anchor.previewWireframe = !anchor.previewWireframe;
                            PhononClient.onRuleOrSettingChanged();
                        });
                bx += 80;

                int ruleCount = anchor.sounds.size() + anchor.wildcards.size();
                registerZone(UiRect.drawButton(g, font, theme, bx, by, Math.max(74, cardX + cardW - bx - 4), 14, "Edit Rules (" + ruleCount + ")", mouseX, mouseY, false, theme.successGreen()),
                        true, btn -> {
                            renamingAnchor = null;
                            editingAnchorScope = anchor;
                            currentTab = Tab.NEARBY;
                            scrollOffset = 0.0;
                            syncEditBoxVisibility();
                            showBanner("Now editing sound rules for Anchor '" + anchor.name + "'", false);
                        });
            }
            curY += cardH + gap;
        }
    }

    private void renderSettingsAndCuesTab(GuiGraphics g, PhononTheme theme, int mouseX, int mouseY) {
        PhononConfig cfg = PhononClient.config();
        UiSettings ui = cfg.uiSettings;
        int viewH = Math.max(10, listBottom - listTop);

        int x = panelX + 8;
        int w = panelW - 22;
        int curY = listTop + 4 - (int) Math.round(scrollOffset);
        int startY = curY;

        g.drawString(font, "UI & Mixer Ergonomics", x + 2, curY, theme.accent(), false);
        curY += 12;

        int halfW = (w - 4) / 2;

        String mufflePct = "1-Click Muffle Target: " + Math.round(ui.defaultMuffleVolume * 100.0f) + "%";
        registerZone(UiRect.drawButton(g, font, theme, x, curY, halfW, 16, mufflePct, mouseX, mouseY, false, 0),
                true, btn -> {
                    ui.defaultMuffleVolume = cycleFloat(MUFFLE_PRESETS, ui.defaultMuffleVolume, btn == 1);
                    PhononClient.onRuleOrSettingChanged();
                });

        String sideText = "Mute/Preview Side: " + (ui.controlsOnLeft ? "Left" : "Right");
        registerZone(UiRect.drawButton(g, font, theme, x + halfW + 4, curY, halfW, 16, sideText, mouseX, mouseY, false, 0),
                true, btn -> {
                    ui.controlsOnLeft = !ui.controlsOnLeft;
                    PhononClient.onRuleOrSettingChanged();
                });
        curY += 19;

        String subText = "Subtitle Sync (Hide 0%): " + (ui.hideMutedSubtitles ? "ON" : "OFF");
        registerZone(UiRect.drawButton(g, font, theme, x, curY, halfW, 16, subText, mouseX, mouseY, ui.hideMutedSubtitles, 0),
                true, btn -> {
                    ui.hideMutedSubtitles = !ui.hideMutedSubtitles;
                    PhononClient.onRuleOrSettingChanged();
                });

        String invText = "Inventory Button: " + (ui.inventoryButton.enabled ? "ON (Right-Drag)" : "Hidden");
        registerZone(UiRect.drawButton(g, font, theme, x + halfW + 4, curY, halfW, 16, invText, mouseX, mouseY, ui.inventoryButton.enabled, 0),
                true, btn -> {
                    ui.inventoryButton.enabled = !ui.inventoryButton.enabled;
                    PhononClient.onRuleOrSettingChanged();
                });
        curY += 19;

        String alertText = "Anchor Enter/Leave Alert: " + ui.anchorAlertMode.name();
        registerZone(UiRect.drawButton(g, font, theme, x, curY, halfW, 16, alertText, mouseX, mouseY, ui.anchorAlertMode != UiSettings.AnchorAlertMode.OFF, 0),
                true, btn -> {
                    ui.anchorAlertMode = ui.anchorAlertMode.next();
                    PhononClient.onRuleOrSettingChanged();
                });

        String afkText = "Unfocused AFK Mute: " + (ui.unfocusedAfkMute ? "ON (0% Alt-Tab)" : "OFF");
        registerZone(UiRect.drawButton(g, font, theme, x + halfW + 4, curY, halfW, 16, afkText, mouseX, mouseY, ui.unfocusedAfkMute, 0),
                true, btn -> {
                    ui.unfocusedAfkMute = !ui.unfocusedAfkMute;
                    PhononClient.onRuleOrSettingChanged();
                });
        curY += 24;

        g.drawString(font, "Visual Cue Highlights (audible Range)", x + 2, curY, theme.accent(), false);
        curY += 12;

        for (int i = 0; i < cfg.visualCues.size(); i++) {
            VisualCueRule cue = cfg.visualCues.get(i);
            if (curY + 18 >= listTop && curY <= listBottom) {
                g.fill(x, curY, x + w, curY + 18, theme.rowBg());
                g.fill(x, curY, x + 3, curY + 18, 0xFF000000 | cue.rgbColor());

                String desc = cue.label + "  (" + truncate(cue.pattern, 26) + ")";
                g.drawString(font, desc, x + 8, curY + 5, theme.textPrimary(), false);

                int rx = x + w - 20;
                registerZone(UiRect.drawButton(g, font, theme, rx, curY + 2, 16, 14, "✕", mouseX, mouseY, false, theme.dangerRed()),
                        true, btn -> {
                            cfg.visualCues.remove(cue);
                            PhononClient.onRuleOrSettingChanged();
                        });
                rx -= 48;
                registerZone(UiRect.drawButton(g, font, theme, rx, curY + 2, 44, 14, "Color", mouseX, mouseY, false, 0xFF000000 | cue.rgbColor()),
                        true, btn -> {
                            cue.color = cycleString(CUE_COLOR_PRESETS, cue.color);
                            PhononClient.onRuleOrSettingChanged();
                        });
                rx -= 54;
                registerZone(UiRect.drawButton(g, font, theme, rx, curY + 2, 50, 14, cue.chatPing ? "Chat: ON" : "Chat: OFF", mouseX, mouseY, cue.chatPing, 0),
                        true, btn -> {
                            cue.chatPing = !cue.chatPing;
                            PhononClient.onRuleOrSettingChanged();
                        });
                rx -= 54;
                registerZone(UiRect.drawButton(g, font, theme, rx, curY + 2, 50, 14, cue.hudIndicator ? "HUD: ON" : "HUD: OFF", mouseX, mouseY, cue.hudIndicator, 0),
                        true, btn -> {
                            cue.hudIndicator = !cue.hudIndicator;
                            PhononClient.onRuleOrSettingChanged();
                        });
            }
            curY += 20;
        }
        curY += 6;

        g.drawString(font, "AFK Passthrough Whitelist (full volume when unfocused)", x + 2, curY, theme.accent(), false);
        curY += 12;

        for (int i = 0; i < cfg.raidPassthrough.size(); i++) {
            String pat = cfg.raidPassthrough.get(i);
            if (curY + 16 >= listTop && curY <= listBottom) {
                g.fill(x, curY, x + w, curY + 16, (i % 2 == 0) ? theme.rowBg() : theme.rowAltBg());
                g.drawString(font, pat, x + 6, curY + 4, theme.textPrimary(), false);
                registerZone(UiRect.drawButton(g, font, theme, x + w - 20, curY + 1, 16, 14, "✕", mouseX, mouseY, false, theme.dangerRed()),
                        true, btn -> {
                            cfg.raidPassthrough.remove(pat);
                            PhononClient.onRuleOrSettingChanged();
                        });
            }
            curY += 18;
        }

        this.contentTotalHeight = (curY - startY) + 10;
        clampScroll(viewH);
    }

    private List<DisplayRow> buildRowsForActiveSoundTab() {
        List<DisplayRow> out = new ArrayList<>();
        String query = (searchBox != null && searchBox.isVisible())
                ? searchBox.getValue().trim().toLowerCase(Locale.ROOT)
                : "";
        String catFilter = CATEGORIES[categoryIndex];
        long nowMs = System.currentTimeMillis();
        PhononConfig cfg = PhononClient.config();

        if (currentTab == Tab.NEARBY) {
            for (SoundTelemetry.SoundActivitySnapshot s : PhononClient.telemetry().getNearbyAndActive(nowMs, 64.0)) {
                if (!matchesQueryAndCategory(s.soundId(), s.category(), query, catFilter)) continue;
                String distPart = s.nearestDistanceBlocks() >= 0 ? String.format("~%.0fm", s.nearestDistanceBlocks()) : "UI/Local";
                int count = Math.max(1, s.activePlayingCount() > 0 ? s.activePlayingCount() : s.hitCount());
                out.add(new DisplayRow(s.soundId(), false, count + "x • " + distPart, s.lastWasBlocked()));
            }
        } else if (currentTab == Tab.RECENT) {
            for (SoundTelemetry.SoundActivitySnapshot s : PhononClient.telemetry().getRecentFeed(nowMs)) {
                if (!matchesQueryAndCategory(s.soundId(), s.category(), query, catFilter)) continue;
                double ageSec = Math.max(0.0, (nowMs - s.lastSeenMs()) / 1000.0);
                String badge = String.format("%.1fs ago • %dx", ageSec, s.hitCount());
                out.add(new DisplayRow(s.soundId(), false, badge, s.lastWasBlocked()));
            }
        } else if (currentTab == Tab.ALL) {
            for (String id : PhononClient.telemetry().getAllDiscoveredSounds()) {
                boolean isHidden = cfg.guiBlacklist.contains(id);
                if (isHidden && !showBlacklisted) continue;
                String cat = PhononClient.telemetry().getKnownCategory(id);
                if (!matchesQueryAndCategory(id, cat, query, catFilter)) continue;
                out.add(new DisplayRow(id, false, isHidden ? "[HIDDEN]" : "", false));
            }
        } else if (currentTab == Tab.WILDCARDS) {
            for (String pat : activeWildcardRulesMap().keySet()) {
                out.add(new DisplayRow(pat, true, "[WILDCARD]", false));
            }
            for (String id : activeExactRulesMap().keySet()) {
                out.add(new DisplayRow(id, false, "[RULE]", false));
            }
        }
        return out;
    }

    private static boolean matchesQueryAndCategory(String soundId, String soundCategory, String query, String catFilter) {
        if (!"all".equals(catFilter) && !catFilter.equalsIgnoreCase(soundCategory)) {
            return false;
        }
        return query.isEmpty() || soundId.contains(query);
    }

    private Map<String, SoundRule> activeExactRulesMap() {
        if (editingAnchorScope != null) {
            return editingAnchorScope.sounds;
        }
        String serverKey = PhononClient.activeServerKey();
        if (!editingGlobalProfile && serverKey != null) {
            return PhononClient.config().getOrCreateServerProfile(serverKey).sounds;
        }
        return PhononClient.config().global.sounds;
    }

    private Map<String, SoundRule> activeWildcardRulesMap() {
        if (editingAnchorScope != null) {
            return editingAnchorScope.wildcards;
        }
        String serverKey = PhononClient.activeServerKey();
        if (!editingGlobalProfile && serverKey != null) {
            return PhononClient.config().getOrCreateServerProfile(serverKey).wildcards;
        }
        return PhononClient.config().global.wildcards;
    }

    private void toggleOneClickMuffle(String key, boolean wildcard) {
        Map<String, SoundRule> target = wildcard ? activeWildcardRulesMap() : activeExactRulesMap();
        float muffleVol = PhononClient.config().uiSettings.defaultMuffleVolume;
        SoundRule existing = target.get(key);
        float currentVol = existing != null ? existing.volume() : 1.0f;

        if (currentVol <= (muffleVol + 0.005f)) {
            if (existing != null && !existing.isVolumeOnly()) {
                target.put(key, existing.withVolume(1.0f));
            } else if (wildcard) {
                target.put(key, SoundRule.ofVolume(1.0f));
            } else {
                target.remove(key);
            }
        } else {
            SoundRule base = existing != null ? existing : SoundRule.DEFAULT;
            target.put(key, base.withVolume(muffleVol));
        }
        PhononClient.onRuleOrSettingChanged();
    }

    private void setSliderVolume(String key, boolean wildcard, float newVolume) {
        Map<String, SoundRule> target = wildcard ? activeWildcardRulesMap() : activeExactRulesMap();
        SoundRule existing = target.get(key);
        if (!wildcard && Math.abs(newVolume - 1.0f) < 1e-3f && (existing == null || existing.isVolumeOnly())) {
            target.remove(key);
        } else {
            SoundRule base = existing != null ? existing : SoundRule.DEFAULT;
            target.put(key, base.withVolume(newVolume));
        }
        PhononClient.onRuleOrSettingChanged();
    }

    private void updateRule(String key, boolean wildcard, java.util.function.UnaryOperator<SoundRule> updater) {
        Map<String, SoundRule> target = wildcard ? activeWildcardRulesMap() : activeExactRulesMap();
        SoundRule current = target.getOrDefault(key, SoundRule.DEFAULT);
        SoundRule updated = updater.apply(current);
        if (!wildcard && updated.isDefaultNoOp()) {
            target.remove(key);
        } else {
            target.put(key, updated);
        }
        PhononClient.onRuleOrSettingChanged();
    }

    private void addWildcardFromInput() {
        String raw = patternInputBox.getValue().trim();
        if (raw.isEmpty()) {
            showBanner("Enter a wildcard pattern (e.g. entity.zombie.* or custom:crate_*).", true);
            return;
        }
        float defaultVol = PhononClient.config().uiSettings.defaultMuffleVolume;
        if (GlobMatcher.containsWildcard(raw)) {
            String pat = GlobMatcher.normalizePattern(raw);
            activeWildcardRulesMap().putIfAbsent(pat, SoundRule.ofVolume(defaultVol));
            showBanner("Added wildcard rule: " + pat, false);
        } else {
            String id = GlobMatcher.normalizeSoundId(raw);
            activeExactRulesMap().putIfAbsent(id, SoundRule.ofVolume(defaultVol));
            showBanner("Added exact sound rule: " + id, false);
        }
        patternInputBox.setValue("");
        PhononClient.onRuleOrSettingChanged();
    }

    private void beginAnchorRename(CoordinateAnchor anchor) {
        this.renamingAnchor = anchor;
        syncEditBoxVisibility();
        if (patternInputBox != null) {
            patternInputBox.setValue(anchor.name);
            patternInputBox.moveCursorToEnd(false);
            this.setFocused(patternInputBox);
            patternInputBox.setFocused(true);
        }
    }

    private void commitAnchorRename() {
        if (renamingAnchor == null) {
            return;
        }
        String newName = patternInputBox != null ? patternInputBox.getValue().trim() : "";
        if (newName.isEmpty()) {
            showBanner("Anchor name cannot be empty.", true);
            return;
        }
        renamingAnchor.name = newName;
        String savedName = newName;
        renamingAnchor = null;
        if (patternInputBox != null) {
            patternInputBox.setValue("");
            patternInputBox.setFocused(false);
        }
        syncEditBoxVisibility();
        PhononClient.onRuleOrSettingChanged();
        showBanner("Renamed anchor to '" + savedName + "'.", false);
    }

    private void cancelAnchorRename() {
        this.renamingAnchor = null;
        if (patternInputBox != null) {
            patternInputBox.setValue("");
            patternInputBox.setFocused(false);
        }
        syncEditBoxVisibility();
    }

    private void createAnchorAtPlayer() {
        if (this.minecraft == null || this.minecraft.player == null || this.minecraft.level == null) {
            showBanner("Must be in a world to create an Anchor at your position.", true);
            return;
        }
        String serverKey = PhononClient.activeServerKey();
        if (serverKey == null) {
            return;
        }
        ProfileData profile = PhononClient.config().getOrCreateServerProfile(serverKey);
        String dim = this.minecraft.level.dimension().identifier().toString();
        int px = this.minecraft.player.getBlockX();
        int py = this.minecraft.player.getBlockY();
        int pz = this.minecraft.player.getBlockZ();

        String customName = (patternInputBox != null && patternInputBox.isVisible())
                ? patternInputBox.getValue().trim()
                : "";
        String name = customName.isEmpty() ? ("Anchor #" + (profile.anchors.size() + 1)) : customName;

        CoordinateAnchor anchor = new CoordinateAnchor(name, dim, px, py, pz, 32, true);
        anchor.previewWireframe = true;
        profile.anchors.add(anchor);

        if (patternInputBox != null) {
            patternInputBox.setValue("");
        }

        PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
        PhononClient.onRuleOrSettingChanged();
        showBanner("Created Anchor '" + name + "' at (" + px + ", " + py + ", " + pz + ") with 3D preview ON!", false);
    }

    private void copyServerBundleToClipboard() {
        String serverKey = PhononClient.activeServerKey();
        if (serverKey == null) {
            showBanner("Join a server first to export its Server Preset Bundle.", true);
            return;
        }
        ProfileData profile = PhononClient.config().getOrCreateServerProfile(serverKey);
        String code = PresetCodec.encodeServerBundle(serverKey, profile);
        Minecraft.getInstance().keyboardHandler.setClipboard(code);
        showBanner("Copied Server Preset Bundle (PHONON1:...) to clipboard!", false);
    }

    private void importPresetFromClipboard() {
        String serverKey = PhononClient.activeServerKey();
        if (serverKey == null) {
            showBanner("Join a server or world before importing a preset.", true);
            return;
        }
        String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
        try {
            PresetCodec.PresetPayload payload = PresetCodec.decode(clip);
            ProfileData profile = PhononClient.config().getOrCreateServerProfile(serverKey);
            String summary = PresetCodec.applyToProfile(payload, profile);
            PhononClient.anchorManager().updatePlayerPosition(this.minecraft, PhononClient.config(), serverKey, false);
            PhononClient.onRuleOrSettingChanged();
            showBanner(summary, false);
        } catch (PresetCodec.PresetFormatException e) {
            showBanner("Import failed: " + e.getMessage(), true);
        }
    }

    private void addRaidPassthroughFromInput() {
        String raw = patternInputBox.getValue().trim();
        if (raw.isEmpty()) {
            showBanner("Enter a sound ID or glob pattern in the box first.", true);
            return;
        }
        String pat = GlobMatcher.normalizePattern(raw);
        if (!PhononClient.config().raidPassthrough.contains(pat)) {
            PhononClient.config().raidPassthrough.add(pat);
            PhononClient.onRuleOrSettingChanged();
        }
        patternInputBox.setValue("");
        showBanner("Added '" + pat + "' to AFK Raid Passthrough Whitelist.", false);
    }

    private void addVisualCueFromInput() {
        String rawPat = patternInputBox.getValue().trim();
        if (rawPat.isEmpty()) {
            showBanner("Enter a sound pattern (e.g. entity.tnt.primed) first.", true);
            return;
        }
        String pat = GlobMatcher.normalizePattern(rawPat);
        String label = auxLabelInputBox.getValue().trim();
        if (label.isEmpty()) {
            int dot = pat.lastIndexOf('.');
            label = dot >= 0 ? pat.substring(dot + 1) : pat;
        }
        PhononClient.config().visualCues.add(new VisualCueRule(pat, label, "#FF5555", true, false));
        patternInputBox.setValue("");
        auxLabelInputBox.setValue("");
        PhononClient.onRuleOrSettingChanged();
        showBanner("Added Visual Cue '" + label + "' (" + pat + ").", false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }

        double mx = event.x();
        double my = event.y();
        int button = event.button();

        // 1. Check click-and-drag / click-to-jump scrollbar first
        int viewH = Math.max(10, listBottom - listTop);
        if (button == 0 && contentTotalHeight > viewH && isInsideScrollbarHitbox(mx, my)) {
            int thumbH = computeScrollbarThumbHeight(viewH);
            int thumbY = computeScrollbarThumbY(viewH, thumbH);
            if (my >= thumbY && my <= (thumbY + thumbH)) {
                this.scrollbarGrabOffsetY = my - thumbY;
            } else {
                this.scrollbarGrabOffsetY = thumbH / 2.0;
                updateScrollFromMouseY(my, viewH, thumbH);
            }
            this.draggingScrollbar = true;
            return true;
        }

        // 2. Check volume sliders inside the scrollable viewport
        if (my >= listTop && my <= listBottom) {
            for (SliderBinding sb : sliderBindings) {
                if (sb.rect.contains(mx, my)) {
                    if (button == 1) {
                        setSliderVolume(sb.key, sb.wildcard, 1.0f);
                        return true;
                    }
                    if (button == 0) {
                        activeDraggedSlider = sb;
                        setSliderVolume(sb.key, sb.wildcard, UiRect.mouseToVolume(mx, sb.rect.x(), sb.rect.w()));
                        return true;
                    }
                }
            }
        }

        // 3. Check registered buttons
        for (int i = clickZones.size() - 1; i >= 0; i--) {
            ClickZone zone = clickZones.get(i);
            if (zone.clippedToViewport && (my < listTop || my > listBottom)) {
                continue;
            }
            if (zone.rect.contains(mx, my)) {
                zone.action.accept(button);
                return true;
            }
        }

        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (draggingScrollbar && event.button() == 0) {
            int viewH = Math.max(10, listBottom - listTop);
            if (contentTotalHeight > viewH) {
                int thumbH = computeScrollbarThumbHeight(viewH);
                updateScrollFromMouseY(event.y(), viewH, thumbH);
            }
            return true;
        }
        if (activeDraggedSlider != null && event.button() == 0) {
            UiRect r = activeDraggedSlider.rect;
            setSliderVolume(activeDraggedSlider.key, activeDraggedSlider.wildcard, UiRect.mouseToVolume(event.x(), r.x(), r.w()));
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar && event.button() == 0) {
            draggingScrollbar = false;
            return true;
        }
        if (activeDraggedSlider != null && event.button() == 0) {
            activeDraggedSlider = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int viewH = Math.max(10, listBottom - listTop);
        if (contentTotalHeight > viewH) {
            scrollOffset -= scrollY * 22.0;
            clampScroll(viewH);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (renamingAnchor != null && event != null) {
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                commitAnchorRename();
                return true;
            }
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                cancelAnchorRename();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return super.charTyped(event);
    }

    @Override
    public void onClose() {
        PhononClient.configManager().saveNow();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void removed() {
        activeDraggedSlider = null;
        draggingScrollbar = false;
        clearFrozenRows();
        PhononClient.configManager().saveNow();
        super.removed();
    }

    private boolean shouldFreezeLiveRows(int mouseX, int mouseY) {
        if (currentTab != Tab.NEARBY && currentTab != Tab.RECENT) {
            return false;
        }
        boolean hoveringList = mouseX >= (panelX + 4) && mouseX <= (panelX + panelW - 4)
                && mouseY >= listTop && mouseY <= listBottom;
        return hoveringList || activeDraggedSlider != null || draggingScrollbar || expandedDrawerKey != null;
    }

    private void clearFrozenRows() {
        this.frozenLiveRows = null;
        this.frozenLiveTab = null;
        this.listOrderFrozen = false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean isInsideScrollbarHitbox(double mx, double my) {
        int hitLeft = panelX + panelW - 11;
        int hitRight = panelX + panelW - 1;
        return mx >= hitLeft && mx <= hitRight && my >= listTop && my <= listBottom;
    }

    private int computeScrollbarThumbHeight(int viewH) {
        return Math.max(18, Math.min(viewH, Math.round((float) viewH * viewH / (float) Math.max(1, contentTotalHeight))));
    }

    private int computeScrollbarThumbY(int viewH, int thumbH) {
        double maxScroll = Math.max(1.0, contentTotalHeight - viewH);
        double ratio = Mth.clamp(scrollOffset / maxScroll, 0.0, 1.0);
        return listTop + (int) Math.round(ratio * Math.max(0, viewH - thumbH));
    }

    private void updateScrollFromMouseY(double mouseY, int viewH, int thumbH) {
        int trackTravel = Math.max(1, viewH - thumbH);
        double thumbTop = (mouseY - listTop) - scrollbarGrabOffsetY;
        double ratio = Mth.clamp(thumbTop / (double) trackTravel, 0.0, 1.0);
        double maxScroll = Math.max(0.0, contentTotalHeight - viewH);
        this.scrollOffset = ratio * maxScroll;
        clampScroll(viewH);
    }

    private void registerZone(UiRect rect, boolean clippedToViewport, IntConsumer action) {
        clickZones.add(new ClickZone(rect, clippedToViewport, action));
    }

    private void clampScroll(int viewportHeight) {
        double maxScroll = Math.max(0.0, contentTotalHeight - viewportHeight);
        scrollOffset = Mth.clamp(scrollOffset, 0.0, maxScroll);
    }

    private void showBanner(String msg, boolean isError) {
        this.statusBannerText = msg;
        this.statusBannerError = isError;
        this.statusBannerExpiresMs = System.currentTimeMillis() + 3_500L;
    }

    private static String deriveFamilyWildcard(String soundId) {
        int lastDot = soundId.lastIndexOf('.');
        if (lastDot > 0) {
            return soundId.substring(0, lastDot + 1) + "*";
        }
        int lastUnderscore = soundId.lastIndexOf('_');
        if (lastUnderscore > soundId.indexOf(':') + 1) {
            return soundId.substring(0, lastUnderscore + 1) + "*";
        }
        return null;
    }

    private static String truncate(String s, int maxChars) {
        if (s == null || s.length() <= maxChars) {
            return s == null ? "" : s;
        }
        return s.substring(0, Math.max(1, maxChars - 1)) + "…";
    }

    private static int cycleInt(int[] presets, int current, boolean reverse) {
        int idx = 0;
        for (int i = 0; i < presets.length; i++) {
            if (presets[i] == current) {
                idx = i;
                break;
            }
        }
        int next = reverse ? (idx - 1 + presets.length) % presets.length : (idx + 1) % presets.length;
        return presets[next];
    }

    private static float cycleFloat(float[] presets, float current, boolean reverse) {
        int idx = 0;
        for (int i = 0; i < presets.length; i++) {
            if (Math.abs(presets[i] - current) < 0.015f) {
                idx = i;
                break;
            }
        }
        int next = reverse ? (idx - 1 + presets.length) % presets.length : (idx + 1) % presets.length;
        return presets[next];
    }

    private static String cycleString(String[] presets, String current) {
        int idx = 0;
        for (int i = 0; i < presets.length; i++) {
            if (presets[i].equalsIgnoreCase(current)) {
                idx = i;
                break;
            }
        }
        return presets[(idx + 1) % presets.length];
    }
}
