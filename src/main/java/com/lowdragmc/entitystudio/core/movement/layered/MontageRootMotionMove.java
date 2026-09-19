package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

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
 * <p><b>It ends with its montage.</b> Every tick it asks the mesh whether that montage is still
 * there and stops being if it is not — {@link #montageStillThere}, and the reason nothing else has
 * to remember to end it.
 *
 * <p>Two things it does not know, on purpose:
 * <ul>
 *   <li><b>Section links.</b> The position is linear, so it cannot follow one: it reads the section
 *       it was anchored in and <b>stops at that section's edge</b> ({@link #sectionEnd}), and a
 *       chain that continues is given a fresh move at the boundary by
 *       {@code AnimationBlueprintComponent.onMontageSectionChanged}. Unreal's game-thread move has
 *       the same limit; its simulation-driven variant is the fix, and doc 24 §4.4 lists it as the
 *       second step.</li>
 *   <li><b>Blend weight.</b> The travel is not scaled by the montage's weight during its blend
 *       out, as the game-thread move in Unreal does not scale it either.</li>
 * </ul>
 *
 * <p>{@link MoveMixMode#OVERRIDE_EXCEPT_VERTICAL_VELOCITY}, which is the mode Unreal downgrades
 * <i>to</i> when a movement mode needs to own gravity — see the constructor for why it is our
 * starting point rather than our exception.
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
 * <p>Now the clip owns the turning <b>when the clip has any</b>: {@code generateMove} reads the
 * yaw {@link MontageRootMotion#accumulate} has always computed, and says so only when the montage
 * actually carries a heading. It does not yet — {@code RootMotionTrack} explains that the importer
 * passes null until a swing-twist decomposition lands (doc 05) — so today the mode keeps turning
 * the body, and the day that curve appears this move takes over with no change here.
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

    public MontageRootMotionMove() {
        // ⚠️ Except the vertical. The importer leaves an animation's vertical motion in the pose
        // and lifts only the horizontal travel, so this move's dy is always zero — overriding with
        // it would delete the mode's gravity and give nothing back, and a character who rolls off
        // a ledge would float until the montage ended.
        //
        // ⭐ This IS Unreal's arrangement, arrived at from the other side. Unreal defaults its
        // FLayeredMove_AnimRootMotion to OverrideAll — its root motion carries the vertical — and
        // downgrades to exactly this mode at runtime when a mode needs to own gravity
        // (MovementModeStateMachine.cpp:326-332, gated on Mover_SkipVerticalAnimRootMotion). Our
        // root motion never carries the vertical, so the downgraded form is the only one that was
        // ever right for us; the constant is the conclusion, not a shortcut past the question.
        //
        // ⚠️⚠️ And in that downgraded mode Unreal still takes the ANGULAR velocity from the
        // animation — the mixer assigns the whole proposal and then repairs only the linear
        // vertical component. So "the clip owns the turning" is part of this choice, and for a
        // long time we took the mix mode without taking that: generateMove computed the animation's
        // yaw and discarded it, leaving an override that erased the mode's turn and proposed
        // nothing in its place.
        mixMode = MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY;
        finish.stop();
    }

    /**
     * The move for a montage that has just started playing, or that has just been re-anchored at a
     * new section.
     *
     * <p>Its duration is how long the montage has left at this rate — the backstop behind
     * {@link #montageStillThere}, for a body whose mesh cannot be asked at all. ⚠️ Deliberately the
     * <b>asset's</b> end and not the anchored section's: the move has to stay alive across a section
     * boundary, because it is what overrides the walking mode's velocity and a tick without it is a
     * tick in which the movement keys drive the body through an attack. What is clamped to the
     * section is what the move <i>reads</i> — see {@link #sectionEnd}.
     *
     * @param montage the asset, asked for its length and for the section {@code startPosition}
     *                falls in
     */
    public static MontageRootMotionMove of(String montageRef, float startPosition, float playRate,
                                           Montage montage, float modelScale) {
        MontageRootMotionMove move = new MontageRootMotionMove();
        move.montageRef = montageRef;
        move.startPosition = startPosition;
        move.playRate = playRate;
        move.modelScale = modelScale;
        if (playRate > 0f) {
            move.duration = Math.max(0f, (montage.length() - startPosition) / playRate);
        } else if (playRate < 0f) {
            move.duration = Math.max(0f, startPosition / -playRate);
        } else {
            move.duration = -1f;   // parked: until the montage is stopped
        }
        return move;
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                MoveSettings settings, ProposedMove out) {
        float dt = input.dt;
        if (dt <= 0f || !bind(env.assets)) {
            return false;
        }
        if (!montageStillThere(env)) {
            duration = 0f;   // finished as of this tick; the group drops it on the next one
            return false;
        }
        float from = clampToSection(startPosition + elapsed * playRate);
        float to = clampToSection(from + dt * playRate);
        travel[0] = travel[1] = travel[2] = travel[3] = 0f;
        if (!MontageRootMotion.accumulate(montage, segmentClips, from, to, travel, scratch)) {
            return false;
        }
        // model space → the world: the model's half turn, then the body's facing (the same two
        // turns the renderer applies to the mesh — PrefabInstance.toHostSpace and the body yaw)
        out.velocity.set(travel[0], travel[1], travel[2])
                .mul(modelScale)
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
        // ⚠️⚠️⚠️ ONLY when the animation actually carries a heading. Unreal has no such condition
        // because its root motion always does; ours does not yet — RootMotionTrack's own note says
        // the importer passes null for the yaw curve until the swing-twist decomposition about the
        // model's up axis lands (doc 05). Claiming an opinion we do not have is precisely the bug
        // this is fixing, one layer down: an override proposing a zero turn erases the mode's.
        //
        // ⭐ So this reads "the clip owns the turning WHEN the clip has any", and the day the
        // importer produces the curve it starts owning it with no change here.
        if (hasRootRotation) {
            out.angularYaw = (float) -Math.toDegrees(travel[3]) / dt;
            out.hasAngularVelocity = true;
        }
        return true;
    }

    /**
     * <b>Whether the montage this travel belongs to is still on the body's mesh</b> — Unreal's
     * {@code FLayeredMove_AnimRootMotion::GenerateMove} opens with the same question and ends itself
     * when the answer is no ({@code AnimRootMotionLayeredMove.cpp:42-64}). Named for what it asks
     * rather than for Unreal's line, because the second bullet below is a deliberate difference and
     * a method called {@code ...StillPlaying} would be the wrong promise.
     *
     * <p><b>It is what makes this move the montage's dependant rather than something a message has to
     * come and switch off.</b> Every other way of ending it is somebody telling it to: the player's
     * end event, the owner's cancel request, the next montage replacing it. Each of those has to
     * arrive, and has to arrive at the right copy of the entity at the right tick — and when one did
     * not, a body went on being carried by travel that nothing was animating any more.
     *
     * <p>Three deliberate differences from Unreal's line, all forced by where our move comes from:
     * <ul>
     *   <li><b>A montage that has not started here yet keeps its travel.</b> Unreal queues the move
     *       in the same call that played the montage, and only if it started, so "not playing" there
     *       can only mean "it has ended". Ours is queued from the owner's request, which reaches a
     *       server as a different message from the montage's own — so the travel legitimately exists
     *       for a tick before the montage does. Hence {@link #sawMontagePlaying}: only a montage that
     *       was seen playing can be seen to have gone.</li>
     *   <li><b>{@link MontagePlayer#hasInstanceOf} and not {@code Montage_IsPlaying}</b>, so a
     *       montage that is blending out still carries the body. ⚠️⚠️⚠️ Measured: asking Unreal's
     *       question made this the <i>first</i> thing to end the travel rather than the last, and the
     *       two ends do not reach a blend-out on the same tick — a client advances its montages on
     *       the frame and a server on the tick — so every attack ended its lunge a fraction of a tick
     *       apart on the two machines and the server corrected the owner for it, on a connection with
     *       nothing wrong with it. This is the backstop behind an exit that is delivered on the tick
     *       the owner named; a backstop that fires first is not one.</li>
     *   <li><b>No player to ask means no opinion</b>, where Unreal ends the move. A Mover component
     *       with no skeletal mesh cannot be running montage root motion at all; ours can be asked to
     *       carry travel against a library alone.</li>
     * </ul>
     *
     * <p>⚠️ Not asked while resimulating — see {@link MoveEnv#resimulating}.
     */
    private boolean montageStillThere(MoveEnv env) {
        if (env.resimulating || env.montages == null) {
            return true;
        }
        if (env.montages.hasInstanceOf(montage)) {
            sawMontagePlaying = true;
            return true;
        }
        return !sawMontagePlaying;
    }

    /**
     * Whether this copy of the move has ever seen its montage on the mesh — see
     * {@link #montageStillThere}.
     *
     * <p>Transient, and deliberately not carried by {@link #copy()} or the wire: it is an
     * observation this machine made, not part of the state that rolls back, and the one thing a
     * fresh copy losing it can cost is a tick before the move may end itself — which is the safe
     * direction, and the direction a replay takes anyway.
     */
    private transient boolean sawMontagePlaying;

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
     * body through an attack — which {@code WitheredScenario} asserts against by counting moves.
     * Between a boundary and the re-anchor that follows it this contributes zero travel, which is a
     * tick of standing still rather than a tick of walking.
     *
     * <p>Derived rather than replicated: both are a pure function of {@link #startPosition} and the
     * asset, which is what the wire already carries.
     */
    /** Whether this montage's clips carry a heading at all — see generateMove. */
    private transient boolean hasRootRotation;

    private transient float sectionStart;
    private transient float sectionEnd = Float.MAX_VALUE;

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
        if (montage == null || montage.slotTrackCount() == 0) {
            montage = null;
            return false;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        Clip[] resolved = new Clip[segments.size()];
        for (int i = 0; i < resolved.length; i++) {
            resolved[i] = assets.clip(segments.get(i).clipName());
        }
        clips = resolved;
        // Whether any clip in this montage carries a heading — see generateMove. Computed at bind
        // rather than per tick: it is a fact about the assets, and bind is where they are resolved.
        hasRootRotation = false;
        for (Clip clip : resolved) {
            if (clip != null && clip.rootMotion() != null && clip.rootMotion().rotation() != null) {
                hasRootRotation = true;
                break;
            }
        }
        int section = montage.sectionIndexFromPosition(startPosition);
        // a position inside no section at all — an empty montage, or one anchored past its end —
        // reads the whole track, which is what every move did before sections were consulted
        sectionStart = section < 0 ? 0f : montage.sectionStart(section);
        sectionEnd = section < 0 ? montage.length() : montage.sectionEnd(section);
        return true;
    }

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.utf(montageRef);
        out.f32(startPosition);
        out.f32(playRate);
        out.f32(modelScale);
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        montageRef = in.utf();
        startPosition = in.f32();
        playRate = in.f32();
        modelScale = in.f32();
    }

    @Override
    public LayeredMove copy() {
        MontageRootMotionMove copy = copyBase(new MontageRootMotionMove());
        copy.montageRef = montageRef;
        copy.startPosition = startPosition;
        copy.playRate = playRate;
        copy.modelScale = modelScale;
        return copy;
    }

    @Override
    public String toString() {
        return "MontageRootMotionMove[" + montageRef + " from " + startPosition + " x" + playRate
                + ", elapsed " + elapsed + "/" + duration + "]";
    }
}
