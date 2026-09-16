package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Draws <b>one block state</b> at its object's transform, centred on the object's origin.
 *
 * <p>Separate from {@link ItemRendererComponent} because a state is not an item: an item can say
 * "oak log" and nothing more, while a state says which way the log is turned, whether the lamp is
 * lit, which half the slab is and how full the cauldron is. Everything an author would want a block
 * on a character <i>for</i> — a shield of packed ice, a lantern, a turned log strapped to a back —
 * lives in the part an item cannot express.
 *
 * <p>Drawn through Minecraft's own {@code BlockRenderDispatcher}, so a block whose look comes from a
 * block entity (a chest, a sign, a bed) draws correctly too: NeoForge routes those to the same
 * renderer that draws them as items. A block with nothing to draw — air, a block that only exists as
 * a block entity — draws nothing.
 */
public class BlockRendererComponent extends ESComponent {

    public static final String TYPE = "block_renderer";

    /**
     * <b>Null until an author picks one</b>, which is also what a freshly added component draws:
     * nothing. That is the same choice {@link MeshRendererBase} makes with an empty mesh reference,
     * and for the same reason — arriving at a picture nobody asked for is worse than arriving at
     * none.
     *
     * <p>⚠️ Null rather than {@code Blocks.AIR.defaultBlockState()}, which is what it looks like it
     * should be — see {@link ESComponent}'s note on field initialisers. LDLib2 persists and restores
     * a null field as one, so nothing is lost by saying so.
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
