package com.lowdragmc.entitystudio.gui.editor.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCamera;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.MaterialParameterTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ParameterKind;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The editor's document: opening and saving a sequence loses nothing, and an edit to the rows edits the sequence. */
class SequenceDocumentTest {

    private static Sequence everyKind() {
        CompoundTag payload = new CompoundTag();
        payload.putInt("damage", 7);
        return Sequence.builder()
                .duration(4f)
                .frameRate(24f)
                .role("actor", "estest:stand_in", tracks -> tracks.transform(keys -> keys.at(0f, 1f, 2f, 3f)
                                .facing(0.5f, 90f, -10f)
                                .roll(1f, 15f)
                                // doc 69 §34: measured from where it starts, kept through the editor
                                .fromStart())
                        .animation(
                                "Upper",
                                sections -> sections.section(AnimationTrack.Section.clip("estest:clip", 0.5f, 2f)
                                        .withOffset(0.25f)
                                        .withRate(1.5f)
                                        .withBlend(0f, 0.4f)
                                        .withMix(
                                                new RootMotionMix(MoveMixMode.ADDITIVE_VELOCITY, RootMotionTurn.LOCKED))
                                        .withWarps(List.of(AnimationTrack.Warp.at("Reach", SequenceBinding.idOf("prop"))
                                                .offset(OffsetDirection.TARGET_TO_OWNER, new Vector3f(1f, 0f, 0.5f))))))
                        .standIn(1f, 0f, 3f, 180f)
                        .event(1f, "hit", payload)
                        .fx(FxTrack.Section.of(0.5f, 1.5f, "estest:sparks")
                                .at("hand")
                                .offset(0f, 0.5f, 0.25f)
                                .rotation(0f, 90f, 0f)
                                .detached()
                                .scale(2f)
                                .playRate(0.5f)
                                .destroyedAtEnd()
                                .drives(FxDrive.saveAll(List.of(
                                        new FxPropertyDrive("spark", FxProperties.SCALE, new ClipCurve[] {
                                            new ClipCurve(
                                                    "", Interpolation.LINEAR, new float[] {0f, 0.25f, 1f}, new float[] {
                                                        1f, 3f, 0f
                                                    }),
                                            new ClipCurve("", Interpolation.STEP, new float[] {0f}, new float[] {1f}),
                                            new ClipCurve("", Interpolation.CUBIC, new float[] {0f, 1f}, new float[] {
                                                0f, 1f, 2f, -2f, 0.5f, 0f
                                            })
                                        }),
                                        new FxPropertyDrive("spark", "config.emission.rate", new ClipCurve[] {
                                            new ClipCurve("", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                                                20f, 0f
                                            })
                                        })))))
                        .fx(2.5f, "estest:burst")
                        .sound(SoundTrack.Key.of(1f, "estest:thud")
                                .at("hand")
                                .detached()
                                .volume(0.5f)
                                .pitch(0.8f))
                        .materialParameters(new ComponentPath("Body", "mesh_renderer", 1), keys -> keys.slot(1)
                                .scalar("Glow", 0f, 0f)
                                .scalar("Glow", 2f, 3f)
                                .color("Tint", 1f, 1f, 0.5f, 0f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP))
                        .customPrimitiveData(
                                ComponentPath.of("mesh_renderer"),
                                keys -> keys.color(8, 0f, 1f, 0f, 0f, 1f).scalar(4, 1f, 0.5f)))
                .camera("wide", tracks -> tracks.transform(keys -> keys.key(0f, 0f, 1.6f, -4f, 0f, 5f)
                                .key(2f, 2f, 1.6f, -4f, 20f, 5f)
                                .smooth())
                        .lookAt("actor", "body/head", 0.25f)
                        .attach(
                                AttachTrack.Section.of(0.5f, 1f, "actor"),
                                AttachTrack.Section.of(2f, 1.5f, "actor")
                                        .on("body/head")
                                        .placeOnly())
                        .focusOn("actor", "", -0.5f)
                        .property("camera", "fieldOfView", keys -> keys.key(0f, 70f)
                                .key(2f, 40f)
                                .smooth()
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .light(
                        "key",
                        tracks -> tracks.color(
                                "light", "color", keys -> keys.key(0f, 0x102030).key(1f, 0xFF8040)))
                .cameraCut(shots -> shots.shot("wide", 0f, 2f)
                        .blendIn(0.5f)
                        .blend(AlphaBlendOption.EXP_OUT)
                        .additive("wide", 2f, 3f)
                        .blendOut(0.25f)
                        .keepHud())
                .shake(shakes -> shakes.shake(1f, CameraShake.IMPACT, 0.5f))
                .fade(keys -> keys.key(0f, 1f).key(1f, 0f).color(0xFFEEDD))
                .eventInPreview(2.5f, "shown", null, Map.of())
                .postEffect("hue_saturation", keys -> keys.weight(0f, 0f)
                        .weight(1f, 1f)
                        .param("Saturation", 0f, 0f)
                        .param("Saturation", 2f, -1f)
                        .param("Hue", 0.1f))
                .sound(0f, "estest:sting")
                .build();
    }

    @Test
    void aSequenceOpenedAndPutBackIsTheSequenceItWas() {
        Sequence written = everyKind();
        assertEquals(written, SequenceDocument.of(written).toSequence());
        Sequence demo = SequenceDemo.build("estest:lunge", "estest:fall");
        assertEquals(demo, SequenceDocument.of(demo).toSequence(), "the demo, which every example begins from");
    }

    /**
     * Curves a row cannot hold (interpolation per key, axes keyed at different moments, a colour off the picker's
     * grid), built as a file or another mod might: the builders only ever make them one way.
     */
    private static Sequence shapedByHand() {
        RichCurve stepped = new RichCurve();
        stepped.addKey(0f, 0f).interpMode = RichCurveInterpMode.CONSTANT;
        stepped.addKey(1f, 1f).interpMode = RichCurveInterpMode.CUBIC;
        stepped.addKey(2f, 0f);
        stepped.postInfinityExtrap = RichCurveExtrapolation.CYCLE;
        VectorCurve position = new VectorCurve();
        position.x.addKey(0f, 0f);
        position.x.addKey(2f, 4f);
        position.y.addKey(1f, 3f);
        RichCurve red = new RichCurve();
        red.addKey(0f, 0.5f);
        RichCurve jump = new RichCurve();
        jump.addKey(1f, 0f);
        jump.addKey(1f, 1f);
        return Sequence.builder()
                .duration(3f)
                .camera("lens", tracks -> tracks.track(new TransformTrack(
                                position,
                                new RichCurve(),
                                new RichCurve(),
                                new RichCurve(),
                                SequenceTrack.WhenFinished.KEEP))
                        .track(new PropertyTrack(
                                ComponentPath.of("camera"),
                                "constrainAspectRatio",
                                stepped,
                                SequenceTrack.WhenFinished.RESTORE))
                        .track(new PropertyTrack(
                                new ComponentPath("Lens", "camera", 0),
                                "fieldOfView",
                                jump,
                                SequenceTrack.WhenFinished.RESTORE)))
                .light(
                        "lamp",
                        tracks -> tracks.track(new ColorTrack(
                                ComponentPath.of("light"),
                                "color",
                                red,
                                new RichCurve(),
                                new RichCurve(),
                                SequenceTrack.WhenFinished.RESTORE)))
                .build();
    }

    /**
     * Which of a body's components a row keys, when its object is there, and the script that directs the sequence:
     * each row makes its track again as it was (compared track by track, not through the save, which writes an
     * unedited row's own track back).
     */
    @Test
    void whichComponentWhenItIsThereAndWhatDirectsItAreKeptByTheirRows() {
        ComponentPath secondHeadLamp = new ComponentPath("Body/Head", "lamp", 1);
        Sequence written = Sequence.builder()
                .duration(4f)
                .director("estest:director")
                .spawn("prop", "estest:prop", tracks -> tracks.lifetime(
                                new LifetimeTrack.Section(0.5f, 1f), new LifetimeTrack.Section(2f, 1.5f))
                        .property(secondHeadLamp, "intensity", keys -> keys.key(0f, 3f)))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        assertEquals("estest:director", document.director());
        Slot prop = document.slot("prop");
        List<SequenceTrack> tracks = written.binding("prop").tracks();
        assertEquals(tracks.size(), prop.rows.size());
        for (int i = 0; i < tracks.size(); i++) {
            Row row = prop.rows.get(i);
            assertEquals(tracks.get(i), row.type.toTrack(row, document), "made again from its row: " + row.type.id());
        }
        Row lamp = prop.rows.get(1);
        assertEquals(secondHeadLamp, SequenceRowTypes.componentOf(lamp.settings));
        assertEquals(
                "lamp #2 (Body/Head): intensity",
                new SequenceTracks.TrackRow("k", lamp, prop, 1, List.of())
                        .displayName()
                        .getString(),
                "named by which of its kind and where");
        int before = document.version();
        document.setDirector("estest:other");
        assertTrue(document.version() > before, "a change of director is a change");
        CompoundTag snapshot = document.snapshot();
        document.setDirector("");
        document.restore(snapshot);
        assertEquals("estest:other", document.toSequence().director(), "and is undone with the rest");
    }

    @Test
    void aTrackNobodyTouchedIsWrittenBackAsItWasWhateverARowCanHold() {
        Sequence written = shapedByHand();
        SequenceDocument document = SequenceDocument.of(written);
        assertEquals(written, document.toSequence(), "opened and saved with no edit: the very tracks it had");
        // one row edited: that track is made again from its row, and no other
        Row fov = null;
        for (Row row : document.slot("lens").rows) {
            if (row.type == SequenceRowTypes.PROPERTY && "fieldOfView".equals(row.text("property"))) {
                fov = row;
            }
        }
        assertNotNull(fov);
        assertEquals(2, fov.points.size(), "two keys at one moment are two points");
        fov.points.get(1).values.put("value", 5f);
        document.touch();
        Sequence edited = document.toSequence();
        assertNotEquals(written, edited);
        var before = written.binding("lens").tracks();
        var after = edited.binding("lens").tracks();
        assertEquals(before.get(0), after.get(0), "the transform, its axes still keyed apart");
        assertEquals(before.get(1), after.get(1), "the stepped switch, still stepped and still cycling");
        PropertyTrack made = (PropertyTrack) after.get(2);
        assertEquals(2, made.curve().numKeys(), "⭐ the jump is still two keys, not merged into one");
        assertEquals(5f, made.curve().key(1).value);
        assertEquals(written.binding("lamp"), edited.binding("lamp"), "the colour, off the picker's grid");
        // an undo's snapshot reshapes nothing either
        document.restore(SequenceDocument.of(written).snapshot());
        assertEquals(written, document.toSequence());
    }

    @Test
    void whatAnEffectSectionAnimatesIsKeptThroughAnEditAndEditedInTheSequencesSeconds() {
        Sequence written = everyKind();
        SequenceDocument document = SequenceDocument.of(written);
        Slot actor = document.slot("actor");
        int index = -1;
        for (int i = 0; i < actor.rows.size(); i++) {
            if (actor.rows.get(i).type == SequenceRowTypes.FX) {
                index = i;
            }
        }
        assertTrue(index >= 0);
        Row effects = actor.rows.get(index);
        Point section = effects.points.get(0);
        assertEquals(2, SequenceRowTypes.drivesOf(section).size());
        assertTrue(SequenceRowTypes.drivesOf(effects.points.get(1)).isEmpty(), "a burst animates nothing");

        // another edit to the section remakes its track from the row, and what it animates with it
        section.values.put("fxOffset", new org.joml.Vector3f(1f, 0.5f, 0.25f));
        document.touch();
        FxTrack before = effectsOf(written);
        FxTrack after = effectsOf(document.toSequence());
        assertNotEquals(before, after);
        assertEquals(
                before.sections().get(0).drives(),
                after.sections().get(0).drives(),
                "⭐ every curve as it was: stepped, cubic with its tangents, a key a quarter of the way through");

        // the section is 0.5 s to 2 s, so x's keys at 0, a quarter and the end of it are at 0.5, 0.875 and 2 s
        SequenceTracks.DriveRow row = firstDriveRow(document);
        assertNotNull(row, "a row for it under the effects row");
        var x = SequenceDriveRowEditor.channelsOf(document, row).get(0);
        assertEquals(3, x.keyCount());
        assertEquals(0.5f, x.key(0).time(), 1e-5f);
        assertEquals(0.875f, x.key(1).time(), 1e-5f);
        assertEquals(2f, x.key(2).time(), 1e-5f);

        // timeline seconds map back onto the section's own length
        document.curveKeys().moveKey(x, x.key(1), 1.25f);
        FxPropertyDrive moved =
                (FxPropertyDrive) SequenceRowTypes.drivesOf(section).get(0);
        assertEquals(0.5f, moved.channel(0).copyTimes()[1], 1e-5f, "⭐ half-way through the section");
        assertEquals(3f, moved.channel(0).copyValues()[1], "and worth what it was");

        section.time = 1f;
        section.duration = 2f;
        document.touch();
        x = SequenceDriveRowEditor.channelsOf(document, row).get(0);
        assertEquals(2f, x.key(1).time(), 1e-5f, "⭐ half-way through where the section is now");

        // Retargeted, the drive keeps its curves under a row of a new name, and that row reuses the one existing view:
        // with a new view, the old one, still told of every edit, wrote its older keys back over it.
        List<FxDrive> aimed = new ArrayList<>(SequenceRowTypes.drivesOf(section));
        aimed.set(0, aimed.get(0).retargeted("flare", FxProperties.SCALE));
        section.values.put(SequenceRowTypes.DRIVES, List.copyOf(aimed));
        document.touch();
        SequenceTracks.DriveRow renamed = firstDriveRow(document);
        assertNotNull(renamed);
        assertNotEquals(row.key(), renamed.key(), "a row named for what it animates now");
        var again = SequenceDriveRowEditor.channelsOf(document, renamed).get(0);
        assertTrue(x == again, "⭐ the same view of the same curve");
        document.curveKeys().moveKey(again, again.key(1), 1.5f);
        FxPropertyDrive afterAim =
                (FxPropertyDrive) SequenceRowTypes.drivesOf(section).get(0);
        assertEquals("flare", afterAim.object());
        assertEquals(0.25f, afterAim.channel(0).copyTimes()[1], 1e-5f, "⭐ and an edit through it lands");

        // an undo's snapshot carries what the section animates too
        ListTag kept = effectsOf(document.toSequence()).sections().get(0).drives();
        assertEquals(2, kept.size());
        document.restore(document.snapshot());
        assertEquals(kept, effectsOf(document.toSequence()).sections().get(0).drives());
    }

    /**
     * A key dragged past its neighbour is still its point. The box draws the sequence's own curve, and a change made
     * to the row from elsewhere is what the box has the next time it looks.
     */
    @Test
    void aRowOfKeysIsEditedAsCurvesAndWhatIsDoneThereIsDoneToTheRow() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow curves = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        assertNotNull(curves, "the position's row of keys has a row of curves under it");
        Row position = curves.row(document);
        assertNotNull(position);
        SequenceRowChannel channel = SequenceCurveRowEditor.channelOf(document, curves);
        assertNotNull(channel);
        assertEquals(3, channel.components(), "one curve a number: x, y and z");
        assertEquals(5, channel.keyCount(), "one key a key of the row");
        var keys = document.curveKeys();

        int before = document.version();
        keys.setKeyValue(channel, channel.key(2), 1, 0.75f);
        assertEquals(0.75f, position.points.get(2).number("y"), "⭐ a key dragged up is its point's number");
        assertNotEquals(before, document.version(), "and the sequence is changed by it");
        // y: 0 at 1.2 s, 0.75 at 1.5 s, and the 1.2 s key holds. A channel with one shape for all its keys would draw
        // a straight line between them and be at 0.375 half way.
        position.points.get(1).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.STEP);
        document.touch();
        channel.sync();
        assertEquals(
                0f,
                keys.sampleComponent(channel, 1, 1.35f),
                "⭐ the box draws each key going on as its own point says: held, where it is told to hold");
        assertEquals(0.75f, keys.sampleComponent(channel, 1, 1.5f), 1e-6f, "and stepped at the next key");
        TransformTrack made = (TransformTrack)
                document.toSequence().binding(SequenceDemo.ATTACKER).tracks().get(0);
        assertEquals(0f, made.position().y.eval(1.35f, 0f), "which is what the sequence plays");
        position.points.get(1).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.LINEAR);
        document.touch();
        channel.sync();

        Point third = position.points.get(2);
        assertTrue(keys.moveKey(channel, channel.key(2), 2.3f));
        assertEquals(2.3f, third.time, "a key dragged along is its point moved");
        assertTrue(position.points.get(3) == third, "⭐ past its neighbour, it is still that point, the row in order");
        assertEquals(0.75f, third.number("y"));

        var added = keys.insertKey(channel, 0.6f, new float[] {0f, 0.2f, 0.3f});
        assertNotNull(added);
        assertEquals(6, position.points.size(), "⭐ a key added in the box is a point added to the row");
        assertEquals(0.6f, position.points.get(1).time);
        assertEquals(0.3f, position.points.get(1).number("z"));
        assertEquals(
                position.points.get(0).text(SequenceRowTypes.SHAPE),
                position.points.get(1).text(SequenceRowTypes.SHAPE),
                "going on to the next as the key before it does");
        assertTrue(keys.removeKey(channel, added));
        assertEquals(5, position.points.size(), "and one taken away is a point taken away");

        position.points.get(0).values.put("x", 4f);
        document.touch();
        channel.sync();
        assertEquals(4f, channel.key(0).value()[0], "⭐ a number changed on the row is the key's when the box looks");

        document.restore(document.snapshot());
        SequenceRowChannel again = SequenceCurveRowEditor.channelOf(document, curves);
        assertTrue(again == channel, "the same view after an undo has made every row again");
        assertEquals(4f, again.key(0).value()[0]);
        keys.setKeyValue(again, again.key(0), 0, -1f);
        assertEquals(-1f, curves.row(document).points.get(0).number("x"), "and it writes to the row there is now");
    }

    /**
     * The curve box undoes and steps drags by copying a channel's keys out and putting the copy back. A key put back
     * must be its own point with its own shape (which a box key does not carry), not its neighbour's.
     */
    @Test
    void aCopyOfTheKeysPutBackIsEachKeyOnThePointItWas() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow curves = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        Row position = curves.row(document);
        // a different shape per neighbour, so a shape that moves onto the next key shows
        String[] shapes = {
            SequenceRowTypes.LINEAR,
            SequenceRowTypes.SMOOTH,
            SequenceRowTypes.STEP,
            SequenceRowTypes.SMOOTH,
            SequenceRowTypes.LINEAR
        };
        for (int i = 0; i < shapes.length; i++) {
            position.points.get(i).values.put(SequenceRowTypes.SHAPE, shapes[i]);
        }
        document.touch();
        SequenceRowChannel channel = SequenceCurveRowEditor.channelOf(document, curves);
        var keys = document.curveKeys();
        List<Point> were = List.copyOf(position.points);

        // a key added
        var before = keys.snapshotKeys(channel);
        assertNotNull(keys.insertKey(channel, 0.6f, new float[] {0f, 0f, 0f}));
        var after = keys.snapshotKeys(channel);
        Point added = position.points.get(1);
        keys.restoreKeys(channel, before);
        assertEquals(were, position.points, "⭐ the keys before, put back: the five points there were, in their order");
        assertEquals(List.of(shapes), shapesOf(position), "⭐ each going on as it did");
        keys.restoreKeys(channel, after);
        assertEquals(6, position.points.size());
        assertTrue(position.points.get(1) == added, "⭐ the keys after, put back: the added key's own point again");
        assertEquals(
                List.of(shapes[0], shapes[0], shapes[1], shapes[2], shapes[3], shapes[4]),
                shapesOf(position),
                "⭐ and nobody's way of going on moved onto its neighbour");
        keys.restoreKeys(channel, before);

        // a key taken away
        before = keys.snapshotKeys(channel);
        assertTrue(keys.removeKey(channel, channel.key(1)));
        assertEquals(List.of(shapes[0], shapes[2], shapes[3], shapes[4]), shapesOf(position));
        keys.restoreKeys(channel, before);
        assertEquals(were, position.points, "⭐ a key taken away and put back is the point it was");
        assertEquals(List.of(shapes), shapesOf(position));

        // a key dragged past its neighbour
        before = keys.snapshotKeys(channel);
        assertTrue(keys.moveKey(channel, channel.key(2), 2.3f));
        assertTrue(position.points.get(3) == were.get(2));
        keys.restoreKeys(channel, before);
        assertEquals(were, position.points, "⭐ a key dragged past its neighbour and put back is in its place again");
        assertEquals(1.5f, were.get(2).time);
        assertEquals(List.of(shapes), shapesOf(position));
    }

    /**
     * A view nobody looks at is not re-read, yet every curve edit tells every view: a key put from the level into a
     * folded row must not vanish when a key of another row is dragged.
     */
    @Test
    void aViewThatHasNotSeenItsRowChangeDoesNotWriteWhatItWasOverIt() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow attackers = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        SequenceTracks.CurveRow victims = curvesOf(document, SequenceDemo.VICTIM, SequenceRowTypes.POSITION);
        SequenceRowChannel attacker = SequenceCurveRowEditor.channelOf(document, attackers);
        SequenceRowChannel victim = SequenceCurveRowEditor.channelOf(document, victims);
        var keys = document.curveKeys();
        Row position = attackers.row(document);
        assertEquals(5, position.points.size());

        // put from the level while the attacker's view has not looked since
        document.keyPosition(document.slot(SequenceDemo.ATTACKER), 0.7f, 9f, 8f, 7f);
        assertEquals(6, position.points.size());
        // the victim's box is open, so it has been drawn (re-read) since
        victim.sync();
        keys.setKeyValue(victim, victim.key(0), 0, 0.5f);

        assertEquals(6, position.points.size(), "⭐ the key put from the level is still there");
        assertEquals(9f, position.points.get(1).number("x"), "⭐ with the numbers it was put with");
        assertEquals(0.5f, victims.row(document).points.get(0).number("x"), "and the other row's key was moved");
        attacker.sync();
        assertEquals(6, attacker.keyCount(), "the view has the row as it is the next time it looks");
    }

    /** In a row that eases, the slope the box works out for a new key is not kept as a tangent of the key's own. */
    @Test
    void aKeyAddedInTheBoxHasNoTangentsOfItsOwn() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow curves = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        Row position = curves.row(document);
        position.points.get(2).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.SMOOTH);
        document.touch();
        SequenceRowChannel channel = SequenceCurveRowEditor.channelOf(document, curves);
        assertEquals(Interpolation.CUBIC, channel.interp());
        assertNotNull(document.curveKeys().insertKey(channel, 0.6f, new float[] {0f, 0f, 0.4f}));
        Point added = position.points.get(1);
        assertEquals(0.6f, added.time);
        for (String number : List.of("x", "y", "z")) {
            assertFalse(
                    added.values.containsKey(number + SequenceRowTypes.ARRIVE)
                            || added.values.containsKey(number + SequenceRowTypes.LEAVE),
                    "⭐ no tangent of " + number + " is the new key's own");
        }
    }

    private static List<String> shapesOf(Row row) {
        List<String> shapes = new ArrayList<>();
        for (Point point : row.points) {
            shapes.add(point.text(SequenceRowTypes.SHAPE));
        }
        return shapes;
    }

    /**
     * Until a handle is dragged, an easing key's tangents follow its neighbours; from then on they are its own, kept
     * through the neighbours' moves and through a save and reopen.
     */
    @Test
    void aTangentDraggedIsTheKeysOwnFromThenOnAndIsSavedWithTheSequence() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow curves = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        Row position = curves.row(document);
        SequenceRowChannel channel = SequenceCurveRowEditor.channelOf(document, curves);
        assertEquals(Interpolation.LINEAR, channel.interp(), "no key of it eases: no handles to offer");
        position.points.get(2).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.SMOOTH);
        document.touch();
        channel.sync();
        assertEquals(Interpolation.CUBIC, channel.interp(), "a key that eases has handles");
        var keys = document.curveKeys();
        // z: 0 at 1.2 s, 1.1 at 1.5 s, 1.1 at 2.1 s; the middle key's slope comes from its neighbours
        float worked = (1.1f - 0f) / (2.1f - 1.2f);
        assertEquals(worked, channel.key(2).outTangent()[2], 1e-4f, "worked out from its neighbours");
        keys.setKeyValue(channel, channel.key(3), 2, 2f);
        assertEquals(
                (2f - 0f) / (2.1f - 1.2f),
                channel.key(2).outTangent()[2],
                1e-4f,
                "⭐ and worked out again when a neighbour is moved");
        assertFalse(
                position.points.get(2).values.containsKey("z" + SequenceRowTypes.LEAVE),
                "nothing of it is the key's own yet");

        keys.setKeyTangent(channel.key(2), false, 2, 5f);
        assertEquals(
                5f,
                position.points.get(2).values.get("z" + SequenceRowTypes.LEAVE),
                "⭐ a handle dragged is the key's own tangent");
        assertFalse(
                position.points.get(2).values.containsKey("x" + SequenceRowTypes.LEAVE),
                "of the number it was dragged on, and no other");
        keys.setKeyValue(channel, channel.key(3), 2, 1.1f);
        assertEquals(5f, channel.key(2).outTangent()[2], "⭐ kept when a neighbour is moved after");

        Sequence saved = SequenceCodec.read(SequenceCodec.write(document.toSequence()));
        TransformTrack track =
                (TransformTrack) saved.binding(SequenceDemo.ATTACKER).tracks().get(0);
        assertEquals(5f, track.position().z.keys().get(2).leaveTangent, "⭐ saved with the sequence");
        Row opened = curvesOf(SequenceDocument.of(saved), SequenceDemo.ATTACKER, SequenceRowTypes.POSITION)
                .row(SequenceDocument.of(saved));
        assertEquals(
                5f,
                opened.points.get(2).values.get("z" + SequenceRowTypes.LEAVE),
                "and the key's own when opened again");
    }

    /** The curve row under {@code slot}'s row of {@code type}; null for none. */
    private static SequenceTracks.CurveRow curvesOf(SequenceDocument document, String slot, SequenceRowType type) {
        for (var header : SequenceTracks.of(document)) {
            if (!(header instanceof SequenceTracks.Header named)
                    || named.slot() == null
                    || !named.slot().name.equals(slot)) {
                continue;
            }
            for (var track : header.children()) {
                for (var channel : track.children()) {
                    if (channel instanceof SequenceTracks.TrackRow row && row.row().type == type) {
                        return row.curves();
                    }
                }
            }
        }
        return null;
    }

    /** The row of the first effect section's first animation; null for none. */
    private static SequenceTracks.DriveRow firstDriveRow(SequenceDocument document) {
        for (var track : SequenceTracks.of(document)) {
            for (var under : track.children()) {
                for (var each : under.children()) {
                    if (each instanceof SequenceTracks.DriveRow drive && drive.point() == 0 && drive.drive() == 0) {
                        return drive;
                    }
                }
            }
        }
        return null;
    }

    private static FxTrack effectsOf(Sequence sequence) {
        for (SequenceTrack track : sequence.binding("actor").tracks()) {
            if (track instanceof FxTrack effects) {
                return effects;
            }
        }
        throw new AssertionError("no effects track on the actor");
    }

    @Test
    void everyTrackOfOursIsARowThatCanBeEdited() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        for (Row row : document.allRows()) {
            assertTrue(row.type.editable(), row.type.id() + " is taken apart, not carried through");
        }
        Slot camera = document.slot("wide");
        assertNotNull(camera);
        assertEquals(SequenceBinding.Kind.CAMERA, camera.kind);
        Row transform = camera.rows.get(0);
        assertEquals(SequenceRowTypes.TRANSFORM, transform.type);
        assertEquals(3, transform.children.size(), "position, facing, roll");
        assertEquals(2, transform.children.get(0).points.size());
        assertEquals(
                SequenceRowTypes.SMOOTH,
                transform.children.get(0).points.get(0).text(SequenceRowTypes.SHAPE),
                "a curve keyed smooth in code is smooth keys here");
    }

    /** The tracks' row types and the channel types under them. */
    private static List<SequenceRowType> everyRowType() {
        List<SequenceRowType> types = new ArrayList<>(SequenceRowTypes.TRACKS);
        types.add(SequenceRowTypes.POSITION);
        types.add(SequenceRowTypes.FACING);
        types.add(SequenceRowTypes.ROLL);
        types.add(SequenceRowTypes.WEIGHT);
        types.add(SequenceRowTypes.PARAMETER);
        types.add(SequenceRowTypes.RIG_WEIGHT);
        types.addAll(SequenceRowTypes.rigControls());
        types.addAll(SequenceRowTypes.parameterChannels());
        types.add(SequenceRowTypes.UNKNOWN);
        return types;
    }

    /**
     * A material parameters or custom data row is its renderer, its slot and how it finishes, and a channel a keyed
     * parameter or run of numbers, a key holding all its numbers: each makes its track again as it was, and a channel
     * with no keys is left out of it.
     */
    @Test
    void materialAndCustomDataRowsMakeTheirTracksAgain() {
        ComponentPath body = new ComponentPath("Body", "mesh_renderer", 1);
        Sequence written = Sequence.builder()
                .duration(3f)
                .role("actor", tracks -> tracks.materialParameters(body, keys -> keys.slot(2)
                                .scalar("Glow", 0f, 0f)
                                .scalar("Glow", 2f, 3f)
                                .vector("Offset", 1f, 1f, 2f, 3f)
                                .color("Tint", 0.5f, 2f, 0.5f, 0f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP))
                        .customPrimitiveData(body, keys -> keys.color(8, 0f, 1f, 0f, 0f, 1f)
                                .color(8, 1f, 0f, 1f, 0f, 0.5f)
                                .vector2(34, 0.5f, 0.25f, 0.75f)))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        Slot actor = document.slot("actor");
        List<SequenceTrack> tracks = written.binding("actor").tracks();
        for (int i = 0; i < tracks.size(); i++) {
            Row row = actor.rows.get(i);
            assertEquals(tracks.get(i), row.type.toTrack(row, document), "made again from its row: " + row.type.id());
        }

        Row material = actor.rows.get(0);
        assertEquals(SequenceRowTypes.MATERIAL_PARAMETERS, material.type);
        assertEquals(2, SequenceRowTypes.materialSlotOf(material));
        assertEquals(body, SequenceRowTypes.componentOf(material.settings));
        assertEquals(
                List.of("Glow", "Offset", "Tint"),
                material.children.stream().map(channel -> channel.label).toList());
        Row tint = material.children.get(2);
        assertTrue(SequenceRowTypes.isMaterialChannel(tint));
        assertEquals("material_color", tint.type.id());
        assertEquals(1, tint.points.size(), "one key holds all four numbers");
        assertEquals(0.5f, tint.points.get(0).number(SequenceRowTypes.parameterChannel(1)));
        assertEquals(0f, tint.points.get(0).number(SequenceRowTypes.parameterChannel(2)));
        assertEquals(1f, tint.points.get(0).number(SequenceRowTypes.parameterChannel(3)));
        assertEquals(
                0xFFFF8000,
                tint.type.colour(tint, tint.points.get(0)),
                "⭐ its key drawn in its colour, past 1 as bright as 1");
        assertEquals(
                "3",
                material.children
                        .get(0)
                        .type
                        .labelOf(
                                material.children.get(0),
                                material.children.get(0).points.get(1)));

        Row data = actor.rows.get(1);
        assertEquals(SequenceRowTypes.CUSTOM_PRIMITIVE_DATA, data.type);
        assertEquals(
                List.of("[8]", "[34]"),
                data.children.stream().map(channel -> channel.label).toList());
        assertFalse(SequenceRowTypes.isMaterialChannel(data.children.get(0)));
        assertEquals("custom_data_vector2", data.children.get(1).type.id());

        // a key added on a new channel, and one left with none
        Row glow = SequenceRowTypes.materialChannel(ParameterKind.SCALAR, "Rim");
        document.addChannel(material, glow);
        Row unkeyed = SequenceRowTypes.materialChannel(ParameterKind.SCALAR, "Unkeyed");
        document.addChannel(material, unkeyed);
        Point key = glow.type.newPoint(glow, 1f);
        key.values.put(SequenceRowTypes.parameterChannel(0), 0.75f);
        glow.add(key);
        MaterialParameterTrack made = (MaterialParameterTrack) material.type.toTrack(material, document);
        assertEquals(
                List.of("Glow", "Offset", "Tint", "Rim"),
                made.parameters().stream()
                        .map(MaterialParameterTrack.Parameter::name)
                        .toList());
        assertEquals(0.75f, made.parameters().get(3).channels().get(0).eval(1f), 1e-6f);
        Sequence saved = SequenceCodec.read(SequenceCodec.write(document.toSequence()));
        assertEquals(
                4,
                ((MaterialParameterTrack) saved.binding("actor").tracks().get(0))
                        .parameters()
                        .size(),
                "⭐ saved with the sequence, the unkeyed one not");
    }

    /**
     * A track whose numbers were keyed at different moments, as a file or another mod might make one: opened, each
     * number has a key wherever any of them has; one never keyed holds what it is written as unkeyed, and an unedited
     * row writes the track it was read from back.
     */
    @Test
    void aChannelKeyedAtDifferentMomentsIsOneKeyWhereverAnyNumberIsKeyed() {
        RichCurve red = new RichCurve();
        red.addKey(0f, 0.5f);
        red.addKey(2f, 1f);
        RichCurve green = new RichCurve();
        green.addKey(1f, 0.25f);
        MaterialParameterTrack track = new MaterialParameterTrack(
                ComponentPath.of("mesh_renderer"),
                MeshRendererBase.ALL_SLOTS,
                List.of(new MaterialParameterTrack.Parameter(
                        "Tint", ParameterKind.COLOR, List.of(red, green, new RichCurve(), new RichCurve()))),
                SequenceTrack.WhenFinished.RESTORE);
        Sequence written =
                Sequence.builder().role("actor", tracks -> tracks.track(track)).build();
        SequenceDocument document = SequenceDocument.of(written);
        Row tint = document.slot("actor").rows.get(0).children.get(0);
        assertEquals(
                List.of(0f, 1f, 2f),
                tint.points.stream().map(point -> point.time).toList());
        Point middle = tint.points.get(1);
        assertEquals(0.75f, middle.number(SequenceRowTypes.parameterChannel(0)), 1e-6f, "red between its keys");
        assertEquals(0.25f, middle.number(SequenceRowTypes.parameterChannel(1)), 1e-6f);
        assertEquals(1f, middle.number(SequenceRowTypes.parameterChannel(2)), "an unkeyed colour number is 1");
        assertEquals(written, document.toSequence(), "unedited, the track it was read from");
    }

    /** A field with no name is drawn as an empty label, and one with no tips leaves the author guessing. */
    @Test
    void everyKindOfRowAndEveryFieldOfItHasANameAndSaysWhatItDoes() throws Exception {
        JsonObject lang;
        try (var reader = new InputStreamReader(
                SequenceDocumentTest.class.getResourceAsStream("/assets/es/lang/en_us.json"), StandardCharsets.UTF_8)) {
            lang = JsonParser.parseReader(reader).getAsJsonObject();
        }
        List<String> wrong = new ArrayList<>();
        for (SequenceRowType type : everyRowType()) {
            if (!lang.has(type.nameKey())) {
                wrong.add(type.id() + " has no name: " + type.nameKey());
            }
            if (!lang.has(type.tipsKey())) {
                wrong.add(type.id() + " does not say what it does: " + type.tipsKey());
            }
            List<SequenceRowType.Field> fields = new ArrayList<>(type.settings());
            fields.addAll(type.values());
            for (SequenceRowType.Field field : fields) {
                if (field.kind() == SequenceRowType.FieldKind.FX_DRIVES) {
                    continue; // a list with rows of its own, each named there
                }
                if (!lang.has(field.label())) {
                    wrong.add(type.id() + "." + field.key() + " has no name: '" + field.label() + "'");
                }
                if (!lang.has(field.tips())) {
                    wrong.add(type.id() + "." + field.key() + " does not say what it does: '" + field.tips() + "'");
                }
            }
        }
        assertTrue(wrong.isEmpty(), String.join("; ", wrong));
    }

    /** Also: a kind there can be only one of per owner ({@code single()}) is not offered again once there. */
    @Test
    void aKindOfTrackIsOfferedOnlyWhereItMeansSomething() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot actor = document.slot("actor");
        Slot camera = document.slot("wide");
        Slot light = document.slot("key");
        assertTrue(SequenceRowTypes.SHAKE.fits(camera), "a shake is a camera's own");
        assertTrue(SequenceRowTypes.SHAKE.fits(actor), "and a body's, which may be looked through");
        assertFalse(SequenceRowTypes.SHAKE.fits(light));
        assertFalse(SequenceRowTypes.SHAKE.fits(null), "not the sequence's: it is somebody's view that shakes");
        assertTrue(SequenceRowTypes.FOCUS.fits(camera));
        assertFalse(SequenceRowTypes.FOCUS.fits(light));
        assertTrue(SequenceRowTypes.ANIMATION.fits(actor));
        assertFalse(SequenceRowTypes.ANIMATION.fits(camera), "a camera of the sequence's own plays no animation");
        assertFalse(SequenceRowTypes.ANIMATION.fits(null));
        assertTrue(SequenceRowTypes.CAMERA_CUT.fits(null));
        assertFalse(SequenceRowTypes.CAMERA_CUT.fits(camera));
        assertTrue(SequenceRowTypes.EVENT.fits(null) && SequenceRowTypes.EVENT.fits(actor), "said by either");
        assertTrue(SequenceRowTypes.CAMERA_CUT.single(), "there is one view to cut");
        assertTrue(SequenceRowTypes.TRANSFORM.single(), "and one place a thing stands");
        assertTrue(SequenceRowTypes.LOOK_AT.single() && SequenceRowTypes.FOCUS.single());
        assertTrue(SequenceRowTypes.ATTACH.single(), "one thing is followed at a time: its stretches are one row");
        assertTrue(SequenceRowTypes.ATTACH.fits(camera) && SequenceRowTypes.ATTACH.fits(actor));
        assertFalse(SequenceRowTypes.ATTACH.fits(null), "the sequence itself is nowhere to follow from");
        assertFalse(SequenceRowTypes.FX.single() || SequenceRowTypes.PROPERTY.single());
    }

    @Test
    void aShakeUnderACameraIsThatCamerasAndIsWrittenBackUnderIt() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .camera("wide", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 1f, 0f))
                        .shake(shakes -> shakes.shake(0.5f, 1f, CameraShake.IMPACT, 2f)))
                .cameraCut(shots -> shots.shot("wide", 0f, 2f))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        Row shakes = null;
        for (Row row : document.slot("wide").rows) {
            if (row.type == SequenceRowTypes.SHAKE) {
                shakes = row;
            }
        }
        assertNotNull(shakes, "taken apart as a row under its camera");
        assertTrue(document.rows().stream().noneMatch(row -> row.type == SequenceRowTypes.SHAKE));
        assertEquals(written, document.toSequence());
        // each amount is a number or a function over the section; a function is kept as it was saved
        CompoundTag drawn = new CompoundTag();
        drawn.putString("type", "curve");
        assertEquals(ShakeValue.of(2f), shakes.points.get(0).values.get("scale"), "a number until it is made one");
        shakes.points.get(0).values.put("scale", ShakeValue.of(3f));
        shakes.points.get(0).values.put("right", ShakeValue.function(drawn));
        document.touch();
        Sequence edited = SequenceCodec.read(SequenceCodec.write(document.toSequence()));
        ShakeTrack track = null;
        for (SequenceTrack each : edited.binding("wide").tracks()) {
            if (each instanceof ShakeTrack found) {
                track = found;
            }
        }
        assertNotNull(track, "⭐ and saved under it");
        assertEquals(ShakeValue.of(3f), track.sections().get(0).scale());
        assertEquals(ShakeValue.function(drawn), track.sections().get(0).shake().right(), "⭐ a function with it");
        assertEquals(CameraShake.IMPACT.up(), track.sections().get(0).shake().up(), "the rest as they were");
        assertTrue(edited.tracks().stream().noneMatch(each -> each instanceof ShakeTrack));
        // and opened again it is that function still
        Row again = null;
        for (Row row : SequenceDocument.of(edited).slot("wide").rows) {
            if (row.type == SequenceRowTypes.SHAKE) {
                again = row;
            }
        }
        assertEquals(ShakeValue.function(drawn), again.points.get(0).values.get("right"));
    }

    /**
     * A disabled object stays in the sequence as it is edited and saved, and is not in the sequence as it is played;
     * what follows it follows nothing meanwhile.
     */
    @Test
    void anObjectDisabledIsKeptInTheFileAndLeftOutOfWhatIsPlayed() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                .camera("wide", tracks -> tracks.attach(AttachTrack.Section.of(0f, 2f, "actor")))
                .cameraCut(shots -> shots.shot("wide", 0f, 2f))
                .build();
        assertSame(written, written.played(), "with nothing disabled, what is played is the sequence itself");
        SequenceDocument document = SequenceDocument.of(written);
        Slot actor = document.slot("actor");
        int before = document.version();
        document.setDisabled(actor, true);
        assertTrue(document.version() > before, "a change to save and to undo");
        document.setDisabled(actor, true);
        assertEquals(before + 1, document.version(), "once");

        Sequence saved = SequenceCodec.read(SequenceCodec.write(document.toSequence()));
        assertTrue(saved.binding("actor").disabled(), "⭐ saved so");
        assertFalse(saved.binding("wide").disabled());
        assertTrue(SequenceDocument.of(saved).slot("actor").disabled, "and opened so");
        assertEquals(1, saved.binding("actor").tracks().size(), "with its tracks, to be switched back on");

        Sequence played = saved.played();
        assertNull(played.binding("actor"), "⭐ not in what is played");
        assertNotNull(played.binding("wide"));
        assertNotNull(played.cameraCut(), "the sequence's own tracks are as they were");
        assertNull(
                AttachTrack.followedAt(saved, saved.binding("wide"), 1f),
                "⭐ what follows it follows nothing, asked of the sequence as the editor holds it");
        assertNull(AttachTrack.followedAt(played, played.binding("wide"), 1f), "and as it is played");

        document.setDisabled(document.slot("actor"), false);
        assertEquals(written, document.toSequence(), "switched back on, it is the sequence it was");
    }

    /**
     * Which object an event's body parameter takes is kept through the editor, and an object deleted leaves the
     * parameter with none — not with whichever object later takes its name.
     */
    @Test
    void theObjectsAnEventNamesAreKeptAndAnObjectDeletedIsNoneOfThem() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("attacker", tracks -> {})
                .role("victim", tracks -> {})
                .event(1f, "execute", null, java.util.Map.of("victim", "victim", "attacker", "attacker"))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        assertEquals(written, document.toSequence(), "opened and put back, the same objects");
        Row events = document.rows().get(0);
        assertEquals(SequenceRowTypes.EVENT, events.type);
        assertEquals(
                document.slot("victim").id,
                SequenceRowTypes.objectsOf(events.points.get(0).values).get("victim"));

        document.removeSlot(document.slot("victim"));
        EventTrack.Key key =
                ((EventTrack) document.toSequence().tracks().get(0)).keys().get(0);
        assertEquals(EventTrack.NOBODY, key.objects().get("victim"), "⭐ the deleted object's parameter takes none");
        assertEquals(SequenceBinding.idOf("attacker"), key.objects().get("attacker"), "the other's is left");
    }

    @Test
    void anAnimationsWarpTargetAtAnObjectDeletedIsAtNobody() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role(
                        "attacker",
                        tracks -> tracks.animation(
                                "",
                                sections -> sections.section(AnimationTrack.Section.montage("estest:lunge", 0f, 1f)
                                        .withWarps(List.of(
                                                AnimationTrack.Warp.at("Reach", SequenceBinding.idOf("victim")),
                                                AnimationTrack.Warp.at("Face", SequenceBinding.idOf("other")))))))
                .role("victim", tracks -> {})
                .role("other", tracks -> {})
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        document.removeSlot(document.slot("victim"));
        AnimationTrack.Section section = ((AnimationTrack)
                        document.toSequence().binding("attacker").tracks().get(0))
                .sections()
                .get(0);
        assertEquals(EventTrack.NOBODY, section.warps().get(0).object(), "⭐ the deleted object's warp is at nobody");
        assertEquals(SequenceBinding.idOf("other"), section.warps().get(1).object(), "the other's is left");
        assertEquals(AnimationTrack.Kind.MONTAGE, section.kind(), "⭐ a montage's section is a montage's when edited");
    }

    @Test
    void aSectionSaysWhichKindOfAnimationItPlaysAndASectionSayingNothingPlaysAClip() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .role(
                        "actor",
                        tracks -> tracks.animation(
                                "", sections -> sections.clip("walk", 0f, 1f).montage("walk", 1f, 1f)))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        Row row = document.slot("actor").rows.get(0);
        assertEquals(
                List.of(AnimationTrack.Kind.CLIP, AnimationTrack.Kind.MONTAGE),
                row.points.stream()
                        .map(point -> SequenceRowTypes.animationKindOf(point.values))
                        .toList(),
                "⭐ the same reference, one a clip and one a montage, each what it was said to be");
        assertEquals(
                AnimationTrack.Kind.CLIP.name(),
                SequenceRowTypes.ANIMATION
                        .newPoint(SequenceRowTypes.create(SequenceRowTypes.ANIMATION), 0f)
                        .values
                        .get(SequenceRowTypes.ANIMATION_KIND),
                "⭐ a new section on an empty row says it is a clip: what is pasted onto it takes only what it has");
        assertEquals(
                AnimationTrack.Kind.MONTAGE.name(),
                SequenceRowTypes.ANIMATION.newPoint(row, 1.5f).values.get(SequenceRowTypes.ANIMATION_KIND),
                "one after a montage's section is a montage's, as its other values are the one before's");
        row.points.get(1).values.remove(SequenceRowTypes.ANIMATION_KIND);
        assertEquals(
                AnimationTrack.Kind.CLIP,
                ((AnimationTrack)
                                document.toSequence().binding("actor").tracks().get(0))
                        .sections()
                        .get(1)
                        .kind(),
                "a point that says nothing plays a clip");
        assertEquals(
                0.6f,
                AnimationTrack.Section.lengthToPlay(1.6f, 0.4f, 2f),
                1e-6f,
                "⭐ once through: from its offset, at its rate");
        assertEquals(0f, AnimationTrack.Section.lengthToPlay(1f, 2f, 1f), "an offset past the end plays nothing");
    }

    @Test
    void aTrackMovedTakesThePlaceOfTheOneItIsDroppedOnAmongItsObjectsTracksOnly() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot actor = document.slot("actor");
        List<Row> before = List.copyOf(actor.rows);
        int version = document.version();
        Row last = before.getLast();
        assertTrue(document.moveRow(last, 0), "moved to the first place");
        assertEquals(last, actor.rows.getFirst(), "⭐ first now");
        assertEquals(before.subList(0, before.size() - 1), actor.rows.subList(1, actor.rows.size()), "the rest after");
        assertTrue(document.version() > version, "a change: saved, and one step of History");
        assertTrue(!document.moveRow(last, 0), "no move to where it is");
        assertTrue(document.moveRow(last, 99), "a place past the end is the last");
        assertEquals(before, actor.rows, "⭐ back where it was");
        Row channel = before.stream()
                .filter(row -> !row.children.isEmpty())
                .findFirst()
                .orElseThrow()
                .children
                .getFirst();
        assertTrue(!document.moveRow(channel, 0), "⭐ a channel keeps the place its track gives it");
    }

    @Test
    void anObjectMovedTakesThePlaceOfTheOneItIsDroppedOnAndIsSavedInThatOrder() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        Slot camera = document.slot(SequenceDemo.CAMERA);
        assertTrue(document.moveSlot(camera, 0));
        assertEquals(camera, document.slots().getFirst(), "⭐ first now");
        assertEquals(
                SequenceDemo.CAMERA,
                document.toSequence().bindings().getFirst().name(),
                "⭐ and first in what is saved and played");
    }

    @Test
    void whatAnEventCarriesIsItsOwnDataAndIsSavedAsItIsSet() {
        CompoundTag hurt = new CompoundTag();
        hurt.putInt("damage", 4);
        Sequence written = Sequence.builder()
                .duration(2f)
                .role("actor", tracks -> tracks.event(1f, "hit", hurt).event(1.5f, "done"))
                .build();
        SequenceDocument document = SequenceDocument.of(written);
        Row events = document.slot("actor").rows.get(0);
        assertEquals(SequenceRowTypes.EVENT, events.type);
        assertEquals(hurt, events.points.get(0).values.get("payload"), "as data, not as text to be read again");
        assertEquals(new CompoundTag(), events.points.get(1).values.get("payload"), "none is an empty one");
        assertEquals(written, document.toSequence());

        CompoundTag more = hurt.copy();
        more.putString("with", "blade");
        events.points.get(0).values.put("payload", more);
        document.touch();
        EventTrack saved = (EventTrack) SequenceCodec.read(SequenceCodec.write(document.toSequence()))
                .binding("actor")
                .tracks()
                .get(0);
        assertEquals(more, saved.keys().get(0).payload(), "⭐ saved as set");
        // what is played is not the editor's own: changing either leaves the other
        EventTrack built =
                (EventTrack) document.toSequence().binding("actor").tracks().get(0);
        built.keys().get(0).payload().putInt("damage", 99);
        assertEquals(4, ((CompoundTag) events.points.get(0).values.get("payload")).getInt("damage"));
    }

    @Test
    void aRollKeyedIsTheTransformsRoll() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot camera = document.slot("wide");
        document.keyRoll(camera, 1f, 20f);
        document.keyRoll(camera, 1f, 25f);
        Row roll = SequenceDocument.transform(camera).children.get(2);
        assertEquals(1, roll.points.size(), "the key at that moment is moved, not doubled");
        TransformTrack made =
                (TransformTrack) document.toSequence().binding("wide").tracks().get(0);
        assertEquals(25f, made.roll().eval(1f), 1e-5f);
    }

    /** An unkeyed parameter channel is not saved and does not count as an edit. */
    @Test
    void aNumberOfAnEffectThatNothingKeysIsNothingOfTheSequence() {
        Sequence written = everyKind();
        SequenceDocument document = SequenceDocument.of(written);
        Row effect = null;
        for (Row row : document.rows()) {
            if (row.type == SequenceRowTypes.POST_EFFECT) {
                effect = row;
            }
        }
        assertNotNull(effect);
        int version = document.version();
        Row unkeyed = SequenceRowTypes.parameter("Lightness");
        effect.children.add(unkeyed);
        assertEquals(written, document.toSequence(), "⭐ a channel with no key changes nothing");
        assertEquals(version, document.version());
        Point key = unkeyed.type.newPoint(unkeyed, 1f);
        key.values.put("value", 0.5f);
        unkeyed.add(key);
        document.touch();
        PostEffectTrack made = null;
        for (SequenceTrack each : document.toSequence().tracks()) {
            if (each instanceof PostEffectTrack found) {
                made = found;
            }
        }
        assertNotNull(made);
        assertEquals(0.5f, made.params().get("Lightness").eval(1f), 1e-5f, "and keyed, it is the effect's number");
    }

    /**
     * Read from its track, a post effect row has only the keyed parameters; the rest are filled in in the effect's
     * order. The timeline knows a row by its position, so a parameter that moved when keyed would be handed another's
     * open curves and picked keys.
     */
    @Test
    void anEffectsNumbersAreRowsInTheEffectsOwnOrderWhicheverOfThemAreKeyed() {
        Sequence written = Sequence.builder()
                .duration(2f)
                .postEffect("bloom_effect", keys -> keys.weight(0f, 1f).param("Strength", 0f, 2f))
                .build();
        List<String> effects = List.of("Radius", "Threshold", "Strength");
        SequenceDocument document = SequenceDocument.of(written);
        Row effect = document.rows().get(0);
        assertEquals(List.of("Strength"), labels(effect), "as its track has it: the one that is keyed");
        assertTrue(SequencePostEffects.order(effect, effects, false));
        assertEquals(effects, labels(effect), "⭐ the keyed one where the effect has it, not first");
        assertEquals(SequenceRowTypes.WEIGHT, effect.children.get(0).type, "after its weight");
        assertEquals(written, document.toSequence(), "and nothing of the sequence is changed by it");
        assertFalse(SequencePostEffects.order(effect, effects, false), "already so: nothing to do");
        // a keyed parameter the effect lacks stays, after the rest, when a sequence is opened; it goes when another
        // effect is picked
        Row stray = SequenceRowTypes.parameter("Darkness");
        effect.children.add(1, stray);
        SequencePostEffects.order(effect, effects, false);
        assertEquals(List.of("Radius", "Threshold", "Strength", "Darkness"), labels(effect));
        SequencePostEffects.order(effect, effects, true);
        assertEquals(effects, labels(effect));
    }

    private static List<String> labels(Row effect) {
        List<String> labels = new ArrayList<>();
        for (Row channel : effect.children) {
            if (channel.type == SequenceRowTypes.PARAMETER) {
                labels.add(channel.label);
            }
        }
        return labels;
    }

    @Test
    void eachKeySaysHowItGoesOnToTheNext() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Row property = null;
        for (Row row : document.slot("wide").rows) {
            if (row.type == SequenceRowTypes.PROPERTY) {
                property = row;
            }
        }
        assertNotNull(property);
        // 70 at 0 s, 40 at 2 s, the first key stepping
        property.points.get(0).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.STEP);
        property.points.get(1).values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.LINEAR);
        Point third = property.type.newPoint(property, 3f);
        third.values.put("value", 50f);
        property.add(third);
        document.touch();
        PropertyTrack track = null;
        for (SequenceTrack each : document.toSequence().binding("wide").tracks()) {
            if (each instanceof PropertyTrack found) {
                track = found;
            }
        }
        assertNotNull(track);
        assertEquals(70f, track.curve().eval(1.9f), 1e-5f, "⭐ a step holds its value up to the next key");
        assertEquals(40f, track.curve().eval(2f), 1e-5f);
        assertEquals(45f, track.curve().eval(2.5f), 1e-5f, "and a straight key goes straight on");
        // and read back into a row, each key keeps its shape
        Row again = (Row) SequenceRowTypes.PROPERTY.fromTrack(track);
        assertEquals(SequenceRowTypes.STEP, again.points.get(0).text(SequenceRowTypes.SHAPE));
        assertEquals(SequenceRowTypes.LINEAR, again.points.get(1).text(SequenceRowTypes.SHAPE));
    }

    @Test
    void aSlotKeyedWhereItIsPutHasATransformWithThatKey() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot light = document.slot("key");
        assertTrue(light.rows.stream().noneMatch(row -> row.type == SequenceRowTypes.TRANSFORM));
        document.keyTransform(light, 1f, 2f, 3f, 4f, 45f, 120f);
        Row transform = light.rows.get(0);
        assertEquals(SequenceRowTypes.TRANSFORM, transform.type, "given a transform track, first of its tracks");
        Point at = transform.children.get(0).points.get(0);
        assertEquals(1f, at.time);
        assertEquals(3f, at.number("y"));
        assertEquals(
                90f, transform.children.get(1).points.get(0).number("pitch"), "a pitch is kept within straight up");
        // keyed again at the same moment: moved, not doubled
        document.keyTransform(light, 1f, 5f, 3f, 4f, 45f, 0f);
        assertEquals(1, transform.children.get(0).points.size());
        assertEquals(5f, transform.children.get(0).points.get(0).number("x"));
        TransformTrack made =
                (TransformTrack) document.toSequence().binding("key").tracks().get(0);
        assertEquals(5f, made.position().x.eval(1f), 1e-5f);
        assertEquals(45f, made.yaw().eval(1f), 1e-5f);
    }

    @Test
    void aKeyMovedOnItsRowIsAKeyMovedInTheSequence() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Row property = null;
        for (Row row : document.slot("wide").rows) {
            if (row.type == SequenceRowTypes.PROPERTY) {
                property = row;
            }
        }
        assertNotNull(property);
        Point last = property.points.get(1);
        assertEquals(40f, last.number("value"));
        last.time = 3f;
        last.values.put("value", 25f);
        document.touch();
        PropertyTrack track = null;
        for (SequenceTrack each : document.toSequence().binding("wide").tracks()) {
            if (each instanceof PropertyTrack found) {
                track = found;
            }
        }
        assertNotNull(track);
        assertEquals(25f, track.curve().eval(3f), 1e-5f);
        assertEquals(70f, track.curve().eval(0f), 1e-5f);
    }

    @Test
    void aSlotAndATrackAddedAreInTheSequenceAndAnUndoTakesThemOutAgain() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        CompoundTag before = document.snapshot();
        int version = document.version();
        Slot second = document.addSlot(SequenceBinding.Kind.CAMERA, "wide");
        assertEquals("wide 2", second.name, "a name no other slot has");
        document.addRow(second, SequenceRowTypes.create(SequenceRowTypes.TRANSFORM));
        Row cuts = null;
        for (Row row : document.rows()) {
            if (row.type == SequenceRowTypes.CAMERA_CUT) {
                cuts = row;
            }
        }
        assertNotNull(cuts);
        Point shot = cuts.type.newPoint(cuts, 3f);
        assertTrue(shot.flag("additive"), "a new point starts as the one before it is: here, laid over the view");
        shot.values.put("additive", false);
        shot.values.put("camera", second.id.toString());
        cuts.add(shot);
        document.touch();
        assertNotEquals(version, document.version());

        Sequence made = document.toSequence();
        assertNotNull(made.binding("wide 2"));
        CameraCutTrack track = null;
        for (SequenceTrack each : made.tracks()) {
            if (each instanceof CameraCutTrack found) {
                track = found;
            }
        }
        assertNotNull(track);
        assertEquals(3, track.shots().size());
        assertEquals(second.id, track.shotAt(3.5f).camera(), "the new shot looks through the new slot");
        assertEquals("wide 2", cuts.type.labelOf(cuts, shot), "and says so on its lane");

        document.restore(before);
        assertEquals(everyKind(), document.toSequence());
        assertFalse(document.allRows().contains(cuts), "every row is made again by a restore");
    }

    /**
     * A light is set up in its slot — a spot rather than a point, its cone — and what is set there is what the light
     * is made as, through a save and through the editor. Set up no further, it is the light component as it is made.
     */
    @Test
    void aLightIsMadeAsItsSlotSetsItUp() {
        // a component's fields are saved through LDLib2's accessors, which only a launched game registers
        HeadlessAccessors.registerAll();
        Sequence written = Sequence.builder()
                .duration(2f)
                .light(
                        "spot",
                        light -> {
                            light.type = LightComponent.Type.SPOT;
                            light.outerAngle = 40f;
                            light.color = 0xFFFF8040;
                        },
                        tracks -> tracks.property("light", "intensity", keys -> keys.key(0f, 3f)))
                .light("plain", tracks -> {})
                .build();
        assertEquals(written, SequenceCodec.read(SequenceCodec.write(written)), "saved and read back");

        SequenceDocument document = SequenceDocument.of(written);
        assertEquals(written, document.toSequence(), "through the editor");
        LightComponent made =
                SequenceCamera.lightOf(document.toSequence().binding("spot").settings());
        assertEquals(LightComponent.Type.SPOT, made.type);
        assertEquals(40f, made.outerAngle);
        assertEquals(0xFFFF8040, made.color);

        LightComponent plain =
                SequenceCamera.lightOf(document.toSequence().binding("plain").settings());
        LightComponent fresh = new LightComponent();
        assertEquals(LightComponent.Type.POINT, plain.type);
        assertEquals(fresh.intensity, plain.intensity, "lit as any light is until it is set or keyed otherwise");
        assertTrue(plain.intensity > 0f);

        // changed in the editor, it is a change to the sequence, and an undo's snapshot carries it
        Slot spot = document.slot("spot");
        made.type = LightComponent.Type.POINT;
        spot.settings = made.serialize();
        document.touch();
        CompoundTag changed = document.snapshot();
        assertNotEquals(written, document.toSequence());
        document.restore(SequenceCodec.write(written));
        assertEquals(LightComponent.Type.SPOT, SequenceCamera.lightOf(document.slot("spot").settings).type);
        document.restore(changed);
        assertEquals(LightComponent.Type.POINT, SequenceCamera.lightOf(document.slot("spot").settings).type);
    }

    @Test
    void aSlotCannotTakeANameAnotherHas() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot actor = document.slot("actor");
        assertFalse(document.renameSlot(actor, "wide"));
        assertFalse(document.renameSlot(actor, "  "));
        assertTrue(document.renameSlot(actor, "hero"));
        // shots and look-ats name a slot by id, so a rename breaks none of them
        assertEquals(actor.id, document.toSequence().binding("hero").id());
    }

    /**
     * The whole-sequence round trip cannot catch this: a track nobody touched is written back as the object it was read
     * from, however wrong its row, so what a row loses is only lost on the first edit.
     */
    @Test
    void everyRowMadeAgainIsTheTrackItWasReadFrom() {
        for (Sequence written : List.of(everyKind(), SequenceDemo.build("estest:lunge", "estest:fall"))) {
            SequenceDocument document = SequenceDocument.of(written);
            List<Row> top = new ArrayList<>(document.rows());
            for (Slot slot : document.slots()) {
                top.addAll(slot.rows);
            }
            assertFalse(top.isEmpty());
            for (Row row : top) {
                assertNotNull(row.source, row.type.id() + " was read from a track");
                assertEquals(row.source, row.type.toTrack(row, document), "a " + row.type.id() + " row made again");
            }
        }
    }

    /**
     * Every view is told of every edit. A drive view that wrote its untouched curves back would mark the sequence
     * changed, and the row being edited would take that for its keys gone stale and read them again over the edit.
     */
    @Test
    void aCurveEditedBesideAnEffectsAnimationIsKeptAndTheAnimationLeftAlone() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Point section = null;
        for (Row row : document.slot("actor").rows) {
            if (row.type == SequenceRowTypes.FX) {
                section = row.points.get(0);
            }
        }
        assertNotNull(section);
        // make every view of what the section animates, as drawing its rows would, so each is told of the edit
        int views = 0;
        for (var track : SequenceTracks.of(document)) {
            for (var under : track.children()) {
                for (var each : under.children()) {
                    if (each instanceof SequenceTracks.DriveRow drive) {
                        views += SequenceDriveRowEditor.channelsOf(document, drive)
                                .size();
                    }
                }
            }
        }
        assertEquals(4, views, "three numbers of a scale and one of a rate");
        Object animated = section.values.get(SequenceRowTypes.DRIVES);

        SequenceTracks.CurveRow curves = curvesOf(document, "actor", SequenceRowTypes.POSITION);
        assertNotNull(curves);
        Row position = curves.row(document);
        SequenceRowChannel channel = SequenceCurveRowEditor.channelOf(document, curves);
        int version = document.version();
        document.curveKeys().setKeyValue(channel, channel.key(0), 0, 9f);

        assertEquals(9f, position.points.get(0).number("x"), "the key is where it was put");
        assertTrue(animated == section.values.get(SequenceRowTypes.DRIVES), "nothing of the animation was written");
        assertEquals(version + 1, document.version(), "one edit, of one row");
    }

    @Test
    void anObjectTakenOutTakesWhatWasAboutItWithItAndAnUndoBringsItAllBack() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        CompoundTag before = document.snapshot();
        Row cuts = cameraCuts(document);
        assertEquals(2, cuts.points.size(), "a shot and an additive shot, both through the wide camera");

        document.removeSlot(document.slot("actor"));
        Slot wide = document.slot("wide");
        List<SequenceRowType> left = new ArrayList<>();
        wide.rows.forEach(row -> left.add(row.type));
        assertFalse(left.contains(SequenceRowTypes.LOOK_AT), "the look-at on the actor went with the actor");
        assertFalse(left.contains(SequenceRowTypes.FOCUS), "and the focus on it");
        for (Row row : wide.rows) {
            if (row.type == SequenceRowTypes.ATTACH) {
                assertTrue(row.points.isEmpty(), "and the stretches it followed the actor for");
            }
        }
        assertTrue(left.contains(SequenceRowTypes.ATTACH), "the row itself is the camera's still");
        assertTrue(left.contains(SequenceRowTypes.TRANSFORM) && left.contains(SequenceRowTypes.PROPERTY));
        assertEquals(2, cuts.points.size(), "shots through another object are left");

        document.removeSlot(wide);
        assertTrue(cuts.points.isEmpty(), "the shots through it went with it");

        document.restore(before);
        assertEquals(everyKind(), document.toSequence(), "one step back, all of it");
    }

    /** A file made elsewhere may still name an object the sequence has not got: said, not shown as blank. */
    @Test
    void aShotOfACameraTheSequenceHasNotGotSaysSo() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Row cuts = cameraCuts(document);
        Point shot = cuts.points.get(0);
        assertEquals("wide", cuts.type.labelOf(cuts, shot));

        shot.values.put("camera", java.util.UUID.randomUUID().toString());
        String missing = Component.translatable("es.sequence.slot.missing").getString();
        assertEquals(missing, cuts.type.labelOf(cuts, shot));
        assertEquals(missing, SequenceFields.slotName(document, shot.text("camera")));

        shot.values.put("camera", "");
        assertEquals("", cuts.type.labelOf(cuts, shot));
        assertEquals(
                Component.translatable("es.sequence.slot.none").getString(), SequenceFields.slotName(document, ""));
    }

    private static Row cameraCuts(SequenceDocument document) {
        for (Row row : document.rows()) {
            if (row.type == SequenceRowTypes.CAMERA_CUT) {
                return row;
            }
        }
        throw new AssertionError("no camera cuts");
    }

    /**
     * Section rows and key rows are served by two instances of one editor; unless they are siblings, a drag across both
     * moves one kind and leaves the other behind.
     */
    /**
     * The preview scene (doc 69 §31, §32): laid out at the scene's origin, on one of its anchors or at a place of it, the
     * origin going with the scene it is a place of; an object plays one role at a time, only a role has one, and all
     * of it is saved and undone with the rest.
     */
    @Test
    void aPreviewSceneItsOriginAndWhoPlaysEachRoleThereAreTheSequencesOwn() {
        SequenceDocument document = SequenceDocument.of(Sequence.builder()
                .duration(2f)
                .role("hero", tracks -> {})
                .role("boss", tracks -> {})
                .build());
        Slot hero = document.slot("hero");
        Slot boss = document.slot("boss");
        UUID anchor = UUID.randomUUID();
        UUID stand = UUID.randomUUID();
        document.setPreviewAnchor(anchor);
        assertNull(document.previewScene().anchor(), "no anchor with no scene to be an object of");
        document.setPreviewScene("es:arena");
        assertTrue(document.previewScene().atSceneOrigin(), "a scene's preview starts at the scene's origin");
        document.setPreviewSpot(new Vec3(3, -60, 5), 90f);
        assertEquals(new Vec3(3, -60, 5), document.previewScene().at());
        assertEquals(90f, document.previewScene().yaw());
        assertEquals(
                document.previewScene(),
                SequenceDocument.of(document.toSequence()).previewScene(),
                "a place of the scene saved");
        document.setPreviewAnchor(anchor);
        assertEquals(anchor, document.previewScene().anchor());
        assertEquals(Vec3.ZERO, document.previewScene().at(), "on an anchor, no place of its own");
        CompoundTag before = document.snapshot();
        int version = document.version();
        document.setSceneObject(hero, stand);
        assertTrue(document.version() > version, "a change the preview hears of");
        assertEquals(stand, document.sceneObject(hero));
        document.setSceneObject(boss, stand);
        assertEquals(stand, document.sceneObject(boss));
        assertNull(document.sceneObject(hero), "an object plays one role: it left the other");
        Sequence saved = document.toSequence();
        assertEquals(SequencePreviewScene.of("es:arena").onAnchor(anchor), saved.preview());
        assertEquals(stand, saved.binding("boss").sceneObject());
        assertEquals(
                stand,
                SequenceDocument.of(saved)
                        .sceneObject(SequenceDocument.of(saved).slot("boss")));
        document.restore(before);
        assertNull(document.sceneObject(document.slot("boss")), "undone with the rest");
        assertEquals(anchor, document.previewScene().anchor());
        document.setPreviewAnchor(null);
        assertTrue(document.previewScene().atSceneOrigin(), "off the anchor: back at the scene's origin");
        document.setPreviewAnchor(anchor);
        document.setPreviewScene("es:other");
        assertTrue(document.previewScene().atSceneOrigin(), "another scene: the anchor was an object of the last");
        Slot camera = document.addSlot(SequenceBinding.Kind.CAMERA, "cam");
        document.setSceneObject(camera, stand);
        assertNull(document.sceneObject(camera), "only a role is played by a scene's object");
    }

    // ---- Control Rig rows (doc 70 §13.13)

    /** An FK rig over the actor keying the arm's turn about Z alone, and a component's rig keying Reach. */
    private static Sequence rigged() {
        return Sequence.builder()
                .duration(3f)
                .role("actor", "estest:stand_in", tracks -> tracks.controlRig(keys -> keys.fk()
                                .blend(ControlRigLayer.Blend.OVERRIDE)
                                .weight(0f, 0f)
                                .weight(1f, 1f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 5, 0f, 10f)
                                .key("arm", RigControlType.EULER_TRANSFORM, 5, 2f, 90f))
                        .controlRig(keys -> keys.component(new ComponentPath("Body", "control_rig", 1))
                                .key("Reach", RigControlType.FLOAT, 0, 0.5f, 1f)
                                .whenFinished(SequenceTrack.WhenFinished.KEEP)))
                .build();
    }

    private static Row control(Row rig, String name) {
        for (Row child : rig.children) {
            if (child.label.equals(name)) {
                return child;
            }
        }
        throw new AssertionError("no row for " + name);
    }

    @Test
    void aControlRigTrackIsARowOfItsControlsAndIsPutBackAsItWas() {
        Sequence written = rigged();
        SequenceDocument document = SequenceDocument.of(written);
        assertEquals(written, document.toSequence());
        Slot actor = document.slot("actor");
        Row fk = actor.rows.get(0);
        assertEquals(SequenceRowTypes.CONTROL_RIG, fk.type);
        assertEquals(SequenceRowTypes.RIG_FK, fk.text(SequenceRowTypes.RIG_SOURCE));
        assertEquals(SequenceRowTypes.RIG_WEIGHT, fk.children.get(0).type, "its weight, first");
        assertEquals(2, fk.children.get(0).points.size());
        Row arm = control(fk, "arm");
        assertEquals(SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM), arm.type);
        assertEquals(2, arm.points.size(), "a point where any of its channels is keyed");
        assertEquals(90f, arm.points.get(1).number(SequenceRowTypes.rigChannel(5)), 1e-4f);
        SequenceRowTypes.RigControlRow kind = (SequenceRowTypes.RigControlRow) arm.type;
        assertTrue(kind.keyed(arm, 5));
        assertFalse(kind.keyed(arm, 0), "a channel the track does not key is not keyed by its row");
        Row component = actor.rows.get(1);
        assertEquals(SequenceRowTypes.RIG_COMPONENT, component.text(SequenceRowTypes.RIG_SOURCE));
        assertEquals(new ComponentPath("Body", "control_rig", 1), SequenceRowTypes.componentOf(component.settings));
    }

    @Test
    void anEditedControlKeepsTheChannelsItDoesNotKeyUnkeyed() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row arm = control(fk, "arm");
        arm.points.get(1).values.put(SequenceRowTypes.rigChannel(5), 45f);
        document.touch();
        ControlRigTrack track = (ControlRigTrack)
                document.toSequence().bindings().get(0).tracks().get(0);
        ControlRigTrack.Control saved = track.controls().get(0);
        assertEquals(45f, saved.channels().get(5).eval(2f), 1e-4f);
        assertTrue(saved.channels().get(0).isEmpty(), "unkeyed it stays: the animation keeps the arm's place");
        assertTrue(saved.channels().get(3).isEmpty());
        assertEquals(ControlRigLayer.Blend.OVERRIDE, track.blend());
        assertTrue(track.fk());
    }

    @Test
    void aControlWithNoKeysIsLeftOutAndKeyingOneKeysAllItsChannels() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row spine = SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM, "spine");
        fk.children.add(spine);
        document.touch();
        ControlRigTrack track = (ControlRigTrack)
                document.toSequence().bindings().get(0).tracks().get(0);
        assertEquals(1, track.controls().size(), "a control row with no keys keys nothing");

        float[] values = {0.5f, 1f, 0f, 0f, 30f, 0f, 1f, 1f, 2f};
        SequenceControlRigs.key(document, spine, 1f, values);
        SequenceControlRigs.key(document, spine, 0.25f, values);
        values[4] = 60f;
        SequenceControlRigs.key(document, spine, 1f, values);
        assertEquals(2, spine.points.size(), "a key where there is one takes it over");
        assertEquals(0.25f, spine.points.get(0).time, 1e-6f, "in time order");
        track = (ControlRigTrack)
                document.toSequence().bindings().get(0).tracks().get(0);
        ControlRigTrack.Control keyed = track.controls().get(1);
        assertEquals("spine", keyed.name());
        for (int channel = 0; channel < 9; channel++) {
            assertFalse(keyed.channels().get(channel).isEmpty(), "every channel keyed: " + channel);
        }
        assertEquals(60f, keyed.channels().get(4).eval(1f), 1e-4f);
        assertEquals(2f, keyed.channels().get(8).eval(1f), 1e-4f);
    }

    @Test
    void anAddedRowsKeyNowIsTheChangeItsKeysMakeAndNothingWithNone() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        fk.settings.put(SequenceRowTypes.RIG_BLEND, ControlRigLayer.Blend.ADDITIVE.name());
        assertTrue(SequenceControlRigs.adds(fk));
        float[] keyed = SequenceControlRigs.keyNow(fk, control(fk, "arm"), null, 1f);
        assertNotNull(keyed, "the keys it adds: nothing playing is needed");
        assertEquals(50f, keyed[5], 1e-3f, "halfway from 10 to 90");
        Row empty = SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM, "spine");
        float[] none = SequenceControlRigs.keyNow(fk, empty, null, 1f);
        assertEquals(0f, none[0]);
        assertEquals(1f, none[6], "a scale adds nothing at 1");
        assertNull(
                SequenceControlRigs.keyNow(
                        document.slot("actor").rows.get(1),
                        control(document.slot("actor").rows.get(1), "Reach"),
                        null,
                        0f),
                "a value from the rig needs the rig playing");
    }

    /** Review H1 (editor): a key added on a control's lane holds it where it is, never zeros. */
    @Test
    void aKeyAddedOnAControlsLaneHoldsItWhereItIs() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row spine = SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM, "spine");
        spine.document = document;
        fk.children.add(spine);
        Point first = spine.type.newPoint(spine, 1f);
        assertEquals(1f, first.number(SequenceRowTypes.rigChannel(6)), "a scale of nothing would hide the bone");
        assertEquals(1f, first.number(SequenceRowTypes.rigChannel(8)));
        Row arm = control(fk, "arm");
        Point between = arm.type.newPoint(arm, 1f);
        assertEquals(50f, between.number(SequenceRowTypes.rigChannel(5)), 1e-3f, "as the arm's keys have it there");
        Point before = arm.type.newPoint(arm, -1f);
        assertEquals(10f, before.number(SequenceRowTypes.rigChannel(5)), 1e-3f, "before its first key, that key's");
    }

    /** root → spine → arm, for the rows an FK rig on it has. */
    private static com.lowdragmc.entitystudio.core.skeleton.Skeleton threeBones() {
        com.lowdragmc.entitystudio.core.skeleton.LocalPose bind =
                new com.lowdragmc.entitystudio.core.skeleton.LocalPose(3);
        bind.setTranslation(1, 0f, 1f, 0f);
        bind.setTranslation(2, 0f, 1f, 0f);
        return new com.lowdragmc.entitystudio.core.skeleton.Skeleton(
                new com.lowdragmc.entitystudio.core.skeleton.Joint[] {
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("root", -1),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("spine", 0),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("arm", 1)
                },
                bind);
    }

    private static List<SequenceControlRigs.Listed> fkControls(
            com.lowdragmc.entitystudio.core.skeleton.Skeleton bones) {
        return SequenceControlRigs.list(com.lowdragmc.entitystudio.core.controlrig.FkRig.definition(bones), bones);
    }

    @Test
    void aRigsRowsAreItsControlsInItsOrderTheKeyedOnesKeptAndTheirsLast() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row arm = control(fk, "arm");
        Row stray = SequenceRowTypes.rigControl(RigControlType.FLOAT, "stray");
        stray.add(new Point(0f));
        fk.children.add(stray);
        List<SequenceControlRigs.Listed> listed = fkControls(threeBones());
        assertEquals(
                List.of("root", "spine", "arm"),
                listed.stream().map(SequenceControlRigs.Listed::name).toList());
        assertEquals(1f, listed.get(1).start()[1], 1e-5f, "a control starts where its bone rests");
        assertTrue(SequenceControlRigs.order(fk, listed));
        assertEquals(
                List.of("", "root", "spine", "arm", "stray"),
                fk.children.stream().map(row -> row.label).toList(),
                "the weight, the rig's controls in its order, then one keyed the rig has not got");
        assertSame(arm, control(fk, "arm"), "a keyed row kept, not made again");
        assertFalse(SequenceControlRigs.order(fk, listed), "and so again: nothing to change");

        Row component = document.slot("actor").rows.get(1);
        SequenceControlRigs.order(component, List.of());
        assertTrue(
                component.children.stream().noneMatch(row -> row.type == SequenceRowTypes.RIG_WEIGHT),
                "a component's rig is laid over nothing: no weight");
    }

    @Test
    void aClipLoadedIntoAnFkRowReplacesItsStretchAndKeysWhatItsChannelsHeldForNothing() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        com.lowdragmc.entitystudio.core.skeleton.Skeleton bones = threeBones();
        SequenceControlRigs.order(fk, fkControls(bones));
        Row arm = control(fk, "arm");
        // the arm keyed at 0 and 2 on its turn about Z alone; a clip of 0.5 s read in at 1 s
        com.lowdragmc.entitystudio.core.clip.Track lift = new com.lowdragmc.entitystudio.core.clip.Track(
                "arm",
                com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                Interpolation.LINEAR,
                new float[] {0f, 0.5f},
                new float[] {0f, 1f, 0f, 0f, 3f, 0f});
        com.lowdragmc.entitystudio.core.clip.Clip clip = new com.lowdragmc.entitystudio.core.clip.Clip(
                "lift",
                0.5f,
                false,
                new com.lowdragmc.entitystudio.core.clip.Track[] {lift},
                com.lowdragmc.entitystudio.core.clip.Clip.NO_NOTIFIES,
                null);
        assertTrue(SequenceControlRigs.loadClip(document, fk, bones, clip, 1f));
        SequenceRowTypes.RigControlRow kind = (SequenceRowTypes.RigControlRow) arm.type;
        assertTrue(kind.keyed(arm, 1), "its place keyed from now on");
        assertEquals(
                1f,
                arm.points.getFirst().number(SequenceRowTypes.rigChannel(1)),
                1e-5f,
                "a key before the clip holds its place as the clip begins, not the nothing it held");
        assertEquals(
                3f, arm.points.getLast().number(SequenceRowTypes.rigChannel(1)), 1e-5f, "and one after, as it ends");
        long inside =
                arm.points.stream().filter(p -> p.time >= 1f && p.time <= 1.5f).count();
        float rate = com.lowdragmc.entitystudio.core.controlrig.FkRig.framesPerSecond(document.frameRate());
        assertEquals(1 + Math.round(0.5f * rate), inside, "a key a frame of the sequence's");
        Row root = control(fk, "root");
        assertEquals(2, root.points.size(), "a bone the clip never moves: its two ends");

        fk.settings.put(SequenceRowTypes.RIG_BLEND, ControlRigLayer.Blend.ADDITIVE.name());
        assertFalse(SequenceControlRigs.loadClip(document, fk, bones, clip, 0f), "a whole pose is no change");
    }

    @Test
    void aChannelSwitchedOnIsKeyedWhereTheRigHasItNotAtWhatItsKeysHeldForNothing() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row arm = control(fk, "arm");
        boolean[] before = SequenceControlRigs.keyedNow(arm);
        assertFalse(before[6], "the arm's scale is not keyed");
        arm.points.forEach(point -> point.values.put(SequenceRowTypes.rigChannel(6), 0f));
        arm.settings.put(SequenceRowTypes.rigKeyed(6), true);
        SequenceControlRigs.keyedFromNow(arm, before);
        for (Point point : arm.points) {
            assertEquals(1f, point.number(SequenceRowTypes.rigChannel(6)), "a scale of one, not of nothing");
        }
    }

    @Test
    void anotherRigPickedIsSetUpAsTheMenuSetsOneUp() {
        Map<String, Object> settings = new java.util.HashMap<>();
        SequenceControlRigs.switchSource(settings, SequenceRowTypes.RIG_ASSET, null);
        assertEquals(ControlRigLayer.Blend.ABSOLUTE.name(), settings.get(SequenceRowTypes.RIG_BLEND));
        SequenceControlRigs.switchSource(settings, SequenceRowTypes.RIG_FK, null);
        assertEquals(ControlRigLayer.Blend.OVERRIDE.name(), settings.get(SequenceRowTypes.RIG_BLEND));
        assertEquals(SequenceRowTypes.RIG_FK, settings.get(SequenceRowTypes.RIG_SOURCE));
    }

    /**
     * A body with no skeleton and no Control Rig component is offered a rig asset alone, as the Add menu offers it;
     * the source a row already has is still there to be shown.
     */
    @Test
    void sourcesABodyCannotUseAreNotOfferedButTheRowsOwnStays() {
        assertEquals(
                List.of(SequenceRowTypes.RIG_ASSET), SequenceControlRigs.sourcesFor(null, SequenceRowTypes.RIG_ASSET));
        assertEquals(
                List.of(SequenceRowTypes.RIG_FK, SequenceRowTypes.RIG_ASSET),
                SequenceControlRigs.sourcesFor(null, SequenceRowTypes.RIG_FK));
        assertEquals(
                List.of(SequenceRowTypes.RIG_FK, SequenceRowTypes.RIG_ASSET),
                SequenceControlRigs.sourcesFor(null, null),
                "a row that says none is shown as one from the skeleton");
        assertEquals(
                List.of(SequenceRowTypes.RIG_ASSET, SequenceRowTypes.RIG_COMPONENT),
                SequenceControlRigs.sourcesFor(null, SequenceRowTypes.RIG_COMPONENT));
    }

    @Test
    void aKeyOfAnotherKindOfControlPastedBringsItsTimeAndShapeAlone() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row arm = control(fk, "arm");
        Row reach = SequenceRowTypes.rigControl(RigControlType.FLOAT, "Reach");
        Point copied = new Point(0f);
        copied.values.put(SequenceRowTypes.rigChannel(0), 7f);
        copied.values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.STEP);
        reach.add(copied);
        CompoundTag extra = SequenceRowEditor.INSTANCE.extraOf(copied);
        Point onto = arm.points.getFirst();
        float had = onto.number(SequenceRowTypes.rigChannel(0));
        SequenceRowEditor.INSTANCE.applyExtra(document, onto, extra);
        assertEquals(had, onto.number(SequenceRowTypes.rigChannel(0)), "a number into a transform's place: no");
        assertEquals(SequenceRowTypes.STEP, onto.text(SequenceRowTypes.SHAPE));
        Point same = arm.type.newPoint(arm, 0.5f);
        arm.add(same);
        SequenceRowEditor.INSTANCE.applyExtra(document, same, SequenceRowEditor.INSTANCE.extraOf(arm.points.getLast()));
        assertEquals(
                90f, same.number(SequenceRowTypes.rigChannel(5)), 1e-4f, "between controls of one kind, as they are");
    }

    @Test
    void aKeyThatHoldsWhatIsThereAlreadyIsNoEdit() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row arm = control(document.slot("actor").rows.get(0), "arm");
        int version = document.version();
        SequenceControlRigs.key(document, arm, 2f, SequenceControlRigs.keyedAt(arm, 2f));
        assertEquals(version, document.version());
    }

    @Test
    void aRowsSignatureIsWhichRigItKeysAndHow() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        String was = SequenceControlRigs.signatureOf(fk);
        assertNotEquals(
                was, SequenceControlRigs.signatureOf(document.slot("actor").rows.get(1)));
        fk.settings.put(SequenceRowTypes.RIG_BLEND, ControlRigLayer.Blend.ADDITIVE.name());
        assertNotEquals(was, SequenceControlRigs.signatureOf(fk));
    }

    @Test
    void aChannelSwitchedOffStandsForNothingAndAKeyOfNoNumberIsNothing() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row arm = control(document.slot("actor").rows.get(0), "arm");
        arm.points.get(0).values.put(SequenceRowTypes.rigChannel(0), 5f);
        assertEquals(0f, SequenceControlRigs.keyedAt(arm, 0f)[0], "switched off: what its keys hold is no change");
        float[] values = SequenceControlRigs.keyedAt(arm, 1f);
        values[5] = Float.NaN;
        values[6] = Float.POSITIVE_INFINITY;
        SequenceControlRigs.key(document, arm, 1f, values);
        Point keyed = arm.points.get(1);
        assertEquals(0f, keyed.number(SequenceRowTypes.rigChannel(5)), "no number keyed as nothing");
        assertEquals(1f, keyed.number(SequenceRowTypes.rigChannel(6)), "a scale as nothing either");
    }

    /** Review M6 (editor): a row is matched to what plays only while it still keys the same rig the same way. */
    @Test
    void aRowIsWhatPlaysOnlyWhileItKeysTheSameRigTheSameWay() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        Row component = document.slot("actor").rows.get(1);
        ControlRigTrack fkPlaying =
                (ControlRigTrack) rigged().bindings().get(0).tracks().get(0);
        ControlRigTrack componentPlaying =
                (ControlRigTrack) rigged().bindings().get(0).tracks().get(1);
        assertTrue(SequenceControlRigs.keysTheSameRig(fkPlaying, fk));
        assertTrue(SequenceControlRigs.keysTheSameRig(componentPlaying, component));
        assertFalse(SequenceControlRigs.keysTheSameRig(componentPlaying, fk), "another row's");
        fk.settings.put(SequenceRowTypes.RIG_BLEND, ControlRigLayer.Blend.ADDITIVE.name());
        assertFalse(SequenceControlRigs.keysTheSameRig(fkPlaying, fk), "set another way since it was sent");
    }

    @Test
    void aRigWithControlsNobodyCanFindKeepsItsKeyedRowsAndItsWeight() {
        SequenceDocument document = SequenceDocument.of(rigged());
        Row fk = document.slot("actor").rows.get(0);
        fk.children.add(SequenceRowTypes.rigControl(RigControlType.FLOAT, "unkeyed"));
        // no object to find a skeleton on: no rig, so nothing listed
        SequenceControlRigs.sync(fk, null);
        assertEquals(SequenceRowTypes.RIG_WEIGHT, fk.children.get(0).type);
        assertEquals(
                2, fk.children.size(), "the weight and the keyed arm; the unkeyed row of a control not found goes");
        assertEquals("arm", fk.children.get(1).label);
    }

    @Test
    void aSelectionAcrossSectionsAndKeysIsOneSelection() {
        List<ClipTrack> all = new ArrayList<>();
        collect(SequenceTracks.of(SequenceDocument.of(everyKind())), all);
        ClipTrack keys = null;
        ClipTrack sections = null;
        ClipTrack header = null;
        for (ClipTrack row : all) {
            if (row.editor() == SequenceRowEditor.KEYED) {
                keys = row;
            } else if (row.editor() == SequenceRowEditor.INSTANCE) {
                sections = row;
            } else if (row instanceof SequenceTracks.Header) {
                header = row;
            }
        }
        assertNotNull(keys);
        assertNotNull(sections);
        assertNotNull(header);
        assertTrue(SequenceRowEditor.INSTANCE.isSibling(keys));
        assertTrue(SequenceRowEditor.KEYED.isSibling(sections));
        assertFalse(SequenceRowEditor.INSTANCE.isSibling(header));
    }

    private static void collect(List<? extends ClipTrack> rows, List<ClipTrack> into) {
        for (ClipTrack row : rows) {
            into.add(row);
            collect(row.children(), into);
        }
    }
}
