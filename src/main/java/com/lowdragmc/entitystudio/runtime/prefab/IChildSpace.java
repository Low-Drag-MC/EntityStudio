package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * <b>A component that decides where its object's children hang</b> — Unreal's
 * {@code USceneComponent::GetSocketTransform}, which every child's transform is composed off
 * ({@code SceneComponent.h:1194-1203}: {@code Relative × Parent->GetSocketTransform(SocketName)}).
 *
 * <p>A spring arm is the case that needs it: it answers with the end of the arm, whatever socket
 * name it is asked for ({@code SpringArmComponent.cpp:262-287}), so a camera attached to it sits
 * where the arm ends rather than where the arm starts — and so does anything else under it.
 *
 * <p>Asked by {@link ESTransform#parentSpace} for every child of the object carrying it, so the
 * child's transform is <i>relative to that space</i>: move it and it moves off the end of the arm,
 * rotate it and it turns there, and the transform gizmo sits where it really is.
 *
 * <p>⚠️ <b>Every child</b>, as in Unreal. A component that does this belongs on an object of its own
 * — a spring arm on the root would carry the whole rig off to the end of the arm.
 */
public interface IChildSpace {

    /**
     * Where this object's children are placed, in the tree's space — or null to leave them on the
     * object itself, which is what an inactive or unready provider should answer.
     */
    @Nullable
    Matrix4f childSpace(Matrix4f dest);
}
