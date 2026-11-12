package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

/**
 * {@link MoveState} on the rollback wire — <b>the same schema a watcher's broadcast uses, asked for
 * everything instead of only the public part.</b>
 *
 * <p>There used to be two encoders. This one walked the block registry into NBT so that a
 * third-party block travelled without writing a codec; the component's {@code writeState} wrote two
 * fields by hand for the broadcast. The duplication was not the worst of it: <b>a block registered
 * by another mod worked perfectly in a correction and sent nothing at all to a watcher</b>, silently,
 * because only one of the two walked the registry. Now {@link MoveState#schema()} is the single
 * description and the two channels differ only in the mask they ask for —
 * {@link ESStateSchema#allMask()} here, because a replay has to reproduce state nobody watching has
 * any use for.
 *
 * <p>Bytes rather than a {@code CompoundTag}. A correction is sent on every disagreement, and the
 * tag version boxed every float and allocated a named compound per block to say twenty bytes.
 *
 * <p><b>Absence is no longer a case.</b> Every field is written every time, and a block the sender
 * never allocated writes its defaults — which is exactly what {@link MoveState#matches} already
 * means by a missing slot, so a replay compares the same way it did. What that removes is the old
 * rule "a block absent from the tag is cleared on the receiver", which existed because the tag could
 * omit things and had to say what omission meant.
 *
 * <p>⭐ <b>Position is here</b>, because it is in the state — as a pair of doubles and the transform
 * of whatever the body is standing on, so a correction says "you were <i>there on that boat</i>"
 * rather than naming a world coordinate the boat has since left. It used to be three doubles in the
 * {@link MoveCorrection} envelope instead; see {@link MoveState} for what that cost.
 */
public final class MoveStateCodec {

    private MoveStateCodec() {}

    public static byte[] write(MovementComponent mover) {
        ESStateSchema<MoveState> schema = mover.moveStateSchema();
        ESStateBytes out = new ESStateBytes(48);
        // the shape, then the state. Both ends run the same build, but they do not necessarily load
        // the same classes at the same moment — a block registers when its mode's class is first
        // touched, and a correction decoded against a schema one field shorter would put one
        // field's bytes into the next with nothing thrown
        out.varInt(schema.size());
        out.i16(schema.digest(schema.size()));
        schema.write(mover.state(), schema.allMask(), out);
        return out.toByteArray();
    }

    /**
     * Fills {@code into} from {@code bytes}, against {@code mover}'s shape.
     *
     * @return false when the sender described a shape this side does not share, in which case
     *         nothing was written. Dropping a correction is safe — another follows on the next
     *         disagreement — and decoding one field into another is not.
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
