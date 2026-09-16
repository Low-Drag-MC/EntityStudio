package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Submits an item or a block through <b>Minecraft's own renderers</b> — the counterpart to
 * {@link MeshDrawing}, for geometry this mod does not own.
 *
 * <p>Nothing in this mod's pipeline is involved: no upload, no instancing, no deformation, no
 * material. An item model belongs to whoever added the item, may be a custom renderer, and changes
 * with the resource pack — so the only defensible way to draw one is to ask the game, exactly as a
 * held item is drawn. That also makes these two paths <b>shader-pack compatible for free</b>: they
 * go through the frame's vanilla buffer source, which Iris has already patched, which is why
 * {@code client/render/iris} knows nothing about them.
 *
 * <p>⚠️ Both leave the model <b>centred on the object's origin</b>. Vanilla's item path does that
 * itself ({@code ItemRenderer.render} translates by −0.5 before either branch); the block path does
 * not — {@code renderSingleBlock} draws into the unit cube from the corner, the way a block sits in
 * the world — so the translation is applied here. The two agreeing matters more than either
 * convention: an author who swaps a block renderer for an item renderer should not have to move the
 * object.
 */
public final class VanillaDrawing {

    /**
     * What has been submitted since recording was switched on, in first-use order; null while
     * nothing records.
     *
     * <p>A scenario's only window into what actually reached the renderer. A screenshot shows that
     * <i>something</i> is on the hand, and an inventory renderer pointed at the wrong slot draws the
     * wrong item perfectly — so "which stack was submitted" has to be readable, the same way
     * {@link MeshDrawing#recordTextures} makes "which texture was bound" readable.
     *
     * <p>A set of distinct submissions rather than a log of every one: the question is which, and a
     * list would grow by one entry per component per frame for as long as a scenario forgot to
     * switch it off.
     */
    @Nullable
    private static Set<String> recorded;

    private VanillaDrawing() {
    }

    /** Starts recording afresh, or stops. Off outside a scenario: it is a string built per draw. */
    public static void recordDraws(boolean on) {
        recorded = on ? new LinkedHashSet<>() : null;
    }

    /** What has been submitted since {@link #recordDraws} switched recording on; empty when off. */
    public static Set<String> recordedDraws() {
        return recorded == null ? Set.of() : Set.copyOf(recorded);
    }

    /**
     * The entity a renderer should read from and be drawn as — <b>the host, or the local player
     * while previewing</b>.
     *
     * <p>⚠️ The substitution is a preview affordance and is gated on the tree being one
     * ({@link ESComponent#isEditorTree()}). A tree in the world with no host draws an empty slot,
     * which is the truth; showing whatever the person at the keyboard happens to be holding there
     * would be a lie that only appears in some situations.
     */
    @Nullable
    public static Entity hostFor(ESComponent component) {
        Entity host = component.hostEntity();
        if (host != null || !component.isEditorTree()) {
            return host;
        }
        return Minecraft.getInstance().player;
    }

    /**
     * Draws one stack at {@code matrix}, in the object's space.
     *
     * @param host the wearer, or null. Passed on to vanilla because an item model may depend on it —
     *             a bow bends as it is drawn, a compass points, a crossbow shows its bolt.
     */
    public static void drawItem(PrefabRenderContext context, ItemStack stack,
                                ItemDisplayContext displayContext, Matrix4f matrix,
                                @Nullable Entity host) {
        if (stack.isEmpty()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.mulPose(matrix);
        StudioProfiler.beginSubmit();
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().renderStatic(
                host instanceof LivingEntity living ? living : null, stack, displayContext, false,
                poseStack, context.bufferSource(),
                host == null ? minecraft.level : host.level(),
                context.packedLight(), OverlayTexture.NO_OVERLAY,
                // vanilla's own seed for a held item: it only has to be stable per entity per
                // context, and it is what decides which variant a randomised model picks
                (host == null ? 0 : host.getId()) + displayContext.ordinal());
        StudioProfiler.endSubmit();
        poseStack.popPose();
        if (recorded != null) {
            // the registry key rather than toString(): what a scenario matches is the name an author
            // typed, and nothing here should depend on how an Item prints itself
            recorded.add("item " + BuiltInRegistries.ITEM.getKey(stack.getItem())
                    + " x" + stack.getCount() + " @" + displayContext.getSerializedName());
        }
    }

    /** Draws one block state at {@code matrix}, centred on the object's origin. */
    public static void drawBlock(PrefabRenderContext context, @Nullable BlockState state,
                                 Matrix4f matrix) {
        if (state == null || state.isAir()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.mulPose(matrix);
        poseStack.translate(-0.5f, -0.5f, -0.5f);
        StudioProfiler.beginSubmit();
        // the seven-argument form; NeoForge deprecates the short one for leaving both implicit. No
        // model data — a state standing on its own has no neighbours to ask — and a null render
        // type, which is what makes it pick the ENTITY variant of whatever the model declares.
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, poseStack,
                context.bufferSource(), context.packedLight(), OverlayTexture.NO_OVERLAY,
                ModelData.EMPTY, null);
        StudioProfiler.endSubmit();
        poseStack.popPose();
        if (recorded != null) {
            recorded.add("block " + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + " " + state);
        }
    }
}
