package com.lowdragmc.entitystudio.runtime.debug;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>One kind of thing the debugger can say about a body</b> — Unreal's
 * {@code FGameplayDebuggerCategory}, and the same two halves: {@link #collect} runs where the answer
 * is (the server), {@link #describe} runs where the person is (their client), and a reading of type
 * {@code R} crosses between them in the one message a body's subscription is answered with.
 *
 * <p>The ability system is one ({@code AbilityDebugCategory}) and the mover another
 * ({@code MoverDebugCategory}); neither the overlay, the window, the subscription nor the wire knows
 * either of them by name. A mod with its own gameplay state registers a category of its own
 * ({@link DebugCategories#register}) and appears in both surfaces without a line of ours changing.
 *
 * <h2>⚠️ Why the reading is taken on the server</h2>
 *
 * <p>Because that is where the answer is. A client holds what it was told, and what it is told about
 * a body is the replicated half of its state: an ability system's aggregator, a mover's input and the
 * world it was simulated against never reach it. And a single-player world does not escape this —
 * the integrated server runs on a thread of its own, and reading its components from the render
 * thread is a data race whatever the numbers look like. {@link #describe} is handed this client's own
 * copy of the body besides, for what only this machine knows (its prediction, say).
 *
 * @param <R> the reading — immutable, since it crosses a thread and a wire
 */
public interface DebugCategory<R> {

    /** Which side of the {@code F3 + E} overlay a category is drawn on. */
    enum Side {
        LEFT, RIGHT
    }

    /** Its registry id, which is also what names its reading on the wire. */
    String id();

    /** A translation key: what the overlay heads it with and what the window's pane is called. */
    String titleKey();

    /**
     * Where the overlay puts it. The debugger window follows the same split, one pane per side, so
     * the two surfaces are laid out alike.
     */
    Side side();

    /** How its reading travels. */
    StreamCodec<? super RegistryFriendlyByteBuf, R> codec();

    /**
     * <b>Takes a reading</b> — on the server thread, every few ticks, for each body somebody is
     * watching.
     *
     * @return the reading, or null when the body has nothing of this kind at all — which
     *         {@link #describe} is then told, so it can say so
     */
    @Nullable
    R collect(Entity body);

    /**
     * <b>Says what a reading means</b>, as lines — on the client thread, for both surfaces.
     *
     * @param reading the body's newest reading, or null when the server found nothing of this kind
     * @param local   this client's own copy of the body, or null when it has none
     * @param into    where the lines go; the surface has already written the body's name and this
     *                category's title
     */
    void describe(@Nullable R reading, @Nullable Entity local, List<DebugLine> into);
}
