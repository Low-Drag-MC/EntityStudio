package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * <b>Every object of a tree points at that tree, and nothing else does.</b>
 *
 * <p>{@link ESObject#tree()} is a cached direct pointer rather than a walk up the parent chain —
 * Unreal's {@code UActorComponent::OwnerPrivate}, for the same reason: it is asked for on every
 * asset resolution of every component. Unreal keeps that cache honest with a debug-build assertion
 * comparing it against the answer a walk would give ({@code checkSlow(OwnerPrivate ==
 * GetActorOwnerNoninline())}); this class is ours.
 *
 * <p>It is a whole test class for one field because the failure is <b>silent</b>. A path that
 * forgets to maintain the pointer leaves objects resolving assets against a library they are no
 * longer in — a mesh that quietly comes back null, a component that reports no host — and none of
 * that throws. Every operation that can move an object between trees gets a case here, and the
 * assertion is always over the <i>whole</i> subtree, because forgetting to recurse looks exactly
 * like working when the subtree is one object deep.
 */
class PrefabInstanceTreeTest {

    // ---- the walk the cached pointer is checked against ----

    /** Asserts that {@code object} and every descendant name {@code expected} as their tree. */
    private static void assertWholeTree(ESObject object, @Nullable PrefabInstance expected) {
        object.forEachInSubtree(node ->
                assertSame(expected, node.tree(),
                        "'" + node.name() + "' names the wrong tree"));
    }

    private static ESObject rig(String rootName) {
        ESObject root = new ESObject(rootName);
        ESObject hips = new ESObject("hips");
        ESObject spine = new ESObject("spine");
        ESObject hand = new ESObject("hand.R");
        spine.addChild(hand);
        hips.addChild(spine);
        root.addChild(hips);
        return root;
    }

    private static PrefabInstance adopt(ESObject root) {
        return PrefabInstance.in(new EmptyLibrary()).adopt(root);
    }

    // ---- cases ----

    @Test
    void adoptingATreeClaimsEveryObjectInIt() {
        ESObject root = rig("character");
        assertWholeTree(root, null);   // built, not yet owned

        PrefabInstance tree = adopt(root);
        assertWholeTree(root, tree);
    }

    @Test
    void anObjectAddedAfterwardsJoinsTheTreeItWasAddedTo() {
        ESObject root = rig("character");
        PrefabInstance tree = adopt(root);

        // a whole branch, built detached and hung on later — which is exactly what a nested prefab
        // expanding inside PrefabInstanceComponent.updateTick does, long after instantiation
        ESObject sword = rig("sword");
        assertWholeTree(sword, null);
        root.findByName("hand.R").addChild(sword);

        assertWholeTree(sword, tree);
        assertWholeTree(root, tree);
    }

    @Test
    void detachingASubtreeLeavesItOwnedByNobody() {
        ESObject root = rig("character");
        PrefabInstance tree = adopt(root);
        ESObject hips = root.findByName("hips");

        hips.setParent(null, false);

        assertWholeTree(hips, null);
        assertNull(hips.tree(), "the detached branch belongs to nothing");
        assertWholeTree(root, tree);
    }

    @Test
    void movingASubtreeBetweenTreesMovesEveryObjectInIt() {
        ESObject fromRoot = rig("character");
        ESObject toRoot = rig("dummy");
        PrefabInstance from = adopt(fromRoot);
        PrefabInstance to = adopt(toRoot);

        ESObject spine = fromRoot.findByName("spine");
        ESObject hand = spine.childObjects().getFirst();   // held by reference: both rigs have one
        spine.setParent(toRoot, false);

        // the point of the whole class: the hand is a level below the object that was moved and was
        // never named by the operation, so a maintenance path that only updated the moved object
        // itself would leave it pointing at the tree it is no longer in
        assertWholeTree(spine, to);
        assertSame(to, hand.tree(), "the hand moved with the spine");
        assertWholeTree(fromRoot, from);
    }

    @Test
    void aDeepCopyIsNotOwnedByTheTreeItWasCopiedFrom() {
        ESObject root = rig("character");
        PrefabInstance tree = adopt(root);

        ESObject copy = root.deepCopy();

        assertWholeTree(copy, null);
        assertWholeTree(root, tree);
    }

    @Test
    void instantiatingClaimsTheCopyRatherThanTheTemplate() {
        ESObject template = rig("character");
        ResourceLocation ref = ResourceLocation.fromNamespaceAndPath("estest", "character");
        PrefabInstance tree = PrefabInstance.in(new SingleTemplate(ref, template)).instantiate(ref);

        assertNotNull(tree);
        assertWholeTree(tree.root(), tree);
        assertWholeTree(template, null);   // the library's copy is still nobody's
    }

    /**
     * A component's library comes from its tree, so losing the tree loses the library.
     *
     * <p>The behavioural half of the pointer: the other cases would all pass against a pointer that
     * was maintained perfectly and read by nothing.
     */
    @Test
    void aComponentResolvesThroughWhicheverTreeItIsCurrentlyIn() {
        ESObject root = new ESObject("character");
        ESObject socket = new ESObject("socket");
        root.addChild(socket);
        Probe probe = socket.addComponent(new Probe());

        assertSame(PrefabAssets.NONE, probe.library(), "unowned resolves nothing");

        PrefabInstance tree = adopt(root);
        assertSame(tree.assets(), probe.library(), "adopted: the tree's library");

        socket.setParent(null, false);
        assertSame(PrefabAssets.NONE, probe.library(), "detached again: nothing again");
    }

    // ---- fixtures ----

    /** Exposes the protected resolver so a test can see which library a component would use. */
    static final class Probe extends ESComponent {
        @Override
        public String type() {
            return "tree_probe";
        }

        PrefabAssets.Resolver library() {
            return assets();
        }
    }

    /** Answers nothing at all — enough to be a distinct identity per tree. */
    private static class EmptyLibrary implements PrefabAssets.Resolver {
        @Nullable
        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            return null;
        }
    }

    /** A library holding exactly one template. */
    private static final class SingleTemplate extends EmptyLibrary {
        private final ResourceLocation ref;
        private final ESObject template;

        private SingleTemplate(ResourceLocation ref, ESObject template) {
            this.ref = ref;
            this.template = template;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation lookup) {
            return this.ref.equals(lookup) ? template : null;
        }
    }
}
