package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * <b>A component is addressed by its own id, not by where it sits</b> (doc 42 §2.2).
 *
 * <p>"The second script on {@code weapon}" is an index, and an index moves: another script added
 * above it, or the Inspector reordering the list, and every reference silently names a different
 * component. A nested prefab's override is exactly such a reference, so it would land on a component
 * the author never touched. These pin the identity, the files written before it existed, and the
 * old reference form converting onto the component it meant.
 */
class ESComponentIdTest {

    /** A kind an object may carry several of — the case where "which one" is a real question. */
    static final class Multi extends ESComponent {
        static final String TYPE = "estest_component_id_tag";

        @Override
        public String type() {
            return TYPE;
        }
    }

    @BeforeAll
    static void register() {
        HeadlessAccessors.registerAll();
        ESComponents.register(ESComponentType.of(Multi.TYPE, Multi::new).allowMultiple());
    }

    private static ESObject withTags(int count) {
        ESObject object = new ESObject("weapon");
        for (int i = 0; i < count; i++) {
            object.addComponent(new Multi());
        }
        return object;
    }

    /** A save from before components had ids: the same tree with the id taken out of every envelope. */
    private static CompoundTag withoutComponentIds(CompoundTag saved) {
        CompoundTag copy = saved.copy();
        ListTag components = copy.getList("components", Tag.TAG_COMPOUND);
        for (int i = 0; i < components.size(); i++) {
            components.getCompound(i).remove("id");
        }
        return copy;
    }

    @Test
    void aComponentIsSavedAsItsIdItsTypeAndItsData() {
        ESObject object = withTags(1);
        CompoundTag envelope = object.serialize().getList("components", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(Set.of("id", "type", "data"), envelope.getAllKeys());
        assertEquals(object.components().getFirst().id().toString(), envelope.getString("id"));
    }

    @Test
    void aComponentKeepsItsIdThroughASave() {
        ESObject object = withTags(2);
        ESObject loaded = ESObject.deserialize(object.serialize());
        for (int i = 0; i < 2; i++) {
            assertEquals(object.components().get(i).id(), loaded.components().get(i).id());
        }
    }

    /**
     * Derived, never random: an override written against one load of an old file has to find its
     * target on the next load of the same file.
     */
    @Test
    void aComponentSavedWithoutAnIdIsGivenTheSameOneOnEveryLoad() {
        CompoundTag old = withoutComponentIds(withTags(2).serialize());
        ESObject first = ESObject.deserialize(old);
        ESObject second = ESObject.deserialize(old);
        assertEquals(first.components().get(1).id(), second.components().get(1).id());
        assertNotEquals(first.components().get(0).id(), first.components().get(1).id(),
                "two of a kind on one object are still two components");
        assertEquals(ESComponent.legacyId(first.uuid(), Multi.TYPE, 1), first.components().get(1).id());
    }

    @Test
    void aDamagedIdFallsBackToTheDerivedOneRatherThanARandomOne() {
        CompoundTag saved = withTags(1).serialize();
        saved.getList("components", Tag.TAG_COMPOUND).getCompound(0).putString("id", "not a uuid");
        ESObject first = ESObject.deserialize(saved);
        ESObject second = ESObject.deserialize(saved);
        assertEquals(first.components().getFirst().id(), second.components().getFirst().id());
    }

    /** The old reference form — object, type, place — lands on the component it meant. */
    @Test
    void anOldStyleReferenceLandsOnTheComponentItMeant() {
        ESObject object = withTags(3);
        ESObject loaded = ESObject.deserialize(withoutComponentIds(object.serialize()));

        CompoundTag old = new CompoundTag();
        old.putUUID("object", object.uuid());
        old.putString("type", Multi.TYPE);
        old.putInt("index", 1);
        ESComponentRef ref = ESComponentRef.deserialize(old);

        assertSame(loaded.components().get(1), ref.resolve(loaded));
    }

    /** The case the id exists for: another of the same kind added in front of the one referred to. */
    @Test
    void aReferenceIsNotRetargetedByAnotherOfItsKindAddedAboveIt() {
        ESObject object = withTags(2);
        ESComponent second = object.components().get(1);
        ESComponentRef ref = new ESComponentRef(second);

        Multi added = object.addComponent(new Multi());
        object.setComponentIndex(added, 0);

        assertSame(second, ref.resolve(object), "still the one it was set to, now third in the list");
    }

    @Test
    void aReferenceFollowsItsComponentWhenTheInspectorMovesIt() {
        ESObject object = withTags(3);
        ESComponent last = object.components().get(2);
        ESComponentRef ref = new ESComponentRef(last);

        object.setComponentIndex(last, 0);

        assertSame(last, ref.resolve(object));
    }

    @Test
    void aReferenceAndItsTreeSurviveASaveTogether() {
        ESObject object = withTags(2);
        CompoundTag savedRef = new ESComponentRef(object.components().get(1)).serialize();
        ESObject loaded = ESObject.deserialize(object.serialize());

        assertSame(loaded.components().get(1), ESComponentRef.deserialize(savedRef).resolve(loaded));
    }

    @Test
    void aCopyKeepsEveryComponentsId() {
        ESObject object = withTags(2);
        ESObject copy = object.deepCopy();
        for (int i = 0; i < 2; i++) {
            assertEquals(object.components().get(i).id(), copy.components().get(i).id());
        }
    }

    /**
     * A server stands a client-only component in with an {@link UnknownComponent}; the stand-in takes
     * the slot, and with it the identity, or a reference made on the client misses on the server.
     */
    @Test
    void aStandInTakesTheIdentityOfTheComponentItReplaces() {
        ESObject object = withTags(1);
        ESComponent original = object.components().getFirst();
        UnknownComponent standIn = new UnknownComponent(Multi.TYPE);

        object.replaceComponentBeforeAttach(original, standIn);

        assertEquals(original.id(), standIn.id());
    }

    // ---- objects saved without a uuid ----

    /** A hand-written file with no uuids has to give the same objects the same ids on every load. */
    @Test
    void anObjectSavedWithoutAUuidIsGivenTheSameOneOnEveryLoad() {
        ESObject root = new ESObject("root");
        root.addChild(new ESObject("arm"));
        root.addChild(new ESObject("arm"));
        CompoundTag saved = root.serialize();
        saved.remove("uuid");
        ListTag children = saved.getList("children", Tag.TAG_COMPOUND);
        for (int i = 0; i < children.size(); i++) {
            children.getCompound(i).remove("uuid");
        }

        ESObject first = ESObject.deserialize(saved);
        ESObject second = ESObject.deserialize(saved);

        assertEquals(first.uuid(), second.uuid());
        assertEquals(first.childObjects().get(1).uuid(), second.childObjects().get(1).uuid());
        assertNotEquals(first.childObjects().get(0).uuid(), first.childObjects().get(1).uuid(),
                "two siblings with the same name are still two objects");
    }

    @Test
    void anObjectsSavedUuidIsKept() {
        ESObject root = new ESObject("root");
        UUID id = root.uuid();
        assertEquals(id, ESObject.deserialize(root.serialize()).uuid());
    }
}
