package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * The "re-inspect the current selection" hook. Components that change what the inspector should show (a mesh
 * resolved so material rows appear, a component added or removed) call {@link #request()}; {@code ESEditor} installs
 * the handler (once: setting it overwrites), which rebuilds the on-screen editor's inspector for its last selection.
 *
 * <p>Here rather than in the editor because it is an inversion point: components call it and the editor installs the
 * handler, and the framework must not depend on the editor (doc 17 §3).
 */
public final class InspectorRefresh {
    private static Runnable handler;
    /**
     * The thread {@link #setHandler} was called on: the editor's, the render thread.
     *
     * <p>Only that thread may run the handler, because it tears down and rebuilds UI elements; the crash this class
     * was written for was {@code Inspector.clear()} reached from inside {@code ClientLevel.tickEntities}. The rule
     * used to hold by accident, while the loading depth was one process-wide counter; once that became per-thread
     * ({@link #LOADING}) it had to be stated. It also means {@link #handler} need not be {@code volatile}: the only
     * thread that reads it as non-null is the one that wrote it.
     *
     * <p>Nothing in production reaches {@link #request()} off the render thread today
     * ({@code AnimationBlueprintComponent.resolveNow} is called by the client's animator and by GameTests, which have
     * no editor); this writes the invariant down.
     */
    private static Thread handlerThread;

    /**
     * How many nested "this is a load, not an edit" scopes are open on the calling thread — see
     * {@link #whileLoading()}. A depth because the scopes nest (a tree deserializes an object, which deserializes a
     * component, with a nested prefab placed inside that).
     *
     * <p>Per thread, because it used to be one process-wide {@code int} and both sides of a single-player game
     * deserialize components. Unsynchronised {@code ++}/{@code --} pairs lost an update, the depth never came back to
     * zero, and {@link #request()} was a no-op for the rest of the process with nothing logged; even without that, a
     * load on the server thread silenced an edit on the client thread. Whether a call is a load is a fact about one
     * call stack.
     */
    private static final ThreadLocal<int[]> LOADING = ThreadLocal.withInitial(() -> new int[1]);

    private InspectorRefresh() {}

    public static void setHandler(Runnable h) {
        handler = h;
        handlerThread = h == null ? null : Thread.currentThread();
    }

    public static void request() {
        if (LOADING.get()[0] != 0) {
            return;
        }
        boolean[] collected = COLLECTED.get();
        if (collected != null) {
            collected[0] = true;
        } else if (handler != null && Thread.currentThread() == handlerThread) {
            handler.run();
        }
    }

    /** A {@link #collecting} scope open on this thread; null with none. */
    private static final ThreadLocal<boolean[]> COLLECTED = new ThreadLocal<>();

    /**
     * Runs an edit made from the editor on another thread (the server's, for its own objects) and says whether it
     * asked for a refresh, so the editor can ask again on its own thread: requested from there, it would be dropped.
     */
    public static boolean collecting(Runnable edit) {
        boolean[] outer = COLLECTED.get();
        boolean[] collected = {false};
        COLLECTED.set(collected);
        try {
            edit.run();
        } finally {
            COLLECTED.set(outer);
        }
        return collected[0];
    }

    /**
     * Deserialising is not editing: suppresses refreshes until the scope closes.
     *
     * <p>Needed because LDLib2 invokes a {@code @ConfigSetter} both when a person edits a row
     * ({@code ConfiguratorParser}) and when a value is read from NBT ({@code PersistedParser.deserializeInternal}); the
     * setter cannot tell them apart, but the caller can.
     *
     * <p>Without it, every prefab instantiated in the world rebuilt the editor's Inspector: components call
     * {@link #request()} from setters, {@code ESObject.copy} deserialises every component, and an entity mounting a
     * prefab does that on the client tick. With the editor open and anything selected, that reached
     * {@code Inspector.clear() -> UIElement.removeChild} inside {@code ClientLevel.tickEntities} and crashed in
     * LDLib2's element registry; where it did not crash, it rebuilt the panel for an unrelated last selection, once
     * per component per spawned entity.
     */
    public static Scope whileLoading() {
        LOADING.get()[0]++;
        return CLOSE;
    }

    /** What {@link #whileLoading()} hands back. One instance: the state is the depth, not the scope. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private static final Scope CLOSE = () -> LOADING.get()[0]--;

    /** Whether this thread is inside a load, for the tests of the suppression. */
    public static boolean isLoading() {
        return LOADING.get()[0] > 0;
    }
}
