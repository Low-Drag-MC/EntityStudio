package com.lowdragmc.entitystudio.gui.editor.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

/**
 * A sequence taken apart to be edited and put back together is the sequence it was: opening one and saving it must
 * lose nothing, whatever kinds of track it holds. And an edit to the rows is an edit to the sequence they make.
 */
class SequenceDocumentTest {

    private static Sequence everyKind() {
        CompoundTag payload = new CompoundTag();
        payload.putInt("damage", 7);
        return Sequence.builder()
                .duration(4f)
                .frameRate(24f)
                .role("actor", "estest:stand_in", tracks -> tracks.transform(keys ->
                                keys.at(0f, 1f, 2f, 3f).facing(0.5f, 90f, -10f).roll(1f, 15f))
                        .animation(
                                "Upper",
                                sections -> sections.section(AnimationTrack.Section.of("estest:clip", 0.5f, 2f)
                                        .withOffset(0.25f)
                                        .withRate(1.5f)
                                        .withBlend(0f, 0.4f)))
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
                                .pitch(0.8f)))
                .camera("wide", tracks -> tracks.transform(keys -> keys.key(0f, 0f, 1.6f, -4f, 0f, 5f)
                                .key(2f, 2f, 1.6f, -4f, 20f, 5f)
                                .smooth())
                        .lookAt("actor", "body/head", 0.25f)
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
     * What a row cannot hold, a track nobody touched keeps: curves shaped a key at a time, axes keyed at different
     * moments, a colour off the grid a picker has. Curves made as a file or another mod's code makes them, where the
     * builders only ever make them one way.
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
                                "camera", "constrainAspectRatio", stepped, SequenceTrack.WhenFinished.RESTORE))
                        .track(new PropertyTrack("camera", "fieldOfView", jump, SequenceTrack.WhenFinished.RESTORE)))
                .light(
                        "lamp",
                        tracks -> tracks.track(new ColorTrack(
                                "light",
                                "color",
                                red,
                                new RichCurve(),
                                new RichCurve(),
                                SequenceTrack.WhenFinished.RESTORE)))
                .build();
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
        // and an undo's snapshot carries the same: back through it, nothing has been reshaped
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

        // the section edited in some other way: its track is made again from the row, and what it animates with it
        section.values.put("fxOffset", new org.joml.Vector3f(1f, 0.5f, 0.25f));
        document.touch();
        FxTrack before = effectsOf(written);
        FxTrack after = effectsOf(document.toSequence());
        assertNotEquals(before, after);
        assertEquals(
                before.sections().get(0).drives(),
                after.sections().get(0).drives(),
                "⭐ every curve as it was: stepped, cubic with its tangents, a key a quarter of the way through");

        // the timeline's view of the first animation's x: the section is 0.5 s to 2 s, and its keys at 0, a quarter
        // and the end of that are at 0.5 s, 0.875 s and 2 s
        SequenceTracks.DriveRow row = firstDriveRow(document);
        assertNotNull(row, "a row for it under the effects row");
        var x = SequenceDriveRowEditor.channelsOf(document, row).get(0);
        assertEquals(3, x.keyCount());
        assertEquals(0.5f, x.key(0).time(), 1e-5f);
        assertEquals(0.875f, x.key(1).time(), 1e-5f);
        assertEquals(2f, x.key(2).time(), 1e-5f);

        // a key dragged on the timeline is a key moved along the section's own length
        document.curveKeys().moveKey(x, x.key(1), 1.25f);
        FxPropertyDrive moved =
                (FxPropertyDrive) SequenceRowTypes.drivesOf(section).get(0);
        assertEquals(0.5f, moved.channel(0).copyTimes()[1], 1e-5f, "⭐ half-way through the section");
        assertEquals(3f, moved.channel(0).copyValues()[1], "and worth what it was");

        // the section moved and stretched takes its curves with it: the same key is still half-way through
        section.time = 1f;
        section.duration = 2f;
        document.touch();
        x = SequenceDriveRowEditor.channelsOf(document, row).get(0);
        assertEquals(2f, x.key(1).time(), 1e-5f, "⭐ half-way through where the section is now");

        // Aimed at another object, the animation keeps its curves and gets a row of another name — and that row's view
        // of the curves is the one view there is of them. With a second, the first was told of every edit too and
        // wrote its own older keys back over it.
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

        // and an undo's snapshot carries all of it: back through one, the section animates what it did
        ListTag kept = effectsOf(document.toSequence()).sections().get(0).drives();
        assertEquals(2, kept.size());
        document.restore(document.snapshot());
        assertEquals(kept, effectsOf(document.toSequence()).sections().get(0).drives());
    }

    /** The timeline's row for the first animation of the actor's first effect section; null for none. */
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
        // 70 at 0 s, 40 at 2 s: held at 70 until the second key, where it steps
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
        // taken apart again, each key is the shape it was given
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
        // and again at the same moment: the key is moved, not doubled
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

    @Test
    void aSlotCannotTakeANameAnotherHas() {
        SequenceDocument document = SequenceDocument.of(everyKind());
        Slot actor = document.slot("actor");
        assertFalse(document.renameSlot(actor, "wide"));
        assertFalse(document.renameSlot(actor, "  "));
        assertTrue(document.renameSlot(actor, "hero"));
        // its id is what a shot or a look-at names it by: renamed, it is still looked at
        assertEquals(actor.id, document.toSequence().binding("hero").id());
    }
}
