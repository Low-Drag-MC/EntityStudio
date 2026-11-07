package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a driving client asked for, in the client's own terms.
 *
 * <p><b>A collection of typed blocks and nothing else.</b> Every field a request carries — where to
 * walk, where to look, whether jump is held — lives in a {@link MoveIntentBlock}; this class holds
 * the blocks and the number that names them. That is a stronger statement than {@link MoveState}
 * makes, and it is copied from the stronger statement Unreal makes: {@code FMoverInputCmdContext}
 * ({@code MoverSimulationTypes.h:187}) declares exactly one member, {@code FMoverDataCollection
 * InputCollection}, while {@code FMoverSyncState} keeps fixed members beside its collection.
 * {@code FCharacterDefaultInputs} is a block in that collection like any other — see
 * {@link CharacterIntentBlock}.
 *
 * <p>The reason it matters here is the one this project ran into: a prefab that wants a button
 * nobody anticipated used to have nowhere to put it. The fields were fixed, the wire format was
 * fixed, and the honest answer to "how do I make holding C go prone" was "edit six files in
 * {@code core}". Now it is "declare a block", and the request carries it end to end — authored,
 * recorded, sent, replayed — with no edit here at all.
 *
 * <p>No Minecraft in here, on purpose: everything this class and its blocks do — clamping hostile
 * numbers, turning a yaw into a direction — is arithmetic that can be wrong, and arithmetic that can
 * be wrong should be provable without a server.
 *
 * <p><b>{@link #seq} is what a correction names.</b> The client stamps each request with a number it
 * increments once per tick, applies it locally, and keeps it; the server applies each number exactly
 * once and reports back what it got. Without it there is nothing for "at that moment you were here"
 * to refer to, and every request looks like every other. It is the envelope rather than the content,
 * which is why it survived the move to blocks while every other field did not.
 *
 * <p><b>Treat an instance as immutable once built.</b> A predicting client keeps every request it
 * sent so a rollback can replay them, so mutating one after the fact rewrites history — the replay
 * would reach a state the original run never had. The two exceptions are both on freshly created
 * instances nobody else has seen: {@link MoveIntentBuilder#build} fills one in, and
 * {@link #sanitise()} scrubs one that has just come off a wire.
 */
public final class MoveIntent {

    /**
     * A request that asks for nothing, carrying no blocks — what an unsteered mover has.
     *
     * <p>⚠️ <b>Read only.</b> It is shared, and {@link #block} <i>creates</i>: one call on this
     * would give every "nothing was asked for" in the process somebody else's button. Emptying a
     * request you own is {@link #clear}; comparing against nothing is {@link #matches}.
     */
    public static final MoveIntent NONE = new MoveIntent(-1);

    private static ESStateSchema<MoveIntent> schema;
    private static int schemaGeneration = -1;

    /**
     * <b>The one description of a request on the wire.</b>
     *
     * <p><b>One field</b>, holding a presence list and then only the blocks in it, each identified
     * by its position in the {@linkplain MoveIntentBlocks#sorted() id ordering} — by id and not by
     * registration order, because two installations that agree on every block can still have loaded
     * them in different orders.
     *
     * <p>Every field of a block that <i>is</i> carried is written
     * ({@link ESStateSchema#allMask()}), so the {@code NET}/{@code SAVE} flags a block declares are
     * not consulted: a request has one channel and the server has to reproduce a simulation the
     * client already ran, so there is no such thing as a field of a request that is somebody else's
     * business.
     *
     * <p>⚠️ <b>It used to fold every registered block's fields in flat.</b> A lift, a cutscene rig
     * and an AI dragon have no stick and no crouch, and sent a character block's five floats and a
     * flag word regardless — on every move, three times over, twenty times a second. It also put
     * every block anybody registers under one {@link ESStateSchema#MAX_FIELDS} ceiling of 64;
     * a block's fields are now counted against its own schema, and this one holds a single field.
     */
    public static synchronized ESStateSchema<MoveIntent> schema() {
        int generation = ESStateSchema.generation();
        if (schema == null || schemaGeneration != generation) {
            var builder = ESStateSchema.<MoveIntent>builder();
            // ⚠️ ONE field carrying a presence list and only the blocks in it — not a flattening of
            // every registered block. A lift, a cutscene rig and an AI dragon have no stick and no
            // crouch, and used to send a character block's five floats and a flag word anyway, on
            // every move, three times over (MoveBatch repeats for redundancy), twenty times a
            // second. Simpler than MoveState's split because a request has one channel: everything
            // in it travels, so there is nothing to partition by flag.
            builder.custom("blocks", ESStateField.NET | ESStateField.SAVE,
                    MoveIntent::writeBlocks, MoveIntent::readBlocks);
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
     * Reads them, and <b>clears the ones the sender did not send</b>.
     *
     * <p>A request is the complete statement of what was asked for that tick, so a block kept
     * because the receiver happened to hold one is a button the sender never pressed — reproduced
     * only on the machine that had once seen it pressed, which is the shape of a desync that reads
     * as a network fault.
     *
     * <p>⚠️ An index this side does not know is <b>fatal to the message</b> rather than skipped: the
     * bytes after it belong to a block of unknown width. {@code MoveBatch} already refuses a message
     * whose shape it does not share, which costs one tick of input and nothing else.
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
    private static <T extends MoveIntentBlock> void writeOne(MoveIntentBlockType<T> type,
                                                             MoveIntentBlock block, ESStateOut out) {
        type.schema().write((T) block, type.schema().allMask(), out);
    }

    @SuppressWarnings("unchecked")
    private static <T extends MoveIntentBlock> void readOne(MoveIntentBlockType<T> type,
                                                            MoveIntentBlock block, ESStateIn in) {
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
     * The tick this request is the input for.
     *
     * <p>Not final only so {@link #withSeq} can stamp a copy; nothing renumbers a request in place,
     * because a redundant resend that shared blocks with the recorded original would let the two
     * drift apart.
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
     * This request's slice of the named kind, created if it does not carry one yet.
     *
     * <p>Typed, and reached through a registered type rather than an index the caller picked, so two
     * independently written features cannot claim the same storage.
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
                continue;   // its own ask is the later one
            }
            block(MoveIntentBlocks.byIndex(i)).copyFrom(theirs);
        }
    }

    /**
     * Empties this — back to asking for nothing at all.
     *
     * <p>Keeps the allocated block objects out of the way rather than reusing them, because a
     * half-cleared block is worse than a fresh one: {@link #matches} would report a request that
     * carries a stale slot as different from the empty one it is supposed to be.
     */
    public void clear(int seq) {
        this.seq = seq;
        java.util.Arrays.fill(blocks, null);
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

    /**
     * Forces every block into a range the simulation can survive — see
     * {@link MoveIntentBlock#sanitise()}.
     *
     * <p>In place, and the caller is {@code ServerPrediction.receive}: one place trusts nothing,
     * rather than one place per way in. This used to return a new value, which read as safer and was
     * not — a caller that forgot to use the result got the unsanitised one and nothing said so.
     */
    public void sanitise() {
        for (MoveIntentBlock block : blocks) {
            if (block != null) {
                block.sanitise();
            }
        }
    }

    /**
     * Exact comparison, ignoring {@link #seq} — which is the only thing two resends of one tick's
     * input differ in.
     *
     * <p><b>Nothing in the runtime calls this today</b>, and the honest reason to keep it is that it
     * is the only statement of what "these two requests are the same" means, and that statement is
     * not obvious: an absent block and one holding its defaults are <i>equal</i>, because both mean
     * "asked for nothing". Every equality on this path — folding a redundant resend, asserting a
     * replay reproduced its original — has to agree with that or it will report a difference where a
     * request merely took a different route to the same meaning. Its javadoc used to claim two
     * callers that do not exist; the tests are the callers.
     */
    public boolean matches(MoveIntent other) {
        int width = Math.max(blocks.length, other.blocks.length);
        for (int i = 0; i < width; i++) {
            MoveIntentBlock mine = i < blocks.length ? blocks[i] : null;
            MoveIntentBlock theirs = i < other.blocks.length ? other.blocks[i] : null;
            if (mine == null || theirs == null) {
                // one of them never carried this block. That is only a difference if the other one
                // holds something other than its starting value — which is what defaults() is. Read
                // only, and only read here: allocating a fresh block to compare against would be a
                // per-slot allocation on the one path that exists to be cheap.
                MoveIntentBlock present = mine == null ? theirs : mine;
                if (present != null && !present.matches(MoveIntentBlocks.byIndex(i).defaults())) {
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
     * Turns this request into intent on a mover. <b>Both ends of the connection call this.</b>
     *
     * <p>Prediction is the client computing what the server is about to compute, so the two have to
     * agree exactly — and the cheapest way to guarantee that is one implementation rather than two
     * that look alike. A client that set the flags in a different order, or skipped the control
     * rotation, or converted the push itself, would diverge every tick and be corrected every tick,
     * and the code would read as correct on both sides.
     *
     * <p><b>Two halves, and only one of them is about legs.</b> Every block is handed over first, so
     * a mode can read the one its own feature declared; then the character block — if this request
     * carries one — is translated into the universal intent the solver reads. A request with no
     * character block is not an error: a lift or a cutscene rig has no stick and no crouch.
     *
     * <p><b>No shared buffer.</b> There was one, on the argument that "the server calls this on the
     * server thread and a client on the client thread, and no process is both" — false for every
     * single-player world, where an integrated server runs in the same JVM as the client that is
     * also calling this to predict. Two threads writing one {@code Vector3f} produces a push that is
     * neither request's, intermittently. One small allocation per driven entity per tick is not
     * worth reasoning about.
     */
    public void applyTo(MoveTarget mover) {
        mover.receiveIntentBlocks(this);

        CharacterIntentBlock character = peek(CharacterIntentBlock.TYPE);
        if (character == null) {
            return;
        }
        if (character.has(MoveFlags.LOOK)) {
            // Only when somebody was actually looking. The yaw travels either way — it is the frame
            // forward/strafe were measured in and the push cannot be reconstructed without it — but
            // latching it as a control rotation when it is merely the body's own facing makes every
            // mover in the world report itself as steered — which turns LeashedTurnGenerator into
            // "may not turn away from where you already are", and an aim offset into a permanent
            // zero.
            mover.setControlRotation(character.yaw, character.pitch);
        }
        // ⭐ Base-relative input back into world space, against how far the live base is turned NOW —
        // on the client's first run, the server a round trip later, and a replay alike: bases are
        // not rewound, so a replay reads today's facing, not the replayed tick's. Unreal's
        // GetMoveInput_WorldSpace / GetOrientationIntentDir_WorldSpace
        // (MoverDataModelTypes.cpp:28-51), including its fallback: a base that cannot be found
        // leaves the input as it came, i.e. read as world space.
        float baseYaw = 0f;
        if (character.usingMovementBase) {
            float found = mover.movementBaseYaw(character.movementBaseKind, character.movementBaseKey,
                    character.movementBasePart);
            baseYaw = Float.isNaN(found) ? 0f : found;
            mover.baseRelativeApplied(baseYaw);
        }
        // ⭐ And out of the body's own frame (doc 43): a request says "forward", "the way I am
        // looking", measured against the body's up — which is the world's until something turns it
        // — and the mover takes world directions. The up of the tick being simulated, on every end
        // alike, as the base's yaw above is.
        Vector3f up = mover.upDirection(new Vector3f());
        Vector3f facing = new Vector3f(character.orientationIntent);
        MovementUtils.rotateYaw(facing, baseYaw);
        mover.setOrientationIntent(MovementUtils.localToWorld(up, facing));
        // The whole word, absolutely. It used to be four named bits, which meant a button added later
        // could be authored, sent and recorded, and then silently never reached the solver. LOOK is
        // masked out because the call above is already the authoritative statement of it, and the
        // mover rebuilds that bit from what it was told rather than from what it was passed.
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
     * The part of a mover a request can reach.
     *
     * <p>An interface rather than the component itself because {@link MoveIntent} lives in
     * {@code core}, which may not name anything that touches Minecraft. It is also the honest
     * surface: a request is allowed to say where to go, what is being held down, and what its own
     * features asked for — and nothing else.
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
        default void baseRelativeApplied(float baseYaw) {
        }

        /**
         * The body's up — the frame a request's directions are measured in (doc 43). The world's
         * unless the body's gravity was turned.
         */
        default Vector3f upDirection(Vector3f dest) {
            return dest.set(0f, 1f, 0f);
        }

        /**
         * Hands over every block the request carries, so a mode can read the one its own feature
         * declared.
         *
         * <p>Copied rather than referenced: the request is kept for replay and the mover's copy is
         * overwritten every tick, so sharing the objects would have a replay advance the very
         * request it might need to replay again.
         */
        void receiveIntentBlocks(MoveIntent intent);
    }
}
