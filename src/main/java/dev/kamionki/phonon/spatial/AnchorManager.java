package dev.kamionki.phonon.spatial;

import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.ProfileData;
import dev.kamionki.phonon.config.UiSettings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Evaluates spatial Coordinate Anchors around the local player, emits optional
 * non-intrusive enter/leave notifications, and triggers live audio recalculation on transitions.
 */
public final class AnchorManager {
    private List<CoordinateAnchor> activeAnchors = List.of();
    private Set<String> activeAnchorIds = Set.of();

    public boolean updatePlayerPosition(Minecraft client, PhononConfig config, String serverKey, boolean sendAlerts) {
        if (client == null || client.level == null || client.player == null || config == null || serverKey == null) {
            boolean changed = !activeAnchorIds.isEmpty();
            activeAnchors = List.of();
            activeAnchorIds = Set.of();
            return changed;
        }

        ProfileData serverProfile = config.servers.get(PhononConfig.normalizeServerKey(serverKey));
        if (serverProfile == null || serverProfile.anchors == null || serverProfile.anchors.isEmpty()) {
            boolean changed = !activeAnchorIds.isEmpty();
            if (changed && sendAlerts) {
                notifyTransition(client, config.uiSettings.anchorAlertMode, activeAnchors, List.of());
            }
            activeAnchors = List.of();
            activeAnchorIds = Set.of();
            return changed;
        }

        LocalPlayer player = client.player;
        String dim = client.level.dimension().identifier().toString();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        List<CoordinateAnchor> matching = new ArrayList<>();
        for (CoordinateAnchor anchor : serverProfile.anchors) {
            if (anchor != null && anchor.enabled && anchor.contains(dim, px, py, pz)) {
                matching.add(anchor);
            }
        }
        matching.sort(Comparator.comparingDouble(a -> a.distanceSqTo(px, py, pz)));

        Set<String> newIds = matching.stream()
                .map(a -> a.id)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (!newIds.equals(this.activeAnchorIds)) {
            List<CoordinateAnchor> previous = this.activeAnchors;
            this.activeAnchors = List.copyOf(matching);
            this.activeAnchorIds = Set.copyOf(newIds);
            if (sendAlerts) {
                notifyTransition(client, config.uiSettings.anchorAlertMode, previous, this.activeAnchors);
            }
            return true;
        }

        this.activeAnchors = List.copyOf(matching);
        return false;
    }

    public List<CoordinateAnchor> activeAnchors() {
        return activeAnchors;
    }

    public boolean isInsideAnyAnchor() {
        return !activeAnchors.isEmpty();
    }

    public void reset() {
        activeAnchors = List.of();
        activeAnchorIds = Set.of();
    }

    private static void notifyTransition(
            Minecraft client,
            UiSettings.AnchorAlertMode mode,
            List<CoordinateAnchor> oldList,
            List<CoordinateAnchor> newList
    ) {
        if (mode == null || mode == UiSettings.AnchorAlertMode.OFF || client.player == null) {
            return;
        }

        Component message;
        if (newList.isEmpty() && !oldList.isEmpty()) {
            String leftNames = oldList.stream().map(a -> a.name).collect(Collectors.joining(", "));
            message = Component.literal("Phonon: ")
                    .withStyle(ChatFormatting.AQUA)
                    .append(Component.literal("Left anchor zone [" + leftNames + "] — base sound mutes lifted")
                            .withStyle(ChatFormatting.GRAY));
        } else if (!newList.isEmpty()) {
            String enteredNames = newList.stream().map(a -> a.name).collect(Collectors.joining(", "));
            message = Component.literal("Phonon: ")
                    .withStyle(ChatFormatting.AQUA)
                    .append(Component.literal("Active anchor [" + enteredNames + "]")
                            .withStyle(ChatFormatting.GREEN));
        } else {
            return;
        }

        if (mode == UiSettings.AnchorAlertMode.ACTION_BAR) {
            client.player.displayClientMessage(message, true);
        } else if (mode == UiSettings.AnchorAlertMode.CHAT) {
            client.player.displayClientMessage(message, false);
        }
    }
}
