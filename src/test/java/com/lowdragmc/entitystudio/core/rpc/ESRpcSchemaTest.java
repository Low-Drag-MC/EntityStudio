package com.lowdragmc.entitystudio.core.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link ESRpcSchema}: indexes both ends agree on, a digest that tells shapes apart, typed handlers. */
class ESRpcSchemaTest {

    static class Base {
        final List<String> calls = new ArrayList<>();
    }

    static class Attacker extends Base {
        int weapon;
    }

    private static ESRpcSchema<Base> schema() {
        ESRpcSchema.Builder<Base> builder = ESRpcSchema.builder();
        builder.as(Attacker.class)
                .server(
                        "attack",
                        RpcArgs.of(RpcArgTypes.INT),
                        (target, args, call) -> {
                            target.weapon = (Integer) args[0];
                            target.calls.add("attack:" + call.kind() + ":" + call.local());
                        },
                        (target, args, call) -> (Integer) args[0] >= 0)
                .client("rejected", RpcArgs.NONE, (target, args, call) -> target.calls.add("rejected"))
                .multicast("fx", RpcArgs.of(RpcArgTypes.VEC3), (target, args, call) -> target.calls.add("fx"));
        return builder.build();
    }

    @Test
    void callsAreNumberedInDeclarationOrderAndFoundByName() {
        ESRpcSchema<Base> schema = schema();
        assertEquals(3, schema.size());
        assertEquals(0, schema.indexOf("attack"));
        assertEquals(1, schema.indexOf("rejected"));
        assertEquals(2, schema.indexOf("fx"));
        assertEquals(-1, schema.indexOf("nope"));
        assertNull(schema.byName("nope"));
        assertEquals(RpcKind.SERVER, schema.get(0).kind());
        assertEquals(RpcKind.CLIENT, schema.get(1).kind());
        assertEquals(RpcKind.MULTICAST, schema.get(2).kind());
    }

    /** A handler declared against the subclass receives the subclass, through the narrowing view. */
    @Test
    void aNarrowedHandlerGetsItsOwnType() {
        ESRpcSchema<Base> schema = schema();
        Attacker attacker = new Attacker();
        schema.get(0).handler().call(attacker, new Object[] {4}, RpcInvocation.local(RpcKind.SERVER));
        assertEquals(4, attacker.weapon);
        assertEquals(List.of("attack:SERVER:true"), attacker.calls);
        assertTrue(schema.get(0).validator().validate(attacker, new Object[] {1}, RpcInvocation.local(RpcKind.SERVER)));
        assertFalse(
                schema.get(0).validator().validate(attacker, new Object[] {-1}, RpcInvocation.local(RpcKind.SERVER)));
        assertNull(schema.get(1).validator(), "only a server call validates");
    }

    @Test
    void aNameDeclaredTwiceIsAProgrammingError() {
        ESRpcSchema.Builder<Base> builder = ESRpcSchema.builder();
        builder.server("a", RpcArgs.NONE, (t, a, c) -> {});
        assertThrows(IllegalArgumentException.class, () -> builder.client("a", RpcArgs.NONE, (t, a, c) -> {}));
    }

    /** The digest is what the wire carries: two ends with different names, kinds or arguments must not talk. */
    @Test
    void theDigestTellsShapesApart() {
        int reference = schema().digest();
        assertEquals(reference, schema().digest(), "deterministic");
        ESRpcSchema.Builder<Base> renamed = ESRpcSchema.builder();
        renamed.server("attack2", RpcArgs.of(RpcArgTypes.INT), (t, a, c) -> {});
        renamed.client("rejected", RpcArgs.NONE, (t, a, c) -> {});
        renamed.multicast("fx", RpcArgs.of(RpcArgTypes.VEC3), (t, a, c) -> {});
        assertNotEquals(reference, renamed.build().digest());
        ESRpcSchema.Builder<Base> rekinded = ESRpcSchema.builder();
        rekinded.client("attack", RpcArgs.of(RpcArgTypes.INT), (t, a, c) -> {});
        rekinded.client("rejected", RpcArgs.NONE, (t, a, c) -> {});
        rekinded.multicast("fx", RpcArgs.of(RpcArgTypes.VEC3), (t, a, c) -> {});
        assertNotEquals(reference, rekinded.build().digest());
        ESRpcSchema.Builder<Base> retyped = ESRpcSchema.builder();
        retyped.server("attack", RpcArgs.of(RpcArgTypes.LONG), (t, a, c) -> {});
        retyped.client("rejected", RpcArgs.NONE, (t, a, c) -> {});
        retyped.multicast("fx", RpcArgs.of(RpcArgTypes.VEC3), (t, a, c) -> {});
        assertNotEquals(reference, retyped.build().digest());
    }

    @Test
    void anEmptySchemaIsOneSharedObject() {
        assertTrue(ESRpcSchema.builder().build().isEmpty());
        assertEquals(ESRpcSchema.empty(), ESRpcSchema.builder().build());
    }
}
