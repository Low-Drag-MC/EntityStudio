package com.lowdragmc.entitystudio.core.animdynamics;

import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What a simulated chain looks like, as line segments in the rig's own space — one builder, so the editor's gizmo and
 * the in-world debug view cannot draw two different pictures of one chain. The rule {@code ShapeOutline} is under, for
 * the same reason: the pair this project already let drift ({@code ColliderGizmo} against {@code ColliderOutlines})
 * disagreed about how many segments a circle has before anyone noticed.
 *
 * <p>Draws the two things Unreal's live preview leads with ({@code FAnimDynamicsEditMode::Render}): each body's own
 * box as wireframe, and a line from the body to the joint it hangs off ({@code LocalPinOffset}). Unreal also draws a
 * three-axis basis at every body and the box as its triangle edges, a diagonal on each face; twelve edges are the same
 * box with a quarter of the lines.
 *
 * <p>The box is the body's own ({@code Box Extents}, or the fit to the bone when they are zero): a fixed little cross
 * would draw the chain's shape while saying nothing about what boxes exist for, since a link's thickness decides its
 * inertia (how hard it is to twist) and how far it stands off a limit.
 */
public final class ChainOutline {

    /** How many lines one body contributes: the twelve edges of its box, and the arm to its joint. */
    public static final int LINES_PER_BODY = 13;

    private ChainOutline() {}

    /**
     * Every body of the chain, as {@code [x1,y1,z1,x2,y2,z2]} segments in the rig's space.
     *
     * @param simToModel the way back from the simulation's space into the model's — identity in Component space, a
     *                   full affine (scale included) in the others, which is why the corners go through it as positions
     *                   rather than being rotated by hand
     */
    public static List<float[]> edges(AnimDynamicsChain chain, Matrix4f simToModel) {
        List<float[]> lines = new ArrayList<>(chain.bodyCount() * LINES_PER_BODY);
        Vector3f joint = new Vector3f();
        Vector3f centre = new Vector3f();
        for (int i = 0; i < chain.bodyCount(); i++) {
            AnimPhysBody body = chain.body(i);
            box(lines, body, simToModel);
            simToModel.transformPosition(centre.set(body.position));
            simToModel.transformPosition(chain.jointAnchor(i, joint));
            lines.add(new float[] {centre.x, centre.y, centre.z, joint.x, joint.y, joint.z});
        }
        return lines;
    }

    /** The twelve edges of one body's box, in model space. */
    private static void box(List<float[]> lines, AnimPhysBody body, Matrix4f simToModel) {
        Vector3f[] corners = new Vector3f[8];
        for (int corner = 0; corner < corners.length; corner++) {
            Vector3f at = new Vector3f(
                    (corner & 1) == 0 ? -body.halfExtents.x : body.halfExtents.x,
                    (corner & 2) == 0 ? -body.halfExtents.y : body.halfExtents.y,
                    (corner & 4) == 0 ? -body.halfExtents.z : body.halfExtents.z);
            body.orientation.transform(at).add(body.position);
            corners[corner] = simToModel.transformPosition(at);
        }
        // one edge per axis per corner, taken only towards the higher corner, which is twelve
        for (int corner = 0; corner < corners.length; corner++) {
            for (int axis = 1; axis <= 4; axis <<= 1) {
                if ((corner & axis) == 0) {
                    Vector3f from = corners[corner];
                    Vector3f to = corners[corner | axis];
                    lines.add(new float[] {from.x, from.y, from.z, to.x, to.y, to.z});
                }
            }
        }
    }
}
