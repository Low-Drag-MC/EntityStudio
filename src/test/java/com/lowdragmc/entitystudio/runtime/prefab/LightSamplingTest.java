package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which meshes {@link LightSampling} lights where their vertices are (doc 82). */
class LightSamplingTest {

    @Test
    void automaticLightsAMeshWhereItsVerticesAreFromEightBlocksAcross() {
        assertFalse(LightSampling.AUTO.perVertex(1f), "a character");
        assertFalse(LightSampling.AUTO.perVertex(7.9f));
        assertTrue(LightSampling.AUTO.perVertex(8f));
        assertTrue(LightSampling.AUTO.perVertex(120f), "a building");
    }

    @Test
    void theOtherTwoAreWhatTheySayWhateverTheSize() {
        assertFalse(LightSampling.POINT.perVertex(500f));
        assertTrue(LightSampling.PER_VERTEX.perVertex(0.1f));
    }
}
