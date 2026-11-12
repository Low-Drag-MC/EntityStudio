package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link FxPropertyDrive} on its own: what one row of "animate this property over the window" reads
 * at a progress, what it refuses to write, and what survives the file.
 */
class FxPropertyDriveTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A two-key ramp over the whole window — the shape most drives are. */
    private static ClipCurve ramp(float from, float to) {
        return new ClipCurve("", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {from, to});
    }

    @Test
    void channelsAreSampledAtTheWindowsOwnProgress() {
        FxPropertyDrive drive = new FxPropertyDrive(
                "trail", FxProperties.POSITION, new ClipCurve[] {ramp(0f, 10f), ramp(1f, 1f), ramp(-2f, 2f)});
        float[] out = new float[3];

        assertArrayEquals(new float[] {0f, 1f, -2f}, drive.sample(0f, out), 1e-5f, "as the window opens");
        assertArrayEquals(new float[] {5f, 1f, 0f}, drive.sample(0.5f, out), 1e-5f, "halfway through it");
        assertArrayEquals(new float[] {10f, 1f, 2f}, drive.sample(1f, out), 1e-5f, "as it closes");
    }

    /**
     * A curve authored over part of the window holds its end keys either side, which is what lets an
     * author draw an envelope that only does something in the middle of a long window.
     */
    @Test
    void aCurveOverPartOfTheWindowHoldsEitherSide() {
        FxPropertyDrive drive = new FxPropertyDrive("trail", "config.size", new ClipCurve[] {
            new ClipCurve("", Interpolation.LINEAR, new float[] {0.25f, 0.75f}, new float[] {4f, 8f})
        });
        float[] out = new float[1];

        assertEquals(4f, drive.sample(0f, out)[0], 1e-5f);
        assertEquals(6f, drive.sample(0.5f, out)[0], 1e-5f);
        assertEquals(8f, drive.sample(1f, out)[0], 1e-5f);
    }

    @Test
    void aRowThatNamesNothingYetIsSkippedRatherThanGuessedAt() {
        RecordingFx fx = new RecordingFx();

        assertFalse(
                new FxPropertyDrive("", "config.size", new ClipCurve[] {ramp(0f, 1f)}).push(fx, 0.5f, new float[1]),
                "no object picked");
        assertFalse(
                new FxPropertyDrive("trail", "", new ClipCurve[] {ramp(0f, 1f)}).push(fx, 0.5f, new float[1]),
                "no property picked");
        assertFalse(
                new FxPropertyDrive("trail", "config.size", null).push(fx, 0.5f, new float[1]),
                "nothing authored to push");
        assertTrue(fx.written.isEmpty());
    }

    /**
     * ⚠️ The width goes with the values, and a drive too wide for the room it is given writes
     * nothing: the cells past a drive's own channels hold <b>another drive's</b> last value, so a
     * three-channel property let through with two would follow curves on x and y and noise on z.
     */
    @Test
    void aDriveIsNotWrittenThroughAScratchTooSmallForIt() {
        FxPropertyDrive drive = new FxPropertyDrive(
                "trail", FxProperties.SCALE, new ClipCurve[] {ramp(1f, 2f), ramp(1f, 2f), ramp(1f, 2f)});
        RecordingFx fx = new RecordingFx();

        assertFalse(drive.push(fx, 1f, new float[2]));
        assertTrue(fx.written.isEmpty());
        assertTrue(drive.push(fx, 1f, new float[3]));
        assertEquals(3, fx.channels("trail", FxProperties.SCALE), "and its width is passed along");
    }

    @Test
    void whatIsPushedIsTheChannelsAndHowManyOfThemThereAre() {
        FxPropertyDrive drive = new FxPropertyDrive("trail", "config.maxParticles", new ClipCurve[] {ramp(2f, 20f)});
        RecordingFx fx = new RecordingFx();

        assertTrue(drive.push(fx, 0.5f, new float[3]));
        assertEquals(11f, fx.value("trail", "config.maxParticles"), 1e-5f);
        assertEquals(
                1,
                fx.channels("trail", "config.maxParticles"),
                "one channel, whatever the scratch it was sampled into is long");
    }

    @Test
    void aDriveSurvivesTheFile() {
        FxPropertyDrive drive = new FxPropertyDrive("trail", FxProperties.ROTATION, new ClipCurve[] {
            ramp(0f, 90f),
            new ClipCurve("", Interpolation.STEP, new float[] {0f, 0.5f}, new float[] {0f, 180f}),
            ramp(0f, 0f)
        });

        FxPropertyDrive back = FxPropertyDrive.load(drive.save());

        assertEquals("trail", back.object());
        assertEquals(FxProperties.ROTATION, back.property());
        assertEquals(3, back.channelCount());
        float[] out = new float[3];
        assertArrayEquals(
                new float[] {36f, 0f, 0f},
                back.sample(0.4f, out),
                1e-4f,
                "⚠️ the step channel is still stepping: it holds 0 short of its second key rather than sliding");
        assertArrayEquals(new float[] {45f, 180f, 0f}, back.sample(0.5f, out), 1e-4f, "and jumps on reaching it");
        assertArrayEquals(new float[] {90f, 180f, 0f}, back.sample(1f, out), 1e-4f);
    }

    /**
     * ⚠️ Read back through {@link FxDrive#loadAll}, which is the door the notify uses and the one
     * that decides <b>which kind</b> of animation a tag is. A keyframed one must not be taken for a
     * colour: the colour class holds a Photon function and cannot even be loaded here.
     */
    @Test
    void aListOfDrivesSurvivesTheFileInOrder() {
        List<FxDrive> drives = List.of(
                new FxPropertyDrive("trail", "config.size", new ClipCurve[] {ramp(1f, 0f)}),
                new FxPropertyDrive(
                        "sparks", FxProperties.POSITION, new ClipCurve[] {ramp(0f, 1f), ramp(0f, 2f), ramp(0f, 3f)}));

        ListTag tag = FxDrive.saveAll(drives);
        List<FxDrive> back = FxDrive.loadAll(tag);

        assertEquals(2, back.size());
        assertInstanceOf(FxPropertyDrive.class, back.get(0));
        assertEquals("trail", back.get(0).object());
        assertEquals("sparks", back.get(1).object());
        assertEquals(1, back.get(0).channelCount());
        assertEquals(3, back.get(1).channelCount());
    }

    /** A freshly bound row holds the FX's own value flat, so adding it changes nothing on screen. */
    @Test
    void aSeededDriveHoldsWhatItWasSeededWith() {
        FxPropertyDrive drive =
                FxPropertyDrive.seeded("trail", FxProperties.SCALE, new float[] {1f, 2f, 3f}, Interpolation.LINEAR);
        float[] out = new float[3];

        assertTrue(drive.isComplete());
        assertEquals(3, drive.channelCount());
        assertArrayEquals(new float[] {1f, 2f, 3f}, drive.sample(0f, out), 1e-5f);
        assertArrayEquals(new float[] {1f, 2f, 3f}, drive.sample(1f, out), 1e-5f, "flat across the window");
    }

    @Test
    void aRetargetedDriveKeepsItsCurves() {
        FxPropertyDrive drive = new FxPropertyDrive(
                "trail", FxProperties.POSITION, new ClipCurve[] {ramp(0f, 1f), ramp(0f, 2f), ramp(0f, 3f)});

        FxPropertyDrive moved = drive.retargeted("sparks", FxProperties.SCALE);

        assertEquals("sparks", moved.object());
        assertEquals(FxProperties.SCALE, moved.property());
        assertArrayEquals(new float[] {1f, 2f, 3f}, moved.sample(1f, new float[3]), 1e-5f);
    }

    /** What a property is called: Photon's own {@code path()}, and the two halves it splits into. */
    @Test
    void transformAndSlotPropertiesAreToldApartByTheirPath() {
        // Photon's own spelling, which is what a drive stores and what PhotonFxInstance looks up
        assertEquals("transform.position", FxProperties.POSITION);
        assertEquals("transform.rotation", FxProperties.ROTATION);
        assertEquals("transform.scale", FxProperties.SCALE);
        assertEquals("physics.friction", FxProperties.slotPath("config.physics.friction"));
        assertEquals("", FxProperties.slotPath(FxProperties.POSITION), "a transform has no slot behind it");
        // what a timeline row and its channels are called: the path without the prefix that only
        // says which kind it is, which is the same for half the catalogue
        assertEquals("physics.friction", FxProperties.propertyLabel("config.physics.friction"));
        assertEquals("position", FxProperties.propertyLabel(FxProperties.POSITION));
        assertEquals("whatever", FxProperties.propertyLabel("whatever"), "a path with neither prefix");
    }

    /** ⚠️ A record hands out its array by reference; these curves are a saved notify's own state. */
    @Test
    void theCurvesCannotBeReachedThroughTheRecord() {
        ClipCurve[] authored = {ramp(0f, 1f)};
        FxPropertyDrive drive = new FxPropertyDrive("trail", "config.size", authored);

        authored[0] = ramp(100f, 100f);
        assertEquals(1f, drive.sample(1f, new float[1])[0], 1e-5f, "the constructor took a copy");

        ClipCurve[] handedOut = drive.channels();
        assertNotSame(authored, handedOut);
        handedOut[0] = ramp(100f, 100f);
        assertEquals(1f, drive.sample(1f, new float[1])[0], 1e-5f, "and so does the accessor");
    }
}
