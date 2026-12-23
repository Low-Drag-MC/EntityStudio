package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Where a mesh is asked to be drawn, for drawing it later in the frame: its pose, and the matrices of the pass asking,
 * as the first-person hands have a projection of their own.
 *
 * <p>What that pass leaves of its view in the poses ({@link IrisCompat#poseView}) is with the model-view matrix here, so
 * the pose is where the object stands, camera-relative, whichever pass it was: by the time it is drawn no pass says.
 */
public record KeptPlace(Matrix4f pose, Matrix3f normal, Matrix4f modelView, Matrix4f projection) {

    /** Of {@code pose} in the pass being drawn. */
    public static KeptPlace of(PoseStack.Pose pose) {
        Matrix4f view = IrisCompat.poseView(new Matrix4f());
        Matrix4f modelView = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(view);
        Matrix4f outOfView = view.invert();
        return new KeptPlace(
                new Matrix4f(outOfView).mul(pose.pose()),
                new Matrix3f(outOfView).mul(pose.normal()),
                modelView,
                new Matrix4f(RenderSystem.getProjectionMatrix()));
    }
}
