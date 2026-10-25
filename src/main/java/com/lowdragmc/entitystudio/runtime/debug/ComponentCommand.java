package com.lowdragmc.entitystudio.runtime.debug;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;

/**
 * <b>One thing a debugger may ask the server to do with a component it shows</b> — a state tree's breakpoints set, a run
 * stopped at one let go on (doc 55). The other way round from a {@link ComponentReading}: a reading is the server telling
 * what is there, a command the debugger asking for something to be done.
 *
 * <p>⚠️ <b>Debugger controls, not edits.</b> A command runs only for a player the debugger would show the authority's view to
 * at all ({@code DebugNetwork}'s singleplayer-or-operator gate), on a component of the level that player is in, and what it
 * does must be no more than that player could do anyway: one that does what a vanilla command does needs that command's
 * operator level ({@link #permission}) — freezing the world is {@code /tick freeze}'s, level 3. Changing a component's state
 * from the debugger is not one: that would need a permission model and an argument with prediction
 * ({@code ComponentDebugger}).
 *
 * <p>Registered at common setup on both sides ({@link ComponentCommands#register}): the client encodes it, the server runs
 * it. It applies to its {@link #target} and every subclass of it, as readings do.
 *
 * @param <C> the component class — or interface — it is for
 * @param <A> what it is given, immutable
 */
public interface ComponentCommand<C, A> {

    /** Its registry id, which is also what names it on the wire. */
    String id();

    /** The component class or interface it is for; subclasses and implementors too. */
    Class<C> target();

    /** How what it is given travels. ⚠️ Bound every list: this arrives from a client. */
    StreamCodec<? super RegistryFriendlyByteBuf, A> codec();

    /** Does it — on the server thread, for {@code asker}, who may debug. */
    void run(ServerPlayer asker, C component, A args);

    /**
     * The operator level it needs, past the debugger's own — the level of the vanilla command that does as much ({@code 3} for
     * what {@code /tick} does). A singleplayer world's own player needs none.
     */
    default int permission() {
        return DEBUGGER_PERMISSION;
    }

    /** The debugger's own bar: what lets a player see the authority's view at all. */
    int DEBUGGER_PERMISSION = 2;

    /** A command from a function, at the debugger's own permission. */
    static <C, A> ComponentCommand<C, A> of(String id, Class<C> target, StreamCodec<? super RegistryFriendlyByteBuf, A> codec,
                                            Runner<? super C, ? super A> runner) {
        return of(id, target, DEBUGGER_PERMISSION, codec, runner);
    }

    /** A command from a function that needs operator level {@code permission}. */
    static <C, A> ComponentCommand<C, A> of(String id, Class<C> target, int permission,
                                            StreamCodec<? super RegistryFriendlyByteBuf, A> codec,
                                            Runner<? super C, ? super A> runner) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(runner, "runner");
        return new ComponentCommand<>() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Class<C> target() {
                return target;
            }

            @Override
            public StreamCodec<? super RegistryFriendlyByteBuf, A> codec() {
                return codec;
            }

            @Override
            public void run(ServerPlayer asker, C component, A args) {
                runner.run(asker, component, args);
            }

            @Override
            public int permission() {
                return permission;
            }

            @Override
            public String toString() {
                return "ComponentCommand[" + id + "]";
            }
        };
    }

    /** What {@link #of} runs. */
    @FunctionalInterface
    interface Runner<C, A> {
        void run(ServerPlayer asker, C component, A args);
    }
}
