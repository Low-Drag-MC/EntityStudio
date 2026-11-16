package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the Camera and Spring Arm sections say, from what they read off this client built by hand —
 * client only, both: a body nobody here looks through has no view, and the window says just that.
 */
class CameraDebuggersTest {

    private static CameraDebugger.Seen camera(
            boolean firstPerson,
            float fov,
            float pitch,
            float pitchMin,
            float pitchMax,
            boolean followView,
            String arm,
            boolean playersOwn) {
        return new CameraDebugger.Seen(
                CameraDebugger.Standing.IN_CHARGE,
                "",
                "Steve",
                playersOwn,
                firstPerson,
                false,
                new CameraDebugger.Pov(10.5, 64.25, -3, 90f, 12.5f, 0f),
                fov,
                70,
                0f,
                pitch,
                pitchMin,
                pitchMax,
                followView,
                arm,
                arm != null,
                false);
    }

    // ---------------------------------------------------------------------------------- camera

    @Test
    void aCameraInChargeSaysItsTargetPointOfViewAndLimits() {
        List<DebugLine> lines = new ArrayList<>();
        CameraDebugger.lines(camera(false, 0f, 12.5f, -90f, 90f, true, "body › Root › Boom", true), lines);
        String text = text(lines);
        assertTrue(text.contains("in charge  view target Steve\n"), "the player's own: nothing more said\n" + text);
        assertTrue(text.contains("third person  on the arm body › Root › Boom"), text);
        assertTrue(text.contains("at 10.50, 64.25, -3.00"), text);
        // an angle to a tenth, as every debugger writes one
        assertTrue(text.contains("yaw 90.0  pitch 12.5  roll 0.0"), text);
        DebugLine fov = line(lines, "fov");
        assertEquals("  fov the player's (70)", fov.text(), "0 is no opinion, said as the player's slider");
        assertEquals(DebugLine.WHITE, fov.colour());
        DebugLine pitch = line(lines, "view pitch");
        assertEquals("  view pitch 12.5 within [-90.0, 90.0]", pitch.text());
        assertEquals(DebugLine.WHITE, pitch.colour());
        assertFalse(text.contains("follows the view"), "on an arm the flag is not consulted:\n" + text);
    }

    /** A view held at a limit the camera set is the one number worth a colour: "why won't it look up". */
    @Test
    void aViewHeldAtTheCamerasLimitIsSaidSo() {
        List<DebugLine> lines = new ArrayList<>();
        CameraDebugger.lines(camera(true, 90f, -45f, -45f, 30f, false, null, false), lines);
        String text = text(lines);
        DebugLine pitch = line(lines, "view pitch");
        assertEquals("  view pitch -45.0 held at [-45.0, 30.0]", pitch.text());
        assertEquals(DebugLine.MODIFIED, pitch.colour());
        assertEquals(DebugLine.MODIFIED, line(lines, "fov 90").colour(), "a field of view of its own is a change");
        assertTrue(text.contains("(handed the view, or spectated)"), "not the player's own body:\n" + text);
        assertTrue(text.contains("first person  no arm — at the eyes"), text);
        assertEquals(DebugLine.MODIFIED, line(lines, "a fixed shot").colour());

        // vanilla's own ±90 is not a limit held: that is just looking straight down
        lines.clear();
        CameraDebugger.lines(camera(true, 0f, 90f, -90f, 90f, true, null, true), lines);
        assertEquals(DebugLine.WHITE, line(lines, "view pitch").colour());
        assertTrue(text(lines).contains("follows the view"), text(lines));
    }

    /** Anchored to its object (a head bone), it is not at the eyes, and "at the eyes" would send one looking there. */
    @Test
    void aCameraOnItsObjectSaysSo() {
        CameraDebugger.Seen eyes = camera(true, 0f, 0f, -90f, 90f, true, null, true);
        CameraDebugger.Seen onHead = new CameraDebugger.Seen(
                eyes.standing(),
                eyes.other(),
                eyes.viewTarget(),
                eyes.playersOwn(),
                true,
                false,
                eyes.pov(),
                eyes.fov(),
                eyes.playerFov(),
                eyes.roll(),
                eyes.viewPitch(),
                eyes.pitchMin(),
                eyes.pitchMax(),
                eyes.followView(),
                null,
                false,
                true);
        List<DebugLine> lines = new ArrayList<>();
        CameraDebugger.lines(onHead, lines);
        assertTrue(text(lines).contains("first person  no arm — on its object"), text(lines));
    }

    @Test
    void aCameraNotInChargeSaysOnlyWhy() {
        // the second camera on a body is ignored without a word anywhere else
        List<DebugLine> lines = new ArrayList<>();
        CameraDebugger.lines(
                CameraDebugger.Seen.only(CameraDebugger.Standing.ANOTHER_CAMERA, "body › Root › Eyes"), lines);
        assertEquals(
                List.of(new DebugLine(
                        "  ignored: another camera on this body is in charge — body › Root › Eyes", DebugLine.BAD)),
                lines);

        lines.clear();
        CameraDebugger.lines(CameraDebugger.Seen.only(CameraDebugger.Standing.NOT_PLACED, ""), lines);
        assertEquals(1, lines.size(), text(lines));
        assertEquals(DebugLine.DIM, lines.getFirst().colour());

        // a camera for the other perspective is how a body wears one for each (doc 67), not a mistake
        lines.clear();
        CameraDebugger.lines(
                CameraDebugger.Seen.only(CameraDebugger.Standing.OTHER_PERSPECTIVE, "first person"), lines);
        assertEquals(List.of(new DebugLine("  for first person: not used in this perspective", DebugLine.DIM)), lines);

        // nor is one for any perspective while this perspective has a camera of its own, which comes first
        lines.clear();
        CameraDebugger.lines(
                CameraDebugger.Seen.only(CameraDebugger.Standing.HAS_ITS_OWN, "body › Root › Head › Eyes"), lines);
        assertEquals(
                List.of(new DebugLine(
                        "  for any perspective: this one has its own camera — body › Root › Head › Eyes",
                        DebugLine.DIM)),
                lines);
    }

    /**
     * {@code F3 + E} gets one line of each — in third person a camera and its arm were sixteen lines of the
     * "You" card — and the one in charge says how it looks, a camera's own fov marked as not the player's.
     */
    @Test
    void onF3PlusEACameraAndItsArmAreALineEach() {
        List<DebugLine> camera = new ArrayList<>();
        CameraDebugger.brief(camera(false, 0f, 12.5f, -90f, 90f, true, "body › Root › Boom", true), camera);
        assertEquals(1, camera.size(), text(camera));
        assertEquals(
                "  in charge  third person on its arm  fov the player's 70",
                camera.getFirst().text());
        camera.clear();
        CameraDebugger.brief(camera(true, 95f, 0f, -90f, 90f, true, null, true), camera);
        assertEquals("  in charge  first person  fov 95", camera.getFirst().text());
        assertEquals(DebugLine.MODIFIED, camera.getFirst().colour(), "a fov of its own is not the player's");
        camera.clear();
        CameraDebugger.brief(CameraDebugger.Seen.only(CameraDebugger.Standing.ANOTHER_CAMERA, "body › Other"), camera);
        assertEquals(1, camera.size());
        assertEquals(DebugLine.BAD, camera.getFirst().colour(), "and one that is ignored still says so");

        List<DebugLine> arm = new ArrayList<>();
        SpringArmDebugger.brief(arm(false, 4f, 1.32f, 0f, 0f, 0.0, 0f, 0f), arm);
        assertEquals(1, arm.size(), text(arm));
        assertEquals("  4.00 → 1.32  blocked", arm.getFirst().text());
    }

    /**
     * A body this client is not looking through: the window says so in one dim line — the camera and the arm in
     * the same words — and {@code F3 + E} says nothing, or every player in sight would carry the line.
     */
    @Test
    void notLookedThroughHereIsOneDimLineInTheWindowAndNothingOnTheOverlay() {
        List<DebugLine> camera = new ArrayList<>();
        CameraDebugger.lines(CameraDebugger.Seen.only(CameraDebugger.Standing.NOT_LOOKED_THROUGH, ""), camera);
        assertEquals(
                List.of(new DebugLine(
                        "  not looked through here — only the client looking through it has a " + "view",
                        DebugLine.DIM)),
                camera);
        List<DebugLine> arm = new ArrayList<>();
        SpringArmDebugger.lines(SpringArmDebugger.Seen.only(SpringArmDebugger.Standing.NOT_LOOKED_THROUGH), arm);
        assertEquals(camera, arm, "the camera's words, not a second version of them");

        List<DebugLine> brief = new ArrayList<>();
        CameraDebugger.brief(CameraDebugger.Seen.only(CameraDebugger.Standing.NOT_LOOKED_THROUGH, ""), brief);
        SpringArmDebugger.brief(SpringArmDebugger.Seen.only(SpringArmDebugger.Standing.NOT_LOOKED_THROUGH), brief);
        assertEquals(List.of(), brief);
    }

    // ---------------------------------------------------------------------------------- spring arm

    private static SpringArmDebugger.Seen arm(
            boolean folded,
            float reach,
            float clear,
            float aimYaw,
            float armYaw,
            double pivotLag,
            float positionLag,
            float lagMax) {
        return new SpringArmDebugger.Seen(
                SpringArmDebugger.Standing.PLACED,
                folded,
                reach,
                clear,
                aimYaw,
                10f,
                armYaw,
                10f,
                8f,
                pivotLag,
                positionLag,
                lagMax);
    }

    /** Unreal's {@code IsCollisionFixApplied}: the end is where the level let it be, and how far that is. */
    @Test
    void anArmAWallShortenedSaysHowFarItGot() {
        List<DebugLine> lines = new ArrayList<>();
        SpringArmDebugger.lines(arm(false, 4f, 1.32f, 30f, 30f, 0.0, 0f, 0f), lines);
        DebugLine reach = line(lines, "4.00");
        assertEquals("  4.00 → 1.32  blocked", reach.text());
        assertEquals(DebugLine.MODIFIED, reach.colour());
        DebugLine aim = line(lines, "yaw 30.0");
        assertEquals("  yaw 30.0  pitch 10.0  (rotation lag 8/s)", aim.text(), "caught up: one aim");
        assertEquals(DebugLine.WHITE, aim.colour());
        assertTrue(text(lines).contains("  on the body\n"), text(lines));

        lines.clear();
        SpringArmDebugger.lines(arm(false, 4f, 4f, 30f, 30f, 0.0, 0f, 0f), lines);
        assertEquals("  4.00  clear", line(lines, "4.00").text());
        lines.clear();
        SpringArmDebugger.lines(arm(false, 4f, Float.NaN, 30f, 30f, 0.0, 0f, 0f), lines);
        assertEquals("  4.00  (collision test off)", line(lines, "4.00").text());
        lines.clear();
        SpringArmDebugger.lines(arm(true, 0f, 0f, 30f, 30f, 0.0, 0f, 0f), lines);
        assertTrue(text(lines).contains("folded — first person"), text(lines));
    }

    @Test
    void aLaggingArmSaysWhereItAimsAndWhereItHasGot() {
        List<DebugLine> lines = new ArrayList<>();
        // the short way round: 179 to -179 is two degrees behind, not 358
        SpringArmDebugger.lines(arm(false, 4f, 4f, -179f, 179f, 0.42, 4f, 0.5f), lines);
        DebugLine aim = line(lines, "catching up");
        assertEquals("  yaw -179.0  pitch 10.0 → 179.0, 10.0  catching up  (rotation lag 8/s)", aim.text());
        assertEquals(DebugLine.MODIFIED, aim.colour());
        DebugLine pivot = line(lines, "behind the body");
        assertEquals("  0.42 behind the body  (position lag 4/s)", pivot.text());
        assertEquals(DebugLine.MODIFIED, pivot.colour());

        // Unreal's lag markers go red when the maximum distance is holding the pivot
        lines.clear();
        SpringArmDebugger.lines(arm(false, 4f, 4f, 0f, 0f, 0.5, 4f, 0.5f), lines);
        assertEquals(
                "  0.50 behind the body  held at the max 0.50  (position lag 4/s)",
                line(lines, "behind the body").text());

        // and caught up on a turn the short way round is not "catching up"
        lines.clear();
        SpringArmDebugger.lines(arm(false, 4f, 4f, 180f, -180f, 0.0, 0f, 0f), lines);
        assertFalse(text(lines).contains("catching up"), text(lines));
    }

    @Test
    void anArmNotBeingPlacedSaysOnlyWhy() {
        List<DebugLine> lines = new ArrayList<>();
        SpringArmDebugger.lines(SpringArmDebugger.Seen.only(SpringArmDebugger.Standing.NOT_THE_CAMERAS), lines);
        assertEquals(1, lines.size(), text(lines));
        assertTrue(lines.getFirst().text().contains("does not hang off this arm"));

        // looked through, just not this arm: still said on the overlay
        List<DebugLine> brief = new ArrayList<>();
        SpringArmDebugger.brief(SpringArmDebugger.Seen.only(SpringArmDebugger.Standing.NOT_PLACED_YET), brief);
        assertEquals(List.of(new DebugLine("  not placed yet", DebugLine.DIM)), brief);
    }
}
