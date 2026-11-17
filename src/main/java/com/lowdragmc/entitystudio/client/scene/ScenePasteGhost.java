package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * What a paste would put down, drawn faintly where it would go (doc 65 §10.10): the clip's block models turned and
 * mirrored, built once into a buffer, drawn wherever the paste is moved to. Fluids, and block entities that draw
 * themselves (a chest), are not in it — the box drawn round it shows where they go.
 */
public final class ScenePasteGhost implements AutoCloseable {

    /** More blocks to draw than this, and only the box is: building them all would hold the editor up. */
    public static final int MAX_BLOCKS = 150_000;

    private static final float ALPHA = 0.55f;

    @Nullable
    private final VertexBuffer buffer;

    private ScenePasteGhost(@Nullable VertexBuffer buffer) {
        this.buffer = buffer;
    }

    public boolean drawsBlocks() {
        return buffer != null;
    }

    /** Built on the render thread: the clip's blocks as they would be placed, from the smallest corner of its box. */
    public static ScenePasteGhost build(SceneClip clip, Rotation rotation, Mirror mirror) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return new ScenePasteGhost(null);
        }
        StructurePlaceSettings settings =
                new StructurePlaceSettings().setRotation(rotation).setMirror(mirror);
        BoundingBox atZero = clip.template().getBoundingBox(settings, BlockPos.ZERO);
        Long2ObjectMap<BlockState> states = new Long2ObjectOpenHashMap<>();
        for (StructureTemplate.StructureBlockInfo info : clip.blocks()) {
            BlockState state = info.state().mirror(mirror).rotate(rotation);
            if (state.isAir() || state.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            BlockPos at = StructureTemplate.transform(info.pos(), mirror, rotation, BlockPos.ZERO)
                    .offset(-atZero.minX(), -atZero.minY(), -atZero.minZ());
            states.put(at.asLong(), state);
            if (states.size() > MAX_BLOCKS) {
                return new ScenePasteGhost(null);
            }
        }
        Biome plains = level.registryAccess().registryOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        Getter getter = new Getter(states, plains, level);
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        RandomSource random = RandomSource.create();
        PoseStack pose = new PoseStack();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        try (ByteBufferBuilder bytes =
                new ByteBufferBuilder(RenderType.translucent().bufferSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (Long2ObjectMap.Entry<BlockState> entry : states.long2ObjectEntrySet()) {
                BlockState state = entry.getValue();
                if (state.getRenderShape() != RenderShape.MODEL) {
                    continue;
                }
                at.set(entry.getLongKey());
                BakedModel model = dispatcher.getBlockModel(state);
                random.setSeed(state.getSeed(at));
                pose.pushPose();
                pose.translate(at.getX(), at.getY(), at.getZ());
                for (RenderType layer : model.getRenderTypes(state, random, ModelData.EMPTY)) {
                    dispatcher.renderBatched(state, at, getter, pose, builder, true, random, ModelData.EMPTY, layer);
                }
                pose.popPose();
            }
            MeshData mesh = builder.build();
            if (mesh == null) {
                return new ScenePasteGhost(null);
            }
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(mesh);
            VertexBuffer.unbind();
            return new ScenePasteGhost(buffer);
        }
    }

    /**
     * Drawn as the world's translucent blocks are, faint: from the camera's turn and projection, its smallest corner
     * {@code x, y, z} from the camera.
     */
    public void draw(Matrix4f modelView, Matrix4f projection, float x, float y, float z) {
        if (buffer == null) {
            return;
        }
        RenderType type = RenderType.translucent();
        type.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null) {
            RenderSystem.setShaderColor(1f, 1f, 1f, ALPHA);
            shader.setDefaultUniforms(
                    VertexFormat.Mode.QUADS,
                    modelView,
                    projection,
                    Minecraft.getInstance().getWindow());
            if (shader.CHUNK_OFFSET != null) {
                shader.CHUNK_OFFSET.set(x, y, z);
            }
            shader.apply();
            buffer.bind();
            buffer.draw();
            VertexBuffer.unbind();
            shader.clear();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        type.clearRenderState();
    }

    @Override
    public void close() {
        if (buffer != null) {
            buffer.close();
        }
    }

    /** The clip's blocks as a level, for faces between two of them to be left out; lit full, tinted as plains. */
    private record Getter(Long2ObjectMap<BlockState> states, Biome biome, ClientLevel level)
            implements BlockAndTintGetter {

        @Override
        public float getShade(Direction direction, boolean shade) {
            return level.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return level.getLightEngine();
        }

        @Override
        public int getBrightness(LightLayer layer, BlockPos pos) {
            return 15;
        }

        @Override
        public int getRawBrightness(BlockPos pos, int darkening) {
            return 15;
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return resolver.getColor(biome, pos.getX(), pos.getZ());
        }

        @Nullable
        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState state = states.get(pos.asLong());
            return state == null ? Blocks.AIR.defaultBlockState() : state;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return level.getMinBuildHeight();
        }
    }
}
