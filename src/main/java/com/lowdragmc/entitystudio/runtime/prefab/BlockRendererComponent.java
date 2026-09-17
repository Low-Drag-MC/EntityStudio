package com.lowdragmc.entitystudio.runtime.prefab;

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
public class BlockRendererComponent extends ESComponent {

    public static final String TYPE = "block_renderer";

    /**
     * Null until an author picks one, which is also what a freshly added component draws: nothing.
     *
     * <p>⚠️ Null rather than {@code Blocks.AIR.defaultBlockState()} — see {@link ESComponent}'s note
     * on field initialisers.
     */
    @Nullable
    @Configurable(name = "entitystudio.renderer.block_state",
            tips = "entitystudio.renderer.block_state.tips")
    private BlockState blockState;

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
