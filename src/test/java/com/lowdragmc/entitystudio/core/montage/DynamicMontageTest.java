package com.lowdragmc.entitystudio.core.montage;

import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Library;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.Recorder;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.clip;
import static com.lowdragmc.entitystudio.core.montage.MontagePlayerTest.player;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.ScaleModifier;
import com.lowdragmc.entitystudio.core.warp.WarpFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A clip played as a montage (doc 33 §37.9): its recipe's reference, and the montage made of it, against Unreal's
 * {@code CreateSlotAnimationAsDynamicMontage_WithFractionalLoops} ({@code AnimMontage.cpp:3167-3280}).
 */
class DynamicMontageTest {

    private static final float EPS = 1e-5f;
    private static final String CLIP = "file(./ldlib2/assets/anims/swing.es_animation.nbt)";

    private static DynamicMontage recipe(float playCount) {
        return new DynamicMontage(CLIP, "UpperBody", 0.1f, 0.3f, playCount);
    }

    // ---- the reference ----

    @Test
    void aRecipesReferenceReadsBackAsTheSameRecipe() {
        DynamicMontage recipe = recipe(2.5f);
        String ref = recipe.ref();
        assertTrue(DynamicMontage.isDynamic(ref));
        assertEquals(recipe, DynamicMontage.parse(ref));
        assertEquals(CLIP, DynamicMontage.clipOf(ref));
        assertEquals(ref, recipe(2.5f).ref(), "the same recipe, the same text — what both sides compare");
    }

    @Test
    void aSlotOrAClipOfAnyCharactersComesBackWhole() {
        for (String slot : List.of("Upper Body", "a;b", "(x)", "50%", "上半身", "a+b")) {
            DynamicMontage recipe = new DynamicMontage("weird(;clip;)", slot, 0f, 0f, 1f);
            assertEquals(recipe, DynamicMontage.parse(recipe.ref()), slot);
        }
        DynamicMontage endless = recipe(Float.POSITIVE_INFINITY);
        assertEquals(endless, DynamicMontage.parse(endless.ref()));
    }

    @Test
    void anotherReferenceIsNoRecipe() {
        assertFalse(DynamicMontage.isDynamic(CLIP));
        assertNull(DynamicMontage.parse(CLIP));
        assertNull(DynamicMontage.parse(null));
        assertNull(DynamicMontage.clipOf("lib:montage"));
        assertNull(DynamicMontage.parse("dynamic_montage(UpperBody;0.1;0.3;" + CLIP + ")"), "a part missing");
        assertNull(
                DynamicMontage.parse("dynamic_montage(UpperBody;0.1;x;1.0;" + CLIP + ")"), "a number that is not one");
    }

    @Test
    void aRecipeSpelledAnyOtherWayIsNone() {
        String canonical = recipe(1f).ref();
        assertNotNull(DynamicMontage.parse(canonical));
        assertNull(
                DynamicMontage.parse(canonical.replace(";0.1;", ";0.10;")),
                "the same recipe has one reference, so two spellings are never two montages");
    }

    // ---- what can be made ----

    @Test
    void aRecipeNeedsAClipASlotAPlayCountAndBlendsThatAreNumbers() {
        assertTrue(recipe(1f).isValid());
        assertEquals("no clip chosen", new DynamicMontage("", "UpperBody", 0f, 0f, 1f).problem());
        assertTrue(
                new DynamicMontage(CLIP, "", 0f, 0f, 1f).problem().startsWith("no slot named"),
                "Unreal's SlotNode Name is required (AnimMontage.cpp:3230-3235)");
        assertFalse(recipe(0f).isValid(), "Unreal's ensure(LoopCount > 0) (:3169-3172)");
        assertFalse(recipe(-1f).isValid());
        assertFalse(recipe(Float.NaN).isValid());
        assertFalse(new DynamicMontage(CLIP, "UpperBody", Float.NaN, 0f, 1f).isValid());
        assertNull(new DynamicMontage(CLIP, "", 0f, 0f, 1f).build(1f));
        assertNull(recipe(1f).build(0f), "a clip with no length");
        assertNull(recipe(1f).build(Float.POSITIVE_INFINITY));
    }

    // ---- the montage ----

    @Test
    void oncePlaysTheClipOnceOnItsSlot() {
        Montage montage = recipe(1f).build(2f);
        assertNotNull(montage);
        assertEquals(recipe(1f).ref(), montage.name(), "named its reference");
        assertEquals(Montage.DEFAULT_GROUP, montage.group());
        assertEquals(1, montage.slotTrackCount());
        MontageSlotTrack track = montage.slotTrack(0);
        assertEquals("UpperBody", track.slot());
        assertEquals(List.of(new MontageSegment(CLIP, 0f, 0f, 2f, 1f, 1)), track.segments());
        assertEquals(2f, montage.length(), EPS);
        assertEquals(1, montage.sectionCount());
        assertEquals(Montage.DEFAULT_SECTION, montage.sectionName(0));
        assertEquals(0.1f, montage.blendIn().time(), EPS);
        assertEquals(0.3f, montage.blendOut().time(), EPS);
        assertEquals(AlphaBlendOption.DEFAULT, montage.blendIn().option(), "Unreal's FAlphaBlendArgs default shape");
        assertTrue(montage.enableAutoBlendOut());
        assertEquals(Montage.BLEND_OUT_TRIGGER_DEFAULT, montage.blendOutTriggerTime(), EPS);
    }

    @Test
    void lessThanOncePlaysPartOfIt() {
        Montage montage = recipe(0.25f).build(2f);
        assertEquals(
                List.of(new MontageSegment(CLIP, 0f, 0f, 0.5f, 1f, 1)),
                montage.slotTrack(0).segments());
        assertEquals(0.5f, montage.length(), EPS);
    }

    @Test
    void wholeTimesLoopOneSegmentAndTheRestIsASecond() {
        Montage twice = recipe(2f).build(2f);
        assertEquals(
                List.of(new MontageSegment(CLIP, 0f, 0f, 2f, 1f, 2)),
                twice.slotTrack(0).segments(),
                "⚠️ no second segment of no length, as Unreal adds (:3204-3209)");
        assertEquals(4f, twice.length(), EPS);

        Montage twoAndAHalf = recipe(2.5f).build(2f);
        assertEquals(
                List.of(new MontageSegment(CLIP, 0f, 0f, 2f, 1f, 2), new MontageSegment(CLIP, 4f, 0f, 1f, 1f, 1)),
                twoAndAHalf.slotTrack(0).segments());
        assertEquals(5f, twoAndAHalf.length(), EPS);
        assertEquals(1, twoAndAHalf.sectionCount(), "still one section");
        assertEquals(
                0.5f,
                twoAndAHalf.slotTrack(0).segmentAt(4.5f).animPositionAt(4.5f),
                EPS,
                "the part that is left plays the clip from its start");
    }

    /**
     * ⚠️ No longer than an hour ({@link Montage#MAX_LENGTH}), where Unreal loops an endless one {@code MAX_int32} times
     * ({@code AnimMontage.cpp:3198}): a warp window is laid out lap by lap, and a play count is anybody's to type — or a
     * client's to send.
     */
    @Test
    void noPlayCountMakesOneLongerThanAnHour() {
        Montage endless = recipe(Float.POSITIVE_INFINITY).build(1f);
        assertEquals(
                List.of(new MontageSegment(CLIP, 0f, 0f, 1f, 1f, 3600)),
                endless.slotTrack(0).segments());
        assertEquals(Montage.MAX_LENGTH, endless.length(), EPS);
        assertEquals(Montage.MAX_LENGTH, recipe(1e7f).build(2f).length(), EPS);
        assertEquals(
                1800, recipe(1e7f).build(2f).slotTrack(0).segments().getFirst().loopCount());
        Montage halfOfALongClip = recipe(1f).build(7200f);
        assertEquals(
                List.of(new MontageSegment(CLIP, 0f, 0f, 3600f, 1f, 1)),
                halfOfALongClip.slotTrack(0).segments());
        assertEquals(2.5f, recipe(2.5f).build(1f).length(), EPS, "what fits is as asked");

        NotifyEvent window = WarpFixtures.window(7, 0.25f, 0.25f, new ScaleModifier(2f, 1f, 1f));
        Clip warped = WarpFixtures.travel(CLIP, 1f, 4f, 0f, 0f, window);
        assertEquals(
                3600,
                MotionWarping.scan(endless, WarpFixtures.clipsOf(warped, warped))
                        .size(),
                "⭐ an endless play's warp windows: one per lap of an hour, not one per lap of forever");
    }

    @Test
    void itPlaysToItsEndAndBlendsOutOnItsOwn() {
        Clip clip = clip(CLIP, 1f);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        DynamicMontage recipe = new DynamicMontage(CLIP, "DefaultSlot", 0f, 0.25f, 1.5f);
        Montage montage = recipe.build(clip.duration());
        int id = player.play(montage, recipe.ref(), 1f, 0f, true);
        assertTrue(id > 0);
        for (int i = 0; i < 40; i++) {
            player.advance(0.05f);
        }
        assertTrue(
                recorder.events.contains("blendOut:" + recipe.ref() + ":false"),
                "blending out as it nears its end, not interrupted: " + recorder.events);
        assertTrue(recorder.events.contains("ended:" + recipe.ref() + ":false"), String.valueOf(recorder.events));
    }
}
