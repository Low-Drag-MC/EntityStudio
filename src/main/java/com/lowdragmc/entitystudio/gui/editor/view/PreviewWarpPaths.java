package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.WarpWindow;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where each Motion Warping window would take the body, drawn in the montage preview.</b>
 *
 * <p>Unreal's {@code UAnimNotifyState_MotionWarping::DrawInEditor}: for every warp window on the
 * montage, the root's path over the window and a mark at its end — the point the animation itself
 * would arrive at, which is what a warp target replaces. An author sizing a window wants to see
 * how much of the lunge it covers; drawn from the preview body, the path is where the body would go
 * from here, so scrubbing into the window watches the remaining travel shrink.
 *
 * <p><b>The same arithmetic the preview moves the body with</b> ({@code MontagePreviewPanel.placeHostAt}):
 * the montage's root motion accumulated from the playhead, height included, turned by the body's
 * rotation and added to where the body stands. Reading the travel any other way would draw a path
 * the body then failed to follow — a lunge that rises drawn along the floor under it.
 *
 * <p>Nothing about a target: the preview is not in a world and has no warping component, so what
 * the windows would warp <i>onto</i> is not knowable here — only what they would warp <i>from</i>.
 * A window the playhead has passed draws nothing; it has been spent.
 */
public final class PreviewWarpPaths {

    private PreviewWarpPaths() {}

    /** A window still to come: the blue of a warp target in the world. */
    static final int AHEAD = 0xFF3CC8FF;
    /** The window the playhead is inside: the pink of a warp in progress in the world. */
    static final int ACTIVE = 0xFFFF5CE1;
    /** Seconds of path per segment: the lunges these windows cover are tenths of a second long. */
    private static final float STEP = 0.02f;

    private static final float MARK = 0.06f;

    /**
     * @param clips    how the preview resolves a segment's clip — the driver's own library
     * @param playhead the montage position the body currently stands for
     * @param host     the object the preview moves with root motion, or null before there is one
     */
    public static void draw(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Montage montage,
            Function<String, @Nullable Clip> clips,
            float playhead,
            @Nullable ESObject host) {
        if (host == null || montage.slotTrackCount() == 0) {
            return;
        }
        List<MontageSegment> segments = montage.slotTrack(0).segments();
        MontageRootMotion.SegmentClips lookup = index -> index >= 0 && index < segments.size()
                ? clips.apply(segments.get(index).clipName())
                : null;
        List<WarpWindow> windows = MotionWarping.scan(montage, lookup);
        if (windows.isEmpty()) {
            return;
        }
        Vector3f origin = host.transform().worldPosition();
        Quaternionf rotation = host.transform().rotation();
        VertexConsumer lines = buffers.getBuffer(LDLibRenderTypes.noDepthLines());
        PoseStack.Pose pose = poseStack.last();
        float[] travel = new float[4];
        Vector3f scratch = new Vector3f();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (WarpWindow window : windows) {
            if (window.end() <= playhead) {
                continue;
            }
            int colour = window.contains(playhead) ? ACTIVE : AHEAD;
            float start = Math.max(playhead, window.start());
            int steps = Math.max(1, Math.round((window.end() - start) / STEP));
            at(montage, lookup, windows, playhead, start, origin, rotation, travel, scratch, from);
            PreviewSkeletonLines.marker(lines, pose, from, colour);
            for (int i = 1; i <= steps; i++) {
                float time = start + (window.end() - start) * i / steps;
                at(montage, lookup, windows, playhead, time, origin, rotation, travel, scratch, to);
                PreviewSkeletonLines.segment(lines, pose, from, to, colour);
                from.set(to);
            }
            // the end of the window: a diamond, as the world draws a warp target — this is the
            // point a target stands in for
            diamond(lines, pose, from, colour);
        }
    }

    /**
     * Where the body would stand at {@code time}, having stood at {@code origin} at {@code playhead}.
     *
     * <p>⚠️ Through {@link MotionWarping#travelScaled} and not a bare accumulate, because that is
     * what the preview moves the body with: a Root Motion Scale window makes the body cover more
     * ground than the animation holds, and a path drawn without it is a path the body then fails to
     * follow — the one mistake a line drawn beside a moving character cannot hide.
     */
    private static void at(
            Montage montage,
            MontageRootMotion.SegmentClips clips,
            List<WarpWindow> windows,
            float playhead,
            float time,
            Vector3f origin,
            Quaternionf rotation,
            float[] travel,
            Vector3f scratch,
            Vector3f dest) {
        Arrays.fill(travel, 0f);
        if (time > playhead) {
            MotionWarping.travelScaled(montage, clips, playhead, time, windows, travel, scratch);
        }
        dest.set(travel[0], travel[1], travel[2]).rotate(rotation).add(origin);
    }

    private static void diamond(VertexConsumer lines, PoseStack.Pose pose, Vector3f at, int colour) {
        Vector3f up = new Vector3f(at.x, at.y + MARK, at.z);
        Vector3f down = new Vector3f(at.x, at.y - MARK, at.z);
        Vector3f[] ring = {
            new Vector3f(at.x + MARK, at.y, at.z), new Vector3f(at.x, at.y, at.z + MARK),
            new Vector3f(at.x - MARK, at.y, at.z), new Vector3f(at.x, at.y, at.z - MARK)
        };
        for (int i = 0; i < ring.length; i++) {
            PreviewSkeletonLines.segment(lines, pose, ring[i], ring[(i + 1) % ring.length], colour);
            PreviewSkeletonLines.segment(lines, pose, ring[i], up, colour);
            PreviewSkeletonLines.segment(lines, pose, ring[i], down, colour);
        }
    }
}
