package dev.kamionki.phonon.engine;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GlobMatcherTest {

    @Test
    void normalizesDefaultMinecraftNamespace() {
        assertEquals("minecraft:block.piston.extend", GlobMatcher.normalizeSoundId("block.piston.extend"));
        assertEquals("custom:crate_spin", GlobMatcher.normalizeSoundId("  CUSTOM:Crate_Spin "));
        assertEquals("minecraft:entity.zombie.*", GlobMatcher.normalizePattern("entity.zombie.*"));
        assertEquals("*:crate_*", GlobMatcher.normalizePattern("*:crate_*"));
    }

    @Test
    void matchesPrefixInfixAndSingleCharGlobs() {
        GlobMatcher pistonGlob = GlobMatcher.compile("minecraft:block.piston.*");
        assertTrue(pistonGlob.matches("minecraft:block.piston.extend"));
        assertTrue(pistonGlob.matches("minecraft:block.piston.contract"));
        assertFalse(pistonGlob.matches("minecraft:block.anvil.land"));

        GlobMatcher crateGlob = GlobMatcher.compile("custom:crate_*_win");
        assertTrue(crateGlob.matches("custom:crate_legendary_win"));
        assertFalse(crateGlob.matches("custom:crate_legendary_spin"));

        GlobMatcher questionGlob = GlobMatcher.compile("custom:tier_?_open");
        assertTrue(questionGlob.matches("custom:tier_1_open"));
        assertFalse(questionGlob.matches("custom:tier_10_open"));
    }

    @Test
    void ordersHigherSpecificityFirst() {
        GlobMatcher broad = GlobMatcher.compile("minecraft:*");
        GlobMatcher mobFamily = GlobMatcher.compile("minecraft:entity.zombie.*");
        GlobMatcher subFamily = GlobMatcher.compile("minecraft:entity.zombie.villager.*");

        List<GlobMatcher> list = new ArrayList<>(List.of(broad, mobFamily, subFamily));
        Collections.sort(list);

        assertEquals(subFamily, list.get(0));
        assertEquals(mobFamily, list.get(1));
        assertEquals(broad, list.get(2));
    }
}
