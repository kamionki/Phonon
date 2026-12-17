package dev.kamionki.phonon.config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/**
 * Resolves the active Per-Server / Per-World profile key so server-specific custom sound IDs
 * and Coordinate Anchors remain cleanly isolated.
 */
public final class ServerContextResolver {

    private ServerContextResolver() {
    }

    /**
     * Returns the normalized server profile key, or null when on the Title Screen (no world loaded).
     */
    public static String resolveActiveServerKey(Minecraft client) {
        if (client == null || client.level == null) {
            return null;
        }

        ServerData serverData = client.getCurrentServer();
        if (serverData != null) {
            if (serverData.isRealm()) {
                String realmName = serverData.name != null && !serverData.name.isBlank()
                        ? serverData.name
                        : serverData.ip;
                return PhononConfig.normalizeServerKey("realms:" + realmName);
            }
            if (serverData.ip != null && !serverData.ip.isBlank()) {
                return PhononConfig.normalizeServerKey(serverData.ip);
            }
        }

        IntegratedServer integrated = client.getSingleplayerServer();
        if (integrated != null) {
            try {
                Path worldDir = integrated.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
                Path folderName = worldDir.getFileName();
                if (folderName != null) {
                    return PhononConfig.normalizeServerKey("local:" + folderName);
                }
            } catch (RuntimeException ignored) {
            }
            return PhononConfig.normalizeServerKey("local:" + integrated.getWorldData().getLevelName());
        }

        return "multiplayer:unknown";
    }

    public static String displayLabel(String serverKey) {
        if (serverKey == null || serverKey.isBlank()) {
            return "Global (No Server)";
        }
        return serverKey;
    }
}
