package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link EsRpcArgTypes}: <b>an author hands over the live thing, and an address is what travels.</b>
 *
 * <p>The conversion is the type's own {@code coerce}, so every caller does it — the three call
 * nodes, a Java {@code callRpc}, and whatever calls one next. What comes off the wire is the
 * address, resolved against the <b>receiver's</b> tree ({@code EsScriptNodes.publishRpc} does that
 * for a graph); these tests are the two halves of that, without a game.
 */
class EsRpcArgTypesTest {

    private static final class Slot extends ESComponent {
        private final String type;

        Slot(String type) {
            this.type = type;
        }

        @Override
        public String type() {
            return type;
        }
    }

    private static Object[] roundTrip(RpcArgs args, Object... values) {
        ESStateBytes out = new ESStateBytes();
        args.write(out, values);
        return args.read(ESStateBytes.reading(out.toByteArray()));
    }

    /**
     * The one that matters: an {@code ESObject} goes in, and what arrives is a reference that finds
     * the receiver's own object of that name — not the sender's object, which is a different tree's.
     */
    @Test
    void anObjectGoesOutAsAnAddressAndIsResolvedAgainstTheReceiversTree() {
        ESObject root = new ESObject("Root");
        ESObject hand = new ESObject("Hand");
        root.addChild(hand);

        Object[] back = roundTrip(RpcArgs.of(EsRpcArgTypes.OBJECT_REF), hand);

        assertTrue(back[0] instanceof ESObjectRef, "an address travels, not the object: " + back[0]);
        ESObjectRef ref = (ESObjectRef) back[0];
        assertSame(hand, ref.resolve(root), "and it names the object at that place in the tree");
        assertNull(ref.resolve(new ESObject("SomeoneElse")),
                "a tree without that uuid answers nothing rather than guessing");
    }

    /**
     * A component travels as its object and its kind, so an object carrying several is not a
     * lottery.
     *
     * <p>⚠️ Two <b>different</b> kinds, not two of one: the default is Unity's
     * {@code [DisallowMultipleComponent]} ({@code ESComponentType.allowMultiple}), so an object here
     * takes the second of a kind by refusing it — and a test that added two would have been
     * asserting against a component that was never attached.
     */
    @Test
    void aComponentTravelsAsTheKindItIsOnItsObject() {
        ESObject root = new ESObject("Root");
        Slot first = new Slot("estest:slot_a");
        Slot second = new Slot("estest:slot_b");
        root.addComponent(first);
        root.addComponent(second);

        Object[] back = roundTrip(RpcArgs.of(EsRpcArgTypes.COMPONENT_REF), second);

        assertTrue(back[0] instanceof ESComponentRef, "an address travels: " + back[0]);
        assertSame(second, ((ESComponentRef) back[0]).resolve(root), "the one that was sent, not its neighbour");
    }

    /**
     * <b>Across two copies, which is what the two sides of one entity are.</b> The server and the
     * client each build their tree by copying the same prefab; an address sent by one has to name the
     * corresponding object in the other.
     *
     * <p>⚠️ It did not, until copies kept their ids: each side re-minted every uuid on its own copy,
     * so what arrived named nothing the receiver had — while the test above, which sends and resolves
     * within one tree, stayed green.
     */
    @Test
    void anAddressSentFromOneCopyOfAPrefabFindsTheSameObjectInAnother() {
        ESObject template = new ESObject("Root");
        ESObject templateHand = new ESObject("Hand");
        template.addChild(templateHand);
        templateHand.addComponent(new Slot("estest:slot_a"));
        ESObject sender = template.copy();
        ESObject receiver = template.copy();

        Object[] back = roundTrip(RpcArgs.of(EsRpcArgTypes.OBJECT_REF, EsRpcArgTypes.COMPONENT_REF),
                sender.findByName("Hand"), sender.findByName("Hand").components().getFirst());

        ESObject receiversHand = receiver.findByName("Hand");
        assertSame(receiversHand, ((ESObjectRef) back[0]).resolve(receiver));
        assertSame(receiversHand.components().getFirst(), ((ESComponentRef) back[1]).resolve(receiver));
    }

    /**
     * An entity is a network id, and the receiver looks it up in its own level. Null when it is not
     * there — which is the answer a handler has to expect anyway, since the entity may have died.
     */
    @Test
    void anEntityTravelsAsItsNetworkId() {
        Object[] back = roundTrip(RpcArgs.of(EsRpcArgTypes.ENTITY), new EsRpcArgTypes.EntityRef(4321));

        assertEquals(new EsRpcArgTypes.EntityRef(4321), back[0]);
        assertNull(((EsRpcArgTypes.EntityRef) back[0]).resolve(null), "no level, no entity");
    }

    /**
     * And the family rule holds for these too: a value of the wrong kind is written as the type's
     * default rather than throwing, because this runs on the way into a packet.
     */
    @Test
    void aValueOfTheWrongKindBecomesAnUnsetReference() {
        Object[] back = roundTrip(RpcArgs.of(EsRpcArgTypes.OBJECT_REF, EsRpcArgTypes.COMPONENT_REF),
                42, null);

        assertFalse(((ESObjectRef) back[0]).isSet());
        assertFalse(((ESComponentRef) back[1]).isSet());
        assertNull(((ESObjectRef) back[0]).resolve(new ESObject("Root")));
    }
}
