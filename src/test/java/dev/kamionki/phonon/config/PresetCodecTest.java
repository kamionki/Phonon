package dev.kamionki.phonon.config;

import dev.kamionki.phonon.spatial.CoordinateAnchor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PresetCodecTest {

    @Test
    void encodesAndDecodesSingleAnchorPreset() throws Exception {
        CoordinateAnchor anchor = new CoordinateAnchor("Faction Grinder", "minecraft:the_nether", -320, 128, 880, 40, true);
        anchor.wildcards.put("minecraft:entity.blaze.*", SoundRule.ofVolume(0.05f));
        anchor.sounds.put("minecraft:block.piston.extend", new SoundRule(0.1f, 500, 2, 0.5f, 0.9f, 0.0f, false));

        String code = PresetCodec.encodeAnchor(anchor);
        assertTrue(code.startsWith(PresetCodec.PREFIX));

        PresetCodec.PresetPayload decoded = PresetCodec.decode(code);
        assertEquals(PresetCodec.PresetKind.ANCHOR, decoded.kind);
        assertEquals("Faction Grinder", decoded.anchor.name);
        assertEquals("minecraft:the_nether", decoded.anchor.dimension);
        assertEquals(-320, decoded.anchor.x);
        assertTrue(decoded.anchor.fullVerticalColumn);
        assertEquals(0.05f, decoded.anchor.wildcards.get("minecraft:entity.blaze.*").volume(), 1e-4f);
        assertEquals(500, decoded.anchor.sounds.get("minecraft:block.piston.extend").cooldownMs());
    }

    @Test
    void encodesAndAppliesServerBundlePreset() throws Exception {
        ProfileData src = new ProfileData();
        src.sounds.put("custom:crate_legendary", SoundRule.ofVolume(0.2f));
        src.wildcards.put("custom:crate_*", SoundRule.ofVolume(0.1f));
        src.anchors.add(new CoordinateAnchor("Spawn Crate Area", "minecraft:overworld", 0, 70, 0, 24, false));

        String code = PresetCodec.encodeServerBundle("play.server.net", src);
        PresetCodec.PresetPayload decoded = PresetCodec.decode(code);

        ProfileData dest = new ProfileData();
        String summary = PresetCodec.applyToProfile(decoded, dest);

        assertTrue(summary.contains("1 sound(s)"));
        assertEquals(0.2f, dest.sounds.get("custom:crate_legendary").volume(), 1e-4f);
        assertEquals(0.1f, dest.wildcards.get("custom:crate_*").volume(), 1e-4f);
        assertEquals(1, dest.anchors.size());
    }

    @Test
    void rejectsInvalidPrefixAndCorruptedBase64() {
        assertThrows(PresetCodec.PresetFormatException.class, () -> PresetCodec.decode("hello world"));
        assertThrows(PresetCodec.PresetFormatException.class, () -> PresetCodec.decode("PHONON1:not-valid-gzip!!!"));
    }
}
