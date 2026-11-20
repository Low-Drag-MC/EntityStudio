package com.lowdragmc.entitystudio.core.state;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A growable byte buffer that is both {@link ESStateOut} and {@link ESStateIn}.
 *
 * <p>The only byte sink there is. The broadcast, the correction RPC, a custom field's saved bytes and the scratch used
 * to decide whether a field changed all encode through this one class, and the network layer copies the finished
 * bytes into whatever packet is carrying them; a save's named values go through {@link ESStateValues} instead. One
 * encoder was the point: the shape this replaces had {@code MoveStateCodec} writing a {@code MoveState} through
 * {@code PersistedParser} into NBT for corrections and {@code CharacterMovementComponent.writeState} writing two of
 * the same fields by hand for the broadcast, which is how a third-party block came to work perfectly on one channel
 * and be invisible on the other.
 *
 * <p>Pure Java, so a {@code core} type can declare its own wire format and a plain JUnit test can assert the exact
 * bytes.
 *
 * <p>Instances are reused: {@link #clear()} rewinds without freeing, and the buffer only ever grows to the largest
 * message a given owner has needed. Not thread safe, and deliberately so — the server holds one per thread and the
 * schema layer holds one per call site.
 */
public final class ESStateBytes implements ESStateOut, ESStateIn {

    private byte[] data;
    private int writer;
    private int reader;
    /**
     * End of the frame currently being read, or {@code -1} for "everything written so far". Reads may not cross it.
     * The default is the whole buffer rather than nothing, so a buffer that was written and is then read back needs no
     * ceremony in between.
     */
    private int limit = -1;

    public ESStateBytes() {
        this(64);
    }

    public ESStateBytes(int capacity) {
        data = new byte[Math.max(8, capacity)];
    }

    /** Reads from an existing array without copying it. */
    public static ESStateBytes reading(byte[] bytes) {
        ESStateBytes buffer = new ESStateBytes(1);
        buffer.data = bytes;
        buffer.writer = bytes.length;
        return buffer;
    }

    private boolean onDisk;

    /** Marks this buffer as bound for disk — see {@link ESStateOut#onDisk}. */
    public ESStateBytes forDisk() {
        onDisk = true;
        return this;
    }

    @Override
    public boolean onDisk() {
        return onDisk;
    }

    // ---- shape ----

    public void clear() {
        writer = 0;
        reader = 0;
        limit = -1;
    }

    public int size() {
        return writer;
    }

    public int readerIndex() {
        return reader;
    }

    public void readerIndex(int index) {
        reader = index;
    }

    /**
     * Restricts reads to {@code length} bytes from here, and returns the previous limit so the
     * caller can put it back. This is the frame a slot or a field is decoded inside.
     */
    public int pushLimit(int length) {
        int previous = limit;
        limit = Math.min(writer, reader + Math.max(0, length));
        return previous;
    }

    public void popLimit(int previous) {
        limit = previous;
    }

    /** Where the current frame ends — the whole buffer when no frame is pushed. */
    private int end() {
        return limit < 0 ? writer : limit;
    }

    @Override
    public int remaining() {
        return Math.max(0, end() - reader);
    }

    /** The bytes written so far, copied out. */
    public byte[] toByteArray() {
        byte[] out = new byte[writer];
        System.arraycopy(data, 0, out, 0, writer);
        return out;
    }

    /**
     * Whether the bytes written so far are exactly {@code other} — without copying them out.
     *
     * <p>This is the per-field change test for anything whose value is not a primitive, so it is on
     * the path every time a component with such a field is dirty.
     */
    public boolean contentEquals(byte[] other) {
        if (other == null || other.length != writer) {
            return false;
        }
        for (int i = 0; i < writer; i++) {
            if (data[i] != other[i]) {
                return false;
            }
        }
        return true;
    }

    /** Whether the two have had the same bytes written. */
    public boolean sameBytes(ESStateBytes other) {
        return Arrays.equals(data, 0, writer, other.data, 0, other.writer);
    }

    /** Appends {@code length} bytes of {@code source} starting at {@code offset}. */
    public void writeSlice(ESStateBytes source, int offset, int length) {
        ensure(length);
        System.arraycopy(source.data, offset, data, writer, length);
        writer += length;
    }

    /** Appends everything {@code source} has written. */
    public void writeAll(ESStateBytes source) {
        ensure(source.writer);
        System.arraycopy(source.data, 0, data, writer, source.writer);
        writer += source.writer;
    }

    /** Appends {@code length} raw bytes with no length prefix — the caller wrote one already. */
    public void writeRaw(byte[] source, int offset, int length) {
        ensure(length);
        System.arraycopy(source, offset, data, writer, length);
        writer += length;
    }

    /** Copies {@code length} raw bytes out of the read cursor, advancing it. */
    public byte[] readRaw(int length) {
        int available = Math.min(length, remaining());
        byte[] out = new byte[available];
        System.arraycopy(data, reader, out, 0, available);
        reader += available;
        return out;
    }

    public void skip(int length) {
        reader = Math.min(end(), reader + Math.max(0, length));
    }

    // ---- ESStateOut ----

    @Override
    public void bool(boolean value) {
        i8(value ? 1 : 0);
    }

    @Override
    public void i8(int value) {
        ensure(1);
        data[writer++] = (byte) value;
    }

    @Override
    public void i16(int value) {
        ensure(2);
        data[writer++] = (byte) (value >>> 8);
        data[writer++] = (byte) value;
    }

    @Override
    public void i32(int value) {
        ensure(4);
        data[writer++] = (byte) (value >>> 24);
        data[writer++] = (byte) (value >>> 16);
        data[writer++] = (byte) (value >>> 8);
        data[writer++] = (byte) value;
    }

    @Override
    public void varInt(int value) {
        int remaining = value;
        while ((remaining & ~0x7F) != 0) {
            i8((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        i8(remaining);
    }

    @Override
    public void varLong(long value) {
        long remaining = value;
        while ((remaining & ~0x7FL) != 0) {
            i8((int) (remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        i8((int) remaining);
    }

    @Override
    public void f32(float value) {
        i32(Float.floatToRawIntBits(value));
    }

    @Override
    public void f64(double value) {
        long bits = Double.doubleToRawLongBits(value);
        i32((int) (bits >>> 32));
        i32((int) bits);
    }

    @Override
    public void utf(String value) {
        byte[] encoded = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
        varInt(encoded.length);
        writeRaw(encoded, 0, encoded.length);
    }

    @Override
    public void bytes(byte[] value, int offset, int length) {
        varInt(length);
        writeRaw(value, offset, length);
    }

    // ---- ESStateIn ----

    @Override
    public boolean bool() {
        return i8() != 0;
    }

    @Override
    public int i8() {
        if (reader >= end()) {
            return 0; // ran out inside a frame; see ESStateIn on bounded reads
        }
        return data[reader++];
    }

    @Override
    public int i16() {
        return ((i8() & 0xFF) << 8) | (i8() & 0xFF);
    }

    @Override
    public int i32() {
        return ((i8() & 0xFF) << 24) | ((i8() & 0xFF) << 16) | ((i8() & 0xFF) << 8) | (i8() & 0xFF);
    }

    @Override
    public int varInt() {
        int result = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = i8() & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        return result;
    }

    @Override
    public long varLong() {
        long result = 0;
        for (int shift = 0; shift < 70; shift += 7) {
            int b = i8() & 0xFF;
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        return result;
    }

    @Override
    public float f32() {
        return Float.intBitsToFloat(i32());
    }

    @Override
    public double f64() {
        long high = i32() & 0xFFFFFFFFL;
        long low = i32() & 0xFFFFFFFFL;
        return Double.longBitsToDouble((high << 32) | low);
    }

    @Override
    public String utf() {
        int length = varInt();
        byte[] raw = readRaw(length);
        return new String(raw, StandardCharsets.UTF_8);
    }

    @Override
    public byte[] bytes() {
        return readRaw(varInt());
    }

    private void ensure(int extra) {
        if (writer + extra <= data.length) {
            return;
        }
        int capacity = Math.max(data.length * 2, writer + extra);
        byte[] grown = new byte[capacity];
        System.arraycopy(data, 0, grown, 0, writer);
        data = grown;
    }
}
