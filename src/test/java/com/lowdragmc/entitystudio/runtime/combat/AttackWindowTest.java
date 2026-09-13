package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries.Contact;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AttackWindow} driven without a world: scripted sources and a query that records what it
 * was asked and answers what the test says. What is pinned is the loop itself — prime, sweep,
 * sub-step, count — which the game test then runs against real bodies.
 *
 * <p>Targets here are volumes on trees riding nothing ({@code Contact.entity() == null}), so the
 * once-per rule is kept per volume; that a body with three volumes is one hit is the game test's,
 * where there are bodies.
 */
class AttackWindowTest {

    private static final Quaternionf UPRIGHT = new Quaternionf();

    private static final EsShape BLADE = EsShape.sphere(0.5f);

    /** A source the test moves by hand. */
    private static final class Puppet implements AttackWindow.Source {
        double x, y, z;
        final Quaternionf rotation = new Quaternionf();
        boolean present = true;
        final ColliderComponent collider = new ColliderComponent();

        Puppet at(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        @Override
        public boolean sample(AttackWindow.Sample dest) {
            if (!present) {
                return false;
            }
            dest.x = x;
            dest.y = y;
            dest.z = z;
            dest.rotation.set(rotation);
            BLADE.scaled(1f, dest.shape);
            return true;
        }

        @Override
        public ColliderComponent collider() {
            return collider;
        }

        @Override
        public String bone() {
            return "";
        }
    }

    /** One question the query was asked. */
    record Asked(String kind, double fromX, double fromY, double fromZ, Quaternionf rotation,
                 double toX, double toY, double toZ) {
    }

    /** Answers casts and overlaps from a function of the question, and remembers every question. */
    private static final class Scripted implements AttackWindow.Query {
        final List<Asked> asked = new ArrayList<>();
        final List<Asked> plainAsked = new ArrayList<>();
        final List<Contact> answer = new ArrayList<>();
        Function<Asked, List<Contact>> script = q -> List.of();

        @Override
        public List<Contact> cast(EsShape shape, double fromX, double fromY, double fromZ, Quaternionf rotation,
                                  double toX, double toY, double toZ) {
            return ask(new Asked("cast", fromX, fromY, fromZ, new Quaternionf(rotation), toX, toY, toZ));
        }

        @Override
        public List<Contact> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
            return ask(new Asked("overlap", x, y, z, new Quaternionf(rotation), x, y, z));
        }

        /**
         * ⚠️ Kept in a list of its own, and that is not tidiness: every test below counts the
         * questions the <b>volume</b> layer was asked, and folding a second question per tick into
         * that list would make each of them count something else.
         */
        @Override
        public List<com.lowdragmc.entitystudio.runtime.combat.PlainBodies.PlainHit> plain(
                EsShape shape, double fromX, double fromY, double fromZ,
                double toX, double toY, double toZ) {
            plainAsked.add(new Asked("plain", fromX, fromY, fromZ, UPRIGHT, toX, toY, toZ));
            return List.of();
        }

        private List<Contact> ask(Asked question) {
            asked.add(question);
            answer.clear();
            answer.addAll(script.apply(question));
            return answer;
        }
    }

    private static Contact contact(ColliderComponent part, float fraction, boolean blocking) {
        return new Contact(part, null, new Vec3(fraction, 0, 0), new Vector3f(0, 1, 0), fraction, blocking);
    }

    private static AttackWindow.Context context() {
        return new AttackWindow.Context(null, null, HitPayload.of("Heavy", List.of()), "Heavy", 7, 3, true);
    }

    private static AttackWindow window(List<AttackWindow.Source> sources, Scripted query, List<Hit> hits,
                                       boolean sweep, float reHit, int maxHits) {
        return new AttackWindow(sources, query, hits::add, context(), sweep, reHit, maxHits);
    }

    @Test
    void beginPrimesEverySourceWithAnOverlapWhereItStands() {
        Puppet blade = new Puppet().at(1, 2, 3);
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);

        window.begin();

        assertEquals(1, query.asked.size());
        Asked asked = query.asked.get(0);
        assertEquals("overlap", asked.kind(), "a target already inside the blade counts at once");
        assertEquals(1.0, asked.fromX());
        assertEquals(2.0, asked.fromY());
        assertEquals(3.0, asked.fromZ());
        assertTrue(hits.isEmpty());
    }

    @Test
    void aTickSweepsFromTheLastSampleToThisOne() {
        Puppet blade = new Puppet().at(0, 0, 0);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);
        window.begin();
        query.asked.clear();

        blade.at(0, 0.2, 0);
        window.tick(0.05f);
        blade.at(0, 0.4, 0);
        window.tick(0.05f);

        assertEquals(2, query.asked.size());
        assertEquals(new Asked("cast", 0, 0, 0, UPRIGHT, 0, 0.2, 0), query.asked.get(0));
        assertEquals(new Asked("cast", 0, 0.2, 0, UPRIGHT, 0, 0.4, 0), query.asked.get(1),
                "the second sweep starts where the first ended");
    }

    /**
     * ⚠️ A blade that has not moved is <b>overlapped</b>, never swept through a segment of zero
     * length — the backend has no direction to cast along. It happens on every window's first
     * tick, because the dispatcher delivers BEGIN and TICK in one call.
     */
    @Test
    void aBladeThatHasNotMovedIsOverlappedRatherThanSweptThroughNothing() {
        Puppet blade = new Puppet().at(1, 2, 3);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);
        window.begin();

        window.tick(0.05f);   // the same dispatch's tick, as the dispatcher delivers it
        window.tick(0.05f);   // and a blade simply held still

        assertEquals(3, query.asked.size());
        for (Asked asked : query.asked) {
            assertEquals("overlap", asked.kind(), "nothing moved, so there is nothing to cast along");
        }

        blade.at(1, 2.00001, 3);   // ten micrometres is still standing still
        window.tick(0.05f);
        assertEquals("overlap", query.asked.get(3).kind());

        blade.at(1, 2.01, 3);
        window.tick(0.05f);
        assertEquals("cast", query.asked.get(4).kind(), "a centimetre is a swing");
    }

    @Test
    void withSweepOffEachTickOverlapsWhereTheBladeIs() {
        Puppet blade = new Puppet().at(0, 0, 0);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), false, 0f, 0);
        window.begin();
        query.asked.clear();

        blade.at(0, 0.2, 0);
        window.tick(0.05f);

        assertEquals(List.of(new Asked("overlap", 0, 0.2, 0, UPRIGHT, 0, 0.2, 0)), query.asked);
    }

    /**
     * ⚠️ <b>The plain bodies of a tick are asked about over the same segment as the volumes</b> —
     * a cow has no volume of ours and is met as its own box ({@code PlainBodies}), which is how
     * almost everything in Minecraft is hit at all. What this pins is the wiring and the two points;
     * that the box test itself is right is the game test's, where there are real entities.
     */
    @Test
    void thePlainBodiesOfATickAreAskedForOverTheSameSegment() {
        Puppet blade = new Puppet().at(0, 0, 0);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);

        window.begin();
        assertEquals(List.of(new Asked("plain", 0, 0, 0, UPRIGHT, 0, 0, 0)), query.plainAsked,
                "priming asks about them where it stands");

        query.asked.clear();
        query.plainAsked.clear();
        blade.at(0, 0.2, 0);
        window.tick(0.05f);

        assertEquals(List.of(new Asked("cast", 0, 0, 0, UPRIGHT, 0, 0.2, 0)), query.asked);
        assertEquals(List.of(new Asked("plain", 0, 0, 0, UPRIGHT, 0, 0.2, 0)), query.plainAsked,
                "and the tick asks over the same segment the volumes were swept along, once");
    }

    @Test
    void whatTheSweepMeetsBecomesHitsWithThePartAndThePayload() {
        Puppet blade = new Puppet();
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        query.script = q -> q.kind().equals("cast") ? List.of(contact(chest, 0.25f, false)) : List.of();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);
        window.begin();

        blade.at(0, 1, 0);
        window.tick(0.05f);

        assertEquals(1, hits.size());
        Hit hit = hits.get(0);
        assertSame(chest, hit.targetPart());
        assertSame(blade.collider, hit.source(), "which volume of the attacker did it");
        assertEquals(0.25f, hit.fraction(), 1e-6f);
        assertEquals("Heavy", hit.window());
        assertEquals("Heavy", hit.payload().tag());
        assertEquals(7, hit.windowId());
        assertEquals(3, hit.montageInstanceId());
        assertTrue(hit.authority());
        assertTrue(hit.firstHitOnTarget());
        assertFalse(hit.blocked());
        assertEquals(1, window.hits());
    }

    @Test
    void aTargetTheBladeStaysInIsHitOncePerWindow() {
        Puppet blade = new Puppet();
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        // met on every question: an overlap answers at zero, a cast partway along
        query.script = q -> List.of(contact(chest, q.kind().equals("overlap") ? 0f : 0.5f, false));
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);

        window.begin();   // the prime overlap meets it: hit one, at fraction zero
        for (int i = 0; i < 10; i++) {
            blade.at(0, i * 0.1, 0);
            window.tick(0.05f);
        }

        assertEquals(1, hits.size(), "ten ticks in the body, one hit");
        assertEquals(0f, hits.get(0).fraction(), "the one that counted was the prime");
    }

    @Test
    void aReHitIntervalHitsAgainAndSaysItIsNotTheFirst() {
        Puppet blade = new Puppet();
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        query.script = q -> List.of(contact(chest, 0.5f, false));
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0.2f, 0);

        window.begin();   // t = 0: hit
        for (int i = 1; i <= 8; i++) {
            window.tick(0.05f);   // t = 0.05 … 0.4: hits at 0.2 and 0.4
        }

        assertEquals(3, hits.size(), "at 0, 0.2 and 0.4 seconds");
        assertTrue(hits.get(0).firstHitOnTarget());
        assertFalse(hits.get(1).firstHitOnTarget(), "a re-hit knows it is one");
        assertFalse(hits.get(2).firstHitOnTarget());
    }

    @Test
    void maxHitsStopsTheWindowAndItsRemainingCasts() {
        Puppet left = new Puppet();
        Puppet right = new Puppet();
        Scripted query = new Scripted();
        query.script = q -> List.of(contact(new ColliderComponent(), 0.1f, false),
                contact(new ColliderComponent(), 0.2f, false));   // two fresh targets per question
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(left, right), query, hits, true, 0f, 3);

        window.begin();
        window.tick(0.05f);
        window.tick(0.05f);

        assertEquals(3, hits.size(), "capped at three across both blades");
        assertEquals(2, query.asked.size(), "and the query is not even asked once the cap is reached");
    }

    @Test
    void aBlockingContactIsAHitThatSaysSo() {
        Puppet blade = new Puppet();
        ColliderComponent shield = new ColliderComponent();
        Scripted query = new Scripted();
        query.script = q -> q.kind().equals("cast") ? List.of(contact(shield, 0.3f, true)) : List.of();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);
        window.begin();
        blade.at(1, 0, 0);
        window.tick(0.05f);

        assertEquals(1, hits.size());
        assertTrue(hits.get(0).blocked(), "the shield case: a hit the script can answer with a parry");
    }

    /** ⚠️ The class note's chord: a big turn between two samples is swept in pieces. */
    @Test
    void aFastTurnIsSweptInSubstepsWithInterpolatedPositionsAndRotations() {
        Puppet blade = new Puppet().at(0, 0, 0);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);
        window.begin();
        query.asked.clear();

        blade.at(1, 0, 0);
        blade.rotation.rotationY((float) Math.toRadians(90));   // a quarter turn in one tick
        window.tick(0.05f);

        assertEquals(3, query.asked.size(), "90° at 30° a piece");
        Asked first = query.asked.get(0);
        Asked second = query.asked.get(1);
        Asked third = query.asked.get(2);
        assertEquals(0.0, first.fromX(), 1e-9);
        assertEquals(1.0 / 3, first.toX(), 1e-9);
        assertEquals(1.0 / 3, second.fromX(), 1e-9);
        assertEquals(2.0 / 3, second.toX(), 1e-9);
        assertEquals(2.0 / 3, third.fromX(), 1e-9);
        assertEquals(1.0, third.toX(), 1e-9);
        assertEquals(0f, yawDegrees(first.rotation()), 1e-3f, "the first piece at the old turn");
        assertEquals(30f, yawDegrees(second.rotation()), 1e-2f, "the second a third of the way round");
        assertEquals(60f, yawDegrees(third.rotation()), 1e-2f);
    }

    @Test
    void aSubstepHitReportsItsFractionAlongTheWholeTick() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent target = new ColliderComponent();
        Scripted query = new Scripted();
        query.script = q -> q.kind().equals("cast") && q.fromX() > 0.5 ? List.of(contact(target, 0.5f, false)) : List.of();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);
        window.begin();

        blade.at(1, 0, 0);
        blade.rotation.rotationY((float) Math.toRadians(90));
        window.tick(0.05f);

        assertEquals(1, hits.size());
        assertEquals(2f / 3 + 0.5f / 3, hits.get(0).fraction(), 1e-5f,
                "halfway through the third of three pieces");
    }

    /**
     * The count follows the <b>short way round</b>, which is the way the slerp goes: two
     * orientations are never more than a half turn apart, so a "359°" swing is a one-degree one
     * and six pieces is the most a tick can take.
     */
    @Test
    void theTurnIsSubsteppedByThirtyDegreesTheShortWayRound() {
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf()));
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(29))));
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(30))));
        assertEquals(2, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(31))));
        assertEquals(4, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(100))));
        assertEquals(6, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(180))));
        assertEquals(AttackWindow.MAX_SUBSTEPS, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(180))));
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(359))));
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf(Float.NaN, 0, 0, 1)),
                "a not-a-number turn is one cast, not none and not a hang");
    }

    /** A source with nowhere to be is skipped, and starts afresh where it reappears. */
    @Test
    void aSourceThatVanishesIsPrimedAgainWhereItComesBack() {
        Puppet blade = new Puppet().at(0, 0, 0);
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);
        window.begin();
        query.asked.clear();

        blade.present = false;
        window.tick(0.05f);
        assertTrue(query.asked.isEmpty(), "nothing to ask about");

        blade.present = true;
        blade.at(5, 0, 0);
        window.tick(0.05f);
        assertEquals(List.of(new Asked("overlap", 5, 0, 0, UPRIGHT, 5, 0, 0)), query.asked,
                "an overlap where it reappeared, not a sweep from where it was");

        blade.at(5, 1, 0);
        window.tick(0.05f);
        assertEquals(new Asked("cast", 5, 0, 0, UPRIGHT, 5, 1, 0), query.asked.get(1));
    }

    @Test
    void aSourceAbsentAtBeginIsPrimedOnTheFirstTickItIsThere() {
        Puppet blade = new Puppet().at(0, 0, 0);
        blade.present = false;
        Scripted query = new Scripted();
        AttackWindow window = window(List.of(blade), query, new ArrayList<>(), true, 0f, 0);
        window.begin();
        assertTrue(query.asked.isEmpty());

        blade.present = true;
        window.tick(0.05f);
        assertEquals("overlap", query.asked.get(0).kind());
    }

    /** ⚠️ Doc 32 §3.7: a tick in which the blade meets nothing allocates nothing. */
    @Test
    void aTickThatMeetsNothingAllocatesNothing() {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        Puppet blade = new Puppet();
        Puppet tip = new Puppet();
        AttackWindow.Query silent = new AttackWindow.Query() {
            private final List<Contact> nothing = new ArrayList<>();

            @Override
            public List<Contact> cast(EsShape shape, double fromX, double fromY, double fromZ, Quaternionf rotation,
                                      double toX, double toY, double toZ) {
                return nothing;
            }

            @Override
            public List<Contact> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
                return nothing;
            }
        };
        AttackWindow window = new AttackWindow(List.of(blade, tip), silent, hit -> {
        }, context(), true, 0f, 0);
        window.begin();
        for (int i = 0; i < 2000; i++) {   // warm up
            swing(blade, tip, i);
            window.tick(0.05f);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 10_000; i++) {
            swing(blade, tip, i);
            window.tick(0.05f);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 16_000, "ten thousand ticks of two blades allocated " + allocated + " bytes");
    }

    private static void swing(Puppet blade, Puppet tip, int i) {
        blade.at(i * 0.1, 0, 0);
        blade.rotation.rotationY((float) Math.toRadians(i * 45 % 360));   // a sub-stepped turn each tick
        tip.at(0, i * 0.1, 0);
    }

    private static float yawDegrees(Quaternionf rotation) {
        return (float) Math.toDegrees(2.0 * Math.atan2(rotation.y, rotation.w));
    }
}
