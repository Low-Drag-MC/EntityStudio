package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * <b>A collider's geometry and one row of its response table</b> — the two value types.
 *
 * <p>Both are asserted here rather than in a GameTest because both are pure data with rules that
 * have nothing to do with a level: what a shape's bounding sphere is, and how a row survives a
 * round trip through NBT. A GameTest would exercise them incidentally and could not say which of
 * them was wrong when it went red.
 */
class ColliderShapeAndRuleTest {

    // ---- EsShape ----

    /**
     * ⭐⭐ <b>A box's bounding radius is its diagonal, not its longest half-extent.</b>
     *
     * <p>It is the radius of a sphere at the origin that contains the whole shape <i>however it is
     * turned</i>, which is the only thing the two callers can use: {@code ColliderPartEntity} sizes
     * an axis-aligned box from it, and {@code VanillaHits.anyColliderWithinReach} builds a reach box
     * from it. Take the longest half-extent instead and a box turned forty-five degrees pokes out of
     * its own bounds — an explosion that misses a corner, and a melee hit refused at a distance the
     * player can see the volume at.
     */
    @Test
    void aBoxBoundingRadiusContainsTheCorners() {
        EsShape box = EsShape.box(0.3f, 0.4f, 1.2f);

        double diagonal = Math.sqrt(0.3 * 0.3 + 0.4 * 0.4 + 1.2 * 1.2);
        assertEquals(
                diagonal, box.boundingRadius(), 1.0E-5, "the far corner is at the diagonal, and it has to be inside");
        assertTrue(box.boundingRadius() > 1.2f, "which is strictly more than the longest half-extent");
    }

    @Test
    void aSphereBoundingRadiusIsItsRadius() {
        assertEquals(0.75f, EsShape.sphere(0.75f).boundingRadius(), 1.0E-6);
    }

    /**
     * <b>A capsule reaches half-height plus a cap.</b>
     *
     * <p>The caps sit on top of the straight section rather than being carved out of it — our capsule
     * is "a radius swept along local Y, {@code halfHeight} either way", which is Box3D's own
     * definition and not Unity's (where the height includes the caps). Getting this wrong shortens
     * every capsule by its own radius at each end.
     */
    @Test
    void aCapsuleBoundingRadiusIncludesTheCap() {
        assertEquals(1.5f, EsShape.capsule(0.5f, 1.0f).boundingRadius(), 1.0E-6);
    }

    /**
     * ⭐ <b>{@code copy()} copies the vector too.</b>
     *
     * <p>A shape is deep-copied whenever a prefab is instantiated. Sharing the {@code halfExtents}
     * instance between the asset and the live component means editing one body's box in the Inspector
     * silently resizes the volume on every other body wearing the same prefab — and, worse, edits the
     * asset on disk. Aliasing a mutable field through a copy method is the shape of that bug and it
     * costs one line to rule out.
     */
    /**
     * ⭐⭐ <b>A scale per axis, Unreal's shape components' rules</b>: a box takes each axis's scale on that
     * axis ({@code GetScaledBoxExtent}), a sphere the smallest ({@code USphereComponent::GetShapeScale}),
     * a capsule's radius the smaller of the two across it and its length the one along it — ours runs
     * along Y and its half height is the straight part, so the cap is counted into the length scaled.
     */
    @Test
    void aScalePerAxisStretchesABoxAndKeepsASphereAndACapsuleRound() {
        org.joml.Vector3f scale = new org.joml.Vector3f(1f, 3f, 2f);

        EsShape box = EsShape.box(0.25f, 0.25f, 0.5f).scaled(scale, new EsShape());
        assertEquals(new org.joml.Vector3f(0.25f, 0.75f, 1f), box.halfExtents, "each axis by its own scale");

        assertEquals(
                0.25f,
                EsShape.sphere(0.25f).scaled(scale, new EsShape()).radius,
                1.0E-6,
                "a sphere by its smallest axis — it stays inside the ellipsoid the scale describes");

        EsShape capsule = EsShape.capsule(0.5f, 1f).scaled(scale, new EsShape());
        assertEquals(0.5f, capsule.radius, 1.0E-6, "across: the smaller of X and Z");
        assertEquals(
                1.5f * 3f, capsule.halfHeight + capsule.radius, 1.0E-5, "along: the whole length, cap included, by Y");

        EsShape thin = EsShape.capsule(0.5f, 0f).scaled(new org.joml.Vector3f(4f, 0.5f, 4f), new EsShape());
        assertEquals(2f, thin.radius, 1.0E-6);
        assertEquals(
                0f, thin.halfHeight, 1.0E-6, "a radius past the length leaves no straight part, never a negative one");
    }

    /** A uniform scale is exactly the one-number version, for every kind. */
    @Test
    void aUniformScalePerAxisIsTheUniformScale() {
        org.joml.Vector3f twice = new org.joml.Vector3f(2f, 2f, 2f);
        for (EsShape shape :
                new EsShape[] {EsShape.box(0.1f, 0.2f, 0.3f), EsShape.sphere(0.4f), EsShape.capsule(0.3f, 0.7f)}) {
            EsShape one = shape.scaled(2f, new EsShape());
            EsShape three = shape.scaled(twice, new EsShape());
            assertTrue(
                    one.halfExtents.distance(three.halfExtents) < 1.0E-5f
                            && Math.abs(one.radius - three.radius) < 1.0E-5f
                            && Math.abs(one.halfHeight - three.halfHeight) < 1.0E-5f,
                    one + " vs " + three);
        }
    }

    @Test
    void copyingAShapeCopiesItsVector() {
        EsShape original = EsShape.box(0.1f, 0.2f, 0.3f);
        EsShape copy = original.copy();

        assertNotSame(original.halfExtents, copy.halfExtents, "the vector must not be shared");
        copy.halfExtents.set(9f, 9f, 9f);
        copy.radius = 4f;
        copy.halfHeight = 4f;
        copy.kind = EsShape.Kind.CAPSULE;

        assertEquals(0.1f, original.halfExtents.x, 1.0E-6, "the original is untouched");
        assertEquals(EsShape.Kind.BOX, original.kind);
    }

    // ---- ChannelRule ----

    /**
     * ⭐⭐⭐ <b>A row survives the round trip, colon and all.</b>
     *
     * <p>One string carries a row through NBT and over the wire, and a channel id contains a colon.
     * Splitting on the <i>first</i> separator is the obvious mistake and it would turn
     * {@code "es:hurt=BLOCK"} into the channel {@code "es"} — a name nothing registered, so the row
     * goes inert and the volume silently answers with its default to everything. Nothing throws, and
     * the only symptom is a shield that stops blocking.
     */
    @Test
    void aRuleRoundTripsThroughItsString() {
        for (ChannelResponse response : ChannelResponse.values()) {
            ChannelRule rule = new ChannelRule("es:hurt", response);

            String written = ChannelRule.write(rule);
            ChannelRule read = ChannelRule.parse(written);

            assertEquals("es:hurt", read.channel, "from " + written);
            assertEquals(response, read.response, "from " + written);
        }
    }

    /** A modded id with more than one colon splits at the right place too. */
    @Test
    void aRuleSplitsAtTheLastEqualsSign() {
        ChannelRule read = ChannelRule.parse("mymod:some:deep:name=IGNORE");

        assertEquals("mymod:some:deep:name", read.channel);
        assertEquals(ChannelResponse.IGNORE, read.response);
    }

    /**
     * ⭐ <b>An equals sign <i>inside</i> the channel id, which is what makes it the last one.</b>
     *
     * <p>Written after a mutation survived: every other case here has exactly one {@code =}, so
     * {@code indexOf} and {@code lastIndexOf} gave the same answer and the rule the code states was
     * never actually being checked. A channel id is an arbitrary string a mod picked and nothing
     * validates it; a response name is one of three words. So the last separator is the real one,
     * and here is the input that can tell.
     */
    @Test
    void anEqualsSignInsideTheChannelIdBelongsToTheChannel() {
        ChannelRule read = ChannelRule.parse("mymod:a=b=BLOCK");

        assertEquals("mymod:a=b", read.channel);
        assertEquals(ChannelResponse.BLOCK, read.response);
        assertEquals("mymod:a=b=BLOCK", ChannelRule.write(read), "and it writes back the same");
    }

    /**
     * <b>A row from a newer build opens as {@code OVERLAP} rather than throwing.</b>
     *
     * <p>Reporting is the safe reading of a rule whose meaning is unavailable: the alternative
     * defaults are "invisible" — which looks exactly like the collider being broken — and "blocks
     * everything", which stops arrows for no reason anyone can find.
     */
    @Test
    void anUnknownResponseNameOpensAsOverlap() {
        assertEquals(ChannelResponse.OVERLAP, ChannelRule.parse("es:hurt=DEFLECT").response);
        assertEquals("es:hurt", ChannelRule.parse("es:hurt=DEFLECT").channel);
    }

    /** A bare channel with no response at all is a row that reports. */
    @Test
    void aRowWithNoResponseIsAnOverlap() {
        ChannelRule read = ChannelRule.parse("es:trigger");

        assertEquals("es:trigger", read.channel);
        assertEquals(ChannelResponse.OVERLAP, read.response);
    }

    /** {@code copy()} is a copy — the list is deep-copied with the component that owns it. */
    @Test
    void copyingARuleDetachesIt() {
        ChannelRule original = new ChannelRule("es:attack", ChannelResponse.BLOCK);
        ChannelRule copy = original.copy();

        assertNotSame(original, copy);
        copy.channel = "es:trigger";
        copy.response = ChannelResponse.IGNORE;

        assertEquals("es:attack", original.channel);
        assertEquals(ChannelResponse.BLOCK, original.response);
    }
}
