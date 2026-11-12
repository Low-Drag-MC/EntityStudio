package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>What the frames since the last simulation tick asked for</b>, held until a tick takes it — Unreal's example
 * character's cached inputs ({@code CachedMoveInputIntent}, {@code bIsJumpPressed}), which its input handlers write
 * every frame and its {@code OnProduceInput} spends once per tick ({@code MoverExamplesCharacter.cpp:304-340}).
 *
 * <p>Handlers write into {@link #current()}; each field's writes combine within a frame by its own
 * {@link MoveInputField.Merge}, and across frames {@link #drainInto} hands on:
 * <ul>
 *   <li><b>the levels of the last frame</b> — a push, a facing, a mode: what the stick says at the moment the tick is
 *       taken, not a sum over however many frames the tick happened to span;</li>
 *   <li><b>the buttons of every frame</b> since the last tick — a tap shorter than a tick happened on some frame in
 *       the middle — and those of the last frame again on a tick no frame fell in, because a key nobody has let go of
 *       is still held.</li>
 * </ul>
 *
 * <p>Only what was written through {@link MoveIntentBuilder#set} or the builder's field methods is handed on; a
 * direct write into {@link MoveIntentBuilder#block} lands in the frame and goes no further.
 */
public final class IntentFrames {

    private final MoveIntentBuilder frame = new MoveIntentBuilder();
    /** Buttons pressed on frames before the current one that no tick has taken yet. */
    private final MoveIntentBuilder pressed = new MoveIntentBuilder();
    /** Whether a tick has taken the current frame's buttons already — so starting the next does not hand them on twice. */
    private boolean frameTaken;

    private int stamp;

    /** Where this frame's writes go. */
    public MoveIntentBuilder current() {
        return frame;
    }

    /**
     * A new frame: the last one's buttons are kept for the tick, its levels are dropped. {@code yaw}/{@code pitch}
     * seed the character block the next write mints ({@link MoveIntentBuilder#reset}).
     */
    public void beginFrame(float yaw, float pitch) {
        if (!frameTaken) {
            keepButtons(frame, pressed);
        }
        frame.reset(yaw, pitch);
        frameTaken = false;
    }

    /**
     * {@link #current()} for a writer that runs on no frame of this holder's own — another object's handler — with
     * the frame it is writing in: a frame stamp this has not seen begins a new frame, so what one frame of outside
     * writes asked for combines as a frame of the holder's own would.
     */
    public MoveIntentBuilder at(int frameStamp, float yaw, float pitch) {
        if (frameStamp != stamp) {
            beginFrame(yaw, pitch);
            stamp = frameStamp;
        }
        return frame;
    }

    /** Whether anything is waiting for a tick. */
    public boolean touched() {
        return frame.touched() || pressed.touched();
    }

    /** Hands a tick what the frames asked for — see the class note — and marks it taken. */
    public void drainInto(MoveIntentBuilder out) {
        frame.forEachWritten((field, block) -> {
            if (field.merge() != MoveInputField.Merge.BUTTON || pressed(field, block)) {
                out.set(field, field.read(block));
            }
        });
        pressed.forEachWritten((field, block) -> out.set(field, field.read(block)));
        pressed.reset(0f, 0f);
        frameTaken = true;
    }

    /** Forgets everything — for a holder whose writes are statements, not a frame that goes on being true. */
    public void clear(float yaw, float pitch) {
        frame.reset(yaw, pitch);
        pressed.reset(0f, 0f);
        frameTaken = false;
    }

    private static void keepButtons(MoveIntentBuilder from, MoveIntentBuilder into) {
        from.forEachWritten((field, block) -> {
            if (field.merge() == MoveInputField.Merge.BUTTON && pressed(field, block)) {
                into.set(field, true);
            }
        });
    }

    private static boolean pressed(MoveInputField field, MoveIntentBlock block) {
        return Boolean.TRUE.equals(field.read(block)[0]);
    }
}
