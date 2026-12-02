package com.lowdragmc.entitystudio.core.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Per-field replication: which fields moved, and only those on the wire.
 *
 * <p>The properties here are the ones that fail silently. A change that is not reported is a client
 * that is quietly out of date about one value; a change that is reported when there was none is
 * every entity in the world sending every tick for ever, and neither shows up as an exception.
 */
class ESStateSchemaTest {

    /** Something with one of each kind, so the interactions between them are observable. */
    private static final class Subject {
        boolean flag;
        int count;
        float exact;
        float rough;
        String name = "";
        final Vector3f normal = new Vector3f();
        String opaque = "";
    }

    private static ESStateSchema<Subject> schema() {
        return ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .varInt("count", ESStateField.NET, s -> s.count, (s, v) -> s.count = v)
                .f32("exact", ESStateField.NET, s -> s.exact, (s, v) -> s.exact = v)
                .f32q("rough", ESStateField.NET, 100f, s -> s.rough, (s, v) -> s.rough = v)
                .utf("name", ESStateField.SAVE, s -> s.name, (s, v) -> s.name = v)
                .unitVec3("normal", ESStateField.NET, s -> s.normal)
                .custom("opaque", ESStateField.NET, (s, out) -> out.utf(s.opaque), (s, in) -> s.opaque = in.utf())
                .build();
    }

    @Test
    void everyFieldRoundTrips() {
        ESStateSchema<Subject> schema = schema();
        Subject sent = new Subject();
        sent.flag = true;
        sent.count = -9;
        sent.exact = 1.2345f;
        sent.rough = 0.37f;
        sent.name = "boss";
        sent.normal.set(0f, 1f, 0f);
        sent.opaque = "table";

        ESStateBytes wire = new ESStateBytes();
        schema.write(sent, schema.allMask(), wire);

        Subject got = new Subject();
        schema.read(got, schema.allMask(), ESStateBytes.reading(wire.toByteArray()));
        assertEquals(true, got.flag);
        assertEquals(-9, got.count);
        assertEquals(1.2345f, got.exact);
        assertEquals(0.37f, got.rough, 0.005f);
        assertEquals("boss", got.name);
        assertEquals(1f, got.normal.y, 0.01f);
        assertEquals("table", got.opaque);
    }

    /** Nothing has been published, so the first capture is everything — not "nothing changed". */
    @Test
    void aShadowStartsUnknownRatherThanAtTheDefaults() {
        ESStateSchema<Subject> schema = schema();
        ESStateShadow shadow = schema.newShadow();
        assertEquals(
                schema.allMask(),
                schema.capture(new Subject(), schema.allMask(), shadow, new ESStateBytes()),
                "a subject at its defaults still has to be sent the first time");
        assertEquals(
                0L, schema.capture(new Subject(), schema.allMask(), shadow, new ESStateBytes()), "and not the second");
    }

    @Test
    void onlyTheFieldsThatMovedAreReported() {
        ESStateSchema<Subject> schema = schema();
        Subject subject = new Subject();
        ESStateShadow shadow = schema.newShadow();
        ESStateBytes scratch = new ESStateBytes();
        schema.capture(subject, schema.allMask(), shadow, scratch);

        subject.count = 3;
        subject.opaque = "changed";
        long changed = schema.capture(subject, schema.allMask(), shadow, scratch);
        assertEquals(2, Long.bitCount(changed));
        assertEquals("count", schema.field(Long.numberOfTrailingZeros(changed)).name());
        assertTrue(
                nameOf(schema, changed).contains("opaque"),
                "a custom field is compared by the bytes it would send, not by identity");
        assertFalse(nameOf(schema, changed).contains("flag"));
    }

    /**
     * A quantised field compares the value it would send. Otherwise noise below the quantum is traffic: a float that
     * wobbles in its sixth decimal would report a change every tick and encode to the same bytes every time, which is a
     * message per tick per entity to say nothing.
     */
    @Test
    void aQuantisedFieldIgnoresChangeBelowItsQuantum() {
        ESStateSchema<Subject> schema = schema();
        Subject subject = new Subject();
        ESStateShadow shadow = schema.newShadow();
        ESStateBytes scratch = new ESStateBytes();
        subject.rough = 0.5f;
        schema.capture(subject, schema.allMask(), shadow, scratch);

        subject.rough = 0.5001f;
        assertEquals(
                0L,
                schema.capture(subject, schema.allMask(), shadow, scratch),
                "below 1/100, so it is the same value on the wire");

        subject.rough = 0.52f;
        assertNotEquals(0L, schema.capture(subject, schema.allMask(), shadow, scratch));
    }

    /** The same for a direction: a normal that rotates by a thousandth of a degree is not news. */
    @Test
    void aDirectionIgnoresChangeBelowItsQuantum() {
        ESStateSchema<Subject> schema = schema();
        Subject subject = new Subject();
        ESStateShadow shadow = schema.newShadow();
        ESStateBytes scratch = new ESStateBytes();
        subject.normal.set(0f, 1f, 0f);
        schema.capture(subject, schema.allMask(), shadow, scratch);

        subject.normal.set(0.0001f, 0.9999f, 0f);
        assertEquals(0L, schema.capture(subject, schema.allMask(), shadow, scratch));

        subject.normal.set(0.5f, 0.866f, 0f);
        assertNotEquals(0L, schema.capture(subject, schema.allMask(), shadow, scratch));
    }

    /** A direction is three bytes, not twelve. */
    @Test
    void aDirectionCostsThreeBytes() {
        ESStateSchema<Subject> schema = schema();
        Subject subject = new Subject();
        subject.normal.set(0f, 1f, 0f);
        ESStateBytes only = new ESStateBytes();
        schema.write(subject, 1L << indexOf(schema, "normal"), only);
        assertEquals(3, only.size());
    }

    @Test
    void theMasksSaySomethingDifferentFromEachOther() {
        ESStateSchema<Subject> schema = schema();
        assertEquals(0L, schema.netMask() & (1L << indexOf(schema, "name")), "declared SAVE only");
        assertEquals(0L, schema.saveMask() & (1L << indexOf(schema, "flag")), "declared NET only");
        assertEquals(schema.allMask(), schema.netMask() | schema.saveMask() | schema.allMask());
    }

    /**
     * An owner-only field is nobody else's: it is out of the watchers' mask even when it also says
     * NET, and a forgotten one is sent again.
     */
    @Test
    void anOwnerFieldIsKeptOutOfWhatWatchersAreSent() {
        ESStateSchema<Subject> schema = ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .utf("name", ESStateField.OWNER, s -> s.name, (s, v) -> s.name = v)
                .varInt("count", ESStateField.NET | ESStateField.OWNER, s -> s.count, (s, v) -> s.count = v)
                .build();
        assertEquals(0b001L, schema.netMask(), "the watchers get the NET field alone");
        assertEquals(0b110L, schema.ownerMask(), "OWNER wins over NET");

        Subject subject = new Subject();
        ESStateShadow shadow = schema.newShadow();
        ESStateBytes scratch = new ESStateBytes();
        assertEquals(0b110L, schema.capture(subject, schema.ownerMask(), shadow, scratch));
        assertEquals(0L, schema.capture(subject, schema.ownerMask(), shadow, scratch), "published once");
        shadow.forget(schema.ownerMask());
        assertEquals(
                0b110L,
                schema.capture(subject, schema.ownerMask(), shadow, scratch),
                "forgotten, so a new owner hears it all");
        assertEquals(
                0b001L,
                schema.capture(subject, schema.netMask(), shadow, scratch),
                "and the watchers' field was never touched by the forgetting");
    }

    /** An opt-in field is out of the watchers' mask: whether it goes is the instance's to say, not the class's. */
    @Test
    void anOptInFieldIsKeptOutOfTheWatchersMask() {
        ESStateSchema<Subject> schema = ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.OPT_IN, s -> s.flag, (s, v) -> s.flag = v)
                .varInt("count", ESStateField.NET, s -> s.count, (s, v) -> s.count = v)
                .build();
        assertEquals(0b10L, schema.netMask());
        assertEquals(0b01L, schema.optInMask());
        assertEquals(0L, schema.ownerMask() | schema.saveMask());
    }

    /** A place and the turn a replicated object sends, read back through setters, as they travel. */
    private static final class Placed {
        final Vector3f position = new Vector3f();
        final Quaternionf rotation = new Quaternionf();
        int writes;
    }

    private static ESStateSchema<Placed> placed() {
        return ESStateSchema.<Placed>builder()
                .vec3q("position", ESStateField.NET, 1024f, p -> p.position, (p, x, y, z) -> {
                    p.position.set(x, y, z);
                    p.writes++;
                })
                .rotation("rotation", ESStateField.NET, p -> p.rotation, (p, q) -> {
                    p.rotation.set(q);
                    p.writes++;
                })
                .build();
    }

    /** A position to 1/1024 in a few bytes, compared as sent, and handed to its holder through the setter. */
    @Test
    void aQuantisedPositionIsSmallAndIgnoresItsNoise() {
        ESStateSchema<Placed> schema = placed();
        Placed sent = new Placed();
        sent.position.set(0.25f, 0f, -1.5f);
        long position = 1L << indexOf(schema, "position");
        ESStateBytes wire = new ESStateBytes();
        schema.write(sent, position, wire);
        assertEquals(5, wire.size(), "two, one and two bytes");
        Placed received = new Placed();
        schema.read(received, position, ESStateBytes.reading(wire.toByteArray()));
        assertEquals(1, received.writes, "through the setter, once");
        assertTrue(received.position.distance(sent.position) < 1f / 2048f);

        ESStateShadow shadow = schema.newShadow();
        ESStateBytes scratch = new ESStateBytes();
        schema.capture(sent, position, shadow, scratch);
        sent.position.x += 0.0003f;
        assertEquals(0L, schema.capture(sent, position, shadow, scratch), "under the quantum");
        sent.position.x += 0.002f;
        assertEquals(position, schema.capture(sent, position, shadow, scratch));
    }

    /**
     * A rotation in four bytes, within a third of a degree of every turn; the identity exact; {@code q} and {@code -q},
     * the same turn, the same bytes; nothing at all, the identity rather than noise.
     */
    @Test
    void aRotationIsFourBytesAndCloseEverywhere() {
        ESStateSchema<Placed> schema = placed();
        long rotation = 1L << indexOf(schema, "rotation");
        java.util.Random random = new java.util.Random(7);
        float worst = 0f;
        for (int i = 0; i < 2000; i++) {
            Placed sent = new Placed();
            sent.rotation
                    .set(
                            (float) random.nextGaussian(),
                            (float) random.nextGaussian(),
                            (float) random.nextGaussian(),
                            (float) random.nextGaussian())
                    .normalize();
            ESStateBytes wire = new ESStateBytes();
            schema.write(sent, rotation, wire);
            assertEquals(4, wire.size());
            Placed received = new Placed();
            schema.read(received, rotation, ESStateBytes.reading(wire.toByteArray()));
            worst = Math.max(worst, degreesBetween(sent.rotation, received.rotation));
        }
        assertTrue(worst < 1f / 3f, "worst " + worst + "°");

        assertEquals(
                new Quaternionf(),
                ESStateField.RotationField.unpack(
                        ESStateField.RotationField.pack(new Quaternionf()), new Quaternionf()),
                "no turn comes back as no turn");
        Quaternionf turn = new Quaternionf().rotateYXZ(0.4f, -1.1f, 0.2f);
        assertEquals(
                ESStateField.RotationField.pack(turn), ESStateField.RotationField.pack(new Quaternionf(turn).mul(-1f)));
        assertEquals(
                ESStateField.RotationField.pack(new Quaternionf()),
                ESStateField.RotationField.pack(new Quaternionf(0f, 0f, 0f, 0f)));
        assertEquals(
                ESStateField.RotationField.pack(new Quaternionf()),
                ESStateField.RotationField.pack(new Quaternionf(Float.NaN, 0f, 0f, 1f)));
    }

    private static float degreesBetween(Quaternionf a, Quaternionf b) {
        return (float) Math.toDegrees(2.0 * Math.acos(Math.min(1f, Math.abs(a.dot(b)))));
    }

    /** Appending never renumbers, so a mask captured against the shorter schema still means it. */
    @Test
    void theDigestCoversAPrefixSoAppendingStaysReadable() {
        ESStateSchema<Subject> shorter = ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .build();
        ESStateSchema<Subject> longer = ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .varInt("count", ESStateField.NET, s -> s.count, (s, v) -> s.count = v)
                .build();
        assertEquals(shorter.digest(1), longer.digest(1), "the field that existed hashes the same");
        assertNotEquals(shorter.digest(1), longer.digest(2));

        ESStateSchema<Subject> renamed = ESStateSchema.<Subject>builder()
                .bool("banner", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .build();
        assertNotEquals(shorter.digest(1), renamed.digest(1), "a rename is a different shape");
    }

    // ---- embedding, which is how a feature's own state joins its owner's ----

    private static final class Inner {
        int charge;
        boolean secret;
    }

    private static final class Outer {
        Inner inner;

        Inner live() {
            if (inner == null) {
                inner = new Inner();
            }
            return inner;
        }
    }

    private static final Inner DEFAULTS = new Inner();

    private static ESStateSchema<Inner> innerSchema() {
        return ESStateSchema.<Inner>builder()
                .varInt("charge", ESStateField.NET, i -> i.charge, (i, v) -> i.charge = v)
                .bool("secret", 0, i -> i.secret, (i, v) -> i.secret = v)
                .build();
    }

    /**
     * The folded schema keeps its own declarations, narrowed by the fold.
     *
     * <p>This is what makes a third-party {@code MoveStateBlock} replicate by declaring itself: its
     * fields become the mover's fields, its {@code NET} flags decide what a watcher sees, and the
     * fold decides the most a watcher could ever see.
     */
    @Test
    void anEmbeddedSchemaKeepsItsOwnFlagsNarrowedByTheFold() {
        ESStateSchema<Outer> outer = ESStateSchema.<Outer>builder()
                .embed("inner", innerSchema(), ESStateField.NET, Outer::live, o -> o.inner == null ? DEFAULTS : o.inner)
                .build();
        assertEquals(2, outer.size());
        assertEquals("inner.charge", outer.field(0).name());
        assertEquals(1L, outer.netMask(), "only the field that declared NET, and only it");
        assertEquals(3L, outer.allMask(), "but a replay still gets both");
    }

    /**
     * Peeking must not create. Asking what a mover that never touched the ground is standing
     * on should be answered with the defaults, not by giving it a floor.
     */
    @Test
    void peekingAtAnAbsentSubObjectDoesNotCreateIt() {
        ESStateSchema<Outer> outer = ESStateSchema.<Outer>builder()
                .embed(
                        "inner",
                        innerSchema(),
                        ESStateField.NET | ESStateField.SAVE,
                        Outer::live,
                        o -> o.inner == null ? DEFAULTS : o.inner)
                .build();
        Outer empty = new Outer();
        ESStateBytes wire = new ESStateBytes();
        outer.write(empty, outer.allMask(), wire);
        assertEquals(null, empty.inner, "writing did not give it one");

        outer.capture(empty, outer.allMask(), outer.newShadow(), new ESStateBytes());
        assertEquals(null, empty.inner, "and neither did comparing it");

        Outer receiver = new Outer();
        outer.read(receiver, outer.allMask(), ESStateBytes.reading(wire.toByteArray()));
        assertTrue(receiver.inner != null, "but reading has to have somewhere to put the value");
        assertEquals(0, receiver.inner.charge);
    }

    private static final class Middle {
        Inner inner;

        Inner live() {
            if (inner == null) {
                inner = new Inner();
            }
            return inner;
        }
    }

    private static final class Top {
        final Middle middle = new Middle();

        Inner live() {
            return middle.live();
        }
    }

    /**
     * Two folds deep, which is the shape that actually ships. A mover's schema folds in {@code MoveState}'s, which has
     * already folded in each block's, so every block field reaches its value through two projections. Those are composed
     * rather than stacked — measured: stacking cost 40% of the publish path — and composing is exactly where the two
     * accessors can be crossed over without any single-level test noticing. Reading a value through the pair proves they
     * compose; the absent sub-object proves the right one was used.
     */
    @Test
    void aTwiceFoldedSchemaComposesWithoutCreatingWhatItPeeksAt() {
        ESStateSchema<Middle> middle = ESStateSchema.<Middle>builder()
                .embed(
                        "inner",
                        innerSchema(),
                        ESStateField.NET | ESStateField.SAVE,
                        Middle::live,
                        m -> m.inner == null ? DEFAULTS : m.inner)
                .build();
        ESStateSchema<Top> top = ESStateSchema.<Top>builder()
                .embed("middle", middle, ESStateField.NET | ESStateField.SAVE, t -> t.middle, t -> t.middle)
                .build();
        assertEquals("middle.inner.charge", top.field(0).name());

        Top empty = new Top();
        ESStateBytes wire = new ESStateBytes();
        top.write(empty, top.allMask(), wire);
        assertNull(empty.middle.inner, "writing two folds deep must not create the sub-object");
        top.capture(empty, top.allMask(), top.newShadow(), new ESStateBytes());
        assertNull(empty.middle.inner, "and neither must comparing it");

        Top sender = new Top();
        sender.live().charge = 5;
        wire.clear();
        top.write(sender, top.allMask(), wire);
        Top receiver = new Top();
        top.read(receiver, top.allMask(), ESStateBytes.reading(wire.toByteArray()));
        assertNotNull(receiver.middle.inner, "but reading has to have somewhere to put the value");
        assertEquals(5, receiver.middle.inner.charge, "and it is the value that was sent");
    }

    /** Sixty-four is the ceiling, and it says what to do instead. */
    @Test
    void aSchemaCannotGrowPastTheMask() {
        ESStateSchema.Builder<Subject> builder = ESStateSchema.builder();
        for (int i = 0; i < ESStateSchema.MAX_FIELDS; i++) {
            builder.bool("f" + i, ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v);
        }
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> builder.bool("one too many", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v));
        assertTrue(thrown.getMessage().contains("split the component"));
    }

    // ---- onRep ----

    /**
     * Only fields with an onRep are reported, and only when the read left them holding something else: a value the copy
     * already held, or a quantised one moving under its quantum, is not a change. The rest are read all the same.
     */
    @Test
    void readChangedReportsTheOnRepFieldsWhoseValueMoved() {
        ESStateSchema<Subject> schema = ESStateSchema.<Subject>builder()
                .varInt("count", ESStateField.NET, s -> s.count, (s, v) -> s.count = v)
                .onRep(s -> {})
                .f32q("rough", ESStateField.NET, 100f, s -> s.rough, (s, v) -> s.rough = v)
                .onRep(s -> {})
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .build();
        assertEquals(0b011L, schema.onRepMask());

        Subject sent = new Subject();
        sent.count = 4;
        sent.flag = true;
        Subject copy = new Subject();
        assertEquals(0b001L, readChanged(schema, sent, copy));
        assertEquals(4, copy.count);
        assertTrue(copy.flag, "no onRep, still read");

        assertEquals(0L, readChanged(schema, sent, copy), "the same message again");

        copy.count = 9;
        sent.count = 9;
        assertEquals(0L, readChanged(schema, sent, copy), "the copy had set it itself");

        copy.rough = 0.5f;
        sent.rough = 0.5001f;
        assertEquals(0L, readChanged(schema, sent, copy), "under the quantum");
        sent.rough = 0.52f;
        assertEquals(0b010L, readChanged(schema, sent, copy));
    }

    private static class Base {}

    private static final class Derived extends Base {
        String label = "";
    }

    @Test
    void anOnRepThroughAViewRunsOnTheSubclass() {
        List<String> told = new ArrayList<>();
        ESStateSchema.Builder<Base> builder = ESStateSchema.builder();
        builder.as(Derived.class)
                .utf("label", ESStateField.NET, d -> d.label, (d, v) -> d.label = v)
                .onRep(d -> told.add(d.label));
        ESStateSchema<Base> schema = builder.build();
        assertEquals(1L, schema.onRepMask());

        Derived copy = new Derived();
        copy.label = "boss";
        schema.runOnRep(copy, 0);
        assertEquals(List.of("boss"), told);
    }

    /** Two folds deep, as a mover's blocks are: the onRep is the block's, run on the block. */
    @Test
    void anOnRepFoldedInRunsOnTheSubObject() {
        List<Integer> told = new ArrayList<>();
        ESStateSchema<Inner> inner = ESStateSchema.<Inner>builder()
                .varInt("charge", ESStateField.NET, i -> i.charge, (i, v) -> i.charge = v)
                .onRep(i -> told.add(i.charge))
                .bool("secret", 0, i -> i.secret, (i, v) -> i.secret = v)
                .build();
        ESStateSchema<Middle> middle = ESStateSchema.<Middle>builder()
                .embed("inner", inner, ESStateField.NET, Middle::live, m -> m.inner == null ? DEFAULTS : m.inner)
                .build();
        ESStateSchema<Top> top = ESStateSchema.<Top>builder()
                .embed("middle", middle, ESStateField.NET, t -> t.middle, t -> t.middle)
                .build();
        assertEquals(1L, top.onRepMask());

        Top sent = new Top();
        sent.live().charge = 5;
        Top copy = new Top();
        assertEquals(1L, readChanged(top, sent, copy));
        top.runOnRep(copy, 0);
        assertEquals(List.of(5), told);
    }

    /** Publishes one sub-object and reads into another, as a mover drawing the server's frames does. */
    private static final class Buffered {
        final Inner state = new Inner();
        final Inner received = new Inner();
    }

    @Test
    void anOnRepComparesWhereTheReadPutsTheValue() {
        List<Integer> told = new ArrayList<>();
        ESStateSchema<Inner> inner = ESStateSchema.<Inner>builder()
                .varInt("charge", ESStateField.NET, i -> i.charge, (i, v) -> i.charge = v)
                .onRep(i -> told.add(i.charge))
                .build();
        ESStateSchema<Buffered> schema = ESStateSchema.<Buffered>builder()
                .embed("", inner, ESStateField.NET, b -> b.received, b -> b.state)
                .build();
        Buffered sent = new Buffered();
        sent.state.charge = 5;
        Buffered copy = new Buffered();
        assertEquals(1L, readChanged(schema, sent, copy));
        assertEquals(5, copy.received.charge);
        assertEquals(0, copy.state.charge, "the read went into the buffer");
        schema.runOnRep(copy, 0);
        assertEquals(List.of(5), told, "and so is what the onRep is handed");
        assertEquals(0L, readChanged(schema, sent, copy), "the same again");
    }

    @Test
    void anOnRepBelongsToAFieldDeclaredRightThere() {
        assertThrows(IllegalStateException.class, () -> ESStateSchema.<Subject>builder()
                .onRep(s -> {}));
        assertThrows(IllegalStateException.class, () -> ESStateSchema.<Subject>builder()
                .bool("flag", ESStateField.NET, s -> s.flag, (s, v) -> s.flag = v)
                .onRep(s -> {})
                .onRep(s -> {}));
        assertThrows(IllegalStateException.class, () -> ESStateSchema.<Outer>builder()
                .embed("inner", innerSchema(), ESStateField.NET, Outer::live, o -> o.inner == null ? DEFAULTS : o.inner)
                .onRep(o -> {}));
        ESStateSchema.Builder<Base> builder = ESStateSchema.builder();
        builder.as(Derived.class).utf("label", ESStateField.NET, d -> d.label, (d, v) -> d.label = v);
        assertThrows(IllegalStateException.class, () -> builder.onRep(b -> {}), "only the view knows it as a Derived");
    }

    private static <T> long readChanged(ESStateSchema<T> schema, T from, T into) {
        ESStateBytes wire = new ESStateBytes();
        schema.write(from, schema.allMask(), wire);
        return schema.readChanged(
                into,
                schema.allMask(),
                ESStateBytes.reading(wire.toByteArray()),
                new ESStateBytes(),
                new ESStateBytes());
    }

    private static int indexOf(ESStateSchema<?> schema, String name) {
        for (int i = 0; i < schema.size(); i++) {
            if (schema.field(i).name().equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException(name);
    }

    private static String nameOf(ESStateSchema<?> schema, long mask) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < schema.size(); i++) {
            if ((mask & (1L << i)) != 0) {
                out.append(schema.field(i).name()).append(' ');
            }
        }
        return out.toString();
    }
}
