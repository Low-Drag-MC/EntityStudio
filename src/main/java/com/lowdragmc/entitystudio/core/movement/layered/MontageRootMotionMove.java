package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionExtractor;
import com.lowdragmc.entitystudio.core.warp.SkeletonWarpPoints;
import com.lowdragmc.entitystudio.core.warp.WarpContext;
import com.lowdragmc.entitystudio.core.warp.WarpMath;
import com.lowdragmc.entitystudio.core.warp.WarpPointResolver;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A montage's root motion as a layered move — Mover's {@code FLayeredMove_AnimRootMotion}, the game-thread variant
 * (doc 24 §4.4).
 *
 * <p>A pure function of the asset, a start position and elapsed time, which is why it is a move rather than the
 * montage writing the body's position: in {@code MoveState.layered} it is snapshotted, replicated to simulated
 * proxies, restored by a correction and re-run by a replay, like a knockback. It reads {@code start + elapsed·rate}
 * to {@code start + (elapsed + dt)·rate} of the montage's first slot track through
 * {@link MontageRootMotion#accumulate}, the extraction the player uses, so a body carried by this and a mesh posed by
 * the graph travel the same distance.
 *
 * <p>The simulation owns the travel's clock, not the mesh: how far it carries a body and when it stops come from its
 * own replicated state ({@link #startPosition}, {@link #playRate}, {@link #elapsed}, {@link #duration}), as Unreal's
 * synchronous move takes its time from the simulation ({@code BaseSimTimeMs - StartSimTimeMs}). The montage itself
 * still plays on its own clock (the frame on a client, the tick on a server), as in Unreal on a synchronous backend,
 * which is what this mover is. Only Mover's async backend (ChaosMover on async physics) picks
 * {@code FLayeredMove_AnimRootMotion_SimDriven} and drives the montage to the simulation's position. So a server's
 * montage may run a tick or two ahead of the body a client's moves carry; Unreal's synchronous path has the same two
 * clocks.
 *
 * <p>It used to end itself when its montage was no longer on the body's {@code MontagePlayer}, a question with three
 * answers on three copies: a client advances montages on the frame and a server on the tick; a replay restores the
 * mover to tick N but not the mesh; and the observation was transient, so a snapshot restored it as never seen. One
 * end then ran one more tick of root motion than the other and the owner was corrected for it as the travel ended.
 * What ends it now, in order:
 *
 * <ol>
 *   <li>the montage's own end, as a {@link com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock}
 *       {@code CANCEL} stamped with the tick it happened on, so both ends and every replay drop the move on the same
 *       tick ({@code MovementComponent.applyMontageRequest});
 *   <li>for a body whose montage and mover run on one machine (an authority's NPC), the component's own
 *       {@code cancelLayeredMove} on the tick its montage ended, the same tick on the only copy that simulates;
 *   <li>behind both, {@link #duration}: the asset's remaining length.
 * </ol>
 *
 * <p>Motion warping happens here: between the extraction and the turn into the world, the tick's travel goes through
 * the montage's warp windows ({@link MotionWarping}, doc 34), which scale and shear it so a window ends on a named
 * {@code WarpTarget} the body carries, and turn the body toward it. Unreal hooks it in the same place
 * ({@code ProcessRootMotionPreConvertToWorld}, and the same lines in Mover's simulation-driven move). The warping's
 * state (which windows are open, where the body was when each opened) is part of this move and travels with it.
 *
 * <p>A rotation warp's turn is still root motion: on a body allowed to turn during root motion the mode's turn
 * composes with it, as Unreal applies {@code PhysicsRotation} and then the warped root rotation on top. The warp still
 * arrives, because it aims from the body's facing afresh every tick ({@code WarpModifier.warpRotation}, Unreal's
 * {@code GetCurrentRotation()}).
 *
 * <p>Section links it does not follow, on purpose: the position is linear, so it reads the section it was anchored in
 * and stops at that section's edge ({@link #sectionEnd}), and a chain that continues gets a fresh move at the boundary
 * ({@code AnimationBlueprintComponent.onMontageSectionChanged}). Unreal's moves have the same limit, the
 * simulation-driven one included: linear over the whole asset, guessing its blend-out from whether the last section
 * links anywhere.
 *
 * <p>Blend weight it does follow, on its own clock: a cut montage fades its travel and its turn out over the blend the
 * cut asked for ({@link #fadeFrom}).
 *
 * <p>{@link MoveMixMode#OVERRIDE_ALL}, as Unreal's, handing the height back to the mode once the montage blends itself
 * out ({@link #blendingOut}); see the constructor. {@link FinishVelocity#stop()}: a lunge ends where it lands rather
 * than sliding on at its last frame's speed.
 *
 * <p>The clip owns the turning, whether or not it turns — as in Unreal, where the move extracts an angular velocity
 * from the root rotation and the mixer takes an override's turn whole. A clip that turns carries a yaw curve
 * ({@code GltfImporter.extractHeading}), so a spin attack spins the body; one that does not proposes exactly zero,
 * which holds the facing still for as long as it plays. That is the feature, not a side effect: the camera cannot
 * steer a character mid-attack. The switches go the other way, letting the mode's turning compose with the clip's
 * instead of being replaced: {@code CharacterMovementSettings.allowTurnDuringRootMotion} (Unreal's
 * {@code bAllowPhysicsRotationDuringAnimRootMotion}, off by default), and per play {@link #turn}. This class once let
 * a body keep its mode's turning; when the mixer took Unreal's rule (every override carries its turn), this move was
 * an override proposing zero turn, so the body stopped turning toward the held direction for a whole roll and its
 * facing snapped when the roll ended.
 */
public final class MontageRootMotionMove extends LayeredMove {

    public static final LayeredMoveType<MontageRootMotionMove> TYPE =
            LayeredMoves.register("es:montage_root_motion", MontageRootMotionMove::new);

    /** The montage, by the reference its side's library resolves — see {@link MontageAssets}. */
    public String montageRef = "";
    /** Montage position when this move started, seconds. */
    public float startPosition;
    /** The montage's play rate; negative plays it backwards. */
    public float playRate = 1f;
    /**
     * Prefab units to blocks — {@code PrefabInstance.modelToBlocks()} on this host: the host's scale (or the fit to the
     * host) times the root's own scale. A clip's root motion is already in blocks (converted at import), so this is 1
     * unless the host is scaled, the mount is fitted to its host or the root is scaled. The renderer scales the whole
     * prefab by the same; this move writes a world velocity, so it applies it itself.
     *
     * <p>Captured when the move is made, not read per tick: a move whose distance followed a scale that changed under
     * it would not survive a replay.
     */
    public float modelScale = 1f;

    /**
     * The fade a cut started: {@link #elapsed} at the cut, and {@link #fadeSeconds} how long it lasts.
     * {@code fadeFrom < 0} means nothing has cut this move.
     *
     * <p>A cut montage does not stop carrying the body; it carries less every tick until the animation has gone.
     * Unreal's arrangement: {@code HasAnimRootMotion()} stays true while a blending-out montage has weight, so
     * {@code PhysWalking} goes on skipping {@code CalcVelocity} and the attack keeps owning the body, while the
     * contribution is scaled by that weight. Both ways of getting it wrong shipped: at full strength through the blend,
     * the tail of a dodge (which steps backwards) played into a body already walking; ended at the cut, the walking
     * keys took the body while the attack was still on screen and the transition became a jump.
     *
     * <p>Replicated, and read from here rather than from the mesh's blend weight, which the montage player advances on
     * the frame on a client and on the tick on a server: motion derived from it would put the two ends a fraction of
     * a tick apart again.
     */
    public float fadeFrom = -1f;

    public float fadeSeconds;

    /**
     * Whether the mode may go on turning the body under this play — the play's own answer ({@link RootMotionTurn}).
     * Its {@link #mixMode} came from the play too ({@link RootMotionMix}).
     */
    public RootMotionTurn turn = RootMotionTurn.MOVER_SETTING;

    // the asset, re-resolved whenever the reference or the library changes; never on the wire
    @Nullable
    private transient Montage montage;

    @Nullable
    private transient Clip[] clips;

    /** Each segment's additive base clip, where it names one ({@link MontageRootMotion.SegmentClips#baseClip}). */
    @Nullable
    private transient Clip[] baseClips;

    @Nullable
    private transient MontageAssets boundTo;

    private transient String boundRef = "";
    private final transient float[] travel = new float[4];
    private final transient Vector3f scratch = new Vector3f();

    // the warping: its state is the move's, its scratch is not
    private final MotionWarping warping = new MotionWarping();
    private final transient WarpContext warpContext = new WarpContext();

    @Nullable
    private transient SkeletonWarpPoints warpPoints;

    @Nullable
    private transient Skeleton warpPointsSkeleton;

    private final transient RootMotionExtractor extractor = (from, to, out) -> {
        if (montage != null) {
            // this.segmentClips: declared below, which a simple name may not reach from here
            MontageRootMotion.accumulate(montage, this.segmentClips, from, to, out, scratch);
        }
    };

    /** A montage's travel follows the montage, which a save does not keep: loaded, it would push a body that plays nothing. */
    @Override
    public boolean survivesSave() {
        return false;
    }

    public MontageRootMotionMove() {
        // Unreal's FLayeredMove_AnimRootMotion: the travel is the whole translation, height included, and a mode that
        // owns its height has it handed back (Mover.SkipVerticalAnimRootMotion, falling's; LayeredMoveGroup.mixedAs).
        // Walking takes it and puts the body back on its floor; flying keeps it.
        //
        // With everything OverrideAll brings: while not downgraded it blocks every additive move, so a knockback does
        // not land on a body mid-attack on the ground, as in Unreal. The angular velocity is the clip's, downgraded or
        // not: the mixer takes the whole proposal and repairs only the vertical.
        mixMode = MoveMixMode.OVERRIDE_ALL;
        finish.stop();
    }

    /**
     * The move for a montage that has just started playing, or just been re-anchored at a new section.
     *
     * <p>Its duration is how long the montage has left at this rate: the backstop behind the two exits in the class
     * note, for a body whose exit never arrives. The asset's end, deliberately, not the anchored section's: the move
     * must stay alive across a section boundary, because it is what overrides the walking mode's velocity, and a tick
     * without it is a tick in which the movement keys drive the body through an attack. What is clamped to the section
     * is what it reads ({@link #sectionEnd}).
     *
     * @param montage the asset, asked for its length and for the section {@code startPosition}
     *                falls in
     */
    public static MontageRootMotionMove of(
            String montageRef, float startPosition, float playRate, Montage montage, float modelScale) {
        return of(montageRef, startPosition, playRate, montage, modelScale, RootMotionMix.DEFAULT);
    }

    /**
     * The same, for a play that said how its travel mixes in (Unreal's {@code AnimRootMotionMove->MixMode = MixMode})
     * and whether the mode may still turn the body under it.
     */
    public static MontageRootMotionMove of(
            String montageRef,
            float startPosition,
            float playRate,
            Montage montage,
            float modelScale,
            RootMotionMix mix) {
        MontageRootMotionMove move = new MontageRootMotionMove();
        move.mixMode = mix.mixMode();
        move.turn = mix.turn();
        move.montageRef = montageRef;
        move.startPosition = startPosition;
        move.playRate = playRate;
        move.modelScale = modelScale;
        if (playRate > 0f) {
            move.duration = Math.max(0f, (montage.length() - startPosition) / playRate);
        } else if (playRate < 0f) {
            move.duration = Math.max(0f, startPosition / -playRate);
        } else {
            move.duration = -1f; // parked: until the montage is stopped
        }
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    private static final GameplayTagContainer KIND_TAGS =
            GameplayTagContainer.of(MoverTags.ANIM_ROOT_MOTION_MONTAGE).immutable();

    /**
     * {@link MoverTags#ANIM_ROOT_MOTION_MONTAGE} whatever else it was given, as Unreal's montage move; asked loosely,
     * {@link MoverTags#ANIM_ROOT_MOTION} finds it too.
     */
    @Override
    protected GameplayTagContainer kindGameplayTags() {
        return KIND_TAGS;
    }

    /**
     * The montage is over, naturally or cut short. Every warp window still open ends — the only way
     * {@code On Warp End} is honoured for an interrupted montage, since the animation layer cancels this whole move
     * and nothing else would close them.
     *
     * <p>Runs inside the solve (the group's flush), so the windows' events are queued, not raised; {@code WarpEvents}
     * drains them after the tick.
     */
    @Override
    public void onEnd(Context context) {
        warping.reset();
    }

    /**
     * Taken up by another montage's travel — this play re-anchored at a new section or rate, or the next montage — the
     * body is carried on, not stopped for the tick between: {@link #finish} is for the end of the travel. Unreal's move
     * leaves nothing behind either way (its default, {@code MaintainLastRootMotionVelocity}).
     */
    @Override
    public boolean handsOverTo(LayeredMove next) {
        return next instanceof MontageRootMotionMove;
    }

    /** The warping this move runs: its windows, its open ones, and where a listener is set. */
    public MotionWarping warping() {
        return warping;
    }

    @Override
    public boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        float dt = input.dt;
        if (dt <= 0f || !bind(env.assets)) {
            return false;
        }
        float from = clampToSection(startPosition + elapsed * playRate);
        float to = clampToSection(from + dt * playRate);
        travel[0] = travel[1] = travel[2] = travel[3] = 0f;
        if (!MontageRootMotion.accumulate(montage, segmentClips, from, to, travel, scratch)) {
            return false;
        }

        // the clip's own turn, in the body's degrees — what a rotation warp rewrites
        float yawDeltaDeg = WarpMath.modelYawToBodyDeg(travel[3]);

        warping.bind(montage, segmentClips);
        // Every tick from the env, not once when the move was made: this move is created inside the solve that follows
        // the sampling, so a listener installed by walking the mover's moves would be a tick late, and a window opening
        // on the montage's first tick would raise its begin into nothing. A rollback's copy() does not carry it
        // either. See MoveEnv.warpListener.
        warping.setListener(env.warpListener);
        if (!warping.windows().isEmpty()) {
            WarpContext ctx = warpContext;
            ctx.from = from;
            ctx.to = to;
            ctx.dt = dt;
            ctx.playRate = playRate;
            ctx.montageLength = montage.length();
            ctx.extractor = extractor;
            ctx.warpPoints = warpPointsFor(env.skeleton);
            ctx.scriptProcessor = env.rootMotionScripts;
            ctx.body.set(env.position);
            ctx.bodyYaw = state.yaw;
            ctx.modelScale = modelScale;
            ctx.targets = env.warpTargets;
            ctx.yawDeltaDeg = yawDeltaDeg;
            warping.process(ctx, travel);
            yawDeltaDeg = ctx.yawDeltaDeg;
        }

        // the root's heading to the world: the model's half turn, then the body's facing (the two turns the renderer
        // applies to the mesh: PrefabInstance.toHostSpace and the body yaw). The travel is in the heading the clip has
        // turned the body to so far, not in the clip's own space (MontageRootMotion.accumulate): in the clip's space
        // and turned by this facing, a lunge through the clip's own spin came out an arc, and a finisher with a turn
        // and a quarter went backwards instead of forwards. Unreal's extraction is relative too, and
        // ConvertLocalRootMotionToWorld turns it by the actor's current facing.
        out.velocity
                .set(travel[0], travel[1], travel[2])
                .mul(modelScale * fadeWeight(dt))
                .rotateY((float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN - state.yaw))
                .div(dt);
        // And the turn the animation contains, as Unreal's FLayeredMove_AnimRootMotion::GenerateMove proposes the
        // root rotation's shortest arc over the step: yawDeltaDeg, -toDegrees(dyaw) as rewritten by a rotation warp.
        // Negated as the velocity's rotation is: the model faces the other way (MODEL_HALF_TURN), so a turn to the
        // model's left is a turn to the world's right.
        //
        // Always, including when the clip does not turn: the zero that produces is the point (class note). Unreal has
        // no condition either; its extraction returns a whole transform and the mixer takes an override's angular
        // velocity whole. A gate on the clip having a heading once worked around a mixer that honoured overrides'
        // turns while this move proposed none; with the clip's turn proposed here, the gate only stopped the feature.
        //
        // Scaled by the same fade as the velocity: a cut montage turning the body at full strength while blending out
        // would hand the walk a facing nobody asked for, the rotational twin of the bug fadeFrom records.
        out.angularYaw = yawDeltaDeg * fadeWeight(dt) / dt;
        out.hasAngularVelocity = true;
        // And that this turn is an animation's: what lets allowTurnDuringRootMotion be about root motion rather than
        // every override, as Unreal asks HasAnimRootMotion(). Only this move sets it. A warped turn included: Unreal
        // warps the root motion before the character applies it, so the warped rotation is still the one put on top
        // of an allowed PhysicsRotation.
        out.angularIsRootMotion = true;
        out.rootMotionTurn = turn;

        // The mix mode, as Unreal's GenerateMove writes it into the proposal; once the montage is blending itself out,
        // the height goes back to the mode so gravity and the floor have the tail. Only that blend-out: a cut's fade
        // leaves the height with the move, as a cut never reaches Unreal's simulation at all. Unreal's DurationMs
        // backstop is not mirrored: it only fires on its own where auto blend-out is off, and there ours keeps the
        // height (blendingOut).
        // Whatever the play's own mix mode (RootMotionMix): Unreal sets it unconditionally, an additive play's
        // included.
        out.mixMode = blendingOut(to) ? MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY : mixMode;
        return true;
    }

    /**
     * The bounds of the section this move was anchored in, resolved with the asset: the range of the track it may
     * read.
     *
     * <p>Without them the move reads a clip the mesh is not playing. The position here is linear and a montage's is
     * not: one that reaches the end of a section with nothing linked from it parks there and blends out, while this
     * walked on into the next segment and carried the body by whatever that clip opens with — four attacks laid end
     * to end as sections each ended with a step back the animation does not contain.
     *
     * <p>Nothing is lost by clamping, because a section change re-anchors this move
     * ({@code AnimationBlueprintComponent.onMontageSectionChanged}, which exists for the mirror image of the fault: a
     * dodge started at its backward section carried the body forward and then, later, back). A chain that continues
     * gets a fresh move for the section it continued into; one that stops gets no more travel, as its mesh does.
     *
     * <p>Clamped rather than ended, so the move is still there: it is what overrides the walking mode's velocity, and
     * a tick without it is a tick in which the movement keys drive the body through an attack
     * ({@code MontageRootMotionMoveTest} asserts against it). Between a boundary and the re-anchor that follows it
     * this contributes zero travel, a tick of standing still rather than of walking.
     *
     * <p>Derived rather than replicated: a pure function of {@link #startPosition} and the asset, which the wire
     * already carries.
     */
    private transient float sectionStart;

    private transient float sectionEnd = Float.MAX_VALUE;
    /** The anchored section is where the montage ends ({@link #blendingOut}). Derived, like the bounds. */
    private transient boolean blendsOutAtSectionEnd;

    /**
     * How much of this move's travel still reaches the body — the montage's blend weight, derived from
     * {@link #fadeFrom} rather than read off the mesh. 1 until something cuts it. Linear, as {@code MontageBlend}'s
     * default is.
     */
    private float fadeWeight(float dt) {
        if (fadeFrom < 0f) {
            return 1f;
        }
        if (fadeSeconds <= 1e-5f) {
            return 0f;
        }
        // Sampled at the middle of the slice, not its start: the travel this scales is the integral over the slice,
        // and a weight taken at the leading edge over-delivers half a tick's worth every tick. Midpoint sampling is
        // exact for a linear ramp.
        float gone = (elapsed + dt * 0.5f - fadeFrom) / fadeSeconds;
        return gone <= 0f ? 1f : gone >= 1f ? 0f : 1f - gone;
    }

    /**
     * Something cut the montage: fade the travel out over {@code seconds} and end there. The duration is shortened as
     * well, so the move still leaves through {@code LayeredMoveGroup.flush} and hands over the {@link FinishVelocity}
     * its constructor asked for; a move that faded to nothing and stayed would go on overriding the mode's velocity
     * with zero.
     */
    public void cutAfter(float seconds) {
        if (fadeFrom >= 0f) {
            return; // already fading; the first cut is the one that happened
        }
        fadeFrom = elapsed;
        fadeSeconds = Math.max(0f, seconds);
        duration = elapsed + fadeSeconds;
    }

    /** The track position, held inside {@link #sectionStart}..{@link #sectionEnd}. */
    private float clampToSection(float position) {
        return Math.clamp(position, sectionStart, sectionEnd);
    }

    @Nullable
    private Clip clipAt(int segment) {
        Clip[] bound = clips;
        return bound == null || segment >= bound.length ? null : bound[segment];
    }

    @Nullable
    private Clip baseClipAt(int segment) {
        Clip[] bound = baseClips;
        return bound == null || segment >= bound.length ? null : bound[segment];
    }

    /** Bound once: a method reference made per tick per moving entity is an allocation per tick. */
    private final MontageRootMotion.SegmentClips segmentClips = new MontageRootMotion.SegmentClips() {
        @Override
        public @Nullable Clip clip(int segmentIndex) {
            return clipAt(segmentIndex);
        }

        @Override
        public @Nullable Clip baseClip(int segmentIndex) {
            return baseClipAt(segmentIndex);
        }
    };

    /** A warp point reader over this montage on the body's skeleton, made when the skeleton is known and kept. */
    private WarpPointResolver warpPointsFor(@Nullable Skeleton skeleton) {
        if (skeleton == null || montage == null) {
            return WarpPointResolver.NONE;
        }
        if (warpPoints == null || warpPointsSkeleton != skeleton) {
            warpPoints = new SkeletonWarpPoints(montage, segmentClips, skeleton);
            warpPointsSkeleton = skeleton;
        }
        return warpPoints;
    }

    /**
     * Resolves the montage and its first slot's clips, once per (library, reference), not every tick: a resolver that
     * decodes per call would make every tick a re-bind, and a clip the library failed to answer once would be a tick
     * of travel lost. So a montage saved over mid-lunge is finished with the segments the lunge started with.
     */
    private boolean bind(@Nullable MontageAssets assets) {
        if (assets == null || montageRef.isEmpty()) {
            return false;
        }
        if (assets == boundTo && montageRef.equals(boundRef) && montage != null) {
            return true;
        }
        boundTo = assets;
        boundRef = montageRef;
        montage = assets.montage(montageRef);
        clips = null;
        baseClips = null;
        warpPoints = null;
        if (montage == null || montage.slotTrackCount() == 0) {
            montage = null;
            warping.unbind();
            return false;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        Clip[] resolved = new Clip[segments.size()];
        Clip[] bases = new Clip[segments.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = assets.clip(segments.get(i).clipName());
            String baseRef = resolved[i] == null ? "" : resolved[i].additive().baseClipRef();
            bases[i] = baseRef.isEmpty() ? null : assets.clip(baseRef);
        }
        clips = resolved;
        baseClips = bases;
        int section = montage.sectionIndexFromPosition(startPosition);
        // a position inside no section (an empty montage, or one anchored past its end) reads the whole track
        sectionStart = section < 0 ? 0f : montage.sectionStart(section);
        sectionEnd = section < 0 ? montage.length() : montage.sectionEnd(section);
        // where the montage blends itself out: only past a section nothing follows, as MontageInstance's auto
        // blend-out asks (blendingOut)
        blendsOutAtSectionEnd = montage.enableAutoBlendOut()
                && (section < 0
                        || (playRate >= 0f
                                ? montage.nextSectionIndex(section) < 0
                                : previousSection(montage, section) < 0));
        return true;
    }

    /** The section whose link leads into {@code section}, or -1 — what a montage played backwards reads. */
    private static int previousSection(Montage montage, int section) {
        for (int i = 0; i < montage.sectionCount(); i++) {
            if (montage.nextSectionIndex(i) == section) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Whether the montage has started blending itself out by the end of this step. The rule is
     * {@code FLayeredMove_AnimRootMotion_SimDriven}'s (it keeps the travel's own clock), which works it out from the
     * asset rather than the mesh: the position has reached the end less the blend-out time, and only when there is a
     * blend-out ({@code BlendOutTimeSeconds > 0}); an instant one keeps the height to the last tick.
     *
     * <p>The end is the anchored section's, where the montage parks and blends out when nothing is linked from it in
     * the asset; Unreal's reads the whole asset's length, having no sections to stop at. A link a script sets at
     * runtime ({@code Set Next Section}) is not in the asset, so a section it continues from releases the height for
     * its last blend-out's worth; the section after it gets a fresh move.
     *
     * <p>Two departures from Unreal, both so the height goes back on the tick {@code MontageInstance}'s auto blend-out
     * starts the fade: an asset with auto blend-out off never hands it back (Unreal's simulation guesses the flag from
     * the last section's link and stops the mesh itself), and a custom Blend Out Trigger Time is honoured (Unreal's
     * reads the blend time alone).
     */
    private boolean blendingOut(float to) {
        if (!blendsOutAtSectionEnd
                || montage == null
                || Math.abs(playRate) <= 1e-6f
                || montage.blendOut().time() <= 0f) {
            return false;
        }
        float trigger = montage.blendOutTriggerTime() >= 0f
                ? montage.blendOutTriggerTime()
                : montage.blendOut().time();
        float timeToEnd = (playRate > 0f ? sectionEnd - to : to - sectionStart) / Math.abs(playRate);
        return timeToEnd <= Math.max(trigger, 1e-4f);
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.utf(montageRef);
        out.f32(startPosition);
        out.f32(playRate);
        out.f32(modelScale);
        out.f32(fadeFrom);
        out.f32(fadeSeconds);
        warping.write(out);
        out.varInt(turn.ordinal());
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        montageRef = in.utf();
        startPosition = in.f32();
        playRate = in.f32();
        modelScale = in.f32();
        fadeFrom = in.f32();
        fadeSeconds = in.f32();
        warping.read(in);
        int ordinal = in.varInt();
        RootMotionTurn[] turns = RootMotionTurn.values();
        turn = ordinal >= 0 && ordinal < turns.length ? turns[ordinal] : RootMotionTurn.MOVER_SETTING;
    }

    @Override
    public LayeredMove copy() {
        MontageRootMotionMove copy = copyBase(new MontageRootMotionMove());
        copy.montageRef = montageRef;
        copy.startPosition = startPosition;
        copy.playRate = playRate;
        copy.modelScale = modelScale;
        copy.fadeFrom = fadeFrom;
        copy.fadeSeconds = fadeSeconds;
        copy.turn = turn;
        copy.warping.copyFrom(warping);
        return copy;
    }

    @Override
    public String toString() {
        // The section bounds and the fade belong here as much as the anchor: without them a move that exists and
        // carries nothing looks like one that works, and this line may be all a report has to go on.
        return "MontageRootMotionMove[" + montageRef + " from " + startPosition + " x" + playRate
                + ", elapsed " + elapsed + "/" + duration
                + ", section " + sectionStart + ".." + sectionEnd
                + (fadeFrom < 0f ? "" : ", fading from " + fadeFrom + " over " + fadeSeconds)
                + (mixMode == MoveMixMode.OVERRIDE_ALL ? "" : ", " + mixMode)
                + (turn == RootMotionTurn.MOVER_SETTING ? "" : ", turning " + turn)
                + (warping.activeCount() > 0 ? ", warping " + warping.activeCount() : "") + "]";
    }
}
