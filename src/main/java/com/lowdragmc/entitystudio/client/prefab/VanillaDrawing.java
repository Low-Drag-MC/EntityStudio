package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.SkullModelBase;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Submits an item or a block through Minecraft's own renderers — the counterpart to {@link MeshDrawing}, for geometry
 * this mod does not own.
 *
 * <p>None of this mod's pipeline is involved: no upload, instancing, deformation or material. An item model belongs to
 * whoever added the item, may be a custom renderer, and changes with the resource pack, so the only defensible way to
 * draw one is to ask the game, as a held item is drawn. That also makes these paths shader-pack compatible for free:
 * they go through the frame's vanilla buffer source, which Iris has already patched, so {@code client/render/iris}
 * knows nothing about them.
 *
 * <p>Both leave the model centred on the object's origin. Vanilla's item path does that itself
 * ({@code ItemRenderer.render} translates by −0.5 before either branch); the block path draws into the unit cube from
 * the corner, as a block sits in the world, so the translation is applied here. Swapping a block renderer for an item
 * renderer should not move the object.
 */
public final class VanillaDrawing {

    /**
     * What has been submitted since recording was switched on; null while nothing records. A scenario's only window
     * into what reached the renderer: a renderer pointed at the wrong slot draws the wrong item perfectly. A set rather
     * than a log, so a scenario that forgot to switch it off does not grow one entry per component per frame.
     */
    @Nullable
    private static Set<String> recorded;

    /** The same, of what a shader pack's shadow pass drew: the shadows cast, not the picture. */
    @Nullable
    private static Set<String> recordedShadow;

    private VanillaDrawing() {}

    /** Starts recording afresh, or stops. Off outside a scenario: it is a string built per draw. */
    public static void recordDraws(boolean on) {
        recorded = on ? new LinkedHashSet<>() : null;
        recordedShadow = on ? new LinkedHashSet<>() : null;
    }

    /** What has been submitted to the picture since {@link #recordDraws} switched recording on; empty when off. */
    public static Set<String> recordedDraws() {
        return recorded == null ? Set.of() : Set.copyOf(recorded);
    }

    /** What a shader pack's shadow pass has had submitted since {@link #recordDraws}; empty when off. */
    public static Set<String> recordedShadowDraws() {
        return recordedShadow == null ? Set.of() : Set.copyOf(recordedShadow);
    }

    /**
     * Where a draw is recorded, null while nothing records. A shader pack's shadow pass draws the body again, held items
     * and all, for the shadow it casts: that goes apart, so what {@link #recordedDraws} holds was drawn into the
     * picture.
     */
    @Nullable
    private static Set<String> recording() {
        return recorded == null ? null : IrisCompat.isShadowPass() ? recordedShadow : recorded;
    }

    /**
     * The entity a renderer should read from and be drawn as: the host, or the local player while previewing. The
     * substitution is gated on the tree being a preview ({@link ESComponent#isEditorTree()}): a tree in the world with
     * no host draws the empty slot it really has, not whatever the person at the keyboard is holding.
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
     * Into the object's space, its normals as long as they were. A scale changes their length, and what puts that right
     * ({@code PoseStack.Pose.transformNormal}) is not asked for the normals a model was baked with
     * ({@code IVertexConsumerExtension.applyBakedNormals}): a block drawn sixteen times its size was lit as in shadow.
     */
    private static void into(PoseStack poseStack, Matrix4f matrix) {
        poseStack.mulPose(matrix);
        Matrix3f normal = poseStack.last().normal();
        Vector3f length = normal.getScale(new Vector3f());
        normal.scale(1f / length.x, 1f / length.y, 1f / length.z);
    }

    /**
     * Draws one stack at {@code matrix}, in the object's space.
     *
     * @param host the wearer, or null. Passed on to vanilla because an item model may depend on it — a bow bends as
     *             it is drawn, a compass points, a crossbow shows its bolt.
     */
    public static void drawItem(
            PrefabRenderContext context,
            ItemStack stack,
            ItemDisplayContext displayContext,
            Matrix4f matrix,
            @Nullable Entity host) {
        if (stack.isEmpty()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        into(poseStack, matrix);
        StudioProfiler.beginSubmit();
        Minecraft minecraft = Minecraft.getInstance();
        minecraft
                .getItemRenderer()
                .renderStatic(
                        host instanceof LivingEntity living ? living : null,
                        stack,
                        displayContext,
                        // a left-hand context is drawn mirrored, as Minecraft draws whatever is in a left hand
                        ItemDisplay.leftHanded(displayContext),
                        poseStack,
                        context.bufferSource(),
                        host == null ? minecraft.level : host.level(),
                        context.packedLight(),
                        OverlayTexture.NO_OVERLAY,
                        // vanilla's own seed for a held item, which picks a randomised model's variant; it only has
                        // to be stable per entity per context
                        (host == null ? 0 : host.getId()) + displayContext.ordinal());
        StudioProfiler.endSubmit();
        poseStack.popPose();
        Set<String> recording = recording();
        if (recording != null) {
            recording.add("item " + BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount() + " @"
                    + displayContext.getSerializedName());
        }
    }

    /**
     * Draws what is worn on a head as Minecraft does ({@code CustomHeadLayer}, {@link ItemDisplay#WORN_ON_HEAD}):
     * {@code matrix} is the head's pivot, +Y up, +Z out of the face. Not centred on the origin, unlike the rest: the
     * pivot is where the neck meets the head, and the thing sits on top of it.
     */
    public static void drawWornOnHead(
            PrefabRenderContext context, ItemStack stack, Matrix4f matrix, @Nullable Entity host) {
        Item item = stack.getItem();
        if (item instanceof ArmorItem armor && armor.getEquipmentSlot() == EquipmentSlot.HEAD) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        into(poseStack, matrix);
        // into a vanilla model's space — y down, facing -z — where the layer's numbers are written
        poseStack.mulPose(Axis.XP.rotationDegrees(180f));
        StudioProfiler.beginSubmit();
        if (item instanceof BlockItem block && block.getBlock() instanceof AbstractSkullBlock skull) {
            poseStack.scale(1.1875f, -1.1875f, -1.1875f);
            poseStack.translate(-0.5f, 0f, -0.5f);
            SkullBlock.Type type = skull.getType();
            SkullModelBase model = skullModels(minecraft).get(type);
            // a dragon's head works its jaw as the body walks, as vanilla's does
            LivingEntity walker = host instanceof LivingEntity living
                    ? (living.getVehicle() instanceof LivingEntity vehicle ? vehicle : living)
                    : null;
            float walk = walker == null ? 0f : walker.walkAnimation.position(FrameTime.partialTicks());
            SkullBlockRenderer.renderSkull(
                    null,
                    180f,
                    walk,
                    poseStack,
                    context.bufferSource(),
                    context.packedLight(),
                    model,
                    SkullBlockRenderer.getRenderType(type, stack.get(DataComponents.PROFILE)));
        } else {
            CustomHeadLayer.translateToHead(poseStack, false);
            minecraft
                    .getItemRenderer()
                    .renderStatic(
                            host instanceof LivingEntity living ? living : null,
                            stack,
                            ItemDisplayContext.HEAD,
                            false,
                            poseStack,
                            context.bufferSource(),
                            host == null ? minecraft.level : host.level(),
                            context.packedLight(),
                            OverlayTexture.NO_OVERLAY,
                            (host == null ? 0 : host.getId()) + ItemDisplayContext.HEAD.ordinal());
        }
        StudioProfiler.endSubmit();
        poseStack.popPose();
        Set<String> recording = recording();
        if (recording != null) {
            recording.add("item " + BuiltInRegistries.ITEM.getKey(item) + " x" + stack.getCount() + " @worn_on_head");
        }
    }

    @Nullable
    private static EntityModelSet skullModelsFrom;

    private static Map<SkullBlock.Type, SkullModelBase> skullModels = Map.of();

    /** Vanilla's skull models, built once per model set as each renderer that draws heads builds its own. */
    private static Map<SkullBlock.Type, SkullModelBase> skullModels(Minecraft minecraft) {
        EntityModelSet models = minecraft.getEntityModels();
        if (models != skullModelsFrom) {
            skullModels = SkullBlockRenderer.createSkullRenderers(models);
            skullModelsFrom = models;
        }
        return skullModels;
    }

    private static final float[] BLOCK_BOX = {0f, 0f, 0f, 1f, 1f, 1f};

    /** Draws one block state at {@code matrix}, centred on the object's origin. */
    public static void drawBlock(
            PrefabRenderContext context, @Nullable BlockState state, Matrix4f matrix, LightSampling sampling) {
        if (state == null || state.isAir()) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        into(poseStack, matrix);
        poseStack.translate(-0.5f, -0.5f, -0.5f);
        boolean perVertex = MeshDrawing.litPerVertex(
                context, sampling, BLOCK_BOX, poseStack.last().pose(), null);
        StudioProfiler.beginSubmit();
        // the seven-argument form (NeoForge deprecates the short one). No model data — a state standing on its own
        // has no neighbours to ask — and a null render type, which picks the ENTITY variant of what the model declares
        Minecraft.getInstance()
                .getBlockRenderer()
                .renderSingleBlock(
                        state,
                        poseStack,
                        perVertex
                                ? type ->
                                        new SampledLight(context.bufferSource().getBuffer(type), context.packedLight())
                                : context.bufferSource(),
                        // the glow a model is baked with comes back in it, for the light to be added to
                        perVertex ? 0 : context.packedLight(),
                        OverlayTexture.NO_OVERLAY,
                        ModelData.EMPTY,
                        null);
        StudioProfiler.endSubmit();
        poseStack.popPose();
        Set<String> recording = recording();
        if (recording != null) {
            recording.add("block " + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + " " + state);
        }
    }
}
