package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlock;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * {@link MoveState} on the wire — <b>addressed by block id, never by index.</b>
 *
 * <p>{@code MoveStateBlockType.index()} is an array position assigned at registration, so it depends
 * on which mods registered first. Two installations that agree on every block can disagree on every
 * index, and a correction encoded positionally would then hand one feature another feature's state:
 * a mover whose jump budget is somebody else's coyote timer, simulating as something else, with
 * nothing thrown and nothing logged. The type already says this in its own javadoc; this class is
 * where it is obeyed.
 *
 * <p>The blocks themselves are written by {@code PersistedParser} over their annotated fields, so a
 * third-party block travels without writing any codec — the same bargain the component layer makes.
 * That is also why {@code core} is allowed to name the annotation packages.
 *
 * <p>Position is <b>not</b> here. A correction carries one, but it belongs to the entity rather than
 * to the state, and putting it in would give {@link MoveState} the second source of truth it exists
 * without — see {@link MoveSnapshot}.
 */
public final class MoveStateCodec {

    private static final String MODE = "mode";
    private static final String VELOCITY = "vel";
    private static final String YAW = "yaw";
    private static final String PITCH = "pitch";
    private static final String BLOCKS = "blocks";

    private MoveStateCodec() {
    }

    public static CompoundTag write(MoveState state, HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putString(MODE, state.modeId);
        tag.putFloat(VELOCITY + "x", state.velocity.x);
        tag.putFloat(VELOCITY + "y", state.velocity.y);
        tag.putFloat(VELOCITY + "z", state.velocity.z);
        tag.putFloat(YAW, state.yaw);
        tag.putFloat(PITCH, state.pitch);

        CompoundTag blocks = new CompoundTag();
        for (int i = 0; i < MoveStateBlocks.count(); i++) {
            MoveStateBlockType<?> type = MoveStateBlocks.byIndex(i);
            MoveStateBlock block = state.peek(type);
            if (block == null) {
                continue;   // this mover never needed it; absence is the message
            }
            blocks.put(type.id(), PersistedParser.serializeNBT(block, provider));
        }
        if (!blocks.isEmpty()) {
            tag.put(BLOCKS, blocks);
        }
        return tag;
    }

    /**
     * Fills {@code into} from {@code tag}.
     *
     * <p>Blocks absent from the tag are <b>cleared</b>, not left alone: the sender did not have them,
     * so a receiver that kept its own would be reconstructing a state the authority never occupied,
     * and the very next replay would diverge from it.
     */
    public static void read(CompoundTag tag, MoveState into, HolderLookup.Provider provider) {
        into.modeId = tag.getString(MODE);
        into.velocity.set(tag.getFloat(VELOCITY + "x"), tag.getFloat(VELOCITY + "y"),
                tag.getFloat(VELOCITY + "z"));
        into.yaw = tag.getFloat(YAW);
        into.pitch = tag.getFloat(PITCH);

        CompoundTag blocks = tag.getCompound(BLOCKS);
        for (int i = 0; i < MoveStateBlocks.count(); i++) {
            MoveStateBlockType<?> type = MoveStateBlocks.byIndex(i);
            if (blocks.contains(type.id())) {
                PersistedParser.deserializeNBT(blocks.getCompound(type.id()),
                        into.block(type), provider);
            } else {
                MoveStateBlock existing = into.peek(type);
                if (existing != null) {
                    existing.reset();
                }
            }
        }
    }
}
