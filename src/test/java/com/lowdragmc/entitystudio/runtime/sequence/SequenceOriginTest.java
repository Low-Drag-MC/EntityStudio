package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * An origin is turned as a body is, front +Z, which is what keys are measured in; a tree put down at it, and an origin
 * taken from a tree standing in the level, go through its root's rotation, front −Z (doc 84). Both must face the same
 * way, or what a sequence spawns stands backwards to what it keys.
 */
class SequenceOriginTest {

    @ParameterizedTest
    @ValueSource(floats = {0f, 90f, -90f, 180f, 33f})
    void aTreePutDownAtAnOriginFacesTheWayItDoes(float yaw) {
        SequenceOrigin origin = SequenceOrigin.at(new Vec3(1, 2, 3), yaw);
        Vector3f keyedAhead = origin.rotation().transform(new Vector3f(0f, 0f, 1f), new Vector3f());
        Vector3f treeFront = origin.treeRotation().transform(new Vector3f(0f, 0f, -1f));
        assertTrue(treeFront.distance(keyedAhead) < 1e-5f, "tree front " + treeFront + ", origin ahead " + keyedAhead);

        SequenceOrigin back = SequenceOrigin.ofTree(origin.position(), origin.treeRotation());
        assertEquals(origin.position(), back.position());
        assertEquals(0f, Mth.wrapDegrees(back.yaw() - yaw), 1e-3f, "the same yaw from the tree's rotation");
    }

    @Test
    void aTreeStandingUnturnedIsAnOriginFacingNorth() {
        SequenceOrigin origin = SequenceOrigin.ofTree(Vec3.ZERO, new Quaternionf());
        assertEquals(0f, Mth.wrapDegrees(origin.yaw() - 180f), 1e-3f, "Minecraft's yaw 180 faces north");
    }
}
