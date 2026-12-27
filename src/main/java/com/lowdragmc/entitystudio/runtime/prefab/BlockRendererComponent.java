package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Draws one block state at its object's transform, centred on the object's origin.
 *
 * <p>Separate from {@link ItemRendererComponent} because a state is not an item: an item says "oak log", a state also
 * says which way it is turned, which is what an author wants a block on a character for.
 *
 * <p>Drawn through {@code BlockRenderDispatcher}, so a chest, a sign and a bed draw too: NeoForge routes those to the
 * renderer that draws them as items.
 */
public class BlockRendererComponent extends ESComponent implements BoundedRenderer, PerspectiveRenderer {

    public static final String TYPE = "block_renderer";

    /**
     * The block state it draws, which way it is turned included; none draws nothing, as air would. Set on the copy it
     * is called on, and sent to clients from the server while Replicates is on.
     */
    // null until an author picks one, so a fresh component draws nothing; null rather than
    // Blocks.AIR.defaultBlockState() (see ESComponent's note on field initialisers)
    @Nullable
    @Configurable(name = "es.renderer.block_state", tips = "es.renderer.block_state.tips")
    @ScriptProperty(getter = "blockState", setter = "setBlockState", category = "es_rendering")
    private BlockState blockState;

    /** Where the block takes the level's light from: see {@link LightSampling}. */
    @Configurable(name = "es.renderer.light_sampling", tips = "es.block_renderer.light_sampling.tips")
    private LightSampling lightSampling = LightSampling.AUTO;

    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Configurable(name = "es.perspective", tips = "es.perspective.tips", subConfigurable = true)
    private final PerspectiveSettings perspective = new PerspectiveSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

    public PerspectiveSettings perspectiveSettings() {
        return perspective;
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return perspective.thirdPerson;
    }

    @Override
    public FirstPersonRender firstPersonRender() {
        return perspective.firstPerson;
    }

    @Override
    public String type() {
        return TYPE;
    }

    /** The state to draw, or null for "none chosen" — which draws nothing, as air would. */
    @Nullable
    public BlockState blockState() {
        return blockState;
    }

    public void setBlockState(@Nullable BlockState blockState) {
        this.blockState = blockState;
        markStateDirty();
    }

    public LightSampling lightSampling() {
        return lightSampling;
    }

    /** Sets where the block takes the level's light from. A change on this renderer only: not sent to the other side. */
    @ConfigSetter(field = "lightSampling")
    public void setLightSampling(@Nullable LightSampling sampling) {
        lightSampling = sampling == null ? LightSampling.AUTO : sampling;
    }

    /** The state, by its id, while Replicates is on; 0 for none. */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(BlockRendererComponent.class)
                .varInt(
                        "block",
                        ESStateField.OPT_IN,
                        c -> c.blockState == null ? 0 : Block.getId(c.blockState) + 1,
                        (c, id) -> c.setBlockState(id <= 0 ? null : Block.stateById(id - 1)));
    }
}
