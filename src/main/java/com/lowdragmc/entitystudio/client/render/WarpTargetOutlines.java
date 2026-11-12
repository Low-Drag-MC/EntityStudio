package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.WarpMath;
import com.lowdragmc.entitystudio.core.warp.WarpModifier;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Warp targets drawn in the world, under F3+B</b> — Unreal's {@code a.MotionWarping.Debug.Target}
 * ({@code MotionWarpingComponent.cpp:605-640}): a marker at a warp target <b>while a window is warping
 * toward it</b>, a tick for its facing, and a line from the body to where that window is bending the
 * travel.
 *
 * <p>⚠️ Only then, as there: Unreal gathers the active warp modifiers and skips every target none of
 * them names ("Skip inactive warp targets"). A target a script set and never took away — the sword
 * example's, which follows whatever it was aimed at until the next swing or until it gets too far —
 * is not drawn between swings. It used to be, and stayed on the target until somebody walked away.
 *
 * <p>On the same switch as the colliders and for the same reason ({@link ColliderOutlines}):
 * "why did the lunge go there" is a question about a shape in the world. A paused target is
 * drawn faded, as a collider out of the world is.
 */
public final class WarpTargetOutlines {

    private WarpTargetOutlines() {}

    private static final int TARGET = 0xFF3CC8FF;
    private static final int PAUSED = 0x603CC8FF;
    private static final int ACTIVE = 0xFFFF5CE1;
    private static final float MARKER = 0.25f;

    static void draw(PoseStack poseStack, VertexConsumer buffer, Vec3 camera, Minecraft minecraft) {
        Matrix4f pose = poseStack.last().pose();
        for (ESEntityRuntime runtime : ESLevelRuntime.tracked(minecraft.level)) {
            Entity host = runtime.entity();
            if (host == null || !host.isAlive()) {
                continue;
            }
            for (WarpTarget target : shownTargets(runtime)) {
                marker(buffer, pose, camera, target);
            }
            MovementComponent mover = runtime.drivingMover();
            if (mover != null) {
                for (var move : mover.state().layered.moves()) {
                    if (move instanceof MontageRootMotionMove montage) {
                        lines(buffer, pose, camera, host, montage.warping());
                    }
                }
            }
        }
    }

    /**
     * <b>The targets F3+B marks on this body</b>: the ones a warp window is warping toward right now,
     * and no others — see the class note.
     */
    public static List<WarpTarget> shownTargets(ESEntityRuntime runtime) {
        List<WarpTarget> shown = new ArrayList<>(1);
        MovementComponent mover = runtime.drivingMover();
        MotionWarpingComponent targets = runtime.find(MotionWarpingComponent.class);
        if (mover == null || targets == null) {
            return shown; // no mover, no montage move, so nothing is warping
        }
        for (var move : mover.state().layered.moves()) {
            if (!(move instanceof MontageRootMotionMove montage)) {
                continue;
            }
            MotionWarping warping = montage.warping();
            for (WarpWindow window : warping.windows()) {
                RootMotionModifier.State state = warping.stateOf(window.index());
                if (state != null
                        && state.phase == RootMotionModifier.Phase.ACTIVE
                        && window.modifier() instanceof WarpModifier warp) {
                    WarpTarget target = targets.findWarpTarget(warp.warpTargetName);
                    if (target != null && !shown.contains(target)) {
                        shown.add(target);
                    }
                }
            }
        }
        return shown;
    }

    /** A diamond at the target, a tick the way it faces. */
    private static void marker(VertexConsumer buffer, Matrix4f pose, Vec3 camera, WarpTarget target) {
        int colour = target.warpingPaused() || target.rootMotionPaused() ? PAUSED : TARGET;
        Vector3f at = new Vector3f(
                (float) (target.x() - camera.x), (float) (target.y() - camera.y), (float) (target.z() - camera.z));
        Vector3f up = new Vector3f(at).add(0f, MARKER * 2f, 0f);
        Vector3f px = new Vector3f(at).add(MARKER, MARKER, 0f);
        Vector3f nx = new Vector3f(at).add(-MARKER, MARKER, 0f);
        Vector3f pz = new Vector3f(at).add(0f, MARKER, MARKER);
        Vector3f nz = new Vector3f(at).add(0f, MARKER, -MARKER);
        ColliderOutlines.segment(buffer, pose, at, px, colour);
        ColliderOutlines.segment(buffer, pose, at, nx, colour);
        ColliderOutlines.segment(buffer, pose, at, pz, colour);
        ColliderOutlines.segment(buffer, pose, at, nz, colour);
        ColliderOutlines.segment(buffer, pose, px, up, colour);
        ColliderOutlines.segment(buffer, pose, nx, up, colour);
        ColliderOutlines.segment(buffer, pose, pz, up, colour);
        ColliderOutlines.segment(buffer, pose, nz, up, colour);
        Vector3f facing = WarpMath.forward(target.yaw(), new Vector3f())
                .mul(MARKER * 3f)
                .add(at)
                .add(0f, MARKER, 0f);
        ColliderOutlines.segment(buffer, pose, new Vector3f(at).add(0f, MARKER, 0f), facing, colour);
    }

    /** From the body to where each window warping right now is taking it. */
    private static void lines(VertexConsumer buffer, Matrix4f pose, Vec3 camera, Entity host, MotionWarping warping) {
        Vector3f body = new Vector3f(
                (float) (host.getX() - camera.x), (float) (host.getY() - camera.y), (float) (host.getZ() - camera.z));
        for (WarpWindow window : warping.windows()) {
            RootMotionModifier.State state = warping.stateOf(window.index());
            if (state == null || state.phase != RootMotionModifier.Phase.ACTIVE || !state.hasCachedTarget) {
                continue;
            }
            Vector3f to = new Vector3f(
                    (float) (state.cachedTarget.x - camera.x), (float) (state.cachedTarget.y - camera.y), (float)
                            (state.cachedTarget.z - camera.z));
            ColliderOutlines.segment(buffer, pose, body, to, ACTIVE);
        }
    }
}
