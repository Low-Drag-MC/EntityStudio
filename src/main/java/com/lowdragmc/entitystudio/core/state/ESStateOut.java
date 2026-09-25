package com.lowdragmc.entitystudio.core.state;

/**
 * Where a replicated field puts its bytes.
 *
 * <p>An interface rather than {@code FriendlyByteBuf} for one reason that is not taste: the fields
 * being written belong to {@code core}, which may not name Minecraft — {@code CharacterMoveBlock}
 * declares its own wire format and lives beside the solver. The concrete sink is
 * {@link ESStateBytes}, which is pure Java, so the whole encoder is exercised by plain JUnit rather
 * than only by a running game.
 *
 * <p>Every method is primitive. That is the point: the mechanism this replaces boxed a {@code float}
 * on the way in ({@code SynchedEntityData.set} compares with {@code ObjectUtils.notEqual}), copied
 * it ({@code EntityDataSerializer.copy}), and allocated a record to carry it. Nothing here allocates
 * except {@link #utf} and {@link #bytes}, which have to.
 */
public interface ESStateOut {

    void bool(boolean value);

    /** One byte. The caller is responsible for the value fitting. */
    void i8(int value);

    void i16(int value);

    void i32(int value);

    /** LEB128. One byte below 128, which is what almost every count and index is. */
    void varInt(int value);

    void varLong(long value);

    void f32(float value);

    void f64(double value);

    void utf(String value);

    /** Raw bytes, length-prefixed, for a field that carries something self-describing. */
    void bytes(byte[] value, int offset, int length);

    /**
     * Whether these bytes are going to disk rather than over the network. A registry position is a
     * fine thing to send — both ends registered the same list — and a wrong thing to save: the next
     * load may have a mod more or less, and the position names another kind.
     */
    default boolean onDisk() {
        return false;
    }
}
