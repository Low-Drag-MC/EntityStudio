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
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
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

    /**
     * A row of keys has its curves in a row under it, and what the curve box does to a key there is done to the row:
     * a key dragged up is its point's number, one dragged along past its neighbour is still its point, one added or
     * taken away is a point added or taken away. What the box draws is the sequence's own curve, and a change made
     * to the row from anywhere else is what the box has the next time it looks.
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
        // y: 0 at 1.2 s, 0.75 at 1.5 s. The key at 1.2 s holds: a channel that went one way from key to key for all
        // its keys would draw a straight line up between the two, and half way along it be at 0.375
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
     * The curve box undoes a drag, steps a group drag and remembers every edit by copying a channel's keys out and
     * putting the copy back. A key put back is the point it was — with how it goes on to the next, which a key of
     * the box does not carry: not its neighbour's, whatever was added, taken away or moved past in between.
     */
    @Test
    void aCopyOfTheKeysPutBackIsEachKeyOnThePointItWas() {
        SequenceDocument document = SequenceDocument.of(SequenceDemo.build("", ""));
        SequenceTracks.CurveRow curves = curvesOf(document, SequenceDemo.ATTACKER, SequenceRowTypes.POSITION);
        Row position = curves.row(document);
        // five keys, each going on its own way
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

        // a key added, as the box remembers it: the keys before, the keys after, and each put back in turn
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

        // a key taken away and put back: its own point, with what it carried
        before = keys.snapshotKeys(channel);
        assertTrue(keys.removeKey(channel, channel.key(1)));
        assertEquals(List.of(shapes[0], shapes[2], shapes[3], shapes[4]), shapesOf(position));
        keys.restoreKeys(channel, before);
        assertEquals(were, position.points, "⭐ a key taken away and put back is the point it was");
        assertEquals(List.of(shapes), shapesOf(position));

        // one dragged past its neighbour, and the drag put back
        before = keys.snapshotKeys(channel);
        assertTrue(keys.moveKey(channel, channel.key(2), 2.3f));
        assertTrue(position.points.get(3) == were.get(2));
        keys.restoreKeys(channel, before);
        assertEquals(were, position.points, "⭐ a key dragged past its neighbour and put back is in its place again");
        assertEquals(1.5f, were.get(2).time);
        assertEquals(List.of(shapes), shapesOf(position));
    }

    /**
     * A view nobody is looking at is not read again — and a key edited in any curve box tells every view. One that
     * has not seen what its row has become since must not answer by writing what the row was over it: a key put from
     * the level into a row whose curves are folded away is not to vanish when a key of another row is dragged.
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

        // put from the level, with the attacker's curves not looked at since
        document.keyPosition(document.slot(SequenceDemo.ATTACKER), 0.7f, 9f, 8f, 7f);
        assertEquals(6, position.points.size());
        // and a key of another row dragged in its own box, which is open and so was drawn — read again — since
        victim.sync();
        keys.setKeyValue(victim, victim.key(0), 0, 0.5f);

        assertEquals(6, position.points.size(), "⭐ the key put from the level is still there");
        assertEquals(9f, position.points.get(1).number("x"), "⭐ with the numbers it was put with");
        assertEquals(0.5f, victims.row(document).points.get(0).number("x"), "and the other row's key was moved");
        attacker.sync();
        assertEquals(6, attacker.keyCount(), "the view has the row as it is the next time it looks");
    }

    /**
     * A key added in the box to a row that eases is a new key: the slope the box gives it as it makes it is the
     * box's working, not a tangent anybody set, and nothing of it is kept as the key's own.
     */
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
     * A key that eases has its tangents worked out from its neighbours — moved with them — until one of its handles is
     * dragged; from then on they are its own, kept through the neighbours' moves, saved with the sequence and there
     * when it is opened again.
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
        // z: 0 at 1.2 s, 1.1 at 1.5 s, 1.1 at 2.1 s — the slope through the middle key from its neighbours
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

    /** The row of curves under the row of {@code type} keys of the slot called {@code slot}; null for none. */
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
