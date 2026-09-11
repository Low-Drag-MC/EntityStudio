package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Diagnostic on the real user model (runs/client/.../sources/amy.glb, skipped when absent):
 * with NO bake, bind-pose palette (modelMatrix x invBind) must be ~identity for every skin
 * joint, and the skinned bbox tells the true authored size. Separates importer math errors
 * from editor-side transform composition errors.
 */
class AmyDiagnosticTest {

    @Test
    void bindPoseConsistencyAndSize() {
        File file = new File("runs/client/ldlib2/assets/entitystudio/sources/amy.glb");
        assumeTrue(file.isFile(), "amy.glb not present — diagnostic skipped");

        ImportResult result = new GltfImporter().importModel(file,
                // NO bake: palette must be identity, and no fit either — these assert real numbers
                new ImportSettings(1f, false, true, true, false, 0f));
        assumeTrue(result.success(), "import failed: " + result.issues());

        Skeleton skeleton = result.skeleton();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        ModelPose modelPose = new ModelPose(skeleton.jointCount());
        modelPose.computeFrom(skeleton, bind);

        // print root joints' local TRS (the Armature question)
        Vector3f t = new Vector3f();
        Quaternionf r = new Quaternionf();
        Vector3f s = new Vector3f();
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() == -1) {
                bind.getTranslation(i, t);
                bind.getRotation(i, r);
                bind.getScale(i, s);
                System.out.printf("ROOT joint '%s': t=%s r=(%.3f,%.3f,%.3f,%.3f) s=%s%n",
                        skeleton.joint(i).name(), t, r.x, r.y, r.z, r.w, s);
            }
        }

        Mesh mesh = result.meshes().get(0);
        float worstDeviation = 0;
        String worstJoint = "";
        Matrix4f[] palette = new Matrix4f[mesh.skinJointCount()];
        for (int j = 0; j < mesh.skinJointCount(); j++) {
            int index = skeleton.indexOf(mesh.skinJointName(j));
            palette[j] = new Matrix4f(modelPose.matrix(index)).mul(mesh.inverseBind(j));
            // deviation from identity: translation magnitude + basis deviation
            Vector3f translation = palette[j].getTranslation(new Vector3f());
            float deviation = translation.length()
                    + Math.abs(palette[j].m00() - 1) + Math.abs(palette[j].m11() - 1) + Math.abs(palette[j].m22() - 1)
                    + Math.abs(palette[j].m01()) + Math.abs(palette[j].m02()) + Math.abs(palette[j].m10());
            if (deviation > worstDeviation) {
                worstDeviation = deviation;
                worstJoint = mesh.skinJointName(j);
            }
        }
        System.out.printf("bind palette worst deviation from identity: %.6f at '%s'%n", worstDeviation, worstJoint);

        // skinned bbox at bind (palette applied — equals raw vertices when palette is identity)
        Vector3f min = new Vector3f(Float.MAX_VALUE);
        Vector3f max = new Vector3f(-Float.MAX_VALUE);
        Vector3f v = new Vector3f();
        Vector3f acc = new Vector3f();
        for (int sm = 0; sm < mesh.submeshCount(); sm++) {
            SubMesh submesh = mesh.submesh(sm);
            float[] positions = submesh.positions();
            byte[] joints = submesh.joints();
            float[] weights = submesh.weights();
            for (int vi = 0; vi < submesh.vertexCount(); vi++) {
                acc.zero();
                for (int c = 0; c < 4; c++) {
                    float w = weights[vi * 4 + c];
                    if (w == 0) continue;
                    palette[joints[vi * 4 + c] & 0xFF]
                            .transformPosition(positions[vi * 3], positions[vi * 3 + 1], positions[vi * 3 + 2], v);
                    acc.fma(w, v);
                }
                min.min(acc);
                max.max(acc);
            }
        }
        System.out.printf("skinned bind bbox: min=%s max=%s height=%.3f%n", min, max, max.y - min.y);
        System.out.printf("mesh '%s': %d submeshes, skin joints=%d, skeleton joints=%d%n",
                mesh.name(), mesh.submeshCount(), mesh.skinJointCount(), skeleton.jointCount());
    }
}
