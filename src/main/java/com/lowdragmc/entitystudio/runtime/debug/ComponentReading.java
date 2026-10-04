package com.lowdragmc.entitystudio.runtime.debug;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * <b>One kind of thing the server reads off a component for the debugger</b> — the half of Unreal's
 * {@code FGameplayDebuggerCategory} that runs where the answer is ({@code CollectData}). The other half,
 * what a person sees, is a client-side {@code ComponentDebugger}, which asks for this by name
 * ({@code context.reading(SomeReading.INSTANCE)}).
 *
 * <p>⚠️ <b>Why the server reads at all</b>: because that is where the answer is. A client holds what it
 * was told, and what it is told is the replicated half — an ability system's aggregator, a mover's
 * input and the world it was simulated against never reach it. A single-player world does not escape
 * this either: the integrated server is its own thread, and reading its components from the render
 * thread is a race whatever the numbers look like.
 *
 * <p>A reading applies to its {@link #target} and every subclass of it — every implementor, for an
 * interface — resolved the way the client's debuggers are ({@link DebugClassChain}). Register it at
 * common setup, on both sides ({@link ComponentReadings#register}): the server takes it, a client
 * decodes it.
 *
 * @param <C> the component class — or interface — it reads
 * @param <R> the reading — immutable, since it crosses a thread and a wire
 */
public interface ComponentReading<C, R> {

    /** Its registry id, which is also what names the reading on the wire. */
    String id();

    /** The component class or interface it reads; subclasses and implementors are read too. */
    Class<C> target();

    /** How the reading travels. */
    StreamCodec<? super RegistryFriendlyByteBuf, R> codec();

    /**
     * <b>Takes a reading</b> — on the server thread, every few ticks, of a component somebody has open.
     *
     * <p>⚠️ A copy, not a view: everything in it must be built fresh, so nobody holds a reference into
     * a component that is still being ticked.
     *
     * @return the reading, or null when there is nothing to say
     */
    @Nullable
    R read(C component);

    /** A reading from a function, for the ones that need no state of their own. */
    static <C, R> ComponentReading<C, R> of(String id, Class<C> target,
                                                              StreamCodec<? super RegistryFriendlyByteBuf, R> codec,
                                                              Function<? super C, ? extends R> reader) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(reader, "reader");
        return new ComponentReading<>() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Class<C> target() {
                return target;
            }

            @Override
            public StreamCodec<? super RegistryFriendlyByteBuf, R> codec() {
                return codec;
            }

            @Nullable
            @Override
            public R read(C component) {
                return reader.apply(component);
            }

            @Override
            public String toString() {
                return "ComponentReading[" + id + "]";
            }
        };
    }
}
