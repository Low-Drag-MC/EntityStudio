package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * References between objects of one prefab, and what copying that prefab does to them.
 *
 * <p>Two copies, two answers. Instantiating keeps every id ({@link ESObject#copy()}), so a reference
 * needs no rewriting at all — resolved against the instance it names the instance's own object. A
 * copy that goes beside its original gets new ids ({@link ESObject#copyWithNewIds()}), and then every
 * reference has to follow, including one a component writes by hand — which is where the old
 * per-component rewrite was forgotten.
 */
class ESObjectRefTest {

    /**
     * A component that writes its reference <b>by hand</b> and does nothing else about copies — no
     * override, no rewrite. What it relies on is exactly what every component relies on now.
     */
    private static final class RefHolder extends ESComponent {

        private ESObjectRef ref = new ESObjectRef();

        @Override
        public String type() {
            return "test_ref_holder";
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.put("ref", ref.serialize());
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            ref = ESObjectRef.deserialize(tag.getString("ref"));
        }
    }

    @BeforeEach
    void registerComponentType() {
        // a copy clones components through the registry; an unregistered one would come across as
        // an UnknownComponent, and this whole file would be testing that instead
        ESComponents.register("test_ref_holder", RefHolder::new);
    }

    private static ESObject rigWithReference() {
        ESObject root = new ESObject("Root");
        ESObject hips = new ESObject("Hips");
        ESObject hand = new ESObject("Hand");
        root.addChild(hips);
        hips.addChild(hand);
        RefHolder holder = root.addComponent(new RefHolder());
        holder.ref.set(hand);
        return root;
    }

    private static ESObject resolvedIn(ESObject root) {
        return root.getComponent(RefHolder.class).ref.resolve(root);
    }

    @Test
    void resolvesWithinItsOwnTree() {
        ESObject root = rigWithReference();
        ESObject hand = root.findByUuid(root.getComponent(RefHolder.class).ref.target());
        assertSame(hand, resolvedIn(root));
    }

    /** The whole reason references are uuids and not names: a copy's reference points inside itself. */
    @Test
    void aCopysReferencePointsInsideTheCopy() {
        ESObject template = rigWithReference();
        ESObject instance = template.copy();

        ESObject resolved = resolvedIn(instance);
        assertNotSame(resolvedIn(template), resolved);
        assertEquals("Hand", resolved.name());
        assertSame(instance, resolved.root());

        // and the template is untouched — instantiating must not rewrite the asset
        assertEquals("Hand", resolvedIn(template).name());
    }

    /** Two instances of one prefab must not end up sharing a bone. */
    @Test
    void twoInstancesReferenceTheirOwnObjects() {
        ESObject template = rigWithReference();
        ESObject first = template.copy();
        ESObject second = template.copy();
        assertNotSame(resolvedIn(first), resolvedIn(second));
    }

    /**
     * <b>A reference made on one copy names the same object on another</b> — the server's copy and
     * the client's copy of one entity are two copies of one prefab, and an object reference sent from
     * one to the other is only meaningful if both call the hand by the same id.
     */
    @Test
    void aReferenceMadeOnOneCopyNamesTheSameObjectOnAnother() {
        ESObject template = rigWithReference();
        ESObject serverSide = template.copy();
        ESObject clientSide = template.copy();

        ESObjectRef sent = new ESObjectRef(serverSide.findByName("Hand"));
        ESObjectRef arrived = ESObjectRef.deserialize(sent.serialize().getAsString());

        assertSame(clientSide.findByName("Hand"), arrived.resolve(clientSide));
    }

    /**
     * New ids, and the hand-written reference follows them — with nothing in {@link RefHolder} doing
     * it. A component that stored a reference and did not remember to rewrite it was the old failure.
     */
    @Test
    void aCopyWithNewIdsRepointsEvenAReferenceAComponentWritesByHand() {
        ESObject template = rigWithReference();
        ESObject duplicate = template.copyWithNewIds();

        ESObject resolved = resolvedIn(duplicate);
        assertSame(duplicate.findByName("Hand"), resolved, "the duplicate's own hand");
        assertNotEquals(template.findByName("Hand").uuid(), resolved.uuid());
        assertSame(template.findByName("Hand"), resolvedIn(template), "and the original is untouched");
    }

    /** In one tree beside its original — the case new ids exist for — each resolves to its own. */
    @Test
    void aDuplicateBesideItsOriginalDoesNotReachIntoIt() {
        ESObject scene = new ESObject("Scene");
        ESObject original = rigWithReference();
        scene.addChild(original);
        ESObject duplicate = original.copyWithNewIds();
        scene.addChild(duplicate);

        assertSame(
                duplicate.findByName("Hand"),
                duplicate.getComponent(RefHolder.class).ref.resolve(scene));
        assertSame(
                original.findByName("Hand"),
                original.getComponent(RefHolder.class).ref.resolve(scene));
    }

    /** A reference out of the tree resolves to nothing rather than to whatever happens to match. */
    @Test
    void referenceToAnotherTreeDoesNotResolve() {
        ESObject root = rigWithReference();
        ESObject stranger = new ESObject("Elsewhere");
        assertNull(new ESObjectRef(stranger).resolve(root));
    }

    @Test
    void survivesTheRoundTripThroughNbt() {
        ESObjectRef ref = new ESObjectRef(new ESObject("Bone"));
        ESObjectRef restored = ESObjectRef.deserialize(ref.serialize().getAsString());
        assertEquals(ref.target(), restored.target());

        assertFalse(ESObjectRef.deserialize("").isSet());
        // a hand-edited save is unset, not an exception on load
        assertFalse(ESObjectRef.deserialize("not-a-uuid").isSet());
    }

    @Test
    void unsetResolvesToNull() {
        ESObject root = rigWithReference();
        assertTrue(new ESObjectRef().resolve(root) == null);
    }
}
