package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * {@link MoveState} on the rollback wire: the same schema a watcher's broadcast uses, asked for everything
 * ({@link ESStateSchema#allMask()}) instead of only the public part, because a replay must reproduce state no watcher
 * needs. One description ({@link MoveState#schema()}) for both channels: when there were two encoders, a block
 * registered by another mod travelled in a correction and silently sent nothing to a watcher.
 *
 * <p>Bytes rather than a {@code CompoundTag}: corrections are frequent, and the tag boxed every float and allocated a
 * named compound per block.
 *
 * <p>Every field is written every time; a block the sender never allocated writes its defaults, which is what
 * {@link MoveState#matches} means by a missing slot, so absence is not a case.
 *
 * <p>Position is here because it is in the state, with whatever the body is standing on, so a correction says "you
 * were there on that boat" rather than a world coordinate the boat has since left.
 */
public final class MoveStateCodec {

    private MoveStateCodec() {}

    public static byte[] write(MovementComponent mover) {
        ESStateSchema<MoveState> schema = mover.moveStateSchema();
        ESStateBytes out = new ESStateBytes(48);
        // the shape, then the state. Both ends run the same build but may not have loaded the same classes yet (a
        // block registers when its mode's class is first touched), and decoding against a schema one field shorter
        // would put one field's bytes into the next with nothing thrown
        out.varInt(schema.size());
        out.i16(schema.digest(schema.size()));
        schema.write(mover.state(), schema.allMask(), out);
        return out.toByteArray();
    }

    /**
     * Fills {@code into} from {@code bytes}, against {@code mover}'s shape.
     *
     * @return false when the sender described a shape this side does not share, and nothing was written. Dropping a
     *         correction is safe (another follows on the next disagreement); decoding one field into another is not.
     */
    public static boolean read(byte[] bytes, MovementComponent mover, MoveState into) {
        ESStateSchema<MoveState> schema = mover.moveStateSchema();
        ESStateBytes in = ESStateBytes.reading(bytes);
        int fields = in.varInt();
        short digest = (short) in.i16();
        if (fields != schema.size() || schema.digest(fields) != digest) {
            EntityStudio.LOGGER.error(
                    "[es] a movement correction was written against {} fields "
                            + "whose shape this side does not share — dropping it rather than decoding it "
                            + "into the wrong ones",
                    fields);
            return false;
        }
        schema.read(into, schema.allMask(), in);
        return true;
    }
}
