package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Predicate;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * Everything a renderer component needs from its host for one frame.
 *
 * <p>{@code poseStack} is positioned at the tree root, not at the drawing object: a skinned mesh deforms in its
 * skeleton's space and must ignore its own transform (Unity SkinnedMeshRenderer semantics), while a static mesh
 * applies its own. Each component multiplies in whichever matrix is right for it, from
 * {@code ESObject.transform().localToWorld()}.
 *
 * <p>One context type for the editor preview and the world: a preview that takes a different path from the game can
 * lie, and predicting the game is its only reason to exist.
 *
 * <p>Deliberately no {@code partialTicks}: components advance themselves in {@code updateFrame} from the wall clock
 * (doc 16 §3.2), so a renderer has nothing to interpolate, and a field nothing reads invites interpolating the wrong
 * thing.
 *
 * @param allowInstancing whether queueing into {@code InstanceBatcher} is legal here. The world flushes the queue once
 *                        per frame after the entity pass; the editor's preview draws inside a GUI with its own buffers
 *                        and never reaches that flush, so it must draw immediately.
 * @param hiddenInEditor  objects the editor is hiding for this session, or null in the world: the Hierarchy's eye
 *                        toggle, which once wrote {@code ESObject.visible} and so hid things in the game as well. A
 *                        predicate rather than a set because {@code client/prefab} must not know the editor exists
 *                        ({@code ArchitectureGuardTest.prefabComponentsDoNotDependOnTheEditor}).
 * @param cull            how the world culled its entity ({@link RenderBounds#drawn}); null in an inventory doll and
 *                        in the editor, which culls by draw distance alone ({@link RenderBounds#drawnInEditor})
 */
public record PrefabRenderContext(
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        boolean allowInstancing,
        @Nullable Predicate<ESObject> hiddenInEditor,
        @Nullable RenderBounds.Cull cull) {

    /** The world's context: no editor, so nothing is hidden by one, and nothing culled a renderer at a time. */
    public PrefabRenderContext(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, boolean allowInstancing) {
        this(poseStack, bufferSource, packedLight, allowInstancing, null, null);
    }

    /** The editor's: what it hides for the session is not drawn. */
    public PrefabRenderContext(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            boolean allowInstancing,
            @Nullable Predicate<ESObject> hiddenInEditor) {
        this(poseStack, bufferSource, packedLight, allowInstancing, hiddenInEditor, null);
    }

    public boolean isHiddenInEditor(ESObject object) {
        return hiddenInEditor != null && hiddenInEditor.test(object);
    }
}
