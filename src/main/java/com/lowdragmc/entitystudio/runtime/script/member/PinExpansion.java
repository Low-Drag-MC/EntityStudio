package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A parameter type drawn as more than one pin</b> (doc 47 §13.3) — what a choice made on the node decides: Unreal's
 * class pin and the {@code ExposeOnSpawn} pins it puts under itself ({@code K2Node_LatentGameplayTaskCall.cpp:197}).
 *
 * <p>Registered against the parameter's Java type ({@link PinExpansions#register}); nothing else in the member nodes knows
 * about it. A parameter of the type puts one option on its node, saved under the parameter's name — it decides the pins,
 * so it is an option — and is drawn as the pins {@link #pins} gives, where the parameter stands, each saved under
 * {@link PinExpansions#pinId}. The call is handed what {@link #assemble} makes of the choice and those pins.
 *
 * @param <T> the parameter's type
 */
public interface PinExpansion<T> {

    /** What the choice is saved as. */
    TypeHandle optionType();

    /**
     * The choice's default and editor, on the option the node made for {@code param} — titled {@code label}, the
     * parameter's, already. The node builds it.
     */
    void defineOption(IOptionBuilder<?> option, MemberParam param, Component label);

    /**
     * The pins {@code choice} expands into, in order, by their own names — or null when the choice cannot be read on this
     * side (what it names has not loaded): the node then keeps the pins it was saved with.
     */
    @Nullable
    List<Pin> pins(@Nullable Object choice);

    /** The argument, from the choice and what is on its pins. */
    @Nullable
    T assemble(@Nullable Object choice, Values values);

    /**
     * One pin a choice expands into.
     *
     * @param tooltip      what it says on hover, or null for nothing
     * @param defaultValue its value while nothing is wired or written, or null for its type's
     * @param editor       how its constant is typed in, or null for its type's own editor — {@link PinType#editor}
     */
    record Pin(
            String name,
            TypeHandle type,
            Component label,
            @Nullable Component tooltip,
            @Nullable Object defaultValue,
            @Nullable ITypeConfigurable editor) {

        /** A pin typed in with its type's own editor. */
        public Pin(
                String name,
                TypeHandle type,
                Component label,
                @Nullable Component tooltip,
                @Nullable Object defaultValue) {
            this(name, type, label, tooltip, defaultValue, null);
        }
    }

    /** What is on one parameter's pins, by their own names. */
    interface Values {
        /** Whether the node has the pin — it may not, for what the choice gained since the node was drawn. */
        boolean has(String name);

        /** The value on the pin, as it arrived. ⚠️ Only for a pin the node {@link #has}. */
        @Nullable
        Object get(String name);

        /**
         * The value on a number or boolean pin as the graph's unboxed lane holds it — a primitive's pin
         * ({@link PinType#unboxed}) read without a box made for it, as a call's own arguments are. ⚠️ Only for a pin the
         * node {@link #has}.
         */
        default float getFloat(String name) {
            return get(name) instanceof Number number ? number.floatValue() : 0f;
        }

        /** {@link #getFloat}, for a {@code double} pin. */
        default double getDouble(String name) {
            return get(name) instanceof Number number ? number.doubleValue() : 0d;
        }

        /** {@link #getFloat}, for an {@code int} pin. */
        default int getInt(String name) {
            return get(name) instanceof Number number ? number.intValue() : 0;
        }

        /** {@link #getFloat}, for a {@code long} pin. */
        default long getLong(String name) {
            return get(name) instanceof Number number ? number.longValue() : 0L;
        }

        /** {@link #getFloat}, for a {@code boolean} pin. */
        default boolean getBoolean(String name) {
            return get(name) instanceof Boolean flag && flag;
        }

        /** Whether a wire brings it. */
        boolean isWired(String name);

        /**
         * What the expansion keeps for this one node between its calls — what it worked the choice out to, a scratch
         * argument — or null before it keeps anything. Kept with the node's call, never shared with another node or
         * thread, and let go when the node is defined again.
         */
        @Nullable
        default Object memo() {
            return null;
        }

        /** Keeps {@code memo} for {@link #memo}; where nothing can be kept, nothing is. */
        default void memo(@Nullable Object memo) {}

        /** The run the argument is made for — which side's library to read, say; null where nothing runs. */
        @Nullable
        ScriptContext run();
    }
}
