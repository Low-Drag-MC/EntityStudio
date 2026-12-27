package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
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
 * @param allowInstancing whether queueing into {@code InstanceBatcher} is legal here: only where someone flushes the
 *                        queue under the same matrices. The world flushes it once per frame after the entity pass, the
 *                        editor's viewport when it has drawn its prefab; an inventory doll reaches neither, so it must
 *                        draw immediately.
 * @param hiddenInEditor  objects the editor is hiding for this session, or null in the world: the Hierarchy's eye
 *                        toggle, which once wrote {@code ESObject.visible} and so hid things in the game as well. A
 *                        predicate rather than a set because {@code client/prefab} must not know the editor exists
 *                        ({@code ArchitectureGuardTest.prefabComponentsDoNotDependOnTheEditor}).
 * @param cull            how the world culled its entity or placed tree ({@link RenderBounds#drawn}); null in an
 *                        inventory doll, in the first-person hands' pass, and in the editor, which culls by its own
 *                        view ({@link RenderBounds#drawnInEditor})
 * @param pass            which way the tree is seen (doc 67): third person, or its own body looked out of, in the
 *                        level or in the hands' pass; the renderers' own settings say what each one draws. Null draws
 *                        everything, as the editor's viewport does, where an author edits what both perspectives show
 * @param levels          told what level of detail each mesh is drawn at, for a viewport's statistics; null in the game
 */
public record PrefabRenderContext(
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        boolean allowInstancing,
        @Nullable Predicate<ESObject> hiddenInEditor,
        @Nullable RenderBounds.Cull cull,
        @Nullable PerspectivePass pass,
        @Nullable DrawnLevels levels) {

    public PrefabRenderContext(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            boolean allowInstancing,
            @Nullable Predicate<ESObject> hiddenInEditor,
            @Nullable RenderBounds.Cull cull,
            @Nullable PerspectivePass pass) {
        this(poseStack, bufferSource, packedLight, allowInstancing, hiddenInEditor, cull, pass, null);
    }

    /** A context with no editor, so nothing is hidden by one, and nothing culled a renderer at a time; third person. */
    public PrefabRenderContext(
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, boolean allowInstancing) {
        this(poseStack, bufferSource, packedLight, allowInstancing, null, null, PerspectivePass.THIRD_PERSON);
    }

    /** The editor's: what it hides for the session is not drawn, and every perspective's renderers are. */
    public PrefabRenderContext(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            boolean allowInstancing,
            @Nullable Predicate<ESObject> hiddenInEditor) {
        this(poseStack, bufferSource, packedLight, allowInstancing, hiddenInEditor, null, null);
    }

    /** Whether this is one of the passes seen from inside the body, where a mesh hides what it hides from there. */
    public boolean firstPerson() {
        return pass != null && pass.isFirstPerson();
    }

    public boolean isHiddenInEditor(ESObject object) {
        return hiddenInEditor != null && hiddenInEditor.test(object);
    }

    void drew(MeshRendererBase renderer, int level) {
        if (levels != null) {
            levels.drew(renderer, level);
        }
    }
}
