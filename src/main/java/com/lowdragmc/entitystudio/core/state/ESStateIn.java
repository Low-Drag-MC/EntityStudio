package com.lowdragmc.entitystudio.core.state;

/**
 * Where a replicated field takes its bytes from — the mirror of {@link ESStateOut}.
 *
 * <p>Reads are <b>bounded</b>: a field is decoded inside a frame whose length the sender wrote, and
 * {@link #remaining()} is how far it may go. A field that reads past its own frame in the old
 * format silently consumed the next one's bytes, and the symptom was a component several slots
 * later holding garbage — which is why the frame exists and why this exposes the limit rather than
 * trusting the decoder.
 */
public interface ESStateIn {

    boolean bool();

    int i8();

    int i16();

    int i32();

    int varInt();

    long varLong();

    float f32();

    double f64();

    String utf();

    byte[] bytes();

    /** Bytes left before the end of the current frame. */
    int remaining();
}
