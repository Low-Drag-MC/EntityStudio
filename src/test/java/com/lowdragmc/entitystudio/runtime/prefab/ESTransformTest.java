package com.lowdragmc.entitystudio.runtime.prefab;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * What gathering the transform into its own object made possible, and what it makes dangerous.
 *
 * <p>The composition rules themselves — parent × local, a driven bone reading the pose, reparenting
 * that preserves world position — are exercised by {@code ESObjectTest}, which goes through
 * {@link ESObject#transform()} and so is the regression net for the move. This covers the two things
 * that are genuinely new: <b>world-space placement</b>, which no single accessor could express while
 * the pieces were spread across {@code ESObject}, and the <b>scratch-matrix contract</b>, which was
 * an implementation detail of a private field and is now a property of a public class.
 */
class ESTransformTest {

    private static ESObject at(String name, float x, float y, float z) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        return object;
    }

    // ---- world-space placement: new ----

    @Test
    void settingAWorldPositionUnderAnUntransformedParentIsTheLocalOne() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);

        child.transform().setWorldPosition(3f, 4f, 5f);

        assertEquals(3f, child.transform().localPosition().x, 1e-5f);
        assertEquals(3f, child.transform().worldPosition().x, 1e-5f);
        assertEquals(5f, child.transform().worldPosition().z, 1e-5f);
    }

    @Test
    void settingAWorldPositionIsExpressedAgainstTheParentsBasis() {
        // a parent that is moved AND scaled, so a local/world mix-up cannot come out right by luck
        ESObject root = at("root", 10f, 0f, 0f);
        root.transform().localScale(2f, 2f, 2f);
        ESObject child = new ESObject("child");
        root.addChild(child);

        child.transform().setWorldPosition(14f, 6f, 0f);

        assertEquals(2f, child.transform().localPosition().x, 1e-5f, "(14 - 10) / 2");
        assertEquals(3f, child.transform().localPosition().y, 1e-5f, "6 / 2");
        // and it round-trips: what was asked for is what it reports
        Vector3f world = child.transform().worldPosition();
        assertEquals(14f, world.x, 1e-4f);
        assertEquals(6f, world.y, 1e-4f);
    }

    @Test
    void worldRotationComposesThroughTheParent() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        // a quarter turn each, about the same axis, should read as a half turn
        root.transform().localRotation(new Quaternionf().rotateY((float) Math.PI / 2f));
        child.transform().localRotation(new Quaternionf().rotateY((float) Math.PI / 2f));

        Vector3f forward = child.transform().worldRotation(new Quaternionf())
                .transform(new Vector3f(0f, 0f, 1f));

        assertEquals(0f, forward.x, 1e-4f);
        assertEquals(-1f, forward.z, 1e-4f, "two quarter turns about Y");
    }

    // ---- the scratch contract: newly public, and the thing most likely to bite ----

    /**
     * <b>The matrices are scratch, and this is the documented contract.</b>
     *
     * <p>Not an accident to be tidied away later: {@code ESTransform} deliberately does not cache
     * world matrices (a bone's changes when the pose does, with nothing touching the object, so a
     * dirty flag would be invalidated from the wrong side and a stale one is invisible). The price
     * is that the returned instance is reused, and a caller that keeps it gets whatever the next
     * call wrote. {@code SkinnedMeshRendererComponent.boneMatrices} copies for exactly this reason —
     * an array of aliases would be N references to the last joint evaluated.
     */
    @Test
    void twoCallsHandBackTheSameInstance() {
        ESObject object = at("object", 1f, 2f, 3f);

        assertSame(object.transform().localToWorld(), object.transform().localToWorld(),
                "the world matrix is scratch, reused per transform");
        assertNotSame(object.transform().worldToLocal(), object.transform().worldToLocal(),
                "the inverse allocates instead — nothing reads it per frame");
    }

    @Test
    void aSecondObjectsMatrixDoesNotDisturbTheFirst() {
        ESObject a = at("a", 1f, 0f, 0f);
        ESObject b = at("b", 7f, 0f, 0f);

        var matrixOfA = a.transform().localToWorld();
        b.transform().localToWorld();   // a different transform: its own scratch

        assertEquals(1f, matrixOfA.m30(), 1e-5f, "one scratch per transform, not one shared");
    }

    // ---- the local TRS is still handed out live ----

    @Test
    void theLocalVectorsAreTheFieldsThemselves() {
        ESObject object = new ESObject("object");

        // a per-frame pose flush writes through these rather than allocating
        object.transform().localPosition().set(4f, 5f, 6f);

        assertEquals(4f, object.transform().worldPosition().x, 1e-5f);
    }
}
