package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A clip played as a montage</b> — Unreal's dynamic montage ({@code UAnimMontage::CreateSlotAnimationAsDynamicMontage},
 * {@code AnimMontage.cpp:3167-3280}): one slot track, the clip laid on it as many times as it is to play, one section,
 * the blends it was asked for. What it is made of is the recipe here; its reference ({@link #ref}) spells the recipe out,
 * and a library asked for that reference composes the montage from its own copy of the clip
 * ({@code ESAssetKinds.MONTAGE}). So it is played, sent and replayed as any montage is — by reference — and the other
 * side builds the same montage from what Unreal sends of one ({@code GameplayAbilityRepAnimMontage.h:27-53}: the clip,
 * the slot, the blends and the play count).
 *
 * <p>⚠️ Its group is always {@link Montage#DEFAULT_GROUP}: Unreal takes a montage's group from its skeleton's slot groups
 * ({@code AnimMontage.cpp:978-986}), and a slot no group lists is in the default one ({@code Skeleton.cpp:1676-1686});
 * ours lists none — a montage's group is written on the montage, and a dynamic montage has nobody to write it.
 *
 * <p>⚠️ One montage per recipe, where Unreal makes a new one for every play ({@code AnimMontage.cpp:3245}): what names a
 * montage by its reference — Stop Montage If Current, the blueprint's montage calls — reaches the latest play of the same
 * recipe, as it reaches the latest play of a montage asset; Unreal's reach only the play they were handed.
 *
 * @param clip      the clip, as the library names it
 * @param slot      the slot it plays on; Unreal's {@code SlotNodeName}, which must be given
 * @param blendIn   seconds
 * @param blendOut  seconds
 * @param playCount how many times the clip plays — a fraction plays part of it, Unreal's
 *                  {@code CreateSlotAnimationAsDynamicMontage_WithFractionalLoops}; above 0
 */
public record DynamicMontage(String clip, String slot, float blendIn, float blendOut, float playCount) {

    /** The type its reference is written as: {@code dynamic_montage(slot;blendIn;blendOut;playCount;clip)}. */
    public static final String TYPE = "dynamic_montage";

    private static final String PREFIX = TYPE + "(";
    private static final char SEPARATOR = ';';

    public DynamicMontage {
        clip = clip == null ? "" : clip;
        slot = slot == null ? "" : slot;
    }

    /**
     * Whether it can be made — Unreal's checks before it makes one ({@code AnimMontage.cpp:3169-3172, 3222-3235}): a clip,
     * a slot named ("SlotNode Name is required"), a play count above 0; and, ours, blends that are numbers — a montage's
     * blend cannot be made of one that is not.
     */
    public boolean isValid() {
        return problem() == null;
    }

    /** Why it cannot be made, in words; null when it can — see {@link #isValid}. */
    @Nullable
    public String problem() {
        if (clip.isEmpty()) {
            return "no clip chosen";
        }
        if (slot.isEmpty()) {
            return "no slot named — name the Slot node it is to play on";
        }
        if (!(playCount > 0f)) {
            return "it cannot play " + playCount + " times";
        }
        if (Float.isNaN(blendIn) || Float.isNaN(blendOut)) {
            return "a blend time is not a number";
        }
        return null;
    }

    /**
     * Its reference — the recipe, the same text for the same recipe on every side: what the montage is played, sent and
     * found again by. The slot is escaped; the clip's reference, which may hold anything, comes last.
     */
    public String ref() {
        return PREFIX + URLEncoder.encode(slot, StandardCharsets.UTF_8) + SEPARATOR + blendIn + SEPARATOR + blendOut
                + SEPARATOR + playCount + SEPARATOR + clip + ")";
    }

    /** Whether {@code ref} is a dynamic montage's — by its shape; {@link #parse} reads it. */
    public static boolean isDynamic(@Nullable String ref) {
        return ref != null && ref.startsWith(PREFIX) && ref.endsWith(")");
    }

    /**
     * The recipe {@code ref} spells, or null when it is no dynamic montage's — nor written as {@link #ref} writes one:
     * the same recipe has one reference, so two spellings of it are never two montages.
     */
    @Nullable
    public static DynamicMontage parse(@Nullable String ref) {
        if (!isDynamic(ref)) {
            return null;
        }
        String body = ref.substring(PREFIX.length(), ref.length() - 1);
        int[] at = new int[4];
        int from = 0;
        for (int i = 0; i < at.length; i++) {
            at[i] = body.indexOf(SEPARATOR, from);
            if (at[i] < 0) {
                return null;
            }
            from = at[i] + 1;
        }
        DynamicMontage recipe;
        try {
            recipe = new DynamicMontage(
                    body.substring(at[3] + 1),
                    URLDecoder.decode(body.substring(0, at[0]), StandardCharsets.UTF_8),
                    Float.parseFloat(body.substring(at[0] + 1, at[1])),
                    Float.parseFloat(body.substring(at[1] + 1, at[2])),
                    Float.parseFloat(body.substring(at[2] + 1, at[3])));
        } catch (IllegalArgumentException e) {
            return null;
        }
        return recipe.ref().equals(ref) ? recipe : null;
    }

    /** The clip a dynamic montage's reference is made of, or null for any other reference. */
    @Nullable
    public static String clipOf(@Nullable String ref) {
        DynamicMontage recipe = parse(ref);
        return recipe == null ? null : recipe.clip;
    }

    /**
     * The montage — Unreal's {@code CreateSlotAnimationAsDynamicMontage_WithFractionalLoops}
     * ({@code AnimMontage.cpp:3167-3217} over {@code :3219-3280}): the clip once per whole play on one track; less of it
     * below one play; past the last whole play, the part of it that is left as a second segment. One section,
     * {@value Montage#DEFAULT_SECTION}, at 0; blends of the shape Unreal's default is; blending out on its own as it nears
     * its end, at no time of its own. Named its {@link #ref}. Null when it cannot be made ({@link #isValid}), and — ours —
     * of a clip that has no length, which Unreal makes and then does not play ({@code AnimInstance.cpp:2762}).
     *
     * <p>⚠️ Not copied as Unreal makes it: a whole number of plays past one adds a second segment of no length there
     * ({@code :3204-3209}), which plays nothing; and ⚠️ <b>no longer than an hour</b> ({@link Montage#MAX_LENGTH}) — more
     * plays than fit are cut there, endless ones too, which Unreal loops {@code Integer.MAX_VALUE} times ({@code :3198}).
     * The longest montage the travel a client asks for is read over, and what lays out a warp window lap by lap — a play
     * count is a number anybody can type, and a client can send.
     *
     * @param clipLength the clip's length in seconds — its own copy's, on each side
     */
    @Nullable
    public Montage build(float clipLength) {
        if (!isValid() || !(clipLength > 0f) || Float.isInfinite(clipLength)) {
            return null;
        }
        float plays = Math.min(playCount, Montage.MAX_LENGTH / clipLength);
        List<MontageSegment> segments = new ArrayList<>(2);
        if (plays < 1f) {
            segments.add(new MontageSegment(clip, 0f, 0f, clipLength * plays, 1f, 1));
        } else {
            int fullPlays = (int) plays;
            float part = plays - fullPlays;
            segments.add(new MontageSegment(clip, 0f, 0f, clipLength, 1f, fullPlays));
            if (part > 0f) {
                segments.add(new MontageSegment(clip, clipLength * fullPlays, 0f, clipLength * part, 1f, 1));
            }
        }
        return new Montage(
                ref(),
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, segments)),
                Montage.defaultSections(),
                new MontageBlend(blendIn),
                new MontageBlend(blendOut),
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }
}
