package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>The argument types whose pin is not the thing they travel as</b>, and how the two are joined.
 *
 * <p>{@code entity}, {@code object_ref} and {@code component_ref} cross the wire as an id, a uuid
 * and a slot, and no author has one of those in hand. What they have is an {@code Entity}, an
 * {@link ESObject} and an {@code ESComponent} — so the pin is the live thing, the carrier is the
 * address, and three things have to agree about the pair:
 *
 * <ol>
 *   <li>on the way <b>out</b>, the live thing becomes the address — the type's own {@code coerce},
 *       which is already given at {@code RpcArgTypes.register} and so already sits beside the type;</li>
 *   <li>what <b>pin</b> the parameter row offers and a declaration is stored as;</li>
 *   <li>on the way <b>in</b>, the address becomes the receiver's own live thing.</li>
 * </ol>
 *
 * <p>(2) and (3) used to be a hardcoded chain each — an {@code if} per type in
 * {@link RpcArgHandles#handleOf} and an {@code instanceof} per type in {@code EsScriptNodes} — in
 * two files that had to be kept in step with a third by hand. Adding a fourth such type meant
 * remembering all three, and forgetting (3) is silent: the handler is handed the address instead of
 * the object and the graph simply does nothing. So they are declared here instead, next to the
 * registration, and the two readers ask.
 *
 * <h2>⚠️ Declared from {@code EsRpcArgTypes}, which is bootstrapped, not class-loaded</h2>
 *
 * <p>Same rule and same reason as {@code RpcArgTypes}: a reader that runs before the declaring class
 * has loaded sees an empty table and quietly falls back to "the pin is the carrier", which is a
 * wrong pin rather than a missing one. {@code EsRpcArgTypes.bootstrap()} is called from common
 * setup; {@code RpcGameTest} holds the round trip.
 *
 * <p>This lives in {@code runtime} rather than beside the registry because a {@link TypeHandle} is
 * KilaGraph's and an {@link ESObject} is this game's — {@code core} knows neither.
 */
public final class RpcArgPins {

    /**
     * What a reference is resolved against on the side it arrives on.
     *
     * <p>⚠️ The <b>receiver's</b> root, not the sender's: an {@code ESObjectRef} is a uuid within one
     * prefab instance, so "the object at this place in your copy" is the whole meaning of sending
     * one. See {@code EsRpcArgTypes}.
     */
    public record Side(@Nullable Level level, @Nullable ESObject receiverRoot) {

        public static final Side NONE = new Side(null, null);
    }

    /** Turns one carrier into the live thing it names on this side, or null when it names nothing. */
    @FunctionalInterface
    public interface Arrival {

        @Nullable
        Object resolve(Object carrier, Side side);
    }

    private record Pin(RpcArgType type, TypeHandle handle, Arrival arrival) {
    }

    private static final Map<RpcArgType, Pin> PINS = new LinkedHashMap<>();

    private RpcArgPins() {
    }

    /**
     * Says that this type's pin is {@code handle} rather than its carrier, and how one becomes the
     * other on arrival.
     *
     * @throws IllegalArgumentException if the type already declared one
     */
    public static synchronized void declare(RpcArgType type, TypeHandle handle, Arrival arrival) {
        Pin existing = PINS.putIfAbsent(type, new Pin(type, handle, arrival));
        if (existing != null) {
            throw new IllegalArgumentException("rpc argument type '" + type.id()
                    + "' already declared a pin: " + existing.handle());
        }
    }

    /** The pin this type declared, or null when it has none and its carrier is what an author wires. */
    @Nullable
    public static synchronized TypeHandle pinOf(@Nullable RpcArgType type) {
        Pin pin = type == null ? null : PINS.get(type);
        return pin == null ? null : pin.handle();
    }

    /**
     * The live thing a value names on this side; anything that is not a declared carrier is itself.
     *
     * <p>Matched by {@code isInstance} rather than by exact class so that a carrier with a
     * refinement of its own still resolves — the registry already guarantees one type per class, so
     * at most one declaration can match.
     */
    @Nullable
    public static synchronized Object arrive(@Nullable Object value, Side side) {
        if (value == null) {
            return null;
        }
        for (Pin pin : PINS.values()) {
            if (pin.type().boxed().isInstance(value)) {
                return pin.arrival().resolve(value, side);
            }
        }
        return value;
    }

    /** Every type that declared a pin, in declaration order — what a guard test walks. */
    public static synchronized Map<RpcArgType, TypeHandle> declared() {
        Map<RpcArgType, TypeHandle> copy = new LinkedHashMap<>();
        PINS.forEach((type, pin) -> copy.put(type, pin.handle()));
        return copy;
    }
}
