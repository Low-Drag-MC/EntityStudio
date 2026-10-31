package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.lowdraglib2.gui.util.ITreeNode;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A row of the physics asset editor's tree — UE's: a bone, the body on it, the body's shapes; bodies whose bone the
 * preview model does not have under a group of their own.
 *
 * <p>Value-equal over (kind, bone, index, parent chain) — the {@code BoneTreeNode} pattern — so the tree's expansion and
 * selection survive the nodes being made again on every {@link #getChildren()}, which is also how an added or removed
 * body shows up on its own.
 */
@EqualsAndHashCode
public final class PhysicsTreeNode implements ITreeNode<PhysicsTreeNode.Key, Void> {

    public enum Kind {
        /** Never drawn: the tree is flattened under it */
        ROOT,
        BONE,
        BODY,
        SHAPE,
        /** A joint, under its child's body (UE's tree); its key's name is the joint's */
        CONSTRAINT,
        /** The group of bodies on bones the preview model does not have */
        MISSING
    }

    /** @param bone the bone, or for a {@link Kind#CONSTRAINT} the joint's name */
    public record Key(Kind kind, String bone, int index) {
    }

    /** What every node of one tree reads: the rig, the asset, the filter. Not part of equality. */
    record Model(@Nullable Skeleton skeleton, PhysicsAsset asset, String query, boolean onlyBodies) {
    }

    @EqualsAndHashCode.Exclude
    private final Model model;
    /** Joints left on screen by the search and the filter, or null for all; shared by the nodes of one tree */
    @EqualsAndHashCode.Exclude
    @Nullable
    private final boolean[] visible;
    @Nullable
    @Getter
    private final PhysicsTreeNode parent;
    @Getter
    private final int dimension;
    @Getter
    private final Key key;

    private PhysicsTreeNode(Model model, @Nullable boolean[] visible, @Nullable PhysicsTreeNode parent, Key key) {
        this.model = model;
        this.visible = visible;
        this.parent = parent;
        this.dimension = parent == null ? 0 : parent.dimension + 1;
        this.key = key;
    }

    /** The tree for an asset on a rig (null when no preview model resolves: then its bodies, flat). */
    static PhysicsTreeNode root(@Nullable Skeleton skeleton, PhysicsAsset asset, String query, boolean onlyBodies) {
        Model model = new Model(skeleton, asset, query, onlyBodies);
        return new PhysicsTreeNode(model, visibleFor(model), null, new Key(Kind.ROOT, "", 0));
    }

    public Kind kind() {
        return key.kind();
    }

    public String bone() {
        return key.bone();
    }

    @Override
    public @Nullable Void getContent() {
        return null;
    }

    @Override
    @Nonnull
    public List<PhysicsTreeNode> getChildren() {
        List<PhysicsTreeNode> children = new ArrayList<>();
        Skeleton skeleton = model.skeleton();
        PhysicsAsset asset = model.asset();
        switch (key.kind()) {
            case ROOT -> {
                if (skeleton == null) {
                    for (PhysicsBody body : asset.bodies) {
                        if (matches(body.bone)) {
                            children.add(child(Kind.BODY, body.bone, 0));
                        }
                    }
                    break;
                }
                for (int i = 0; i < skeleton.jointCount(); i++) {
                    if (skeleton.joint(i).parent() < 0 && shows(i)) {
                        children.add(child(Kind.BONE, skeleton.joint(i).name(), 0));
                    }
                }
                if (!missing().isEmpty()) {
                    children.add(child(Kind.MISSING, "", 0));
                }
            }
            case BONE -> {
                if (asset.body(key.bone()) != null) {
                    children.add(child(Kind.BODY, key.bone(), 0));
                }
                int joint = skeleton == null ? -1 : skeleton.indexOf(key.bone());
                for (int i = 0; skeleton != null && i < skeleton.jointCount(); i++) {
                    if (skeleton.joint(i).parent() == joint && joint >= 0 && shows(i)) {
                        children.add(child(Kind.BONE, skeleton.joint(i).name(), 0));
                    }
                }
            }
            case BODY -> {
                PhysicsBody body = asset.body(key.bone());
                for (int i = 0; body != null && i < body.shapes.size(); i++) {
                    children.add(child(Kind.SHAPE, key.bone(), i));
                }
                for (PhysicsConstraint constraint : asset.constraints) {
                    if (constraint.childBone.equals(key.bone())) {
                        children.add(child(Kind.CONSTRAINT, constraint.name, 0));
                    }
                }
            }
            case MISSING -> {
                for (String bone : missing()) {
                    children.add(child(Kind.BODY, bone, 0));
                }
            }
            case SHAPE, CONSTRAINT -> {
            }
        }
        return children;
    }

    private PhysicsTreeNode child(Kind kind, String bone, int index) {
        return new PhysicsTreeNode(model, visible, this, new Key(kind, bone, index));
    }

    private boolean shows(int joint) {
        return visible == null || visible[joint];
    }

    private boolean matches(String bone) {
        String needle = model.query().trim().toLowerCase(Locale.ROOT);
        return needle.isEmpty() || bone.toLowerCase(Locale.ROOT).contains(needle);
    }

    /** Bones the asset has a body on and the preview model does not have — what UE offers to delete on opening. */
    List<String> missing() {
        Skeleton skeleton = model.skeleton();
        List<String> missing = new ArrayList<>();
        if (skeleton == null) {
            return missing;
        }
        for (PhysicsBody body : model.asset().bodies) {
            if (skeleton.indexOf(body.bone) < 0 && matches(body.bone)) {
                missing.add(body.bone);
            }
        }
        return missing;
    }

    /**
     * The joints a search and the bodies-only filter leave on screen: each match and its ancestors. Null for no filter at
     * all, which every caller reads as "everything".
     */
    @Nullable
    private static boolean[] visibleFor(Model model) {
        Skeleton skeleton = model.skeleton();
        String needle = model.query().trim().toLowerCase(Locale.ROOT);
        if (skeleton == null || (needle.isEmpty() && !model.onlyBodies())) {
            return null;
        }
        boolean[] visible = new boolean[skeleton.jointCount()];
        for (int i = 0; i < skeleton.jointCount(); i++) {
            String name = skeleton.joint(i).name();
            if (!needle.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(needle)) {
                continue;
            }
            if (model.onlyBodies() && model.asset().body(name) == null) {
                continue;
            }
            for (int j = i; j >= 0 && !visible[j]; j = skeleton.joint(j).parent()) {
                visible[j] = true;
            }
        }
        return visible;
    }
}
