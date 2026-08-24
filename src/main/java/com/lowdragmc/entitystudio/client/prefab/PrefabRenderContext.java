package com.lowdragmc.entitystudio.client.prefab;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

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
 */
public record PrefabRenderContext(PoseStack poseStack, MultiBufferSource bufferSource,
                                  int packedLight, boolean allowInstancing) {
}
