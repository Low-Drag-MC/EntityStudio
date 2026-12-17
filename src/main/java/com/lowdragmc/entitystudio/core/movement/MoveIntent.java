package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a driving client asked for, in the client's own terms.
 *
 * <p>A collection of typed blocks and nothing else: every field a request carries (where to walk, where to look,
 * whether jump is held) lives in a {@link MoveIntentBlock}, and this holds the blocks and the number that names them.
 * Stronger than {@link MoveState}, as Unreal's is: {@code FMoverInputCmdContext} declares exactly one member,
 * {@code FMoverDataCollection InputCollection}, while {@code FMoverSyncState} keeps fixed members beside its
 * collection. {@code FCharacterDefaultInputs} is a block like any other ({@link CharacterIntentBlock}). With fixed
 * fields and a fixed wire format, "make holding C go prone" meant editing six files in {@code core}; now it is
 * "declare a block", carried end to end (authored, recorded, sent, replayed) with no edit here.
 *
 * <p>No Minecraft here, on purpose: clamping hostile numbers and turning a yaw into a direction is arithmetic that
 * can be wrong, and should be provable without a server.
 *
 * <p>{@link #seq} is what a correction names. The client stamps each request with a number it increments once per
 * tick, applies it locally and keeps it; the server applies each number exactly once and reports back what it got.
 * Without it "at that moment you were here" refers to nothing. It is the envelope, not the content, which is why it is
 * not in a block.
 *
 * <p>Treat an instance as immutable once built. A predicting client keeps every request it sent so a rollback can
 * replay them, and mutating one rewrites history. The two exceptions are on fresh instances nobody else has seen:
 * {@link MoveIntentBuilder#build} fills one in, and {@link #sanitise()} scrubs one just off a wire.
 */
public final class MoveIntent {

    /**
     * A request that asks for nothing, carrying no blocks — what an unsteered mover has.
     *
     * <p>Read only. It is shared, and {@link #block} creates: one call on this would give every "nothing was asked
     * for" in the process somebody else's button. Emptying a request you own is {@link #clear}; comparing against
     * nothing is {@link #matches}.
     */
    public static final MoveIntent NONE = new MoveIntent(-1);

    private static ESStateSchema<MoveIntent> schema;
    private static int schemaGeneration = -1;

    /**
     * The one description of a request on the wire: one field, a presence list and then only the blocks in it, each
     * named by its position in the {@linkplain MoveIntentBlocks#sorted() id ordering} (not registration order: two
     * installations with the same blocks may have loaded them in different orders).
     *
     * <p>Every field of a carried block is written ({@link ESStateSchema#allMask()}), so a block's {@code NET} and
     * {@code SAVE} flags are not consulted: a request has one channel, and the server must reproduce a simulation the
     * client already ran.
     *
     * <p>Not every registered block's fields folded in flat, as it once was: a lift, a cutscene rig and an AI dragon
     * have no stick and no crouch, yet sent a character block's five floats and a flag word on every move, three times
     * over ({@code MoveBatch} repeats for redundancy), twenty times a second, and every block shared one
     * {@link ESStateSchema#MAX_FIELDS} ceiling of 64. A block's fields now count against its own schema.
     */
    public static synchronized ESStateSchema<MoveIntent> schema() {
        int generation = ESStateSchema.generation();
        if (schema == null || schemaGeneration != generation) {
            var builder = ESStateSchema.<MoveIntent>builder();
            // one field, not MoveState's split by flag: everything in a request travels
            builder.custom(
                    "blocks", ESStateField.NET | ESStateField.SAVE, MoveIntent::writeBlocks, MoveIntent::readBlocks);
            schema = builder.build();
            schemaGeneration = generation;
        }
        return schema;
    }

    /** Which blocks this request carries, by position in the id ordering, each followed by its fields. */
    private static void writeBlocks(MoveIntent intent, ESStateOut out) {
        List<MoveIntentBlockType<?>> sorted = MoveIntentBlocks.sorted();
        int count = 0;
        for (MoveIntentBlockType<?> type : sorted) {
            if (intent.peek(type) != null) {
                count++;
            }
        }
        out.varInt(count);
        for (int i = 0; i < sorted.size(); i++) {
            MoveIntentBlockType<?> type = sorted.get(i);
            MoveIntentBlock block = intent.peek(type);
            if (block != null) {
                out.varInt(i);
                writeOne(type, block, out);
            }
        }
    }

    /**
     * Reads them, and clears the ones the sender did not send: a request is the complete statement of a tick, and a
     * block kept because the receiver happened to hold one is a button the sender never pressed, reproduced only on
     * the machine that once saw it pressed — a desync that reads as a network fault.
     *
     * <p>An index this side does not know is fatal to the message rather than skipped: the bytes after it belong to a
     * block of unknown width. {@code MoveBatch} already refuses a message whose shape it does not share, which costs
     * one tick of input.
     */
    private static void readBlocks(MoveIntent intent, ESStateIn in) {
        List<MoveIntentBlockType<?>> sorted = MoveIntentBlocks.sorted();
        int count = in.varInt();
        boolean[] present = new boolean[sorted.size()];
        for (int i = 0; i < count; i++) {
            int index = in.varInt();
            if (index < 0 || index >= sorted.size()) {
                throw new IllegalStateException("a movement request names block " + index
                        + " and this side knows " + sorted.size() + " — the bytes after it belong "
                        + "to a block of unknown width, so there is no safe way to continue");
            }
            present[index] = true;
            MoveIntentBlockType<?> type = sorted.get(index);
            readOne(type, intent.block(type), in);
        }
        for (int i = 0; i < sorted.size(); i++) {
            if (!present[i]) {
                intent.clearBlock(sorted.get(i));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends MoveIntentBlock> void writeOne(
            MoveIntentBlockType<T> type, MoveIntentBlock block, ESStateOut out) {
        type.schema().write((T) block, type.schema().allMask(), out);
    }

    @SuppressWarnings("unchecked")
    private static <T extends MoveIntentBlock> void readOne(
            MoveIntentBlockType<T> type, MoveIntentBlock block, ESStateIn in) {
        type.schema().read((T) block, type.schema().allMask(), in);
    }

    /** Forgets a block entirely — what a request naming fewer blocks than we hold means. */
    private void clearBlock(MoveIntentBlockType<?> type) {
        int index = type.index();
        if (index < blocks.length) {
            blocks[index] = null;
        }
    }

    /**
     * The tick this request is the input for. Not final only so {@link #withSeq} can stamp a copy; nothing renumbers a
     * request in place, since a redundant resend sharing blocks with the recorded original would let the two drift.
     */
    private int seq;

    /** Blocks, indexed by {@link MoveIntentBlockType#index()}; null where this asked for nothing. */
    private MoveIntentBlock[] blocks = new MoveIntentBlock[0];

    public MoveIntent(int seq) {
        this.seq = seq;
    }

    public int seq() {
        return seq;
    }

    /**
     * This request's slice of the named kind, created if it does not carry one yet. Through a registered type rather
     * than a caller-picked index, so two independently written features cannot claim the same storage.
     */
    @SuppressWarnings("unchecked")
    public <T extends MoveIntentBlock> T block(MoveIntentBlockType<T> type) {
        int index = type.index();
        if (index >= blocks.length) {
            MoveIntentBlock[] grown = new MoveIntentBlock[MoveIntentBlocks.count()];
            System.arraycopy(blocks, 0, grown, 0, blocks.length);
            blocks = grown;
        }
        MoveIntentBlock block = blocks[index];
        if (block == null) {
            block = type.create();
            blocks[index] = block;
        }
        return (T) block;
    }

    /** The slice, or null when this request carries none. Avoids creating it just to look. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MoveIntentBlock> T peek(MoveIntentBlockType<T> type) {
        int index = type.index();
        return index < blocks.length ? (T) blocks[index] : null;
    }

    /** Takes the slice out, so this request carries none of it — for a block whose presence is what it says. */
    public void remove(MoveIntentBlockType<?> type) {
        int index = type.index();
        if (index < blocks.length) {
            blocks[index] = null;
        }
    }

    /** Same request, different number — what redundant resends of one tick's input are. */
    public MoveIntent withSeq(int seq) {
        MoveIntent copy = copy();
        copy.seq = seq;
        return copy;
    }

    public MoveIntent copy() {
        MoveIntent copy = new MoveIntent(seq);
        copy.copyFrom(this);
        return copy;
    }

    /** A copy of what this holds, without what it asks once ({@link MoveIntentBlock#once}): this run again on a frame that did not come. */
    public MoveIntent heldOnly() {
        MoveIntent copy = copy();
        for (int i = 0; i < copy.blocks.length; i++) {
            if (copy.blocks[i] != null && copy.blocks[i].once()) {
                copy.blocks[i] = null;
            }
        }
        return copy;
    }

    /** Whether this asks anything once ({@link MoveIntentBlock#once}). */
    public boolean asksOnce() {
        for (MoveIntentBlock block : blocks) {
            if (block != null && block.once()) {
                return true;
            }
        }
        return false;
    }

    /**
     * What {@code dropped} — a request that will not be run — asked once and this does not ask itself, handed on to this:
     * a START it carried starts the move a frame late rather than never. Only on a request nobody else has seen yet.
     */
    public void takeOnceFrom(MoveIntent dropped) {
        for (int i = 0; i < dropped.blocks.length; i++) {
            MoveIntentBlock theirs = dropped.blocks[i];
            if (theirs == null || !theirs.once()) {
                continue;
            }
            MoveIntentBlock mine = i < blocks.length ? blocks[i] : null;
            if (mine != null && mine.once()) {
                continue; // its own ask is the later one
            }
            block(MoveIntentBlocks.byIndex(i)).copyFrom(theirs);
        }
    }

    /**
     * Empties this, back to asking for nothing. Drops the block objects rather than reusing them: a half-cleared block
     * would make {@link #matches} report a request carrying a stale slot as different from the empty one it should be.
     */
    public void clear(int seq) {
        this.seq = seq;
        Arrays.fill(blocks, null);
    }

    public void copyFrom(MoveIntent other) {
        seq = other.seq;
        // including emptying a slot the source never carried: ours must not survive the copy, or a
        // replay would reproduce a request that was never made. See MoveIntentBlocks.mirror
        blocks = MoveIntentBlocks.mirror(blocks, other.blocks);
    }

    /** The raw slots, for {@link MoveIntentBlocks#mirror}. Package-private; nothing else may index. */
    MoveIntentBlock[] blocks() {
        return blocks;
    }

    /** Takes over {@code from}'s slots, as {@link #copyFrom} does: how a frame's input writes its blocks as a request's. */
    void mirrorBlocks(MoveIntentBlock[] from) {
        blocks = MoveIntentBlocks.mirror(blocks, from);
    }

    /**
     * Forces every block into a range the simulation can survive — see {@link MoveIntentBlock#sanitise()}.
     *
     * <p>Called by {@code ServerPrediction.receive}: one place trusts nothing, rather than one per way in. In place,
     * because returning a new value let a caller that forgot the result use the unsanitised one silently.
     */
    public void sanitise() {
        for (MoveIntentBlock block : blocks) {
            if (block != null) {
                block.sanitise();
            }
        }
    }

    /**
     * Exact comparison, ignoring {@link #seq}, the only thing two resends of one tick's input differ in.
     *
     * <p>Nothing in the runtime calls this (the tests do); it is kept as the one statement of what "the same request"
     * means, which is not obvious: an absent block and one holding its defaults are equal, both meaning "asked for
     * nothing". Every equality on this path (folding a redundant resend, asserting a replay reproduced its original)
     * has to agree, or it reports a difference where a request took another route to the same meaning.
     */
    public boolean matches(MoveIntent other) {
        int width = Math.max(blocks.length, other.blocks.length);
        for (int i = 0; i < width; i++) {
            MoveIntentBlock mine = i < blocks.length ? blocks[i] : null;
            MoveIntentBlock theirs = i < other.blocks.length ? other.blocks[i] : null;
            if (mine == null || theirs == null) {
                // one never carried this block: a difference only if the other holds something but its defaults
                // (read only, so comparing allocates no fresh block)
                MoveIntentBlock present = mine == null ? theirs : mine;
                if (present != null
                        && !present.matches(MoveIntentBlocks.byIndex(i).defaults())) {
                    return false;
                }
                continue;
            }
            if (!mine.matches(theirs)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Turns this request into intent on a mover. Both ends of the connection call this: prediction is the client
     * computing what the server is about to, and one implementation is the cheapest way to make them agree exactly.
     * Two that look alike (flags set in another order, the control rotation skipped, the push converted differently)
     * diverge and are corrected every tick while reading as correct on both sides.
     *
     * <p>Every block is handed over first, so a mode can read the one its own feature declared; then the character
     * block, if any, is translated into the universal intent the solver reads. No character block is not an error: a
     * lift or a cutscene rig has no stick and no crouch.
     *
     * <p>No shared buffer: in single player the integrated server runs in the same JVM as the client predicting with
     * this, and two threads writing one {@code Vector3f} make a push that is neither request's, intermittently.
     */
    public void applyTo(MoveTarget mover) {
        mover.receiveIntentBlocks(this);

        CharacterIntentBlock character = peek(CharacterIntentBlock.TYPE);
        if (character == null) {
            return;
        }
        if (character.has(MoveFlags.LOOK)) {
            // only when somebody was actually looking. The yaw travels either way (the frame forward/strafe were
            // measured in), but latched as a control rotation when it is merely the body's own facing, every mover
            // reports itself steered: LeashedTurnGenerator becomes "may not turn away from where you are", and an
            // aim offset a permanent zero
            mover.setControlRotation(character.yaw, character.pitch);
        }
        // Base-relative input back into world space, against how far the live base is turned now — on the client's
        // first run, the server a round trip later, and a replay alike: bases are not rewound, so a replay reads
        // today's facing. Unreal's GetMoveInput_WorldSpace / GetOrientationIntentDir_WorldSpace, including the
        // fallback: a base that cannot be found leaves the input read as world space.
        float baseYaw = 0f;
        if (character.usingMovementBase) {
            float found = mover.movementBaseYaw(
                    character.movementBaseKind, character.movementBaseKey, character.movementBasePart);
            baseYaw = Float.isNaN(found) ? 0f : found;
            mover.baseRelativeApplied(baseYaw);
        }
        // and out of the body's own frame (doc 43): a request's "forward" and "the way I am looking" are measured
        // against the body's up, and the mover takes world directions. The up of the tick being simulated, on every
        // end alike, as the base's yaw above is
        Vector3f up = mover.upDirection(new Vector3f());
        Vector3f facing = new Vector3f(character.orientationIntent);
        MovementUtils.rotateYaw(facing, baseYaw);
        mover.setOrientationIntent(MovementUtils.localToWorld(up, facing));
        // the whole word, absolutely: as four named bits, a button added later was authored, sent and recorded, then
        // silently never reached the solver. LOOK is masked out: the call above is the authoritative statement of
        // it, and the mover rebuilds that bit from what it was told
        mover.setIntentFlags(character.flags & ~MoveFlags.LOOK);
        mover.setSuggestedMovementMode(character.suggestedMovementMode);

        if (character.moveInputType == MoveInputType.VELOCITY) {
            // always, zero included: a velocity of zero is "stop", not "nothing asked"
            Vector3f velocity = new Vector3f(character.velocity);
            MovementUtils.rotateYaw(velocity, baseYaw);
            mover.setVelocityInput(MovementUtils.localToWorld(up, velocity));
        } else if (!character.isIdle()) {
            Vector3f push = character.worldPush(new Vector3f());
            MovementUtils.rotateYaw(push, baseYaw);
            mover.addInputVector(MovementUtils.localToWorld(up, push));
        }
    }

    /**
     * The part of a mover a request can reach: an interface because {@code core} may not name anything that touches
     * Minecraft, and the honest surface, since a request may say where to go, what is held down and what its own
     * features asked for, and nothing else.
     */
    public interface MoveTarget {
        void setControlRotation(float yaw, float pitch);

        /** @param direction world space; zero = "no intent to change facing" this tick */
        void setOrientationIntent(Vector3fc direction);

        /** Assigns this tick's intent flags outright — the producer is authoritative for all of them. */
        void setIntentFlags(int flags);

        void addInputVector(Vector3fc push);

        /** World space, blocks per second — see {@link MoveInputType#VELOCITY}. */
        void setVelocityInput(Vector3fc velocity);

        /** Empty for none — see {@code MoveInput.suggestedMovementMode}. */
        void setSuggestedMovementMode(String modeId);

        /**
         * How far the movement base so named is turned about this body's up, as a yaw in degrees — or
         * {@code NaN} when it cannot be found, which reads a base-relative request as world space.
         */
        float movementBaseYaw(int baseKind, long baseKey, int basePart);

        /** The base yaw the request was just turned into world space against — {@code MoveInput.baseYawApplied}. */
        default void baseRelativeApplied(float baseYaw) {}

        /**
         * The body's up — the frame a request's directions are measured in (doc 43). The world's
         * unless the body's gravity was turned.
         */
        default Vector3f upDirection(Vector3f dest) {
            return dest.set(0f, 1f, 0f);
        }

        /**
         * Hands over every block the request carries, so a mode can read the one its own feature declared. Copied,
         * not referenced: the request is kept for replay and the mover's copy is overwritten every tick, so shared
         * objects would have a replay advance the very request it may need to replay again.
         */
        void receiveIntentBlocks(MoveIntent intent);
    }
}
