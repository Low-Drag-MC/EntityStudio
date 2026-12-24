package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's montages: what its {@link HitReactionComponent} plays. Made here from the bundle's clips, as
 * its blend spaces are.
 *
 * <p>A flinch is additive, on a slot and in a group of its own, so it is laid over whatever the body is doing and stops
 * none of it. The others are the whole body's, in the group every attack is in, which they end.
 */
public final class PlayerMontages {

    public static final String FLINCH_FRONT = "flinch_front";
    public static final String FLINCH_BACK = "flinch_back";
    public static final String FLINCH_LEFT = "flinch_left";
    public static final String FLINCH_RIGHT = "flinch_right";
    public static final String STAGGERED = "staggered";
    public static final String KNOCKED_DOWN = "knocked_down";
    public static final String AIRBORNE = "airborne";

    public static final List<String> NAMES =
            List.of(FLINCH_FRONT, FLINCH_BACK, FLINCH_LEFT, FLINCH_RIGHT, STAGGERED, KNOCKED_DOWN, AIRBORNE);

    /** The section a body is held in for as long as its state lasts. */
    public static final String HELD = "Held";
    /** The one after it: getting up. */
    public static final String END = "End";

    private static final List<String> FLINCHES = List.of(FLINCH_FRONT, FLINCH_BACK, FLINCH_LEFT, FLINCH_RIGHT);

    private static final MontageBlend OUT = new MontageBlend(0.25f);

    private PlayerMontages() {}

    /** Every other clip as it is; a flinch's as what it adds to the pose under it, measured from its last frame. */
    static Clip asPlayed(String name, Clip clip) {
        if (!FLINCHES.contains(name)) {
            return clip;
        }
        return clip.withAdditive(new AdditiveSettings(
                AdditiveType.LOCAL_SPACE, AdditiveBasePose.LOCAL_ANIM_FRAME, "", Math.round(clip.duration() * 30f)));
    }

    @Nullable
    static Montage create(String name, Function<String, Clip> clips) {
        return switch (name) {
            case FLINCH_FRONT, FLINCH_BACK, FLINCH_LEFT, FLINCH_RIGHT ->
                new Track(clips).section("Flinch").play(name, 1f).flinch(name);
            case STAGGERED ->
                new Track(clips)
                        .section("Reel")
                        .play("stagger", 1f)
                        .held()
                        .play("stagger_hold", 1f)
                        .build(name, 0.06f, false);
            // the fall and the getting up take 1.5 seconds between them, what the built-in knockdown lasts
            case KNOCKED_DOWN ->
                new Track(clips)
                        .section("Fall")
                        .play("knocked_down", 1.3f)
                        .held()
                        .play("lie", 1f)
                        .section(END)
                        .play("get_up", 1.9f)
                        .build(name, 0.08f, false);
            case AIRBORNE ->
                new Track(clips)
                        .section("Rise")
                        .play("knocked_up", 1f)
                        .held()
                        .play("knocked_up_air", 1f)
                        .section(END)
                        .play("knocked_up_land", 1.8f)
                        .play("kip_up", 1.5f)
                        .build(name, 0.08f, true);
            default -> null;
        };
    }

    /** Clips laid end to end, and the sections between them. */
    private static final class Track {

        private final Function<String, Clip> clips;
        private final List<MontageSegment> segments = new ArrayList<>();
        private final List<MontageSection> sections = new ArrayList<>();
        private float end;

        Track(Function<String, Clip> clips) {
            this.clips = clips;
        }

        /** Starts a section, which the one before it goes on to unless that is held. */
        Track section(String name) {
            sections.add(new MontageSection(name, end));
            return this;
        }

        Track held() {
            sections.replaceAll(section -> new MontageSection(section.name(), section.time(), HELD));
            sections.add(new MontageSection(HELD, end, HELD));
            return this;
        }

        Track play(String clip, float rate) {
            MontageSegment segment = new MontageSegment(
                    PlayerModelAssets.clipRef(clip), end, 0f, clips.apply(clip).duration(), rate, 1);
            segments.add(segment);
            end = segment.endPos();
            return this;
        }

        Montage flinch(String name) {
            return montage(name, PlayerAnimLayers.SLOT_HIT_REACTION, PlayerAnimLayers.SLOT_HIT_REACTION, 0.04f, 0.12f);
        }

        /**
         * @param endsOnMove whether walking off ends the getting up, once the body has landed: for an ending that
         *                   plays when the body is free to
         */
        Montage build(String name, float blendIn, boolean endsOnMove) {
            NotifyEvent[] notifies = {};
            if (endsOnMove) {
                float landed = sections.getLast().time();
                notifies = new NotifyEvent[] {
                    NotifyEvent.state(1, landed, 0.2f, 0, new InputLockWindowNotify(List.of(), true))
                };
            }
            return montage(name, Montage.DEFAULT_GROUP, PlayerAnimLayers.SLOT_FULL_BODY, blendIn, OUT.time(), notifies);
        }

        private Montage montage(
                String name, String group, String slot, float blendIn, float blendOut, NotifyEvent... notifies) {
            return new Montage(
                    PlayerModelAssets.montageRef(name),
                    group,
                    List.of(new MontageSlotTrack(slot, segments)),
                    sections,
                    new MontageBlend(blendIn),
                    new MontageBlend(blendOut),
                    Montage.BLEND_OUT_TRIGGER_DEFAULT,
                    true,
                    "",
                    0,
                    notifies,
                    new NotifyTrack[0],
                    new ClipCurve[0]);
        }
    }
}
