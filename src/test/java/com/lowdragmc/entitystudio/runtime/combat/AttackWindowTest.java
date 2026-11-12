package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link AttackWindow} driven without a world: scripted sources and a query that records what it
 * was asked and answers what the test says. What is pinned is the loop itself — prime, sweep,
 * sub-step, count — which the game test then runs against real bodies.
 *
 * <p>Targets here are volumes on trees riding nothing ({@code HitResult.entity() == null}), so the
 * once-per rule is kept per volume; that a body with three volumes is one hit is the game test's,
 * where there are bodies.
 */
class AttackWindowTest {

    private static final Quaternionf UPRIGHT = new Quaternionf();

    private static final EsShape BLADE = EsShape.sphere(0.5f);

    /** A source the test moves by hand. */
    private static class Puppet implements AttackWindow.Source {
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
    record Asked(
            String kind,
            double fromX,
            double fromY,
            double fromZ,
            Quaternionf rotation,
            double toX,
            double toY,
            double toZ) {}

    /** Answers casts and overlaps from a function of the question, and remembers every question. */
    private static final class Scripted implements AttackWindow.Query {
        final List<Asked> asked = new ArrayList<>();
        final List<HitResult> answer = new ArrayList<>();
        Function<Asked, List<HitResult>> script = q -> List.of();

        @Override
        public List<HitResult> cast(
                EsShape shape,
                double fromX,
                double fromY,
                double fromZ,
                Quaternionf rotation,
                double toX,
                double toY,
                double toZ) {
            return ask(new Asked("cast", fromX, fromY, fromZ, new Quaternionf(rotation), toX, toY, toZ));
        }

        @Override
        public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
            return ask(new Asked("overlap", x, y, z, new Quaternionf(rotation), x, y, z));
        }

        private List<HitResult> ask(Asked question) {
            asked.add(question);
            answer.clear();
            answer.addAll(script.apply(question));
            return answer;
        }
    }

    /** A volume met {@code fraction} of the way along, on a tree riding nothing. */
    private static HitResult contact(ColliderComponent part, float fraction, boolean blocking) {
        Vec3 at = new Vec3(fraction, 0, 0);
        return new HitResult(
                null,
                part,
                null,
                null,
                part.objectType(),
                at,
                at,
                new Vector3f(0, 1, 0),
                fraction,
                fraction,
                Vec3.ZERO,
                new Vec3(1, 0, 0),
                blocking,
                false,
                null);
    }

    private static final AttackActions ACTIONS = new AttackActions().setByCaller(GameplayTag.of("damage"), 7f);

    private static AttackInfo info() {
        return new AttackInfo(null, null, "Heavy", 7, 3, ACTIONS, true);
    }

    private static AttackWindow window(
            List<AttackWindow.Source> sources,
            Scripted query,
            List<Hit> hits,
            boolean sweep,
            float reHit,
            int maxHits) {
        return new AttackWindow(
                sources,
                query,
                hits::add,
                info(),
                new AttackRules().sweep(sweep).reHitSeconds(reHit).maxHits(maxHits));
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
        assertEquals(
                new Asked("cast", 0, 0.2, 0, UPRIGHT, 0, 0.4, 0),
                query.asked.get(1),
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

        window.tick(0.05f); // the same dispatch's tick, as the dispatcher delivers it
        window.tick(0.05f); // and a blade simply held still

        assertEquals(3, query.asked.size());
        for (Asked asked : query.asked) {
            assertEquals("overlap", asked.kind(), "nothing moved, so there is nothing to cast along");
        }

        blade.at(1, 2.00001, 3); // ten micrometres is still standing still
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

    @Test
    void whatTheSweepMeetsBecomesHitsWithThePartAndTheAttack() {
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
        assertSame(ACTIONS, hit.actions(), "what the attack does travels with each hit");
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

        window.begin(); // the prime overlap meets it: hit one, at fraction zero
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

        window.begin(); // t = 0: hit
        for (int i = 1; i <= 8; i++) {
            window.tick(0.05f); // t = 0.05 … 0.4: hits at 0.2 and 0.4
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
        query.script = q -> List.of(
                contact(new ColliderComponent(), 0.1f, false),
                contact(new ColliderComponent(), 0.2f, false)); // two fresh targets per question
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
        blade.rotation.rotationY((float) Math.toRadians(90)); // a quarter turn in one tick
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
        query.script =
                q -> q.kind().equals("cast") && q.fromX() > 0.5 ? List.of(contact(target, 0.5f, false)) : List.of();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);
        window.begin();

        blade.at(1, 0, 0);
        blade.rotation.rotationY((float) Math.toRadians(90));
        window.tick(0.05f);

        assertEquals(1, hits.size());
        assertEquals(2f / 3 + 0.5f / 3, hits.get(0).fraction(), 1e-5f, "halfway through the third of three pieces");
    }

    /**
     * The count follows the <b>short way round</b>, which is the way the slerp goes: two
     * orientations are never more than a half turn apart, so a "359°" swing is a one-degree one
     * and six pieces is the most a tick can take.
     */
    @Test
    void theTurnIsSubsteppedByThirtyDegreesTheShortWayRound() {
        assertEquals(1, AttackWindow.substeps(new Quaternionf(), new Quaternionf()));
        assertEquals(
                1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(29))));
        assertEquals(
                1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(30))));
        assertEquals(
                2, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(31))));
        assertEquals(
                4, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(100))));
        assertEquals(
                6, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(180))));
        assertEquals(
                AttackWindow.MAX_SUBSTEPS,
                AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(180))));
        assertEquals(
                1, AttackWindow.substeps(new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(359))));
        assertEquals(
                1,
                AttackWindow.substeps(new Quaternionf(), new Quaternionf(Float.NaN, 0, 0, 1)),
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
        assertEquals(
                List.of(new Asked("overlap", 5, 0, 0, UPRIGHT, 5, 0, 0)),
                query.asked,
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
        var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Puppet blade = new Puppet();
        Puppet tip = new Puppet();
        AttackWindow.Query silent = new AttackWindow.Query() {
            private final List<HitResult> nothing = new ArrayList<>();

            @Override
            public List<HitResult> cast(
                    EsShape shape,
                    double fromX,
                    double fromY,
                    double fromZ,
                    Quaternionf rotation,
                    double toX,
                    double toY,
                    double toZ) {
                return nothing;
            }

            @Override
            public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
                return nothing;
            }
        };
        AttackWindow window = new AttackWindow(List.of(blade, tip), silent, hit -> {}, info(), new AttackRules());
        window.begin();
        for (int i = 0; i < 2000; i++) { // warm up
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

    // ---- following the pose (AttackRules.followPose)

    /**
     * A blade swung about the origin, {@link #RADIUS} out, turning with its swing: each tick at {@link #degrees}, and
     * between two ticks round the arc — what a pose-carried source says ({@link AttackWindow.Source#sampleBetween}).
     */
    private static final class Swinger extends Puppet {
        static final double RADIUS = 1.5;
        float previousDegrees;
        float degrees;
        /** Where its in-between ends, against where its sample is — off by this, a source out of step. */
        double drift;

        Swinger swingTo(float degrees) {
            previousDegrees = this.degrees;
            this.degrees = degrees;
            place(this, degrees);
            return this;
        }

        private static void place(Puppet puppet, float degrees) {
            double radians = Math.toRadians(degrees);
            puppet.at(RADIUS * Math.sin(radians), 0, RADIUS * Math.cos(radians));
            puppet.rotation.rotationY((float) radians);
        }

        @Override
        public boolean sampleBetween(float alpha, AttackWindow.Sample dest) {
            double radians = Math.toRadians(previousDegrees + (degrees - previousDegrees) * alpha);
            dest.x = RADIUS * Math.sin(radians) + drift * alpha;
            dest.y = 0;
            dest.z = RADIUS * Math.cos(radians);
            dest.rotation.rotationY((float) radians);
            return true;
        }
    }

    /** Hits a part when a cast passes within {@code reach} of {@code (x, z)} on the ground. */
    private static Function<Asked, List<HitResult>> passing(double x, double z, double reach, ColliderComponent part) {
        return q -> {
            if (!q.kind().equals("cast")) {
                return List.of();
            }
            double dx = q.toX() - q.fromX();
            double dz = q.toZ() - q.fromZ();
            double length = dx * dx + dz * dz;
            double t =
                    length == 0 ? 0 : Math.max(0, Math.min(1, ((x - q.fromX()) * dx + (z - q.fromZ()) * dz) / length));
            double near = Math.hypot(q.fromX() + dx * t - x, q.fromZ() + dz * t - z);
            return near <= reach ? List.of(contact(part, (float) t, false)) : List.of();
        };
    }

    /**
     * ⭐ <b>A swing is swept along its arc</b>: 150° in one tick, the pieces cast from place to place round the circle
     * the blade drew — every end a radius out — and a body standing on that circle half way round is met. The straight
     * line between the two ticks passes 0.39 from the middle and misses it: the snow sword's war art, drawn through a
     * man its sweep passed by (2026-10-03).
     */
    @Test
    void aSwingThatFollowsItsPoseIsSweptRoundTheArc() {
        ColliderComponent man = new ColliderComponent();
        double radians = Math.toRadians(75);
        for (boolean follow : new boolean[] {true, false}) {
            Swinger blade = new Swinger().swingTo(0f);
            Scripted query = new Scripted();
            query.script = passing(Swinger.RADIUS * Math.sin(radians), Swinger.RADIUS * Math.cos(radians), 0.2, man);
            List<Hit> hits = new ArrayList<>();
            AttackWindow window =
                    new AttackWindow(List.of(blade), query, hits::add, info(), new AttackRules().followPose(follow));
            window.begin();
            query.asked.clear();
            blade.swingTo(150f);
            window.tick(0.05f);

            assertEquals(5, query.asked.size(), "as many pieces either way — a 150° turn in thirty-degree ones");
            if (follow) {
                for (Asked asked : query.asked) {
                    assertEquals(
                            Swinger.RADIUS,
                            Math.hypot(asked.fromX(), asked.fromZ()),
                            1e-6,
                            "every piece starts on the arc");
                    assertEquals(Swinger.RADIUS, Math.hypot(asked.toX(), asked.toZ()), 1e-6, "and ends on it");
                }
                assertEquals(1, hits.size(), "and the body on the arc is met");
            } else {
                Asked middle = query.asked.get(2);
                assertTrue(
                        Math.hypot(middle.fromX(), middle.fromZ()) < 0.7, "straight, the middle piece is on the chord");
                assertTrue(hits.isEmpty(), "and the body on the arc is passed by");
            }
        }
    }

    /**
     * ⚠️ Following costs no casts: the pieces are the straight sweep's, turn for turn — two for 60°, and one, swept
     * straight either way, for a turn of 30° or less.
     */
    @Test
    void followingCastsExactlyWhatTheStraightSweepCasts() {
        for (float degrees : new float[] {20f, 30f, 60f, 100f, 150f}) {
            int[] casts = new int[2];
            for (int follow = 0; follow < 2; follow++) {
                Swinger blade = new Swinger().swingTo(0f);
                Scripted query = new Scripted();
                AttackWindow window = new AttackWindow(
                        List.of(blade), query, hit -> {}, info(), new AttackRules().followPose(follow == 1));
                window.begin();
                query.asked.clear();
                blade.swingTo(degrees);
                window.tick(0.05f);
                casts[follow] = query.asked.size();
                if (follow == 1 && casts[1] > 1) {
                    for (Asked asked : query.asked) {
                        assertEquals(
                                Swinger.RADIUS, Math.hypot(asked.toX(), asked.toZ()), 1e-6, degrees + "°: on the arc");
                    }
                }
            }
            assertEquals(casts[0], casts[1], degrees + "°: as many casts either way");
            assertEquals(
                    AttackWindow.substeps(
                            new Quaternionf(), new Quaternionf().rotationY((float) Math.toRadians(degrees))),
                    casts[1],
                    degrees + "°");
        }
    }

    /**
     * ⚠️ A source whose in-between does not end where its own sample is — two captures out of step with the sweep's
     * samples — is swept straight, not along a path that would end somewhere else.
     */
    @Test
    void anInBetweenThatEndsElsewhereIsNotFollowed() {
        Swinger blade = new Swinger().swingTo(0f);
        Scripted query = new Scripted();
        AttackWindow window = new AttackWindow(List.of(blade), query, hit -> {}, info(), new AttackRules());
        window.begin();
        query.asked.clear();
        blade.drift = 0.5;
        blade.swingTo(150f);
        window.tick(0.05f);
        Asked middle = query.asked.get(2);
        assertTrue(Math.hypot(middle.fromX(), middle.fromZ()) < 0.7, "straight, as if it could not say");
    }

    /** Following allocates nothing a tick either: the in-between places are written into the window's own samples. */
    @Test
    void followingAPoseAllocatesNothingATick() {
        Swinger blade = new Swinger().swingTo(0f);
        List<HitResult> nothing = List.of();
        AttackWindow.Query silent = new AttackWindow.Query() {
            @Override
            public List<HitResult> cast(
                    EsShape shape,
                    double fromX,
                    double fromY,
                    double fromZ,
                    Quaternionf rotation,
                    double toX,
                    double toY,
                    double toZ) {
                return nothing;
            }

            @Override
            public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
                return nothing;
            }
        };
        AttackWindow window = new AttackWindow(List.of(blade), silent, hit -> {}, info(), new AttackRules());
        window.begin();
        var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < 2000; i++) {
            blade.swingTo(i * 150f % 360f);
            window.tick(0.05f);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 10_000; i++) {
            blade.swingTo(i * 150f % 360f);
            window.tick(0.05f);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 16_000, "ten thousand followed ticks allocated " + allocated + " bytes");
    }

    // ---- reported hits (doc 32 §10) ----

    /** A volume met at {@code point}, on a tree riding nothing — what a client's report names. */
    private static HitResult met(ColliderComponent part, Vec3 point, float time) {
        return new HitResult(
                null,
                part,
                null,
                null,
                part.objectType(),
                point,
                point,
                new Vector3f(1, 0, 0),
                time,
                0.0,
                Vec3.ZERO,
                point,
                false,
                false,
                null);
    }

    private static AttackWindow reporting(
            List<AttackWindow.Source> sources, Scripted query, List<Hit> hits, AttackRules rules) {
        AttackWindow window = new AttackWindow(sources, query, hits::add, info(), rules);
        window.takeReports();
        window.begin();
        return window;
    }

    /** ⭐ The steering client's half: every hit the window lands is forwarded, with the source that met it. */
    @Test
    void aWindowForwardsEveryHitItLandsWithTheSourceThatMetIt() {
        Puppet left = new Puppet().at(0, 0, 0);
        Puppet right = new Puppet().at(5, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        // only the right blade's sweep meets the chest, and on every tick it moves
        query.script = q -> q.kind().equals("cast") && q.fromX() > 4 ? List.of(contact(chest, 0.5f, false)) : List.of();
        List<Hit> hits = new ArrayList<>();
        List<Integer> forwardedFrom = new ArrayList<>();
        List<Hit> forwarded = new ArrayList<>();
        AttackWindow window = window(List.of(left, right), query, hits, true, 0f, 0);
        window.forwardTo((hit, source) -> {
            forwarded.add(hit);
            forwardedFrom.add(source);
        });
        window.begin();

        for (int i = 1; i <= 3; i++) {
            left.at(0, i * 0.1, 0);
            right.at(5, i * 0.1, 0);
            window.tick(0.05f);
        }

        assertEquals(1, hits.size(), "three ticks through the chest, one hit");
        assertEquals(List.of(1), forwardedFrom, "forwarded once, as the second source's");
        assertSame(hits.get(0), forwarded.get(0), "the hit the sink was handed, after it");
    }

    @Test
    void aWindowThatTakesNoReportsRefusesThem() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = window(List.of(blade), query, hits, true, 0f, 0);
        window.begin();
        query.script = q -> List.of(contact(chest, 0f, false));

        assertEquals(
                AttackWindow.Verdict.REFUSED,
                window.admit(new AttackWindow.Report(0, met(chest, new Vec3(1, 1, 0), 0.5f), 0.5f), 1f));
        assertTrue(hits.isEmpty());
    }

    /**
     * ⭐⭐ <b>A report lands where this side finds the same body</b> — looked for around the reported point, through
     * the window's own query — and lands as the client saw it: its point, its fraction; this side's part.
     */
    @Test
    void aReportLandsWhereThisSideFindsTheSameBodyAtThePointTheClientSaw() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules());
        query.asked.clear();
        // this side's copy of the chest is a little off where the client drew it
        query.script = q -> q.kind().equals("overlap") ? List.of(contact(chest, 0f, false)) : List.of();

        Vec3 seen = new Vec3(2, 1, 0);
        assertEquals(
                AttackWindow.Verdict.LANDED,
                window.admit(new AttackWindow.Report(0, met(chest, seen, 0.25f), 0.4f), 1f));

        assertEquals(
                List.of(new Asked("overlap", 2, 1, 0, UPRIGHT, 2, 1, 0)),
                query.asked,
                "looked for where the client said it struck");
        assertEquals(1, hits.size());
        Hit hit = hits.get(0);
        assertTrue(hit.reported());
        assertTrue(hit.authority());
        assertTrue(hit.firstHitOnTarget());
        assertSame(chest, hit.targetPart());
        assertSame(blade.collider, hit.source());
        assertEquals(seen, hit.point(), "the point the client saw, not this side's copy's");
        assertEquals(0.4f, hit.fraction(), 1e-6f);
        assertEquals(1, window.hits());
    }

    @Test
    void aReportOfABodyThisSideDoesNotFindThereIsRefused() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        ColliderComponent somebodyElse = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules());
        AttackWindow.Report report = new AttackWindow.Report(0, met(chest, new Vec3(2, 1, 0), 0.5f), 0.5f);

        query.script = q -> List.of();
        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(report, 1f), "nothing there");
        query.script = q -> List.of(contact(somebodyElse, 0f, false));
        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(report, 1f), "somebody, but not who was reported");
        assertTrue(hits.isEmpty());
    }

    /** ⭐ One ledger: a body this side's own sweep struck is not struck again by the report of the same blow. */
    @Test
    void aReportAndTheWindowsOwnSweepGoThroughOneLedger() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules().reHitSeconds(0.2f));
        query.script = q -> List.of(contact(chest, 0.5f, false));
        blade.at(0, 0.1, 0);
        window.tick(0.05f);
        assertEquals(1, hits.size(), "this side's sweep struck it");
        // from here the chest is only found where the report says it was struck, never by the blade's own overlaps
        query.script =
                q -> q.kind().equals("overlap") && q.fromX() == 0.5 ? List.of(contact(chest, 0f, false)) : List.of();

        AttackWindow.Report report = new AttackWindow.Report(0, met(chest, new Vec3(0.5, 1, 0), 0.5f), 0.5f);
        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(report, 1f), "struck already, within the interval");

        for (int i = 0; i < 4; i++) {
            window.tick(0.05f);
        }
        assertEquals(1, hits.size());
        assertEquals(AttackWindow.Verdict.LANDED, window.admit(report, 1f), "past the re-hit interval it lands");
        assertFalse(hits.get(1).firstHitOnTarget());
        assertTrue(hits.get(1).reported());
    }

    @Test
    void theCapCountsReportsAsItCountsSweeps() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        ColliderComponent head = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules().maxHits(1));
        query.script = q -> List.of(contact(chest, 0f, false), contact(head, 0f, false));

        assertEquals(
                AttackWindow.Verdict.LANDED,
                window.admit(new AttackWindow.Report(0, met(chest, new Vec3(1, 1, 0), 0f), 0f), 1f));
        assertEquals(
                AttackWindow.Verdict.REFUSED,
                window.admit(new AttackWindow.Report(0, met(head, new Vec3(1, 2, 0), 0f), 0f), 1f));
        assertEquals(1, hits.size());
    }

    @Test
    void aReportFromASourceTheWindowDoesNotSwingOrOfABlockIsRefused() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules());
        query.script = q -> List.of(contact(chest, 0f, false));
        HitResult onChest = met(chest, new Vec3(1, 1, 0), 0f);

        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(new AttackWindow.Report(1, onChest, 0f), 1f));
        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(new AttackWindow.Report(-1, onChest, 0f), 1f));
        HitResult wall = new HitResult(
                null,
                null,
                BlockPos.ZERO,
                null,
                "es:world",
                Vec3.ZERO,
                Vec3.ZERO,
                new Vector3f(0, 1, 0),
                0f,
                0.0,
                Vec3.ZERO,
                Vec3.ZERO,
                true,
                false,
                null);
        assertEquals(AttackWindow.Verdict.REFUSED, window.admit(new AttackWindow.Report(0, wall, 0f), 1f));
        assertTrue(hits.isEmpty());
    }

    /**
     * ⚠️ A client wrote every number of a report: the point is checked, and the rest either is a number that can be
     * or is this side's own — a normal that is no direction, a fraction past one, a trace that is not a line.
     */
    @Test
    void aReportsNumbersAreOnlyTakenWhenTheyCanBe() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules().reHitSeconds(0.01f));
        query.script = q -> List.of(contact(chest, 0f, false)); // this side's own normal: (0, 1, 0)
        Vec3 seen = new Vec3(1, 1, 0);
        Vec3 nowhere = new Vec3(Double.POSITIVE_INFINITY, 0, 0);
        HitResult wild = new HitResult(
                null,
                chest,
                null,
                null,
                chest.objectType(),
                nowhere,
                seen,
                new Vector3f(Float.NaN, 0, 0),
                new Vector3f(3, 0, 0),
                Float.NaN,
                Double.NaN,
                nowhere,
                nowhere,
                false,
                true,
                null);

        assertEquals(AttackWindow.Verdict.LANDED, window.admit(new AttackWindow.Report(0, wild, 7f), 1f));

        Hit hit = hits.get(0);
        assertEquals(seen, hit.point());
        assertEquals(seen, hit.result().location(), "where it landed, not where the client said the shape stopped");
        assertEquals(new Vector3f(0, 1, 0), hit.normal(), "no direction: this side's own");
        assertEquals(new Vector3f(0, 1, 0), hit.result().impactNormal(), "three long: this side's own");
        assertEquals(1f, hit.fraction(), "held to one");
        assertEquals(0f, hit.result().time(), "not a number: zero");
        assertTrue(Double.isFinite(hit.result().distance()));
        assertEquals(seen, hit.result().traceEnd());
        assertTrue(Double.isFinite(hit.result().traceStart().x), "the trace drawn again here");
        assertFalse(hit.result().startPenetrating(), "this side's own");

        // the chest only where the report says, never by the blade's own overlap at the origin
        query.script = q -> q.fromX() == 1 ? List.of(contact(chest, 0f, false)) : List.of();
        window.tick(0.05f);
        assertEquals(1, hits.size());
        HitResult tidy = met(chest, seen, 0.25f);
        assertEquals(AttackWindow.Verdict.LANDED, window.admit(new AttackWindow.Report(0, tidy, 0.5f), 1f));
        assertEquals(new Vector3f(1, 0, 0), hits.get(1).normal(), "a direction the client gave is kept");
        assertEquals(0.5f, hits.get(1).fraction(), 1e-6f);
        assertEquals(0.25f, hits.get(1).result().time(), 1e-6f);
    }

    /** ⚠️ The server's copy goes on sweeping while it takes reports — the first-person case, doc 32 §10.5. */
    @Test
    void aWindowThatTakesReportsStillSweepsItsOwnCopy() {
        Puppet blade = new Puppet().at(0, 0, 0);
        ColliderComponent chest = new ColliderComponent();
        Scripted query = new Scripted();
        query.script = q -> q.kind().equals("cast") ? List.of(contact(chest, 0.5f, false)) : List.of();
        List<Hit> hits = new ArrayList<>();
        AttackWindow window = reporting(List.of(blade), query, hits, new AttackRules());

        blade.at(0, 1, 0);
        window.tick(0.05f);

        assertEquals(1, hits.size());
        assertFalse(hits.get(0).reported(), "its own sweep's");
    }

    private static void swing(Puppet blade, Puppet tip, int i) {
        blade.at(i * 0.1, 0, 0);
        blade.rotation.rotationY((float) Math.toRadians(i * 45 % 360)); // a sub-stepped turn each tick
        tip.at(0, i * 0.1, 0);
    }

    private static float yawDegrees(Quaternionf rotation) {
        return (float) Math.toDegrees(2.0 * Math.atan2(rotation.y, rotation.w));
    }
}
