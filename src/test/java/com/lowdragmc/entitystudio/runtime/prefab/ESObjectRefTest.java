package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * References between objects of one prefab, and what instantiating that prefab does to them.
 *
 * <p>The case worth locking down is the copy: a deep copy re-mints every uuid, so a reference that
 * is not rewritten still names the template's object. Left unfixed, a thousand entities would share
 * one character's bones — and it would look almost right, which is worse than a crash.
 */
class ESObjectRefTest {

    /** A stand-in for the components that carry a rig: one reference, remapped like the real ones. */
    private static final class RefHolder extends ESComponent {

        private ESObjectRef ref = new ESObjectRef();

        @Override
        public String type() {
            return "test_ref_holder";
        }

        @Override
        public void remapReferences(Map<UUID, UUID> oldToNew) {
            ref.remap(oldToNew);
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
        // deepCopy clones components through the registry, so an unregistered one is silently
        // dropped and this whole file would pass by testing nothing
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

    @Test
    void resolvesWithinItsOwnTree() {
        ESObject root = rigWithReference();
        ESObject hand = root.findByUuid(root.getComponent(RefHolder.class).ref.target());
        assertSame(hand, root.getComponent(RefHolder.class).ref.resolve(root));
    }

    /** The whole reason references are uuids and not names: a copy points inside itself. */
    @Test
    void deepCopyRepointsReferencesAtTheCopy() {
        ESObject template = rigWithReference();
        ESObject instance = template.deepCopy();

        ESObject resolved = instance.getComponent(RefHolder.class).ref.resolve(instance);
        assertNotSame(template.getComponent(RefHolder.class).ref.resolve(template), resolved);
        assertEquals("Hand", resolved.name());
        assertSame(instance, resolved.root());

        // and the template is untouched — instantiating must not rewrite the asset
        assertEquals("Hand", template.getComponent(RefHolder.class).ref.resolve(template).name());
    }

    /** Two instances of one prefab must not end up sharing a bone. */
    @Test
    void twoInstancesReferenceTheirOwnObjects() {
        ESObject template = rigWithReference();
        ESObject first = template.deepCopy();
        ESObject second = template.deepCopy();
        assertNotSame(first.getComponent(RefHolder.class).ref.resolve(first),
                second.getComponent(RefHolder.class).ref.resolve(second));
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
