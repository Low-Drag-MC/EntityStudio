package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Trees that stand together with no entity under them, each under a mount id: what an editor preview puts up for a
 * prefab with Pre-mounts (doc 76 §10.8), the body and what is worn on it. Answers what {@link ESEntityRuntime} answers
 * between the mounts of an entity — the tree on another mount ({@link PrefabInstance#beside}), a tree's mount id, the
 * component that describes them all ({@link #find}), the order attachments put their frames in — so an attachment, a
 * Follow Pose or a Slot showing the main blueprint's montages works in it as on an entity.
 *
 * <p>Owns nobody's life: whoever built the trees destroys them.
 */
public final class PrefabGroup {

    private record Member(String id, PrefabInstance tree, boolean controls) {}

    private final List<Member> members = new ArrayList<>(3);

    private PrefabInstance[] frameOrder = new PrefabInstance[0];
    private int frameOrderKey;

    /**
     * Puts a tree in, under {@code mountId}; one already under that id is replaced, as a mount put on again is.
     *
     * @param controls whether it is worn to drive the others ({@code ESMountFlags.CONTROL}): {@link #find} answers off
     *     it first
     */
    public void join(String mountId, PrefabInstance tree, boolean controls) {
        if (tree.entity() != null) {
            throw new IllegalArgumentException(tree + " is mounted on an entity, which already answers for it");
        }
        members.removeIf(member -> member.id.equals(mountId) || member.tree == tree);
        members.add(new Member(mountId, tree, controls));
        tree.setGroup(this);
        frameOrderKey = 0;
    }

    /** The live tree under {@code mountId}, or nothing. */
    @Nullable
    public PrefabInstance get(String mountId) {
        for (Member member : members) {
            if (member.id.equals(mountId)) {
                return member.tree.isDestroyed() ? null : member.tree;
            }
        }
        return null;
    }

    /** The id {@code tree} is under, or empty when it is not one of these. */
    public String idOf(PrefabInstance tree) {
        for (Member member : members) {
            if (member.tree == tree) {
                return member.id;
            }
        }
        return "";
    }

    /** Every tree, in the order they joined. */
    public List<PrefabInstance> trees() {
        List<PrefabInstance> trees = new ArrayList<>(members.size());
        for (Member member : members) {
            trees.add(member.tree);
        }
        return trees;
    }

    /**
     * A running component of {@code type} on any of the trees, ranked as {@link ESEntityRuntime#find} ranks an entity's:
     * one worn to drive the others first, then the {@link ESMount#BODY}, then the order they joined.
     */
    @Nullable
    public <T> T find(Class<T> type) {
        T best = null;
        int bestRank = Integer.MAX_VALUE;
        for (int i = 0; i < members.size(); i++) {
            Member member = members.get(i);
            if (member.tree.isDestroyed()) {
                continue;
            }
            T found = member.tree
                    .root()
                    .getComponentInChildren(
                            type, candidate -> !(candidate instanceof ESComponent component) || component.isActive());
            if (found == null) {
                continue;
            }
            if (member.controls) {
                return found;
            }
            int rank = ESMount.BODY.equals(member.id) ? -1 : i;
            if (best == null || rank < bestRank) {
                best = found;
                bestRank = rank;
            }
        }
        return best;
    }

    /**
     * The trees in the order their frames are to run: one attached to another after it, as an entity's waves put them
     * ({@code ESEntityRuntime.wavesOf}); within a wave, the order they joined. Run one after another on one thread, a
     * Follow Pose then reads its leader as posed this frame.
     */
    public PrefabInstance[] inFrameOrder() {
        int key = 17;
        for (Member member : members) {
            ESObject root = member.tree.root();
            key = key * 31 + System.identityHashCode(root);
            key = key * 31 + root.structureEpoch();
            key = key * 31 + root.attachEpoch();
        }
        if (key == frameOrderKey && frameOrder.length == members.size()) {
            return frameOrder;
        }
        frameOrderKey = key;
        int count = members.size();
        boolean[][] attachedTo = new boolean[count][count];
        for (int i = 0; i < count; i++) {
            collectAttachedTo(members.get(i).tree.root(), i, attachedTo[i]);
        }
        int[] wave = ESEntityRuntime.wavesOf(attachedTo);
        Integer[] order = new Integer[count];
        for (int i = 0; i < count; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Integer.compare(wave[a], wave[b])); // stable: joined order within a wave
        PrefabInstance[] trees = new PrefabInstance[count];
        for (int i = 0; i < count; i++) {
            trees[i] = members.get(order[i]).tree;
        }
        frameOrder = trees;
        return trees;
    }

    private void collectAttachedTo(ESObject object, int self, boolean[] into) {
        String mount = object.attachedMount();
        if (!mount.isEmpty()) {
            for (int j = 0; j < members.size(); j++) {
                if (j != self && members.get(j).id.equals(mount)) {
                    into[j] = true;
                }
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collectAttachedTo(children.get(i), self, into);
        }
    }
}
