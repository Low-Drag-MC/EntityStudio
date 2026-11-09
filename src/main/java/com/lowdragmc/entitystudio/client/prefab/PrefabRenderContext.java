package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Everything a renderer component needs from its host for one frame.
 *
 * <p>{@code poseStack} is positioned at the <b>tree root</b>, not at the drawing object: a skinned
 * mesh deforms in its skeleton's space and must ignore its own transform (Unity
 * SkinnedMeshRenderer semantics), while a static mesh applies its own. Each component therefore
 * multiplies in whichever matrix is right for it, from {@code ESObject.transform().localToWorld()}.
 *
 * <p>One context type for both hosts — the editor preview and the world — because a preview that
 * takes a different path from the game is a preview that can lie, and predicting the game is the
 * only reason it exists.
 *
 * <p>There is deliberately no {@code partialTicks} here: components advance themselves in
 * {@code updateFrame} from the wall clock (doc 16 §3.2), so a renderer has nothing to interpolate
 * — and a field carried through three call sites that nothing reads is a standing invitation to
 * start interpolating the wrong thing.
 *
 * @param allowInstancing whether queueing into {@code InstanceBatcher} is legal here. The world
 *                        flushes the queue once per frame after the entity pass; the editor's
 *                        preview draws inside a GUI with its own buffers and never reaches that
 *                        flush, so it must draw immediately.
 * @param hiddenInEditor  objects the editor is hiding <b>for this session</b>, or null in the world.
 *                        <p>The Hierarchy's eye toggle, which used to write {@code ESObject.visible}
 *                        — so hiding something to see behind it went into the {@code .esprefab} and
 *                        hid it in the game as well. It arrives as a predicate rather than as a set
 *                        because {@code client/prefab} must not know the editor exists
 *                        ({@code ArchitectureGuardTest.prefabComponentsDoNotDependOnTheEditor}), and
 *                        because the answer is a question the editor gets to define.
 * @param cull            how the world culled its entity, or null: a renderer out of view or out of its draw distances is
 *                        skipped ({@link RenderBounds#drawn}) — Unreal's culling a primitive at a time. Null in an
 *                        inventory doll, which draws what it is given, and in the editor, whose views hold a renderer to
 *                        its draw distances alone ({@link RenderBounds#drawnInEditor}).
 */
public record PrefabRenderContext(PoseStack poseStack, MultiBufferSource bufferSource,
                                  int packedLight, boolean allowInstancing,
                                  @Nullable Predicate<ESObject> hiddenInEditor, @Nullable RenderBounds.Cull cull) {

    /** The world's context: no editor, so nothing is hidden by one, and nothing culled a renderer at a time. */
    public PrefabRenderContext(PoseStack poseStack, MultiBufferSource bufferSource,
                               int packedLight, boolean allowInstancing) {
        this(poseStack, bufferSource, packedLight, allowInstancing, null, null);
    }

    /** The editor's: what it hides for the session is not drawn. */
    public PrefabRenderContext(PoseStack poseStack, MultiBufferSource bufferSource,
                               int packedLight, boolean allowInstancing, @Nullable Predicate<ESObject> hiddenInEditor) {
        this(poseStack, bufferSource, packedLight, allowInstancing, hiddenInEditor, null);
    }

    public boolean isHiddenInEditor(ESObject object) {
        return hiddenInEditor != null && hiddenInEditor.test(object);
    }
}
