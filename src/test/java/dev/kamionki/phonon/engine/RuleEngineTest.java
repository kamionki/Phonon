package dev.kamionki.phonon.engine;

import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.ProfileData;
import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.spatial.CoordinateAnchor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RuleEngineTest {

    @Test
    void evaluatesFullSixTierPrecedenceStack() {
        PhononConfig cfg = PhononConfig.createDefault();
        cfg.uiSettings.unfocusedAfkMute = true;

        // Global rules
        cfg.global.wildcards.put("minecraft:block.piston.*", SoundRule.ofVolume(0.5f));
        cfg.global.sounds.put("minecraft:block.piston.extend", SoundRule.ofVolume(0.4f));

        // Server rules
        ProfileData srv = cfg.getOrCreateServerProfile("play.example.net");
        srv.wildcards.put("minecraft:block.piston.*", SoundRule.ofVolume(0.3f));
        srv.sounds.put("custom:crate_spin", SoundRule.ofVolume(0.15f));
        srv.sounds.put("minecraft:entity.blaze.hurt", SoundRule.ofVolume(0.05f).withOnlyInAnyAnchor(true));

        // Coordinate Anchor override
        CoordinateAnchor baseAnchor = new CoordinateAnchor("Grinder", "minecraft:overworld", 100, 64, 100, 32, false);
        baseAnchor.wildcards.put("minecraft:block.piston.*", SoundRule.ofVolume(0.0f));
        srv.anchors.add(baseAnchor);

        RuleEngine engine = new RuleEngine();

        // 1) Focused, outside anchor: Server wildcard (0.3) beats Global exact (0.4) because Server tier > Global tier
        engine.rebuild(cfg, "play.example.net", List.of(), false, true);
        assertEquals(0.3f, engine.evaluate("minecraft:block.piston.extend").effectiveVolume(), 1e-4f);
        assertEquals(0.15f, engine.evaluate("custom:crate_spin").effectiveVolume(), 1e-4f);
        // Any-anchor-only rule is inactive outside anchor -> defaults to 1.0
        assertEquals(1.0f, engine.evaluate("minecraft:entity.blaze.hurt").effectiveVolume(), 1e-4f);

        // 2) Focused, inside Grinder anchor: Anchor override (0.0) & Any-Anchor rule (0.05) activate!
        engine.rebuild(cfg, "play.example.net", List.of(baseAnchor), false, true);
        assertEquals(0.0f, engine.evaluate("minecraft:block.piston.extend").effectiveVolume(), 1e-4f);
        assertEquals(0.05f, engine.evaluate("minecraft:entity.blaze.hurt").effectiveVolume(), 1e-4f);

        // 3) Unfocused AFK Mode: non-whitelisted sound drops to 0.0, Raid Passthrough (TNT) plays at 1.0!
        engine.rebuild(cfg, "play.example.net", List.of(), false, false);
        assertEquals(0.0f, engine.evaluate("custom:crate_spin").effectiveVolume(), 1e-4f);
        assertEquals(1.0f, engine.evaluate("minecraft:entity.tnt.primed").effectiveVolume(), 1e-4f);

        // 4) Panic Silence overrides everything including Raid Passthrough
        engine.rebuild(cfg, "play.example.net", List.of(), true, false);
        assertEquals(0.0f, engine.evaluate("minecraft:entity.tnt.primed").effectiveVolume(), 1e-4f);
    }
}
