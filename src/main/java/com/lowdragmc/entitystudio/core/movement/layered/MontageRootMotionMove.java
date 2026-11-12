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
 * A montage's root motion as a layered move — Unreal Mover 2.0's {@code FLayeredMove_AnimRootMotion}
 * ({@code AnimRootMotionLayeredMove.cpp:36-115}), the game-thread variant (doc 24 §4.4).
 *
 * <p><b>It is a pure function of the asset, a start position and elapsed time</b>, which is the
 * whole point of it being a move rather than the montage writing the body's position: it lives in
 * {@code MoveState.layered}, so it is snapshotted, replicated to simulated proxies, restored by a
 * correction and re-run by a replay, exactly like a knockback. What it reads is
 * {@code start + elapsed·rate} to {@code start + (elapsed + dt)·rate} of the montage's first slot
 * track, through {@link MontageRootMotion#accumulate} — the same extraction the player uses, so a
 * body carried by this and a mesh posed by the graph travel the same distance.
 *
 * <h2>⭐⭐⭐ The simulation owns the travel's clock, not the mesh</h2>
 *
 * <p>Everything that decides how far it carries a body and when it stops is in its own replicated
 * state: {@link #startPosition}, {@link #playRate}, {@link #elapsed}, {@link #duration}. Nothing is
 * read off the mesh. Unreal's synchronous move reads its time off the simulation the same way
 * ({@code BaseSimTimeMs - StartSimTimeMs}, {@code AnimRootMotionLayeredMove.cpp:83}).
 *
 * <p>⚠️⚠️ <b>The travel's clock, not the montage's.</b> The montage still plays on its own clock —
 * the frame on a client, the tick on a server — exactly as it does in Unreal on a synchronous
 * backend, which is what this project's mover is. Only Mover's <b>async</b> backend makes the
 * simulation the master of the montage itself: the proxy picks
 * {@code FLayeredMove_AnimRootMotion_SimDriven} only when {@code IsBackendAsync()}
 * ({@code PlayMoverMontageCallbackProxy.cpp:81-83}), which is false but for ChaosMover on async
 * physics ({@code MoverBackendLiaison.h:33}, {@code ChaosMoverBackend.cpp:491}), and only there does
 * the game thread drive the montage to the simulation's position ({@code MoverComponent.cpp:3075-3180}).
 * So a server's montage may run a tick or two ahead of the body a client's moves carry — Unreal's
 * synchronous path has the same two clocks (doc 24 §4.4).
 *
 * <p>⚠️⚠️⚠️ <b>It used to ask the mesh, and that was the bug.</b> Every tick it checked whether its
 * montage was still on the body's {@code MontagePlayer} and ended itself when it was not. That
 * question has three different answers on three copies of the same entity:
 * <ul>
 *   <li>a <b>client</b> advances its montages on the frame and a <b>server</b> on the tick, so the
 *       instance disappears a fraction of a tick apart on the two machines;</li>
 *   <li>a <b>replay</b> restores the mover to tick N but the mesh is still where the present left
 *       it, so a re-run tick got an answer the original never saw — {@code env.resimulating} papered
 *       over that by answering "still there", which made the replay produce travel the first run
 *       had not;</li>
 *   <li>and the observation itself was {@code transient}: a snapshot restored it as "never seen".</li>
 * </ul>
 * Whichever fired, one end ran <b>one more tick of root motion than the other</b> and the server
 * corrected the owner for it. Measured on master at exactly that: two rolls, two corrections, each
 * 0.243 of a block — one tick of travel — horizontal, at the instant the travel ended. Reported as
 * <i>"按住 D 向右走，按一下 V 翻滚，翻滚完会闪回一段距离"</i>.
 *
 * <p>So the mesh no longer ends it. What does, in the order it happens:
 * <ol>
 *   <li>the montage's own end, carried as a {@link com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock}
 *       {@code CANCEL} <b>stamped with the tick it happened on</b>, so both ends and every replay
 *       drop the move on the same tick — {@code MovementComponent.applyMontageRequest};</li>
 *   <li>for a body whose montage and mover run on the same machine (an authority's NPC), the
 *       component's own {@code cancelLayeredMove} on the tick its montage ended, which is the same
 *       tick on the only copy that simulates;</li>
 *   <li>and behind both, {@link #duration} — the asset's remaining length, below.</li>
 * </ol>
 *
 * <h2>Motion warping happens here</h2>
 *
 * <p>Between the extraction and the turn into the world, this tick's travel goes through the
 * montage's warp windows ({@link MotionWarping}, doc 34): a window the playhead is inside scales
 * and shears it so that the window ends on a named {@code WarpTarget} the body carries, and turns
 * the body toward it. That is where Unreal hooks it too — {@code ProcessRootMotionPreConvertToWorld}
 * on the character's movement, and the same lines in Mover's simulation-driven move
 * ({@code AnimRootMotionLayeredMove.cpp:232-313}). The warping's own state (which windows are open,
 * where the body was when each opened) is part of this move and travels with it, for the reason
 * everything else here does.
 *
 * <p>A rotation warp's turn is still <b>root motion</b>: on a body allowed to be turned during root
 * motion the mode's turn composes with it, as Unreal applies {@code PhysicsRotation} and then the
 * warped root motion rotation on top ({@code CharacterMovementComponent.cpp:3043-3055}). The warp
 * still arrives, because it aims from the body's facing afresh every tick
 * ({@code WarpModifier.warpRotation}, Unreal's {@code GetCurrentRotation()}).
 *
 * <p>Two things it does not know, on purpose:
 * <ul>
 *   <li><b>Section links.</b> The position is linear, so it cannot follow one: it reads the section
 *       it was anchored in and <b>stops at that section's edge</b> ({@link #sectionEnd}), and a
 *       chain that continues is given a fresh move at the boundary by
 *       {@code AnimationBlueprintComponent.onMontageSectionChanged}. Unreal's moves have the same
 *       limit, the simulation-driven one included: it is linear over the whole asset and only
 *       guesses its blend-out from whether the last section links anywhere
 *       ({@code PlayMoverMontageCallbackProxy.cpp:89-92}).</li>
 * </ul>
 *
 * <p><b>Blend weight it does know about</b>, and on its own clock rather than the mesh's: a montage
 * that is cut fades its travel out over the blend the cut asked for, instead of stopping dead under
 * the animation or carrying on at full strength underneath it — see {@link #fadeFrom}, where both
 * of those are written down as things that shipped and were reported. <b>The turn fades with it</b>,
 * for the same reason and on the same curve.
 *
 * <p>{@link MoveMixMode#OVERRIDE_ALL}, Unreal's, handing the height back to the mode once the
 * montage blends itself out ({@link #blendingOut}); see the constructor.
 *
 * <h2>⚠️⚠️⚠️ Who owns the turning, and the bug that came of answering it twice</h2>
 *
 * <p>In Unreal the clip owns it: the move extracts an angular velocity from the root rotation and
 * the mixer hands it straight through. This class used to say the opposite — "doc 19 §6.7 settled
 * that a body keeps its mode's turning ... the importer produces no yaw curves today, so nothing
 * is lost yet" — and that sentence was wrong in a way that cost a real bug.
 *
 * <p>Nothing was lost only for as long as the mixer also ignored angular velocity. The moment the
 * mixer was corrected to Unreal's rule (every override carries its turn), this move was an
 * override proposing <b>zero</b> turn — so it erased the mode's, the body stopped turning toward
 * the direction being held for the length of every roll, and the facing snapped when the roll
 * ended. Half of Unreal's arrangement with half of ours.
 *
 * <p>Now the clip owns the turning, <b>whether or not the clip turns</b>: {@code generateMove}
 * reads the yaw {@link MontageRootMotion#accumulate} has always computed and proposes it every
 * tick, and the mixer takes an override's angular velocity whole. A montage whose animation stands
 * still therefore proposes <b>no turn</b>, and the body stops turning for as long as it plays.
 *
 * <p>⭐⭐⭐ <b>That is the feature, not a side effect.</b> "The camera cannot steer my character in
 * the middle of an attack" is what a root motion montage does, in Unreal as here. A clip that turns
 * carries a yaw curve — {@code GltfImporter.extractHeading} — so a spin attack spins the body; a
 * clip that does not proposes exactly zero, which holds the facing still. Both come out of the same
 * line, which is why neither needed a switch.
 *
 * <p>The one switch there is goes the other way: {@code CharacterMovementSettings.allowTurnDuringRootMotion}
 * (Unreal's {@code bAllowPhysicsRotationDuringAnimRootMotion}, off by default) lets the mode's own
 * turning <i>compose</i> with the clip's instead of being replaced by it.
 *
 * <p>{@link FinishVelocity#stop()}: a lunge ends where it lands, it does not slide on at the speed
 * of its last frame.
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
     * Model units to blocks — the prefab's own scale on this host, {@code PrefabInstance.hostScale()}.
     *
     * <p>⚠️ A clip's root motion is in the <b>mesh's</b> units, whatever the artist exported in: a
     * Khronos fox is a hundred units tall. The renderer scales the whole prefab by this when it
     * draws it, and the graph's own root motion is written in prefab-local space and so is scaled
     * with it. This move writes a <b>world</b> velocity, so it has to do the conversion itself, or
     * a fox's lunge would carry the body a hundred and forty times too far.
     *
     * <p>Captured when the move is made rather than read per tick: the height a scale is derived
     * from changes when an entity crouches, and a move whose distance depended on that would not
     * survive a replay.
     */
    public float modelScale = 1f;

    /**
     * ⭐⭐⭐ <b>The fade a cut started</b>: {@link #elapsed} at the cut, and how long it lasts.
     * {@code fadeFrom < 0} means nothing has cut this move.
     *
     * <p>A cut montage does not stop carrying the body; it carries less of it every tick until the
     * animation has gone. That is Unreal's arrangement — {@code HasAnimRootMotion()} stays true for
     * as long as a blending-out montage has weight, so {@code PhysWalking} goes on skipping
     * {@code CalcVelocity} and the attack keeps owning the body, while the contribution itself is
     * scaled by that weight and so fades out with the picture.
     *
     * <p>⚠️⚠️⚠️ Both ways of getting this wrong were shipped and both were reported. Carrying the
     * travel at <b>full strength</b> through the blend played the tail of a dodge — which steps
     * backwards — into a body whose player had already started walking: "翻滚完会往回闪现一小段".
     * <b>Ending</b> it at the cut instead broke the other half: the walking keys took the body while
     * the attack was still on screen, and the transition became a jump — "闪身取消后的动画直接跳到
     * 走路,没有插值".
     *
     * <p>⚠️ Replicated, and read from here rather than from the mesh's blend weight. The weight is
     * the montage player's, advanced on the frame on a client and on the tick on a server; deriving
     * the body's motion from it would put the two ends a fraction of a tick apart again, which is
     * the fault this whole class was rewritten to remove.
     */
    public float fadeFrom = -1f;

    public float fadeSeconds;

    /**
     * Whether the mode may go on turning the body under this play — the play's own answer, see
     * {@link RootMotionTurn}. Its {@link #mixMode} came from the play too ({@link RootMotionMix}).
     */
    public RootMotionTurn turn = RootMotionTurn.MOVER_SETTING;

    // the asset, re-resolved whenever the reference or the library changes; never on the wire
    @Nullable
    private transient Montage montage;

    @Nullable
    private transient Clip[] clips;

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
        // Unreal's FLayeredMove_AnimRootMotion (AnimRootMotionLayeredMove.cpp:37): the travel is the
        // whole translation, height included, and a mode that owns its height has it handed back
        // by the state machine (MovementModeStateMachine.cpp:324-330, Mover.SkipVerticalAnimRootMotion
        // — falling's). Walking takes it and puts the body back on its floor; flying keeps it.
        //
        // ⚠️ With everything OverrideAll brings: it blocks every additive move while it is not
        // downgraded (MovementMixer.cpp), so a knockback does not land on a body mid-attack on the
        // ground, as in Unreal. And the angular velocity is the clip's, downgraded or not — the
        // mixer takes the whole proposal and repairs only the vertical.
        mixMode = MoveMixMode.OVERRIDE_ALL;
        finish.stop();
    }

    /**
     * The move for a montage that has just started playing, or that has just been re-anchored at a
     * new section.
     *
     * <p>Its duration is how long the montage has left at this rate — the backstop behind the two
     * exits above, for a body whose exit never arrives. ⚠️ Deliberately the
     * <b>asset's</b> end and not the anchored section's: the move has to stay alive across a section
     * boundary, because it is what overrides the walking mode's velocity and a tick without it is a
     * tick in which the movement keys drive the body through an attack. What is clamped to the
     * section is what the move <i>reads</i> — see {@link #sectionEnd}.
     *
     * @param montage the asset, asked for its length and for the section {@code startPosition}
     *                falls in
     */
    public static MontageRootMotionMove of(
            String montageRef, float startPosition, float playRate, Montage montage, float modelScale) {
        return of(montageRef, startPosition, playRate, montage, modelScale, RootMotionMix.DEFAULT);
    }

    /**
     * The same, for a play that said how its travel mixes in — Unreal's
     * {@code AnimRootMotionMove->MixMode = MixMode} ({@code PlayMoverMontageCallbackProxy.cpp:111}),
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
     * {@link MoverTags#ANIM_ROOT_MOTION_MONTAGE} whatever else it was given — Unreal's montage move
     * ({@code AnimRootMotionLayeredMove.cpp:126-132}); asked loosely, {@link MoverTags#ANIM_ROOT_MOTION}
     * finds it too.
     */
    @Override
    protected GameplayTagContainer kindGameplayTags() {
        return KIND_TAGS;
    }

    /**
     * The montage is over — naturally, or because something cut it short. Every warp window still
     * open ends, which is the only way {@code On Warp End} can be honoured for an interrupted
     * montage: the animation layer cancels this whole move and nothing would otherwise close them.
     *
     * <p>⚠️ Runs <b>inside the solve</b> (the group's flush), so the windows' events are queued, not
     * raised — {@code WarpEvents} drains them after the tick.
     */
    @Override
    public void onEnd(Context context) {
        warping.reset();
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
        // ⚠️ Every tick, from the env, rather than once when the move was made: this move is created
        // inside the solve that follows the sampling, so anything that installed a listener by
        // walking the mover's moves would be a tick late — and a window opening on the montage's
        // first tick would raise its begin into nothing. A rollback's copy() does not carry it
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

        // the root's heading → the world: the model's half turn, then the body's facing (the same two
        // turns the renderer applies to the mesh — PrefabInstance.toHostSpace and the body yaw).
        // ⚠️ The travel is in the heading the clip has turned the body to so far, not in the clip's
        // own space (MontageRootMotion.accumulate) — turned by this facing, a lunge through the
        // clip's own spin used to come out an arc: hf_man's finisher, a turn and a quarter, went
        // backwards instead of 1.7 blocks forward and never reached what it was swung at
        // (Unreal: the extraction is relative, AnimSequence.cpp:1653, and ConvertLocalRootMotionToWorld
        // turns it by the actor's current facing, AnimRootMotionLayeredMove.cpp:90-102).
        out.velocity
                .set(travel[0], travel[1], travel[2])
                .mul(modelScale * fadeWeight(dt))
                .rotateY((float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN - state.yaw))
                .div(dt);
        // ⭐⭐⭐ And the TURN the animation contains — Unreal's
        // FLayeredMove_AnimRootMotion::GenerateMove does exactly this
        // (AnimRootMotionLayeredMove.cpp:110-112: the root rotation's shortest arc, over the step).
        //
        // ⚠️⚠️⚠️ This was computed and thrown away. MontageRootMotion.accumulate has always
        // answered [dx, dy, dz, dyaw] and only the first three were read, so a clip that turns the
        // body turned nothing — and, worse, the move still MIXED as an override, so the mode's own
        // turn was replaced by a zero this move never meant to propose. That is what "roll, then
        // the body snaps back" was: the mode kept steering toward the held direction, the override
        // kept erasing it, and the facing had to catch up all at once when the roll ended.
        //
        // Negated for the same reason the velocity's rotation is: the model faces the other way
        // (MODEL_HALF_TURN), so a turn to the model's left is a turn to the world's right.
        //
        // ⚠️⚠️⚠️ ALWAYS, including when the clip does not turn at all — and the zero that produces
        // is the point, not a gap. Unreal has no condition here either: its extraction returns a
        // whole transform, so a montage whose animation stands still proposes no turn, and because
        // the mixer takes an override's angular velocity whole
        // (MovementMixer.cpp:80-92 — "OutCumulativeMove = MoveStep"), the body STOPS TURNING for as
        // long as that montage plays. That is how "the camera cannot steer my character mid-attack"
        // is expressed there: it is the default, and a montage the player may steer is the one that
        // has to say so.
        //
        // ⭐ So the rule is "the clip owns the turning", full stop — whether the clip turns or not.
        // A clip with a heading (GltfImporter.extractHeading) spins the body by whatever it was
        // animated to spin by; one without proposes zero, which holds the facing. Same line.
        //
        // ⚠️⚠️ This was once gated on the clip having a heading, and the gate was a workaround:
        // the mixer had just been corrected to Unreal's rule while this move still produced no
        // angular velocity, so it overrode the mode's turn with a zero it never meant, and hf_man's
        // roll ended with the facing catching up all at once. The half that was missing is the one
        // above — proposing the clip's turn deliberately — and with it there the gate only stopped
        // the feature from working.
        //
        // ⚠️ Scaled by the same fade as the velocity. A cut montage that went on turning the body
        // at full strength while its picture blended out would hand the walk a facing the player
        // never asked for — the rotational twin of the "carried at full strength through the blend"
        // bug {@link #fadeFrom} records, and there is no reason the two halves of one transform
        // would want different weights.
        //
        // The clip's turn is yawDeltaDeg — the same -toDegrees(dyaw), rewritten by a rotation warp.
        out.angularYaw = yawDeltaDeg * fadeWeight(dt) / dt;
        out.hasAngularVelocity = true;
        // ⭐ And that this turn is an ANIMATION's, which is the one thing
        // allowTurnDuringRootMotion needs in order to be about root motion rather than
        // about every override — Unreal asks the same question as HasAnimRootMotion(). This move is
        // the only thing that sets it. ⚠️ A warped turn included: Unreal warps the root motion
        // transform before the character applies it, so the warped rotation is still the one
        // CharacterMovementComponent.cpp:3048-3055 puts on top of an allowed PhysicsRotation.
        out.angularIsRootMotion = true;
        out.rootMotionTurn = turn;

        // The mix mode, as Unreal's GenerateMove writes it into the proposal
        // (AnimRootMotionLayeredMove.cpp:325) — and once the montage is blending itself out, the
        // height goes back to the mode, so gravity and the floor have the tail (:409-412). Only
        // that blend-out: a cut's fade leaves the height with the move, as a cut never reaches
        // Unreal's simulation at all. Its DurationMs backstop (:386-407) is not mirrored — it
        // only fires on its own where auto blend-out is off, and there ours keeps the height, see
        // blendingOut.
        // ⚠️ Whatever the play's own mix mode ({@link RootMotionMix}): Unreal's sets it unconditionally
        // there, an additive play's included. Gated on OVERRIDE_ALL this was the same thing only while
        // that was the one mode a play could have.
        out.mixMode = blendingOut(to) ? MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY : mixMode;
        return true;
    }

    /**
     * The bounds of the section this move was anchored in, resolved with the asset — the range of
     * the track it is allowed to read.
     *
     * <p>⚠️⚠️⚠️ <b>Without them the move reads a clip the mesh is not playing.</b> The position here
     * is linear and a montage's is not: one that reaches the end of a section with nothing linked
     * from it <b>parks</b> there and blends out, while this walked on into the next segment and
     * carried the body by whatever that clip opens with. Measured on the withered example's heavy —
     * four attacks laid end to end as four sections — where the segment after {@code attacka2} opens
     * by hopping <b>backwards</b> 1.4 model units: so every one of those attacks ended with the body
     * stepping back, out of an animation that contains no such step. Reported as <i>"attacka2 放完后
     * 会往后退一步，为啥啊？动画里面似乎没有这个东西"</i>.
     *
     * <p>⭐ Nothing is lost by clamping, because <b>a section change re-anchors this move</b> — see
     * {@code AnimationBlueprintComponent.onMontageSectionChanged}, which exists for the mirror image
     * of the same fault ("a dodge started at its backward section carried the body forward and then,
     * a second and a half later, back"). A chain that continues gets a fresh move covering the
     * section it continued into; a chain that stops gets no more travel, which is what its mesh is
     * doing too.
     *
     * <p>⚠️ Clamped rather than ended, so the move is still <i>there</i>: it is what overrides the
     * walking mode's velocity, and a tick without it is a tick in which the movement keys drive the
     * body through an attack — which {@code MontageRootMotionMoveTest} asserts against.
     * Between a boundary and the re-anchor that follows it this contributes zero travel, which is a
     * tick of standing still rather than a tick of walking.
     *
     * <p>Derived rather than replicated: both are a pure function of {@link #startPosition} and the
     * asset, which is what the wire already carries.
     */
    private transient float sectionStart;

    private transient float sectionEnd = Float.MAX_VALUE;
    /** The anchored section is where the montage ends — see {@link #blendingOut}. Derived, like the bounds. */
    private transient boolean blendsOutAtSectionEnd;

    /**
     * How much of this move's travel still reaches the body — the montage's blend weight, derived
     * from {@link #fadeFrom} rather than read off the mesh. 1 until something cuts it.
     *
     * <p>Linear, as {@code MontageBlend}'s own default is, and taken at the middle of the slice —
     * see the note in the body.
     */
    private float fadeWeight(float dt) {
        if (fadeFrom < 0f) {
            return 1f;
        }
        if (fadeSeconds <= 1e-5f) {
            return 0f;
        }
        // ⚠️ Sampled at the MIDDLE of the slice, not at its start. The travel this scales is the
        // integral over the slice, and a weight taken at the leading edge over-delivers it by half
        // a tick's worth every tick: measured, a linear fade handed the body 1.52 blocks of a clip
        // where the exact answer is 1.0. Midpoint sampling is the integral of a linear ramp.
        float gone = (elapsed + dt * 0.5f - fadeFrom) / fadeSeconds;
        return gone <= 0f ? 1f : gone >= 1f ? 0f : 1f - gone;
    }

    /**
     * <b>Something cut the montage</b>: fade the travel out over {@code seconds} and end there.
     *
     * <p>⚠️ The duration is shortened as well as the fade started, so the move still leaves through
     * the group's one door — {@code LayeredMoveGroup.flush} — and still hands over the
     * {@link FinishVelocity} its constructor asked for. A move that faded to nothing and stayed
     * would go on overriding the mode's velocity with zero.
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

    /** Bound once: a method reference made per tick per moving entity is an allocation per tick. */
    private final MontageRootMotion.SegmentClips segmentClips = this::clipAt;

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
     * Resolves the montage and its first slot's clips, once per (library, reference). ⚠️ Not
     * re-asked every tick: a resolver that decodes per call would make every tick a re-bind, and a
     * clip the library happened not to answer on one of them would be a tick of travel lost — so
     * a montage saved over mid-lunge is finished with the segments the lunge started with, which
     * is a second of the old asset at most.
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
        warpPoints = null;
        if (montage == null || montage.slotTrackCount() == 0) {
            montage = null;
            warping.unbind();
            return false;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        Clip[] resolved = new Clip[segments.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = assets.clip(segments.get(i).clipName());
        }
        clips = resolved;
        int section = montage.sectionIndexFromPosition(startPosition);
        // a position inside no section at all — an empty montage, or one anchored past its end —
        // reads the whole track, which is what every move did before sections were consulted
        sectionStart = section < 0 ? 0f : montage.sectionStart(section);
        sectionEnd = section < 0 ? montage.length() : montage.sectionEnd(section);
        // where the montage blends itself out: only past a section nothing follows, as
        // MontageInstance's auto blend-out asks — see blendingOut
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
     * <b>Whether the montage has started blending itself out</b> by the end of this step — Unreal's
     * {@code FLayeredMove_AnimRootMotion_SimDriven} (whose rule this borrows: it keeps the travel's
     * own clock), which works it out from the asset rather than asking the mesh: the position has
     * reached the end less the blend-out time, and only when there is a blend-out to have
     * ({@code BlendOutTimeSeconds > 0}, {@code AnimRootMotionLayeredMove.cpp:346-384}) — an instant
     * one keeps the height to the last tick.
     *
     * <p>The end is the anchored section's, where the montage parks and blends out, when nothing is
     * linked from it in the asset. Unreal's reads the whole asset's length, having no sections to
     * stop at. ⚠️ A link a script sets at runtime ({@code Set Next Section}) is not in the asset, so
     * a section it continues from releases the height for its last blend-out's worth; the section
     * after it gets a fresh move.
     *
     * <p>⚠️ Two departures, both so the height goes back on the tick {@code MontageInstance}'s auto
     * blend-out starts the fade: an asset with auto blend-out off never hands it back (Unreal's
     * simulation guesses the flag from the last section's link and stops the mesh itself), and a
     * custom Blend Out Trigger Time is honoured (Unreal's simulation reads the blend time alone).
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
        // last, so a move saved before it had one reads as the mover's setting (the layered moves
        // are saved with the body — MoveState's "layered")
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
        int ordinal = in.remaining() > 0 ? in.varInt() : 0;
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
        // ⚠️ The section bounds and the fade belong here as much as the anchor does. A move that
        // exists and carries nothing looks identical without them — and that is exactly the report
        // "montage 只有动画但原地不动", where the only thing to go on was this line.
        return "MontageRootMotionMove[" + montageRef + " from " + startPosition + " x" + playRate
                + ", elapsed " + elapsed + "/" + duration
                + ", section " + sectionStart + ".." + sectionEnd
                + (fadeFrom < 0f ? "" : ", fading from " + fadeFrom + " over " + fadeSeconds)
                + (mixMode == MoveMixMode.OVERRIDE_ALL ? "" : ", " + mixMode)
                + (turn == RootMotionTurn.MOVER_SETTING ? "" : ", turning " + turn)
                + (warping.activeCount() > 0 ? ", warping " + warping.activeCount() : "") + "]";
    }
}
