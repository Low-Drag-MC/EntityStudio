package com.lowdragmc.entitystudio.runtime.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link AttackReports} without a world (doc 32 §10): which window a report goes to, how long a report waits for its
 * window and a closed window for its reports, and what an outbox sends up. The checks a report goes through are the
 * window's ({@code AttackWindowTest}); the wire and the reach are the game test's, where there are bodies.
 */
class AttackReportsTest {

    private static final AttackReports.Play SLASH = new AttackReports.Play("m/slash", 7);
    /** Montage instance 1 is the slash its client predicted; 2 is one the server played on its own. */
    private static final AttackReports.Plays PLAYS = id -> id == 1 ? SLASH : null;

    private final long[] now = {100};
    private final boolean[] posed = {true};
    private final List<Object[]> sent = new ArrayList<>();
    private final AttackReports reports = new AttackReports(
            PLAYS,
            () -> now[0],
            (play, source, notify, message) -> sent.add(new Object[] {play, source, notify, message}),
            () -> posed[0]);

    /** A blade that stands where it is told. */
    private static final class Blade implements AttackWindow.Source {
        final ColliderComponent collider = new ColliderComponent();

        @Override
        public boolean sample(AttackWindow.Sample dest) {
            dest.x = 0;
            dest.y = 0;
            dest.z = 0;
            dest.rotation.identity();
            EsShape.sphere(0.5f).scaled(1f, dest.shape);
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

    /** A query whose overlaps find {@code part} and nothing else; casts find nothing. */
    private static AttackWindow.Query finding(ColliderComponent part) {
        return new AttackWindow.Query() {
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
                return List.of();
            }

            @Override
            public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
                return List.of(on(part, new Vec3(x, y, z)));
            }
        };
    }

    private static HitResult on(ColliderComponent part, Vec3 point) {
        return new HitResult(
                null,
                part,
                null,
                null,
                part.objectType(),
                point,
                point,
                new Vector3f(0, 1, 0),
                0f,
                0.0,
                point,
                point,
                false,
                false,
                null);
    }

    /** A window that takes reports, its hits collected, with its blade's overlaps meeting nothing at its start. */
    private static AttackWindow window(ColliderComponent part, List<Hit> hits) {
        AttackWindow.Query finding = finding(part);
        AttackWindow.Query query = new AttackWindow.Query() {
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
                return List.of();
            }

            @Override
            public List<HitResult> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
                // the blade's own overlaps at the origin meet nothing; a report's, anywhere else, finds the part
                return x == 0 && y == 0 && z == 0 ? List.of() : finding.overlap(shape, x, y, z, rotation);
            }
        };
        AttackWindow window = new AttackWindow(
                List.of(new Blade()),
                query,
                hits::add,
                new AttackInfo(null, null, "Slash", 1, 1, new AttackActions(), true),
                new AttackRules());
        window.takeReports();
        window.begin();
        return window;
    }

    private static List<AttackWindow.Report> reportOn(ColliderComponent part) {
        return List.of(new AttackWindow.Report(0, on(part, new Vec3(1, 1, 0)), 0.5f));
    }

    @Test
    void aWindowOnAPlayNobodyPredictedTakesNoReports() {
        List<Hit> hits = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        assertFalse(reports.opened(2, "slash", 3, window(chest, hits), 1f));
        assertNull(reports.playOf(2));
        assertEquals(SLASH, reports.playOf(1));
    }

    @Test
    void aReportGoesToItsWindowAndLandsThere() {
        List<Hit> hits = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        AttackWindow window = window(chest, hits);
        assertTrue(reports.opened(1, "slash", 3, window, 1f));

        reports.receive(SLASH, "slash", 3, reportOn(chest));

        assertEquals(1, hits.size());
        assertTrue(hits.get(0).reported());
    }

    /** ⭐ Named by the play and the notify: a report about another play, another source or another event is not this window's. */
    @Test
    void aReportAboutAnotherPlayOrNotifyIsNotThatWindows() {
        List<Hit> hits = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        reports.opened(1, "slash", 3, window(chest, hits), 1f);

        reports.receive(new AttackReports.Play("m/slash", 8), "slash", 3, reportOn(chest));
        reports.receive(new AttackReports.Play("m/thrust", 7), "slash", 3, reportOn(chest));
        reports.receive(SLASH, "thrust", 3, reportOn(chest));
        reports.receive(SLASH, "slash", 4, reportOn(chest));

        assertTrue(hits.isEmpty());
    }

    /** A loop that opens the same window twice: the report is the newer one's. */
    @Test
    void aReportGoesToTheNewestWindowOnItsPlayAndNotify() {
        List<Hit> first = new ArrayList<>();
        List<Hit> second = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        AttackWindow older = window(chest, first);
        reports.opened(1, "slash", 3, older, 1f);
        reports.closed(older);
        now[0] += 5;
        reports.opened(1, "slash", 3, window(chest, second), 1f);

        reports.receive(SLASH, "slash", 3, reportOn(chest));

        assertTrue(first.isEmpty());
        assertEquals(1, second.size());
    }

    /** ⭐ A report that beats its window here is held, and handed over when the window opens — Unreal's replay. */
    @Test
    void aReportThatComesBeforeItsWindowIsHandedOverWhenItOpens() {
        List<Hit> hits = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        reports.receive(SLASH, "slash", 3, reportOn(chest));
        now[0] += AttackReports.GRACE_TICKS;

        reports.opened(1, "slash", 3, window(chest, hits), 1f);

        assertEquals(1, hits.size());
    }

    @Test
    void aReportHeldPastTheGraceIsGoneWhenItsWindowOpens() {
        List<Hit> hits = new ArrayList<>();
        ColliderComponent chest = new ColliderComponent();
        reports.receive(SLASH, "slash", 3, reportOn(chest));
        now[0] += AttackReports.GRACE_TICKS + 1;

        reports.opened(1, "slash", 3, window(chest, hits), 1f);

        assertTrue(hits.isEmpty());
    }

    /**
     * ⭐⭐ <b>A closed window takes reports for the grace</b> — the ordinary case: the server's copy of the animation
     * runs ahead of the body, so its window closes before the client's report of the same blow arrives.
     */
    @Test
    void aClosedWindowTakesReportsForTheGraceAndNotAfter() {
        ColliderComponent chest = new ColliderComponent();
        List<Hit> late = new ArrayList<>();
        AttackWindow lateWindow = window(chest, late);
        reports.opened(1, "slash", 3, lateWindow, 1f);
        lateWindow.close();
        reports.closed(lateWindow);
        now[0] += AttackReports.GRACE_TICKS;
        reports.receive(SLASH, "slash", 3, reportOn(chest));
        assertEquals(1, late.size(), "on the last tick of the grace");

        List<Hit> tooLate = new ArrayList<>();
        AttackWindow tooLateWindow = window(chest, tooLate);
        reports.opened(1, "slash", 5, tooLateWindow, 1f);
        tooLateWindow.close();
        reports.closed(tooLateWindow);
        now[0] += AttackReports.GRACE_TICKS + 1;
        reports.receive(SLASH, "slash", 5, reportOn(chest));
        assertTrue(tooLate.isEmpty(), "a tick past it");
    }

    /** The steering client's half: what landed since the last flush goes up as one message. */
    @Test
    void anOutboxSendsWhatLandedSinceItsLastFlushAndSplitsPastTheMessageSize() {
        AttackReports.Outbox outbox = reports.outbox(1, "slash", 3);
        assertNotNull(outbox);
        ColliderComponent chest = new ColliderComponent();
        AttackInfo info = new AttackInfo(null, null, "Slash", 1, 1, new AttackActions(), false);

        outbox.flush();
        assertTrue(sent.isEmpty(), "nothing landed, nothing sent");

        for (int i = 0; i < 3; i++) {
            outbox.hit(new Hit(on(chest, new Vec3(i, 1, 0)), info, null, "", 0.25f * i, true), i);
        }
        assertTrue(sent.isEmpty(), "held until the tick flushes");
        outbox.flush();
        assertEquals(1, sent.size());
        Object[] message = sent.get(0);
        assertEquals(SLASH, message[0]);
        assertEquals("slash", message[1]);
        assertEquals(3, message[2]);
        var list = ((CompoundTag) message[3]).getList("r", Tag.TAG_COMPOUND);
        assertEquals(3, list.size());
        assertEquals(2, list.getCompound(2).getInt("s"), "which source met it");
        assertEquals(0.5f, list.getCompound(2).getFloat("f"), 1e-6f);
        assertEquals(2.0, list.getCompound(2).getCompound("h").getDouble("impactPointX"), 1e-9);

        sent.clear();
        for (int i = 0; i < AttackReports.MAX_PER_MESSAGE + 1; i++) {
            outbox.hit(new Hit(on(chest, new Vec3(i, 1, 0)), info, null, "", 0f, true), 0);
        }
        assertEquals(1, sent.size(), "a full message goes at once");
        outbox.flush();
        assertEquals(2, sent.size());
        assertEquals(
                1, ((CompoundTag) sent.get(1)[3]).getList("r", Tag.TAG_COMPOUND).size());
    }

    @Test
    void noOutboxForAPlayNobodyPredictedOrWithNoWayUp() {
        assertNull(reports.outbox(2, "slash", 3));
        AttackReports server = new AttackReports(PLAYS, () -> 0L, null, () -> true);
        assertNull(server.outbox(1, "slash", 3));
    }

    /**
     * ⚠️⚠️ First person: nothing draws the body, so nothing poses it, and its blade is where the last drawn frame left
     * it. What the window lands then stays this client's own — asked per hit, so a window that outlives the switch
     * stops reporting the moment it happens (doc 32 §10.5).
     */
    @Test
    void anOutboxReportsNothingLandedWhileTheBodyIsNotPosed() {
        AttackReports.Outbox outbox = reports.outbox(1, "slash", 3);
        assertNotNull(outbox);
        ColliderComponent chest = new ColliderComponent();
        AttackInfo info = new AttackInfo(null, null, "Slash", 1, 1, new AttackActions(), false);

        posed[0] = false;
        outbox.hit(new Hit(on(chest, new Vec3(1, 1, 0)), info, null, "", 0f, true), 0);
        outbox.flush();
        assertTrue(sent.isEmpty(), "not posed: nothing goes up");

        posed[0] = true;
        outbox.hit(new Hit(on(chest, new Vec3(2, 1, 0)), info, null, "", 0f, true), 0);
        outbox.flush();
        assertEquals(1, sent.size());
        assertEquals(
                1,
                ((CompoundTag) sent.get(0)[3]).getList("r", Tag.TAG_COMPOUND).size(),
                "only the hit landed while posed");
    }
}
