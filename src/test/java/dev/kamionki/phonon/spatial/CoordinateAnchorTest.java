package dev.kamionki.phonon.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoordinateAnchorTest {

    @Test
    void checksSphereAndFullVerticalColumnAndDimension() {
        CoordinateAnchor sphere = new CoordinateAnchor("Grinder", "minecraft:overworld", 100, 64, 100, 10, false);
        assertTrue(sphere.contains("minecraft:overworld", 105.5, 64.5, 100.5));
        // 50 blocks higher -> outside 3D sphere
        assertFalse(sphere.contains("minecraft:overworld", 100.5, 120.0, 100.5));
        // Wrong dimension -> false
        assertFalse(sphere.contains("minecraft:the_nether", 100.5, 64.5, 100.5));

        CoordinateAnchor column = new CoordinateAnchor("SkyToBedrockBase", "minecraft:overworld", 100, 64, 100, 10, true);
        // Same X/Z at Y=250 -> inside full vertical column!
        assertTrue(column.contains("minecraft:overworld", 105.5, 250.0, 100.5));
        // Outside horizontal radius -> false
        assertFalse(column.contains("minecraft:overworld", 115.0, 64.5, 100.5));
    }
}
