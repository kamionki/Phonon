package dev.kamionki.phonon.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ConfigManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void savesAtomicallyAndReloadsCleanJsonFormat() throws Exception {
        Path cfgFile = tempDir.resolve("phonon.json");
        ConfigManager mgr = new ConfigManager(cfgFile);
        PhononConfig cfg = mgr.load();

        cfg.global.sounds.put("minecraft:block.piston.extend", SoundRule.ofVolume(0.15f));
        cfg.getOrCreateServerProfile("Play.MyServer.NET:25565")
                .wildcards.put("custom:crate_*", new SoundRule(0.2f, 400, 2, 0.5f, 0.9f, 0.0f, false));
        mgr.saveNow();

        String rawJson = Files.readString(cfgFile, StandardCharsets.UTF_8);
        assertTrue(rawJson.contains("\"minecraft:block.piston.extend\": 0.15"));
        assertTrue(rawJson.contains("\"play.myserver.net\""));

        ConfigManager reloader = new ConfigManager(cfgFile);
        PhononConfig reloaded = reloader.load();
        assertEquals(0.15f, reloaded.global.sounds.get("minecraft:block.piston.extend").volume(), 1e-4f);
        assertEquals(400, reloaded.servers.get("play.myserver.net").wildcards.get("custom:crate_*").cooldownMs());
    }

    @Test
    void recoversGracefullyFromCorruptedJsonAndCreatesBackup() throws Exception {
        Path cfgFile = tempDir.resolve("phonon.json");
        Files.writeString(cfgFile, "{ broken json !!!", StandardCharsets.UTF_8);

        ConfigManager mgr = new ConfigManager(cfgFile);
        PhononConfig recovered = mgr.load();

        assertNotNull(recovered);
        assertTrue(Files.exists(tempDir.resolve("phonon.json.bak")));
        assertFalse(recovered.raidPassthrough.isEmpty());
    }
}
