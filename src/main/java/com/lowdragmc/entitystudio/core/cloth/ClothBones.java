package com.lowdragmc.entitystudio.core.cloth;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Where the rig's bones are this frame, as the cloth reads them: the mesh's joints (to skin the particles), the reference
 * bone, and the physics asset's bodies (to place the colliders), looked up by name once and by index every frame.
 *
 * <p>Every matrix is in one space — the model's — which the simulation's {@code modelToSim} carries into simulation
 * space. A pose source's {@code ModelPose} is one; so is a skinned renderer's posed bones.
 */
public interface ClothBones {

    /** The bone of that name, or -1. Called when binding, not every frame. */
    int indexOf(String bone);

    /** The bone's matrix this frame. Read on the worker, while nothing writes the pose. */
    Matrix4fc matrix(int index);

    /** Over two parallel arrays whose matrices the caller updates in place: tests, and anything with a fixed table. */
    static ClothBones of(String[] names, Matrix4f[] matrices) {
        if (names.length != matrices.length) {
            throw new IllegalArgumentException(names.length + " names for " + matrices.length + " matrices");
        }
        return new ClothBones() {
            @Override
            public int indexOf(String bone) {
                for (int i = 0; i < names.length; i++) {
                    if (names[i].equals(bone)) {
                        return i;
                    }
                }
                return -1;
            }

            @Override
            public Matrix4fc matrix(int index) {
                return matrices[index];
            }
        };
    }
}
