package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A component that decides where its object's children hang — Unreal's {@code USceneComponent::GetSocketTransform},
 * which every child's transform is composed off ({@code Relative × Parent->GetSocketTransform(SocketName)}).
 *
 * <p>A spring arm is the case that needs it: it answers with the end of the arm whatever socket is asked for, so a
 * camera attached to it, and anything else under it, sits where the arm ends rather than where it starts.
 *
 * <p>Asked by {@link ESTransform#parentSpace} for every child of the object carrying it, so the child's transform is
 * relative to that space: move it and it moves off the end of the arm, and the transform gizmo sits where it really is.
 *
 * <p>Every child, as in Unreal, so such a component belongs on an object of its own: a spring arm on the root would
 * carry the whole rig off to the end of the arm.
 */
public interface IChildSpace {

    /**
     * Where this object's children are placed, in the tree's space — or null to leave them on the
     * object itself, which is what an inactive or unready provider should answer.
     */
    @Nullable
    Matrix4f childSpace(Matrix4f dest);
}
