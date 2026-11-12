package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class MontageCodecTest {

    private static final float EPS = 1e-6f;

    @Test
    void everythingSurvivesTheRoundTrip() {
        Montage montage = new Montage(
                "Attack",
                "Combat",
                List.of(
                        new MontageSlotTrack(
                                "DefaultSlot",
                                List.of(
                                        new MontageSegment("swing", 0f, 0.1f, 0.9f, 1.5f, 2),
                                        new MontageSegment("recover", 1.0666667f, 0f, 0.5f, -1f, 1))),
                        new MontageSlotTrack("UpperBody", List.of())),
                List.of(
                        new MontageSection("Start", 0f, "Loop"),
                        new MontageSection("Loop", 0.5f, "Loop"),
                        new MontageSection("End", 1.2f)),
                // a drawn curve followed, and one kept under another shape
                new MontageBlend(0.1f, AlphaBlendOption.CUSTOM, curve(0f, 0f, 0.3f, 0.9f, 1f, 1f), "UpperOnly"),
                new MontageBlend(0.4f, AlphaBlendOption.LINEAR, curve(0f, 0f, 0.5f, 0.1f, 1f, 1f), ""),
                0.3f,
                false,
                "Locomotion",
                2,
                new NotifyEvent[] {
                    TestNotifies.state(0.3f, 0.2f, "DamageWindow").withTickType(NotifyTickType.BRANCHING_POINT),
                    TestNotifies.point(0.05f, "Swing").withTrack(1)
                });

        Montage back = MontageCodec.read(MontageCodec.write(montage));

        assertEquals("Attack", back.name());
        assertEquals("Combat", back.group());
        assertEquals(2, back.slotTrackCount());
        assertEquals(montage.slotTrack(0), back.slotTrack(0));
        assertEquals(montage.slotTrack(1), back.slotTrack(1));
        assertEquals(3, back.sectionCount());
        for (int i = 0; i < 3; i++) {
            assertEquals(montage.section(i), back.section(i));
        }
        assertEquals(montage.blendIn(), back.blendIn());
        assertEquals(montage.blendOut(), back.blendOut());
        assertEquals(0.3f, back.blendOutTriggerTime(), EPS);
        assertFalse(back.enableAutoBlendOut());
        assertEquals("Locomotion", back.syncGroup());
        assertEquals(2, back.syncSlotIndex());
        assertEquals(2, back.notifyCount());
        assertEquals("Swing", back.notify(0).label());
        assertEquals(1, back.notify(0).track());
        assertEquals("DamageWindow", back.notify(1).label());
        assertEquals(0.2f, back.notify(1).duration(), EPS);
        assertTrue(back.notify(1).isBranchingPoint());
        assertEquals(montage.notify(1).id(), back.notify(1).id(), "ids are carried, not renumbered");
        assertEquals(montage.length(), back.length(), EPS);
    }

    /**
     * <b>Tags survive the file, and a {@code #tag} filter is only as good as that.</b>
     *
     * <p>⚠️ Its own test because the round trip above is built from a constructor that takes none,
     * so "everything survives" did not include them: deleting the tags from {@code MontageCodec}
     * left every test green while every tag an author typed was lost on save — and a {@code #tag}
     * montage filter that matches nothing does not complain, it just never fires.
     *
     * <p>What comes back is the <b>normalised</b> form (a {@code GameplayTagContainer}: trimmed,
     * lower-cased, de-duplicated, blanks dropped), which is the same set the filter asks, so this
     * asserts the pair rather than the writer alone. A name that is not a tag is dropped, not kept
     * as junk and not fatal.
     */
    @Test
    void tagsSurviveTheRoundTripInTheFormAFilterCompares() {
        Montage tagged = new Montage(
                "Attack",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("swing", 0f, 1f)))),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0],
                new com.lowdragmc.entitystudio.core.notify.NotifyTrack[0],
                new com.lowdragmc.entitystudio.core.clip.ClipCurve[0],
                List.of(" Ability.Attack.Light ", "combo", "ABILITY.ATTACK.LIGHT", "", "not a tag"));

        Montage back = MontageCodec.read(MontageCodec.write(tagged));

        assertEquals(
                List.of(GameplayTag.of("ability.attack.light"), GameplayTag.of("combo")),
                back.tags().explicit(),
                "trimmed, folded and de-duplicated, as the filter compares them");
        assertTrue(back.hasTag(GameplayTag.of("ability.attack.light")));
        assertTrue(back.hasTag(GameplayTag.of("ability.attack")), "hierarchical: the parent is carried");
        assertTrue(back.hasTag(GameplayTag.of("combo")));
        assertFalse(back.hasTag(GameplayTag.of("parry")));
        assertFalse(back.hasTag(null));
    }

    /** A montage with no tags writes no tag key at all — the default costs nothing on disk. */
    @Test
    void aMontageWithNoTagsWritesNone() {
        Montage plain = new Montage(
                "Plain",
                Montage.DEFAULT_GROUP,
                List.of(),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
        assertFalse(MontageCodec.write(plain).getAllKeys().contains("tags"));
        assertTrue(MontageCodec.read(MontageCodec.write(plain)).tags().isEmpty());
    }

    @Test
    void aDefaultMontageWritesOnlyWhatItMustAndReadsBackAsDefaults() {
        Montage montage = new Montage(
                "Plain",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("idle", 0f, 1f)))),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        CompoundTag tag = MontageCodec.write(montage);
        assertEquals(Set.of("name", "slots", "sections", "notifies"), tag.getAllKeys());
        CompoundTag segment =
                tag.getList("slots", 10).getCompound(0).getList("segments", 10).getCompound(0);
        assertEquals(Set.of("clip", "startPos", "animStart", "animEnd"), segment.getAllKeys());

        Montage back = MontageCodec.read(tag);
        assertEquals(Montage.DEFAULT_GROUP, back.group());
        assertEquals(MontageBlend.DEFAULT, back.blendIn());
        assertEquals(MontageBlend.DEFAULT, back.blendOut());
        assertEquals(-1f, back.blendOutTriggerTime(), 0f);
        assertTrue(back.enableAutoBlendOut());
        assertEquals("", back.syncGroup());
        assertEquals(0, back.syncSlotIndex());
        assertEquals(1, back.slotTrack(0).segments().get(0).loopCount());
        assertEquals(1f, back.slotTrack(0).segments().get(0).playRate(), 0f);
    }

    @Test
    void anOptionNameFromAnotherBuildFallsBackToTheDefaultCurve() {
        CompoundTag blend = new CompoundTag();
        blend.putFloat("time", 0.5f);
        blend.putString("option", "Bezier");
        CompoundTag tag = new CompoundTag();
        tag.putString("name", "m");
        tag.put("blendIn", blend);
        Montage back = MontageCodec.read(tag);
        assertEquals(0.5f, back.blendIn().time(), 0f);
        assertEquals(AlphaBlendOption.DEFAULT, back.blendIn().option());
        assertEquals(0, back.slotTrackCount());
    }

    /**
     * ⚠️ A file that lists <b>no</b> sections — hand-written, or written before the editor insisted
     * on one — is given the default section rather than read as having none. A montage with no
     * section at 0 has no section under its playhead either, which the sub-stepper reads as
     * {@code INVALID_SECTION} and answers by blending straight out: the montage would play for
     * exactly zero sub-steps with nothing saying why. Unreal's {@code EnsureStartingSection} is the
     * same rule in the same place.
     */
    @Test
    void aFileThatListsNoSectionsIsGivenTheDefaultOne() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", "m");
        Montage back = MontageCodec.read(tag);

        assertEquals(1, back.sectionCount());
        assertEquals(Montage.DEFAULT_SECTION, back.sectionName(0));
        assertEquals(0f, back.section(0).time(), 0f);
        assertFalse(back.section(0).hasNext(), "one section going nowhere: it ends where the montage does");

        // and a file that lists its own keeps them, rather than being given one on top
        Montage listed = MontageCodec.read(MontageCodec.write(new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("a", 0f, 2f)))),
                List.of(new MontageSection("Start", 0f, "End"), new MontageSection("End", 1f)),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES)));
        assertEquals(2, listed.sectionCount());
        assertEquals("Start", listed.sectionName(0));
    }

    /** The montage's own curves — {@code UAnimMontage}'s {@code RawCurveData}, in the file it lives in. */
    @Test
    void aMontagesOwnCurvesSurviveTheRoundTrip() {
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("a", 0f, 2f)))),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES,
                new com.lowdragmc.entitystudio.core.notify.NotifyTrack[0],
                new com.lowdragmc.entitystudio.core.clip.ClipCurve[] {
                    new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                            "Hit",
                            com.lowdragmc.entitystudio.core.clip.Interpolation.CUBIC,
                            new float[] {0f, 1f},
                            new float[] {0f, 0f, 1f, 0f, 4f, 0f}),
                    new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                            "FootIK",
                            com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                            new float[] {0.5f},
                            new float[] {0.25f})
                });

        Montage back = MontageCodec.read(MontageCodec.write(montage));

        assertEquals(2, back.curveCount());
        assertEquals("Hit", back.curve(0).name());
        assertEquals(
                com.lowdragmc.entitystudio.core.clip.Interpolation.CUBIC,
                back.curve(0).interp());
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new float[] {0f, 0f, 1f, 0f, 4f, 0f}, back.curve(0).copyValues(), EPS);
        assertEquals("FootIK", back.curve(1).name());
        assertEquals(0.25f, back.curve(1).copyValues()[0], EPS);
    }

    /** A montage saved before montages had curves reads back as one with none — no converter needed. */
    @Test
    void aFileWithNoCurveListReadsAsAMontageWithNoCurves() {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", "m");

        assertEquals(0, MontageCodec.read(tag).curveCount());
        assertFalse(
                MontageCodec.write(MontageCodec.read(tag)).contains("curves"),
                "and it is not written back either, so a file does not grow a key by being opened");
    }

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }
}
