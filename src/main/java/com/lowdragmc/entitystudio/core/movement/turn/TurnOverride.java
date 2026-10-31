package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInputType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>"For now, this is what turns the body, this fast"</b> — what a Turn Window holds a body to while it is open, and
 * what a line of Java pushes onto a mover for any span it likes ({@code MovementComponent.pushTurnOverride}).
 *
 * <p>Two halves, written as the request is gathered, after every producer ({@link #applyTo}):
 * <ul>
 *   <li><b>where to face</b> — the request's own orientation intent, overwritten: the camera's forward, the push, the
 *       target, or nothing;</li>
 *   <li><b>how</b> — a {@link TurnOverrideIntentBlock} beside it: the rate, in place of the mode's turning rate and
 *       its turn generator, and whether the turn goes on under a montage's root motion.</li>
 * </ul>
 *
 * <p>Nothing about a body's own rules changes, so whatever it did before the override it does again the tick after —
 * withered's "turn to the camera only while a key is held" is its input component's, and comes back by itself.
 *
 * @param mode       what turns it — {@link TurnMode}
 * @param rate       degrees a second; negative turns at once ({@link #INSTANT}), the mover's own convention
 * @param warpTarget the warp target {@link TurnMode#WARP_TARGET} faces, by name; ignored by the other modes
 */
public record TurnOverride(TurnMode mode, float rate, String warpTarget) {

    /** A rate that turns the body all the way in one tick — Unreal's negative rate. */
    public static final float INSTANT = -1f;

    /** Shorter than this, a push or a direction says nothing about which way: held, as Unreal's {@code RotationMagMin}. */
    private static final float AFFIRMATIVE_SQUARED = 1e-3f * 1e-3f;

    public TurnOverride {
        mode = mode == null ? TurnMode.DEFAULT : mode;
        rate = Float.isNaN(rate) ? INSTANT : Math.min(rate, TurnOverrideIntentBlock.MAX_RATE);
        warpTarget = warpTarget == null ? "" : warpTarget;
    }

    public static TurnOverride of(TurnMode mode, float rate) {
        return new TurnOverride(mode, rate, "");
    }

    /** Whether it overrides anything — {@link TurnMode#DEFAULT} is the body's own rules, standing. */
    public boolean overrides() {
        return mode != TurnMode.DEFAULT;
    }

    /** Whether it needs to know where {@link #warpTarget} is — see {@link #applyTo}'s {@code toTarget}. */
    public boolean facesWarpTarget() {
        return mode == TurnMode.WARP_TARGET && !warpTarget.isEmpty();
    }

    /**
     * <b>Writes the override into a request being gathered</b>, over whatever its producers asked for the facing —
     * after all of them, base-relative re-expression included. Nothing for {@link TurnMode#DEFAULT}.
     *
     * <p>⚠️ Writes the character block, minting it if nobody had: call it only on a gather somebody steers
     * ({@link MoveIntentBuilder#touched()}), or a body nobody drives would start sending requests.
     *
     * @param toTarget where the warp target is from the body, in the body's own frame (world space unless its up is
     *                 turned); null when the body has no such target, which holds it where it faces
     * @param baseYaw  how far the movement base is turned about the body's up, when the request is relative to one
     *                 ({@link CharacterIntentBlock#usingMovementBase}) — a camera and a target are in world space
     *                 and the request's facing is then in the base's
     */
    public void applyTo(MoveIntentBuilder out, @Nullable Vector3fc toTarget, float baseYaw, Vector3f scratch) {
        if (!overrides()) {
            return;
        }
        CharacterIntentBlock asked = out.character();
        Vector3f facing = scratch.zero();
        boolean world = false;
        switch (mode) {
            case MOVEMENT -> {
                // both already in the request's own frame, a base's included
                if (asked.moveInputType == MoveInputType.VELOCITY) {
                    facing.set(asked.velocity);
                } else {
                    asked.worldPush(facing);
                }
            }
            case CONTROL_ROTATION -> {
                if (asked.has(MoveFlags.LOOK)) {
                    // ⚠️ the heading alone: at a pitch of ±90 the float cosine is a hair past zero the wrong way, and
                    // the vanishing level part of a full look points backwards — straight down turned the body round
                    Orientation.forward(asked.yaw, 0f, facing);
                    world = true;
                }
            }
            case WARP_TARGET -> {
                if (toTarget != null) {
                    facing.set(toTarget);
                    world = true;
                }
            }
            default -> {
            }
        }
        if (world && asked.usingMovementBase) {
            MovementUtils.rotateYaw(facing, -baseYaw);
        }
        if (facing.lengthSquared() < AFFIRMATIVE_SQUARED) {
            out.orientToNothing();
        } else {
            out.orientTo(facing.x, facing.y, facing.z);
        }
        writeHow(out.block(TurnOverrideIntentBlock.TYPE));
    }

    /** The half the simulation needs: how fast, and whether under a clip — see {@link TurnOverrideIntentBlock}. */
    public void writeHow(TurnOverrideIntentBlock how) {
        boolean locked = mode == TurnMode.LOCKED;
        how.rate = locked ? 0f : rate;
        // a locked body is the clip's to turn; one that follows something keeps following under the clip, as
        // "the camera steers this attack" means
        how.rootMotionTurn = locked ? RootMotionTurn.LOCKED : RootMotionTurn.ALLOWED;
    }
}
