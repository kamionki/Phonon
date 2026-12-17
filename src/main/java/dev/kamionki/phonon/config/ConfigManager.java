package dev.kamionki.phonon.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Manages config/phonon.json loading, corrupt-file backup recovery,
 * 300ms debounced writes during slider drags, and atomic temp-file saves.
 */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("Phonon/Config");
    public static final long SAVE_DEBOUNCE_MS = 300L;

    public static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(SoundRule.class, new SoundRuleTypeAdapter())
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path configPath;
    private PhononConfig config;
    private volatile boolean dirty = false;
    private volatile long lastDirtyTimeMs = 0L;

    public ConfigManager(Path configPath) {
        this.configPath = configPath;
        this.config = PhononConfig.createDefault();
    }

    public synchronized PhononConfig load() {
        if (!Files.exists(configPath)) {
            this.config = PhononConfig.createDefault();
            saveNow();
            return this.config;
        }

        try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
            PhononConfig loaded = GSON.fromJson(reader, PhononConfig.class);
            if (loaded == null) {
                throw new JsonParseException("Parsed PhononConfig was null");
            }
            loaded.sanitize();
            this.config = loaded;
            this.dirty = false;
            return this.config;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Failed to parse {}; backing up to {}.bak and resetting defaults.", configPath, configPath, e);
            backupCorruptFile();
            this.config = PhononConfig.createDefault();
            saveNow();
            return this.config;
        }
    }

    public PhononConfig config() {
        return config;
    }

    public Path configPath() {
        return configPath;
    }

    public void markDirty() {
        this.lastDirtyTimeMs = System.currentTimeMillis();
        this.dirty = true;
    }

    public void flushIfDue(long nowMs) {
        if (dirty && (nowMs - lastDirtyTimeMs) >= SAVE_DEBOUNCE_MS) {
            saveNow();
        }
    }

    public synchronized void saveNow() {
        this.dirty = false;
        try {
            Path parent = configPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmpPath = configPath.resolveSibling(configPath.getFileName().toString() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmpPath, StandardCharsets.UTF_8)) {
                GSON.toJson(this.config, writer);
            }
            try {
                Files.move(tmpPath, configPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmpPath, configPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("Failed to save Phonon configuration to {}", configPath, e);
        }
    }

    private void backupCorruptFile() {
        try {
            Path bak = configPath.resolveSibling(configPath.getFileName().toString() + ".bak");
            Files.copy(configPath, bak, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException backupErr) {
            LOGGER.warn("Could not write corrupt config backup for {}", configPath, backupErr);
        }
    }
}
