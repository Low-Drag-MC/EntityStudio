package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Which of the sequence's cameras the playback's viewers look through, and when. Outside every shot, and when the
 * playback ends, they look through what they looked through before: the game's own camera.
 *
 * <p>A shot may blend in, from the shot before it or from the game's camera when there is none, and blend out to the
 * game's camera when no shot follows it. Both ends are parts of the shot's own time, so where the view is depends on
 * the sequence's time alone, and a sequence held or dragged shows the same blend again.
 *
 * <p>An {@linkplain Shot#additive additive} shot does not take the view at all: what its camera does, measured from
 * the sequence's origin, is laid over whatever the viewer is looking through. A camera move — a lurch, a push in —
 * played over the game's own camera, the player still steering under it.
 *
 * <p>Played by a client and only for a viewer ({@code SequencePlayback.viewers}): everyone else near sees the same
 * bodies move from wherever they stand.
 *
 * <p>One a sequence ({@code Sequence} keeps the first): there is one view to say whose it is, and two tracks saying
 * so would take it from each other frame by frame.
 *
 * @param hideHud whether the HUD is taken away while one of its shots has the view
 * @implNote Unreal's camera cut track with {@code bCanBlend}, which sets the view target of the local player — one a
 *     movie scene ({@code UMovieScene::CameraCutTrack}); and, for the additive shots, its camera animation sequences
 *     played through a camera modifier ({@code UCameraAnimationCameraModifier}) in camera-local space.
 */
public record CameraCutTrack(List<Shot> shots, boolean hideHud) implements SequenceTrack {

    /**
     * @param camera   the binding looked through: one with a camera on it
     * @param start    seconds into the sequence
     * @param end      seconds into the sequence
     * @param blendIn  seconds, from {@code start}, over which the view comes to this shot
     * @param blendOut seconds, up to {@code end}, over which it goes back to the game's camera; not read when another
     *                 shot takes over at {@code end}
     * @param blend    the shape of both
     * @param additive laid over what the viewer looks through, instead of looked through
     */
    public record Shot(
            UUID camera,
            float start,
            float end,
            float blendIn,
            float blendOut,
            AlphaBlendOption blend,
            boolean additive) {

        public Shot(UUID camera, float start, float end) {
            this(camera, start, end, 0f, 0f, AlphaBlendOption.DEFAULT, false);
        }

        public Shot {
            blendIn = Math.max(0f, blendIn);
            blendOut = Math.max(0f, blendOut);
        }

        boolean shows(float time) {
            return start <= time && time < end;
        }

        /**
         * How long it really takes to come in: {@link #blendIn}, or less when the two blends together are longer than
         * the shot — then both are shortened alike, so one ends where the other begins and the view never jumps.
         */
        public float in() {
            return blendIn * fit();
        }

        /** How long it really takes to go out; see {@link #in}. */
        public float out() {
            return blendOut * fit();
        }

        private float fit() {
            float both = blendIn + blendOut;
            float length = Math.max(0f, end - start);
            return both > length && both > 0f ? length / both : 1f;
        }
    }

    /**
     * What the viewer looks through at a moment: {@code to} by {@code weight}, the rest {@code from}. Null is the
     * game's own camera.
     */
    public record View(@Nullable Shot from, @Nullable Shot to, float weight) {

        /** The game's camera and nothing else. */
        public static final View GAME = new View(null, null, 1f);

        public boolean isGame() {
            return from == null && to == null || to == null && weight >= 1f || from == null && weight <= 0f;
        }
    }

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<CameraCutTrack> TYPE = SequenceTrackTypes.register(new SequenceTrackType<>(
            "es:camera_cut", CameraCutTrack.class, CameraCutTrack::write, CameraCutTrack::read));

    public CameraCutTrack(List<Shot> shots) {
        this(shots, true);
    }

    public CameraCutTrack {
        List<Shot> sorted = new ArrayList<>(shots);
        sorted.sort(Comparator.comparingDouble(Shot::start));
        shots = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** The shot that has the view at {@code time}: the latest that has started and not ended. Never an additive one. */
    @Nullable
    public Shot shotAt(float time) {
        return shotAt(time, null);
    }

    @Nullable
    private Shot shotAt(float time, @Nullable Shot but) {
        Shot found = null;
        for (Shot shot : shots) {
            if (shot != but && !shot.additive && shot.shows(time)) {
                found = shot;
            }
        }
        return found;
    }

    /**
     * The shot that had the view as {@code shot} began: the latest to have started by then that had not ended before
     * it — one that ends at that very moment included, which is the usual way one shot follows another.
     */
    @Nullable
    private Shot before(Shot shot) {
        Shot found = null;
        for (Shot other : shots) {
            if (other != shot && !other.additive && other.start <= shot.start && other.end >= shot.start - 1e-4f) {
                found = other;
            }
        }
        return found;
    }

    /** What the viewer looks through at {@code time}, blends included. */
    public View viewAt(float time) {
        Shot shot = shotAt(time);
        if (shot == null) {
            return View.GAME;
        }
        boolean followed = shotAt(shot.end, shot) != null;
        // one that is followed is held to the cut, and has the whole of its length to come in over
        float in = followed ? Math.min(shot.blendIn, shot.end - shot.start) : shot.in();
        float out = followed ? 0f : shot.out();
        if (in > 0f && time < shot.start + in) {
            // from whatever had the view as this one began
            Shot before = before(shot);
            return new View(before, shot, shot.blend.apply((time - shot.start) / in));
        }
        if (out > 0f && time > shot.end - out) {
            return new View(shot, null, shot.blend.apply((time - (shot.end - out)) / out));
        }
        return new View(null, shot, 1f);
    }

    /** How much of an additive shot is laid over the view at {@code time}: 0 outside it, up and down over its blends. */
    public static float weightAt(Shot shot, float time) {
        if (time < shot.start || time > shot.end) {
            return 0f;
        }
        float in = shot.in() > 0f ? shot.blend.apply(Math.min(1f, (time - shot.start) / shot.in())) : 1f;
        float out = shot.out() > 0f ? shot.blend.apply(Math.min(1f, (shot.end - time) / shot.out())) : 1f;
        return in * out;
    }

    /**
     * How much of what the viewers see at {@code time} is {@code camera}'s, 0..1: all of it while a shot of it has
     * the view, its part of a blend, and for a shot of it laid over the view how much of that is laid. What belongs to
     * a camera — a shake under it — is seen by that much.
     */
    public float shareOf(UUID camera, float time) {
        View view = viewAt(time);
        float share = 0f;
        if (view.to() != null && view.to().camera.equals(camera)) {
            share += view.weight();
        }
        if (view.from() != null && view.from().camera.equals(camera)) {
            share += 1f - view.weight();
        }
        for (Shot shot : shots) {
            if (shot.additive && shot.camera.equals(camera)) {
                share = Math.max(share, weightAt(shot, time));
            }
        }
        return Math.max(0f, Math.min(1f, share));
    }

    public boolean hasAdditive() {
        for (Shot shot : shots) {
            if (shot.additive) {
                return true;
            }
        }
        return false;
    }

    private static CompoundTag write(CameraCutTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag shots = new ListTag();
        for (Shot shot : track.shots) {
            CompoundTag each = new CompoundTag();
            each.putUUID("camera", shot.camera);
            each.putFloat("start", shot.start);
            each.putFloat("end", shot.end);
            if (shot.blendIn > 0f) {
                each.putFloat("blendIn", shot.blendIn);
            }
            if (shot.blendOut > 0f) {
                each.putFloat("blendOut", shot.blendOut);
            }
            if (shot.blend != AlphaBlendOption.DEFAULT) {
                each.putString("blend", shot.blend.name());
            }
            if (shot.additive) {
                each.putBoolean("additive", true);
            }
            shots.add(each);
        }
        tag.put("shots", shots);
        if (!track.hideHud) {
            tag.putBoolean("keepHud", true);
        }
        return tag;
    }

    private static CameraCutTrack read(CompoundTag tag) {
        List<Shot> shots = new ArrayList<>();
        ListTag list = tag.getList("shots", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            if (each.hasUUID("camera")) {
                shots.add(new Shot(
                        each.getUUID("camera"),
                        each.getFloat("start"),
                        each.getFloat("end"),
                        each.getFloat("blendIn"),
                        each.getFloat("blendOut"),
                        blend(each.getString("blend")),
                        each.getBoolean("additive")));
            }
        }
        return new CameraCutTrack(shots, !tag.getBoolean("keepHud"));
    }

    private static AlphaBlendOption blend(String name) {
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            // a shot has no curve of its own to draw
            if (option != AlphaBlendOption.CUSTOM && option.name().equals(name)) {
                return option;
            }
        }
        return AlphaBlendOption.DEFAULT;
    }

    /** Shots written out in code: {@link #shot} begins one, and what follows it is said of that one. */
    public static final class Builder {

        private final List<Shot> shots = new ArrayList<>();
        private boolean hideHud = true;

        /** Looks through the binding named {@code camera} from {@code start} to {@code end}. */
        public Builder shot(String camera, float start, float end) {
            shots.add(new Shot(SequenceBinding.idOf(camera), start, end));
            return this;
        }

        /**
         * Lays what the binding named {@code camera} does over whatever the viewer is looking through, from
         * {@code start} to {@code end}: a camera move on top of the game's own camera.
         */
        public Builder additive(String camera, float start, float end) {
            shots.add(new Shot(SequenceBinding.idOf(camera), start, end, 0f, 0f, AlphaBlendOption.DEFAULT, true));
            return this;
        }

        /** The last shot comes in over {@code seconds}: from the shot before it, or from the game's camera. */
        public Builder blendIn(float seconds) {
            Shot last = last();
            return replaceLast(
                    new Shot(last.camera, last.start, last.end, seconds, last.blendOut, last.blend, last.additive));
        }

        /** The last shot goes back to the game's camera over its last {@code seconds}. */
        public Builder blendOut(float seconds) {
            Shot last = last();
            return replaceLast(
                    new Shot(last.camera, last.start, last.end, last.blendIn, seconds, last.blend, last.additive));
        }

        /** The shape of the last shot's blends. */
        public Builder blend(AlphaBlendOption blend) {
            Shot last = last();
            return replaceLast(
                    new Shot(last.camera, last.start, last.end, last.blendIn, last.blendOut, blend, last.additive));
        }

        /** The HUD stays while these shots have the view. */
        public Builder keepHud() {
            this.hideHud = false;
            return this;
        }

        private Shot last() {
            if (shots.isEmpty()) {
                throw new IllegalStateException("there is no shot yet to say this of");
            }
            return shots.get(shots.size() - 1);
        }

        private Builder replaceLast(Shot shot) {
            shots.set(shots.size() - 1, shot);
            return this;
        }

        public CameraCutTrack build() {
            return new CameraCutTrack(shots, hideHud);
        }
    }
}
