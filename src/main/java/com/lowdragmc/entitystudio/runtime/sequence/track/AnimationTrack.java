package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePayloads;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Animations a binding plays on one slot of its animation blueprint: each section a clip or a montage, started when
 * the sequence reaches it and blended out when it leaves. The blueprint keeps running underneath and gets the body
 * back when a section ends.
 *
 * <p>Played as a montage, so notifies, root motion and replication come with it: a server plays it and its copies
 * follow, but on a body a player's client steers that client plays it first and claims it ({@code Steering}). The
 * sequence owns the playhead: the montage is paused and moved with it, and put back when they drift apart — all but
 * what a steering client plays, which runs through.
 *
 * @param slot the slot a clip is played on; a montage plays on its own
 * @implNote Unreal's skeletal animation track, which on a mesh driven by an animation blueprint plays each section as
 *     a dynamic montage on its slot ({@code MovieSceneSkeletalAnimationSystem}).
 */
public record AnimationTrack(String slot, List<Section> sections) implements SequenceTrack {

    /**
     * What a section's {@code animation} names. Said, not guessed from the reference: a clip and a montage may be found
     * under the same one.
     */
    public enum Kind {
        /** Played as a montage made from it on the track's slot, looped to fill the section. */
        CLIP,
        /** Played once, on its own slots, with its own blends. */
        MONTAGE
    }

    /**
     * @param kind      whether {@code animation} is a clip or a montage
     * @param animation the clip or the montage
     * @param start     seconds into the sequence
     * @param duration  seconds; a clip shorter than this loops
     * @param offset    seconds into the animation it starts from
     * @param rate      play rate relative to the sequence
     * @param blendIn   seconds; clips only, a montage brings its own
     * @param blendOut  seconds; for a clip, and for a montage cut short
     * @param mix       how a root-motion animation's travel mixes with the body's own movement, and whether the body
     *                  turns meanwhile, as a montage played from a script says it
     * @param warps     the warp targets the animation's Motion Warping windows bend its travel toward, at the sequence's
     *                  objects; put on the body as the section begins and taken off as it ends
     */
    public record Section(
            Kind kind,
            String animation,
            float start,
            float duration,
            float offset,
            float rate,
            float blendIn,
            float blendOut,
            RootMotionMix mix,
            List<Warp> warps) {

        public static final float DEFAULT_BLEND = 0.2f;

        public Section {
            kind = kind == null ? Kind.CLIP : kind;
            mix = mix == null ? RootMotionMix.DEFAULT : mix;
            warps = warps == null ? List.of() : List.copyOf(warps);
        }

        public static Section clip(String clip, float start, float duration) {
            return new Section(
                    Kind.CLIP,
                    clip,
                    start,
                    duration,
                    0f,
                    1f,
                    DEFAULT_BLEND,
                    DEFAULT_BLEND,
                    RootMotionMix.DEFAULT,
                    List.of());
        }

        public static Section montage(String montage, float start, float duration) {
            return new Section(
                    Kind.MONTAGE,
                    montage,
                    start,
                    duration,
                    0f,
                    1f,
                    DEFAULT_BLEND,
                    DEFAULT_BLEND,
                    RootMotionMix.DEFAULT,
                    List.of());
        }

        public float end() {
            return start + duration;
        }

        /**
         * How long a section runs to play an animation of {@code length} seconds once through, from its offset at its
         * rate.
         */
        public static float lengthToPlay(float length, float offset, float rate) {
            return Math.max(0f, length - offset) / Math.max(rate, 1e-3f);
        }

        public Section withOffset(float offset) {
            return new Section(kind, animation, start, duration, offset, rate, blendIn, blendOut, mix, warps);
        }

        public Section withRate(float rate) {
            return new Section(kind, animation, start, duration, offset, rate, blendIn, blendOut, mix, warps);
        }

        public Section withBlend(float blendIn, float blendOut) {
            return new Section(kind, animation, start, duration, offset, rate, blendIn, blendOut, mix, warps);
        }

        public Section withMix(RootMotionMix mix) {
            return new Section(kind, animation, start, duration, offset, rate, blendIn, blendOut, mix, warps);
        }

        public Section withWarps(List<Warp> warps) {
            return new Section(kind, animation, start, duration, offset, rate, blendIn, blendOut, mix, warps);
        }

        float positionAt(float time) {
            return offset + (time - start) * rate;
        }
    }

    /**
     * A warp target at one of the sequence's objects: where the animation's windows of {@code name} carry or turn the
     * body. A body object is followed through the warp as a script's target from an entity is; a prefab of the
     * sequence's own is read where it stands as the section begins.
     *
     * @param name      the warp target's name, as the animation's Motion Warping windows name it
     * @param object    the object, by binding id
     * @param part      a bone of a body, or an object of a prefab by name or path; empty for the object itself
     * @param follow    keep re-reading where the object is while the warp runs; off reads it once
     * @param direction how {@code offset} is read
     * @param offset    {@code x} forward, {@code y} up, {@code z} right, per {@code direction}
     * @param rotation  degrees added to the facing
     * @implNote Unreal's sequences have no motion warping; this is what its paired-animation scenes do with their warp
     *     points (an actor's transform, by role), and what a script does with {@code AddOrUpdateWarpTargetFromComponent}.
     */
    public record Warp(
            String name,
            UUID object,
            String part,
            boolean follow,
            OffsetDirection direction,
            Vector3f offset,
            float rotation) {

        public Warp {
            name = name == null ? "" : name;
            object = object == null ? EventTrack.NOBODY : object;
            part = part == null ? "" : part;
            direction = direction == null ? OffsetDirection.TARGET_FORWARD : direction;
            offset = offset == null ? new Vector3f() : new Vector3f(offset);
        }

        /** At the object itself, followed, nothing offset. */
        public static Warp at(String name, UUID object) {
            return new Warp(name, object, "", true, OffsetDirection.TARGET_FORWARD, null, 0f);
        }

        public Warp offset(OffsetDirection direction, Vector3f offset) {
            return new Warp(name, object, part, follow, direction, offset, rotation);
        }

        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            tag.putUUID("object", object);
            if (!part.isEmpty()) {
                tag.putString("part", part);
            }
            tag.putBoolean("follow", follow);
            tag.putString("direction", direction.name());
            if (offset.lengthSquared() > 0f) {
                ListTag at = new ListTag();
                at.add(FloatTag.valueOf(offset.x));
                at.add(FloatTag.valueOf(offset.y));
                at.add(FloatTag.valueOf(offset.z));
                tag.put("offset", at);
            }
            if (rotation != 0f) {
                tag.putFloat("rotation", rotation);
            }
            return tag;
        }

        /** Null for one naming no object. */
        @Nullable
        static Warp read(CompoundTag tag) {
            if (!tag.hasUUID("object")) {
                return null;
            }
            OffsetDirection direction;
            try {
                direction = OffsetDirection.valueOf(tag.getString("direction"));
            } catch (IllegalArgumentException e) {
                direction = OffsetDirection.TARGET_FORWARD;
            }
            ListTag at = tag.getList("offset", Tag.TAG_FLOAT);
            Vector3f offset = at.size() == 3 ? new Vector3f(at.getFloat(0), at.getFloat(1), at.getFloat(2)) : null;
            return new Warp(
                    tag.getString("name"),
                    tag.getUUID("object"),
                    tag.getString("part"),
                    !tag.contains("follow") || tag.getBoolean("follow"),
                    direction,
                    offset,
                    tag.getFloat("rotation"));
        }
    }

    public static final SequenceTrackType<AnimationTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:animation", AnimationTrack.class, AnimationTrack::write, AnimationTrack::read)
                    .playedBy(Runtime::start));

    public AnimationTrack {
        slot = slot == null || slot.isEmpty() ? MontageSlotTrack.DEFAULT_SLOT : slot;
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(Section::start));
        sections = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** Where sections overlap, the later one takes over. */
    @Nullable
    public Section sectionAt(float time) {
        Section found = null;
        for (Section section : sections) {
            if (section.start <= time && time < section.end()) {
                found = section;
            }
        }
        return found;
    }

    private static CompoundTag write(AnimationTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("slot", track.slot);
        ListTag sections = new ListTag();
        for (Section section : track.sections) {
            CompoundTag each = new CompoundTag();
            each.putString("kind", section.kind.name());
            each.putString("animation", section.animation);
            each.putFloat("start", section.start);
            each.putFloat("duration", section.duration);
            if (section.offset != 0f) {
                each.putFloat("offset", section.offset);
            }
            if (section.rate != 1f) {
                each.putFloat("rate", section.rate);
            }
            each.putFloat("blendIn", section.blendIn);
            each.putFloat("blendOut", section.blendOut);
            if (!section.mix.equals(RootMotionMix.DEFAULT)) {
                each.putString("mix", section.mix.mixMode().name());
                each.putString("turn", section.mix.turn().name());
            }
            if (!section.warps.isEmpty()) {
                ListTag warps = new ListTag();
                section.warps.forEach(warp -> warps.add(warp.write()));
                each.put("warps", warps);
            }
            sections.add(each);
        }
        tag.put("sections", sections);
        return tag;
    }

    private static AnimationTrack read(CompoundTag tag) {
        List<Section> sections = new ArrayList<>();
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            List<Warp> warps = new ArrayList<>();
            ListTag warpTags = each.getList("warps", Tag.TAG_COMPOUND);
            for (int w = 0; w < warpTags.size(); w++) {
                Warp warp = Warp.read(warpTags.getCompound(w));
                if (warp != null) {
                    warps.add(warp);
                }
            }
            sections.add(new Section(
                    enumOr(Kind.class, each.getString("kind"), Kind.CLIP),
                    each.getString("animation"),
                    each.getFloat("start"),
                    each.getFloat("duration"),
                    each.getFloat("offset"),
                    each.contains("rate") ? each.getFloat("rate") : 1f,
                    each.contains("blendIn") ? each.getFloat("blendIn") : Section.DEFAULT_BLEND,
                    each.contains("blendOut") ? each.getFloat("blendOut") : Section.DEFAULT_BLEND,
                    new RootMotionMix(
                            enumOr(MoveMixMode.class, each.getString("mix"), null),
                            enumOr(RootMotionTurn.class, each.getString("turn"), null)),
                    warps));
        }
        return new AnimationTrack(tag.getString("slot"), sections);
    }

    /** {@code fallback} for a name this build does not have. */
    @Nullable
    private static <E extends Enum<E>> E enumOr(Class<E> type, String name, @Nullable E fallback) {
        try {
            return name.isEmpty() ? fallback : Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    public static final class Builder {

        private final String slot;
        private final List<Section> sections = new ArrayList<>();

        public Builder(String slot) {
            this.slot = slot;
        }

        public Builder clip(String clip, float start, float duration) {
            sections.add(Section.clip(clip, start, duration));
            return this;
        }

        public Builder montage(String montage, float start, float duration) {
            sections.add(Section.montage(montage, start, duration));
            return this;
        }

        public Builder section(Section section) {
            sections.add(section);
            return this;
        }

        public AnimationTrack build() {
            return new AnimationTrack(slot, sections);
        }
    }

    /** Who plays a section, and how the body's travel comes to be. */
    private enum Steering {
        /**
         * This side alone: the server for a body it moves, and for a section on a steered one whose client it does not
         * hear, or waited for in vain; a client for an object of its own.
         */
        AUTHORITY,
        /**
         * The client steering the body: ahead of the server, under a key of its own, which it claims
         * ({@link SequencePayloads.Claim}) — so the travel rides its moves as a montage an ability played does. A
         * section the server plays by itself is left to it: its record shows it here too.
         */
        OWNER,
        /** The server, for a body a client steers: waits for that client's claim and plays under its key. */
        CLAIMED,
        /** A client, for a section on its own player's body begun while it does not steer it: left to the server. */
        FOLLOWER
    }

    private static final class Runtime implements TrackRuntime {

        /** Seconds of drift before a playing animation is put back; Unreal's replication uses the same. */
        private static final float DRIFT = 0.1f;

        /**
         * Server ticks — real time, whatever the sequence's rate — the server waits for a claim before it plays the
         * section unclaimed: the animation then still shows, but the steering client has not predicted it.
         */
        private static final int CLAIM_WAIT_TICKS = 20;

        /**
         * Seconds of the animation a claimed play may start behind the server's own clock: where the client began it,
         * which is behind by a round trip, but no further back than this.
         */
        private static final float CLAIM_BEHIND = 1f;

        /**
         * Seconds of the animation the server's play of a section may be ahead of the client's clock, its record written
         * up to a tick after the start the clock goes by. One further on was begun before the section, by something else.
         */
        private static final float RECORD_AHEAD = 0.25f;

        private final AnimationTrack track;
        private final TrackContext context;

        /** The body is a player's, for their client to steer: who plays is settled anew as each section begins. */
        private final boolean steerable;

        private Steering steering;

        /** Which of its object's animation tracks this is: what a claim names it by. */
        private final int index;

        @Nullable
        private Section current;

        @Nullable
        private MontagePlayer playing;

        private int instance = -1;
        private boolean paused;

        /** The tree {@link #playing} is of. */
        @Nullable
        private PrefabInstance on;

        /** Seconds into the animation when it was last seen playing; NaN once it has ended. */
        private float reached = Float.NaN;

        private int key;

        /**
         * Its tree was replaced (its prefab saved) as it played: it goes on, on the next one. Under the key it had, so on
         * a body a client steers both ends go on by themselves, with nothing claimed again.
         */
        private boolean owed;

        /** Sequence time a gone animation was last restarted at: one retry per place the sequence is sent to. */
        private float retried = Float.NaN;

        /**
         * For {@link Steering#CLAIMED}: the level's game time the current section began waiting for its claim; -1 when
         * not waiting.
         */
        private long awaited = -1;

        /** A claim on a section still to come here: the client's clock is ahead when a server tick comes late. */
        @Nullable
        private SequencePayloads.Claim early;

        /**
         * On the body's own client: the server's own play the current section is left to. It may still be here as the
         * next section begins, which can play the same animation, and is not the server's play of that one.
         */
        @Nullable
        private MontageInstance followed;

        /**
         * On the body's own client: the key each section plays under, every time it begins. A client ahead can be put
         * back before a section it has claimed, and the server goes by that claim.
         */
        private final Map<Section, Integer> keys = new HashMap<>();

        @Nullable
        private Consumer<SequencePayloads.Claim> hearing;

        private Runtime(AnimationTrack track, TrackContext context, boolean steerable) {
            this.track = track;
            this.context = context;
            this.steerable = steerable;
            this.steering = steerable && context.isClient() ? Steering.FOLLOWER : Steering.AUTHORITY;
            this.index = indexOf(track, context.binding());
            if (steerable && !context.isClient()) {
                hearing = this::claimed;
                context.onClaim(hearing);
            }
        }

        private static int indexOf(AnimationTrack track, @Nullable SequenceBinding binding) {
            int index = 0;
            for (SequenceTrack each : binding == null ? List.<SequenceTrack>of() : binding.tracks()) {
                if (each == track) {
                    return index;
                }
                if (each instanceof AnimationTrack) {
                    index++;
                }
            }
            return 0;
        }

        @Nullable
        static TrackRuntime start(AnimationTrack track, TrackContext context) {
            SequenceTarget target = context.target();
            if (target == null || track.sections.isEmpty()) {
                return null;
            }
            Entity body = target.entity();
            boolean theirs = body instanceof ServerPlayer || body instanceof Player player && player.isLocalPlayer();
            // a body the sequence also puts somewhere is not its client's to carry: it is held, and placed
            boolean steerable = theirs && !context.placesBody();
            if (context.isClient() && target.local() == null && !steerable) {
                return null;
            }
            return new Runtime(track, context, steerable);
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            Section section = track.sectionAt(context.within(time));
            if (section != current) {
                steering = settled();
                if (steering == Steering.OWNER && isToBeBuiltAnew()) {
                    // its trees go at the body's next tick: begun on them it would go too, before it has moved the body
                    return;
                }
                stop();
                current = section;
                retried = Float.NaN;
                awaited = -1;
                SequencePayloads.Claim kept = early;
                early = null;
                if (section != null) {
                    switch (steering) {
                        case AUTHORITY -> begin(section, section.positionAt(time), false, 0);
                        case OWNER -> {
                            int key = keys.computeIfAbsent(section, each -> MontagePlayer.nextPredictionKey());
                            float at = section.positionAt(time);
                            if (begin(section, at, false, key)) {
                                context.claim(index, track.sections.indexOf(section), key, at);
                            }
                        }
                        case CLAIMED -> awaited = context.level().getGameTime();
                        case FOLLOWER -> {}
                    }
                }
                if (kept != null) {
                    claimed(kept);
                }
                return;
            }
            if (section == null) {
                return;
            }
            if (on != null && on.endingFor() == EndPlayReason.REPLACED) {
                leaveTree();
            }
            if (owed) {
                if (blueprint() != null && !(steering == Steering.OWNER && isToBeBuiltAnew())) {
                    owed = false;
                    begin(section, steering == Steering.AUTHORITY ? section.positionAt(time) : reached, true, key);
                }
                return;
            }
            MontageInstance live = playing == null ? null : playing.instance(instance);
            reached = live != null && live.isActive() ? live.position() : Float.NaN;
            if (awaited >= 0 && context.level().getGameTime() - awaited > CLAIM_WAIT_TICKS) {
                WarnOnce.warn(
                        "sequence-animation-unclaimed:" + section.animation,
                        "the client steering a body did not claim '{}' of a sequence in time; it plays"
                                + " on the server unpredicted, and the body is carried as the server says",
                        section.animation);
                awaited = -1;
                steering = Steering.AUTHORITY;
                begin(section, section.positionAt(time), false, 0);
                return;
            }
            if (steering != Steering.AUTHORITY) {
                if (context.isClient() && Float.isNaN(reached)) {
                    followed = serversPlay(section, section.positionAt(time));
                }
                // what the steering client plays runs through: neither end puts it back or changes its pace, which
                // would re-anchor travel the other end carries
                return;
            }
            if (live == null) {
                // Ended before its section did, or taken over by another montage. Restarted only on a jump (a seek,
                // the playhead dragged back into it); while playing on, whatever ended it stands
                if (!played && time != retried) {
                    retried = time;
                    begin(section, section.positionAt(time), true, 0);
                }
                return;
            }
            float wanted = section.positionAt(time);
            // the montage advances on its own between evaluations; only a jump or a rate change leaves it elsewhere.
            // Not past its length: a looping clip's position wraps there
            if (!played
                    || (Math.abs(live.position() - wanted) > DRIFT
                            && wanted <= live.montage().length())) {
                playing.setPositionOf(instance, Math.min(wanted, live.montage().length()), false);
            }
            float rate = paused ? 0f : section.rate * context.player().rate();
            if (live.playRate() != rate) {
                playing.setPlayRateOf(instance, rate);
            }
        }

        /** What was put on a tree now gone went with it; what still played there is owed to the next. */
        private void leaveTree() {
            owed = !Float.isNaN(reached);
            on = null;
            playing = null;
            instance = -1;
            warped = null;
            warpedNames.clear();
        }

        @Nullable
        private AnimationBlueprintComponent blueprint() {
            SequenceTarget target = context.target();
            return target == null ? null : target.find(AnimationBlueprintComponent.class);
        }

        @Nullable
        private Entity body() {
            SequenceTarget target = context.target();
            return target == null ? null : target.entity();
        }

        private boolean isToBeBuiltAnew() {
            Entity body = body();
            ESEntityRuntime trees = body == null ? null : ESEntityRuntime.of(body);
            return trees != null && trees.isStandingBy();
        }

        /**
         * Who plays the section that begins now. As before while nothing here says who steers the body: its trees
         * dropped by a save, or its mover just built, which is this client's to steer from its next tick.
         */
        private Steering settled() {
            Entity body = body();
            if (!steerable || body == null || blueprint() == null) {
                return steering;
            }
            MovementComponent mover = DrivenEntities.drivingMover(body);
            if (context.isClient()) {
                if (mover == null) {
                    return Steering.FOLLOWER;
                }
                return mover.role() == MovementRole.AUTONOMOUS ? Steering.OWNER : steering;
            }
            return mover != null && mover.isSteeredByRequests() ? Steering.CLAIMED : Steering.AUTHORITY;
        }

        /**
         * What {@code section} plays, by the name a record has it under: a clip's is the montage made from it. Null for
         * a clip that is not here or has no length.
         */
        @Nullable
        private String refOf(Section section, ESAssets assets) {
            if (section.kind == Kind.MONTAGE) {
                return section.animation;
            }
            Clip clip = assets.get(ESAssetKinds.CLIP, section.animation);
            if (clip == null || clip.duration() <= 0f) {
                return null;
            }
            // enough loops to fill the section
            float loops = Math.max((section.offset + section.duration * section.rate) / clip.duration(), 0.01f);
            return new DynamicMontage(section.animation, track.slot, section.blendIn, section.blendOut, loops).ref();
        }

        /** The server's own play of {@code section} its record made here, as far as {@code position}: one under no key. */
        @Nullable
        private MontageInstance serversPlay(Section section, float position) {
            AnimationBlueprintComponent blueprint = blueprint();
            PrefabInstance tree = blueprint == null ? null : blueprint.owner().tree();
            ESAssets assets = tree == null ? null : tree.assets();
            String ref = assets == null ? null : refOf(section, assets);
            if (ref == null) {
                return null;
            }
            for (MontageInstance each : blueprint.montages().instances()) {
                float ahead = each.position() - position;
                if (each.predictionKey() == 0
                        && each.isActive()
                        && each.assetRef().equals(ref)
                        && ahead >= -CLAIM_BEHIND
                        && ahead <= RECORD_AHEAD) {
                    return each;
                }
            }
            return null;
        }

        /**
         * The steering client began the current section under {@code key}. Played from where the client began it — a
         * round trip behind this clock, which is what the client's travel is held to — and no further back than
         * {@link #CLAIM_BEHIND}. Heard only while it is waited for: what the server plays by itself takes the client's
         * play over there, and one put in its place here would leave that client with neither.
         */
        private void claimed(SequencePayloads.Claim claim) {
            if (claim.track() != index || claim.section() < 0 || claim.section() >= track.sections.size()) {
                return;
            }
            Section section = track.sections.get(claim.section());
            if (section.start > context.within(context.player().time())) {
                early = claim;
                return;
            }
            if (awaited < 0 || !section.equals(current)) {
                return;
            }
            float now = current.positionAt(context.player().time());
            // a client's number: NaN would pass both bounds
            float asked = Float.isFinite(claim.position()) ? claim.position() : now;
            float from = Math.max(Math.min(asked, now), now - CLAIM_BEHIND);
            awaited = -1;
            if (blueprint() == null) {
                // heard between a prefab's saving and its trees' rebuilding: for the next one to play
                key = claim.key();
                reached = from;
                owed = true;
                return;
            }
            begin(current, from, false, claim.key());
        }

        /**
         * @param position seconds into the animation it starts from
         * @param again    restarting an animation that is gone: then not restarted past its own end
         * @param key      the prediction key it plays under; 0 for none
         * @return whether it plays
         */
        private boolean begin(Section section, float position, boolean again, int key) {
            this.key = key;
            reached = position;
            SequenceTarget target = context.target();
            AnimationBlueprintComponent blueprint =
                    target == null ? null : target.find(AnimationBlueprintComponent.class);
            if (blueprint == null) {
                WarnOnce.warn(
                        "sequence-animation-no-blueprint:" + section.animation,
                        "a sequence plays '{}' on a binding with no animation blueprint to play it on",
                        section.animation);
                return false;
            }
            PrefabInstance tree = blueprint.owner().tree();
            ESAssets assets = tree == null ? null : tree.assets();
            if (assets == null) {
                return false;
            }
            String ref = refOf(section, assets);
            Montage montage = ref == null ? null : assets.get(ESAssetKinds.MONTAGE, ref);
            if (montage == null) {
                WarnOnce.warn(
                        "sequence-animation-missing:" + section.animation,
                        "a sequence plays the {} '{}', which is not here or cannot be played",
                        section.kind == Kind.MONTAGE ? "montage" : "clip",
                        section.animation);
                return false;
            }
            if (again && position >= montage.length()) {
                return false;
            }
            if (steering == Steering.OWNER) {
                MontageInstance servers = serversPlay(section, position);
                if (servers != null && servers != followed) {
                    return false;
                }
            }
            // before the play: its first move already solves against them
            warp(target, section);
            MontagePlayer player = blueprint.montages();
            float rate = paused && steering == Steering.AUTHORITY
                    ? 0f
                    : section.rate * context.player().rate();
            int id = player.play(
                    montage, ref, rate, Math.min(Math.max(position, 0f), montage.length()), false, key, section.mix);
            if (id > 0) {
                playing = player;
                instance = id;
                on = tree;
            }
            return id > 0;
        }

        /** The warp targets {@code section} names, on the body's Motion Warping; the names put on, to take off. */
        private void warp(SequenceTarget body, Section section) {
            if (section.warps.isEmpty()) {
                return;
            }
            MotionWarpingComponent warping = body.find(MotionWarpingComponent.class);
            if (warping == null) {
                WarnOnce.warn(
                        "sequence-warp-no-component:" + section.animation,
                        "a sequence warps '{}' on a body with no motion warping component",
                        section.animation);
                return;
            }
            Entity carried = body.entity();
            for (Warp warp : section.warps) {
                SequenceTarget at = context.target(warp.object());
                Entity entity = at == null ? null : at.entity();
                // what the body had under the name (an ability's, a script's): given back when the section ends
                WarpTarget before =
                        warpedNames.containsKey(warp.name()) || warp.name().isEmpty()
                                ? null
                                : warping.findWarpTarget(warp.name());
                boolean put;
                if (entity != null) {
                    put = warping.addOrUpdateWarpTargetFromEntity(
                            warp.name(),
                            entity,
                            warp.part(),
                            warp.follow(),
                            warp.direction(),
                            warp.offset(),
                            warp.rotation());
                } else {
                    // a prefab of the sequence's own has no entity to follow: where it stands now
                    SequenceOrigin frame = at == null ? null : at.frame(warp.part(), 1f);
                    put = frame != null && warping.addOrUpdateWarpTarget(fixed(warp, frame, carried));
                }
                if (put && !warpedNames.containsKey(warp.name())) {
                    warped = warping;
                    warpedNames.put(warp.name(), Optional.ofNullable(before));
                }
            }
        }

        /** {@code warp} at {@code frame}, its offset read there as a followed target's is. */
        @Nullable
        private static WarpTarget fixed(Warp warp, SequenceOrigin frame, @Nullable Entity carried) {
            if (warp.name().isEmpty()) {
                return null;
            }
            Vec3 at = frame.position();
            float yaw = Orientation.yawPitchRollOf(new Quaternionf(frame.rotation()), new Vector3f()).x;
            Vec3 owner = carried == null ? at : carried.position();
            return new WarpTarget(
                            warp.name(),
                            0d,
                            0d,
                            0d,
                            0f,
                            false,
                            0,
                            "",
                            "",
                            null,
                            warp.direction(),
                            warp.offset(),
                            warp.rotation(),
                            false,
                            false,
                            null)
                    .resolvedFrom(at.x, at.y, at.z, yaw, owner.x, owner.y, owner.z);
        }

        @Nullable
        private MotionWarpingComponent warped;

        /** The names put on, each with what was there under it before. */
        private final Map<String, Optional<WarpTarget>> warpedNames = new LinkedHashMap<>();

        private void stop() {
            if (playing != null && current != null) {
                playing.stopInstance(instance, current.blendOut);
            }
            playing = null;
            instance = -1;
            on = null;
            owed = false;
            if (warped != null) {
                for (Map.Entry<String, Optional<WarpTarget>> each : warpedNames.entrySet()) {
                    if (each.getValue().isPresent()) {
                        warped.addOrUpdateWarpTarget(each.getValue().get());
                    } else {
                        warped.removeWarpTarget(each.getKey());
                    }
                }
            }
            warped = null;
            warpedNames.clear();
        }

        @Override
        public void sought(float time) {
            early = null;
        }

        @Override
        public void paused(boolean paused) {
            this.paused = paused;
            // what a steering client plays runs through (see evaluate)
            if (playing != null && current != null && steering == Steering.AUTHORITY) {
                playing.setPlayRateOf(
                        instance, paused ? 0f : current.rate * context.player().rate());
            }
        }

        @Override
        public void finish() {
            stop();
            current = null;
            if (hearing != null) {
                context.dropClaims(hearing);
                hearing = null;
            }
        }
    }
}
