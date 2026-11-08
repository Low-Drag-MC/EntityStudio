package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Draws <b>one block state</b> at its object's transform, centred on the object's origin.
 *
 * <p>Separate from {@link ItemRendererComponent} because a state is not an item: an item says "oak
 * log" and nothing more, a state says which way it is turned. Everything an author wants a block on
 * a character <i>for</i> lives in the part an item cannot express.
 *
 * <p>⭐ Drawn through {@code BlockRenderDispatcher}, so a chest, a sign and a bed draw too — NeoForge
 * routes those to the same renderer that draws them as items.
 */
public class BlockRendererComponent extends ESComponent implements BoundedRenderer {

    public static final String TYPE = "block_renderer";

    /**
     * <b>The block state it draws</b>, which way it is turned included; none draws nothing, as air would. ⚠️ Set on the
     * copy it is called on: nothing here replicates.
     */
    // Null until an author picks one, which is also what a freshly added component draws: nothing. ⚠️ Null rather than
    // Blocks.AIR.defaultBlockState() — see ESComponent's note on field initialisers.
    @Nullable
    @Configurable(name = "entitystudio.renderer.block_state",
            tips = "entitystudio.renderer.block_state.tips")
    @ScriptProperty(getter = "blockState", setter = "setBlockState", category = "es_rendering")
    private BlockState blockState;

    /** How it is bounded and culled (doc 62 §7) — Unreal's primitive component's bounds and cull settings. */
    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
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
    }
}
