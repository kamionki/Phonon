package dev.kamionki.phonon.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.kamionki.phonon.spatial.CoordinateAnchor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Encodes and decodes shareable team presets ("PHONON1:<base64url(gzip(json))>").
 * Enforces strict input and decompression caps to protect against malformed clipboard pastes.
 */
public final class PresetCodec {
    public static final String PREFIX = "PHONON1:";
    public static final int MAX_COMPRESSED_CHARS = 32 * 1024;
    public static final int MAX_DECOMPRESSED_BYTES = 64 * 1024;

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(SoundRule.class, new SoundRuleTypeAdapter())
            .disableHtmlEscaping()
            .create();

    public enum PresetKind {
        ANCHOR,
        SERVER_BUNDLE
    }

    public static final class PresetPayload {
        public PresetKind kind;
        public String label;
        public CoordinateAnchor anchor;
        public ProfileData serverProfile;

        public PresetPayload() {
        }
    }

    private PresetCodec() {
    }

    public static String encodeAnchor(CoordinateAnchor anchor) {
        Objects.requireNonNull(anchor, "anchor");
        PresetPayload payload = new PresetPayload();
        payload.kind = PresetKind.ANCHOR;
        payload.label = anchor.name;
        payload.anchor = anchor.deepCopy();
        return encodePayload(payload);
    }

    public static String encodeServerBundle(String serverName, ProfileData profile) {
        Objects.requireNonNull(profile, "profile");
        PresetPayload payload = new PresetPayload();
        payload.kind = PresetKind.SERVER_BUNDLE;
        payload.label = (serverName == null || serverName.isBlank()) ? "Server Preset" : serverName.trim();
        ProfileData copy = new ProfileData();
        copy.sounds.putAll(profile.sounds);
        copy.wildcards.putAll(profile.wildcards);
        for (CoordinateAnchor a : profile.anchors) {
            copy.anchors.add(a.deepCopy());
        }
        copy.sanitize();
        payload.serverProfile = copy;
        return encodePayload(payload);
    }

    public static PresetPayload decode(String rawCode) throws PresetFormatException {
        if (rawCode == null || rawCode.isBlank()) {
            throw new PresetFormatException("Clipboard is empty.");
        }
        String trimmed = rawCode.trim();
        if (!trimmed.startsWith(PREFIX)) {
            throw new PresetFormatException("Invalid preset prefix (expected '" + PREFIX + "').");
        }
        String encoded = trimmed.substring(PREFIX.length()).trim();
        if (encoded.isEmpty()) {
            throw new PresetFormatException("Preset payload is empty.");
        }
        if (encoded.length() > MAX_COMPRESSED_CHARS) {
            throw new PresetFormatException("Preset string exceeds maximum allowed length.");
        }

        byte[] compressed;
        try {
            compressed = Base64.getUrlDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new PresetFormatException("Preset Base64 encoding is corrupted.");
        }

        byte[] jsonBytes = gunzipBounded(compressed, MAX_DECOMPRESSED_BYTES);
        String json = new String(jsonBytes, StandardCharsets.UTF_8);

        PresetPayload payload;
        try {
            payload = GSON.fromJson(json, PresetPayload.class);
        } catch (JsonParseException e) {
            throw new PresetFormatException("Preset JSON structure is invalid.");
        }

        if (payload == null || payload.kind == null) {
            throw new PresetFormatException("Preset is missing kind metadata.");
        }
        if (payload.kind == PresetKind.ANCHOR) {
            if (payload.anchor == null) {
                throw new PresetFormatException("Anchor preset contains no anchor data.");
            }
            payload.anchor.sanitize();
            // Assign fresh ID on import so teammates importing updates don't collide unpredictably unless merging by name
            payload.anchor.id = UUID.randomUUID().toString().substring(0, 8);
        } else if (payload.kind == PresetKind.SERVER_BUNDLE) {
            if (payload.serverProfile == null) {
                throw new PresetFormatException("Server bundle preset contains no profile data.");
            }
            payload.serverProfile.sanitize();
        }
        return payload;
    }

    /**
     * Merges a decoded preset into the target server ProfileData and returns a short summary message.
     */
    public static String applyToProfile(PresetPayload payload, ProfileData targetProfile) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(targetProfile, "targetProfile");

        if (payload.kind == PresetKind.ANCHOR && payload.anchor != null) {
            CoordinateAnchor imported = payload.anchor.deepCopy();
            // Replace existing anchor with identical name & coordinates, else append
            targetProfile.anchors.removeIf(existing ->
                    existing.name.equalsIgnoreCase(imported.name)
                            && existing.x == imported.x
                            && existing.y == imported.y
                            && existing.z == imported.z
                            && existing.dimension.equals(imported.dimension)
            );
            targetProfile.anchors.add(imported);
            return "Imported anchor '" + imported.name + "' (" + imported.x + ", " + imported.y + ", " + imported.z + ")";
        }

        if (payload.kind == PresetKind.SERVER_BUNDLE && payload.serverProfile != null) {
            ProfileData src = payload.serverProfile;
            targetProfile.sounds.putAll(src.sounds);
            targetProfile.wildcards.putAll(src.wildcards);
            int anchorsMerged = 0;
            for (CoordinateAnchor anchor : src.anchors) {
                CoordinateAnchor copy = anchor.deepCopy();
                copy.id = UUID.randomUUID().toString().substring(0, 8);
                targetProfile.anchors.removeIf(existing ->
                        existing.name.equalsIgnoreCase(copy.name)
                                && existing.x == copy.x
                                && existing.y == copy.y
                                && existing.z == copy.z
                                && existing.dimension.equals(copy.dimension)
                );
                targetProfile.anchors.add(copy);
                anchorsMerged++;
            }
            return "Imported " + src.sounds.size() + " sound(s), "
                    + src.wildcards.size() + " wildcard(s), and "
                    + anchorsMerged + " anchor(s)";
        }

        return "Nothing imported.";
    }

    private static String encodePayload(PresetPayload payload) {
        String json = GSON.toJson(payload);
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(utf8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to compress preset payload", e);
        }
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray());
    }

    private static byte[] gunzipBounded(byte[] compressed, int maxBytes) throws PresetFormatException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int total = 0;
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            int read;
            while ((read = gis.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new PresetFormatException("Preset exceeds 64 KB safety decompression limit.");
                }
                out.write(buffer, 0, read);
            }
        } catch (PresetFormatException e) {
            throw e;
        } catch (IOException e) {
            throw new PresetFormatException("Preset GZIP stream is corrupted.");
        }
        return out.toByteArray();
    }

    public static final class PresetFormatException extends Exception {
        public PresetFormatException(String message) {
            super(message);
        }
    }
}
