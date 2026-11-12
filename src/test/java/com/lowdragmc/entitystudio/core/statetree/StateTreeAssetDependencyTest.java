package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>A tree compiled again when a tree it links changes what it reads of it</b> (doc 52 §4.19.6, 2c-3): a compiled tree keeps
 * what it read of each tree its Linked Asset states run — its schema and its root parameters — and is compiled again, its
 * states' parameters made the linked tree's again, once that changes; a save of the linked tree that changes none of it
 * compiles nothing again (the rest is read as the state is entered). Two trees linking each other follow each other and
 * settle (§4.19.9).
 */
class StateTreeAssetDependencyTest {

    private static final String CHILD = "estest:child";
    private static final String PARENT = "estest:parent";

    /** A kind of tree other than the component's, for a linked tree that changes kind. */
    public static final class OtherKindSchema extends StateTreeSchema {}

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        StateTreeSchemas.register("estest:dependency_other_kind", OtherKindSchema.class, OtherKindSchema::new);
    }

    @Test
    void aTreeIsCompiledAgainOnlyWhenWhatItReadOfATreeItLinksChanges() {
        StateTreeEditorData child = tree();
        child.rootParameters.add("P", int.class).set("P", 4);
        child.addSubTree("ChildRoot");
        CompoundTag[] childPayload = {StateTreeCodec.write(child)};
        StateTreeEditorData parent = tree();
        StateTreeEditorState use = linking(parent, "Root", "Use", CHILD);
        ESAssets library = library(childPayload, StateTreeCodec.write(parent));

        StateTree first = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotNull(first, "compiled");
        assertEquals(4, parameters(first, use).get("P"), "the state's parameters the linked tree's, as compiled");
        assertSame(first, library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT));

        child.subTrees.getFirst().addChildState("Extra");
        childPayload[0] = StateTreeCodec.write(child);
        assertSame(
                first,
                library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT),
                "the linked tree saved with another state: what was read of it is the same — not compiled again");

        child.rootParameters.set("P", 9);
        childPayload[0] = StateTreeCodec.write(child);
        StateTree second = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotSame(first, second, "a parameter's value changed: compiled again");
        assertEquals(9, parameters(second, use).get("P"));

        child.rootParameters.add("Q", int.class);
        childPayload[0] = StateTreeCodec.write(child);
        StateTree third = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotSame(second, third, "a parameter added: compiled again");
        assertEquals(List.of("P", "Q"), names(parameters(third, use)));
        assertSame(third, library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT), "and kept as it is");
    }

    /**
     * Each part of what it reads, and a tree that is not there yet: one linked before it was saved is compiled again once
     * it is; a parameter renamed is the state's under the new name; the linked tree saved as another kind of tree, the one
     * linking it no longer compiles — Unreal's compiler wants the same schema class.
     */
    @Test
    void aTreeComingARenameAndAnotherKindAreEachRead() {
        StateTreeEditorData child = tree();
        child.rootParameters.add("P", int.class).set("P", 4);
        child.addSubTree("ChildRoot");
        CompoundTag[] childPayload = {null};
        StateTreeEditorData parent = tree();
        StateTreeEditorState use = linking(parent, "Root", "Use", CHILD);
        ESAssets library = library(childPayload, StateTreeCodec.write(parent));

        StateTree before = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotNull(before, "compiled with nothing to link: Unreal's null pointer");
        StateTreePropertyBag none = parameters(before, use);
        assertTrue(none == null || none.entry("P") == null, "nothing to read the parameters of");

        childPayload[0] = StateTreeCodec.write(child);
        StateTree came = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotSame(before, came, "the tree it links saved at last: compiled again");
        assertEquals(4, parameters(came, use).get("P"));

        child.rootParameters.rename("P", "R");
        childPayload[0] = StateTreeCodec.write(child);
        StateTree renamed = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotSame(came, renamed, "a parameter renamed: compiled again");
        assertEquals(List.of("R"), names(parameters(renamed, use)));

        child.schema = new OtherKindSchema();
        childPayload[0] = StateTreeCodec.write(child);
        assertNotNull(
                library.get(ESAssetKinds.COMPILED_STATE_TREE, CHILD), "the linked tree compiles, of its new kind");
        assertNull(
                library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT),
                "and the tree linking it no longer does: compiled again, refused by the schema check");
    }

    /**
     * ⭐ A value each compile makes anew and Java's {@code equals} tells apart from an equal one — an array — reads the same
     * while its elements do (Unreal's {@code Identical}, {@link StateTreeStructs#valueEquals}): the linked tree saved with
     * something else changed keeps the tree linking it; an element changed compiles it again.
     */
    @Test
    void anArrayParameterReadsTheSameWhileItsElementsDo() {
        StateTreeEditorData child = tree();
        child.rootParameters.add("Steps", int[].class).set("Steps", new int[] {1, 2});
        child.addSubTree("ChildRoot");
        CompoundTag[] childPayload = {StateTreeCodec.write(child)};
        StateTreeEditorData parent = tree();
        linking(parent, "Root", "Use", CHILD);
        ESAssets library = library(childPayload, StateTreeCodec.write(parent));

        StateTree first = library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT);
        assertNotNull(first);
        child.subTrees.getFirst().addChildState("Extra");
        childPayload[0] = StateTreeCodec.write(child);
        assertNotNull(library.get(ESAssetKinds.COMPILED_STATE_TREE, CHILD));
        assertSame(
                first,
                library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT),
                "the array made anew with the same elements: read the same, not compiled again");

        child.rootParameters.set("Steps", new int[] {1, 3});
        childPayload[0] = StateTreeCodec.write(child);
        assertNotSame(
                first, library.get(ESAssetKinds.COMPILED_STATE_TREE, PARENT), "an element changed: compiled again");
    }

    /**
     * ⭐ Two trees linking each other (doc 52 §4.19.9): the one compiled inside the other's compile is handed it as it last
     * compiled — nothing, the first time, as Unreal's compiler manager only says the loop and goes on — and depends on it
     * all the same, so it is compiled again once the other is there; a change of one reaches the other. And they settle:
     * an array parameter on each, made anew by every compile, does not make them compile each other for ever.
     */
    @Test
    void treesLinkingEachOtherFollowEachOtherAndSettle() {
        StateTreeEditorData a = tree();
        a.rootParameters.add("P", int.class).set("P", 4);
        a.rootParameters.add("Steps", int[].class).set("Steps", new int[] {1});
        StateTreeEditorState useB = linking(a, "ARoot", "UseB", "estest:b");
        StateTreeEditorData b = tree();
        b.rootParameters.add("Q", int.class).set("Q", 6);
        b.rootParameters.add("Steps", int[].class).set("Steps", new int[] {2});
        StateTreeEditorState useA = linking(b, "BRoot", "UseA", "estest:a");
        CompoundTag[] aPayload = {StateTreeCodec.write(a)};
        CompoundTag bPayload = StateTreeCodec.write(b);
        ESAssets library = ESAssets.of(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
            case "estest:a" -> aPayload[0];
            case "estest:b" -> bPayload;
            default -> null;
        }));

        StateTree firstA = library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:a");
        assertNotNull(firstA, "a compiled, b inside it against nothing");
        assertEquals(6, parameters(firstA, useB).get("Q"));
        StateTree firstB = library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:b");
        assertNotNull(firstB);
        assertEquals(4, parameters(firstB, useA).get("P"), "b compiled again, now against a");
        for (int i = 0; i < 3; i++) {
            assertSame(firstA, library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:a"), "settled");
            assertSame(firstB, library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:b"), "settled");
        }

        a.rootParameters.set("P", 9);
        aPayload[0] = StateTreeCodec.write(a);
        StateTree secondA = library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:a");
        assertNotSame(firstA, secondA, "a saved again");
        StateTree secondB = library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:b");
        assertNotSame(firstB, secondB, "a's parameter changed: b compiled again");
        assertEquals(9, parameters(secondB, useA).get("P"));
        for (int i = 0; i < 3; i++) {
            assertSame(secondA, library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:a"), "settled again");
            assertSame(secondB, library.get(ESAssetKinds.COMPILED_STATE_TREE, "estest:b"), "settled again");
        }
    }

    /** A tree for the component, with nothing in it. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        return data;
    }

    /** {@code root → name}, a Linked Asset state running {@code asset}. */
    private static StateTreeEditorState linking(StateTreeEditorData data, String root, String name, String asset) {
        StateTreeEditorState state = data.addSubTree(root).addChildState(name, StateTreeTypes.StateType.LINKED_ASSET);
        state.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_ENTER_STATE;
        state.linkedAsset = asset;
        return state;
    }

    /** {@link #CHILD} as {@code childPayload} holds it now, and {@link #PARENT}. */
    private static ESAssets library(CompoundTag[] childPayload, CompoundTag parentPayload) {
        return ESAssets.of(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> switch (ref) {
            case CHILD -> childPayload[0];
            case PARENT -> parentPayload;
            default -> null;
        }));
    }

    /** The compiled state's parameters. */
    @Nullable
    private static StateTreePropertyBag parameters(StateTree tree, StateTreeEditorState state) {
        return tree.state(tree.stateHandleOf(state.id)).parameters;
    }

    private static List<String> names(StateTreePropertyBag bag) {
        return bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList();
    }
}
