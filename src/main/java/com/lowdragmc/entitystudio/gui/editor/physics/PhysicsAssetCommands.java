package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.Mirror;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.ProfileEdits;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.gen.ChainGenerator;
import com.lowdragmc.entitystudio.core.physics.gen.Symmetry;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What the physics asset editor can be told to do — UE's commands with UE's keys: shapes added (Ctrl+1/2/3), duplicated
 * (Ctrl+D) and deleted (Delete), bodies deleted with their joints mended, physics types for bodies and all below,
 * selecting all / simulated / kinematic bodies (Ctrl+A/J/K), hiding, showing and isolating (H, G), a body's properties
 * copied and pasted (Ctrl+C/V), joints made and edited (Ctrl+Y, Ctrl+P, Q, 1–4), collision between bodies ([ / ]), the
 * Profiles tab's commands. One place for the keys, the menus, the panes and a test to reach them by.
 */
public final class PhysicsAssetCommands {

    /** What a copied body is marked with on the clipboard, so a paste knows it is one */
    private static final String CLIPBOARD_MARK = "es_physics_body";

    private static final String SHAPES_MARK = "es_physics_shapes";
    private static final String CONSTRAINT_MARK = "es_physics_constraint";

    private final PhysicsAssetEditorState state;
    private final PhysicsPreviewPanel preview;
    private final FieldRows.Edits edits;

    PhysicsAssetCommands(PhysicsAssetEditorState state, PhysicsPreviewPanel preview, FieldRows.Edits edits) {
        this.state = state;
        this.preview = preview;
        this.edits = edits;
    }

    private void edit(String nameKey, Runnable mutation) {
        edits.edit(Component.translatable(nameKey), new Object(), mutation);
    }

    @Nullable
    Skeleton rig() {
        return preview.previewedSkeleton();
    }

    /** Every bone the selection names: bones, bodies, and the bodies of selected shapes — not a constraint's ends. */
    private Set<String> selectedBones() {
        Set<String> bones = new LinkedHashSet<>();
        for (PhysicsSelection item : state.selection()) {
            switch (item) {
                case PhysicsSelection.Bone bone -> bones.add(bone.bone());
                case PhysicsSelection.Body body -> bones.add(body.bone());
                case PhysicsSelection.Shape shape -> bones.add(shape.bone());
                case PhysicsSelection.Constraint constraint -> {}
            }
        }
        return bones;
    }

    // ------------------------------------------------------------------ shapes

    /** UE's Add Sphere / Capsule / Box: a new one on every selected body, a body made first for a bare bone; they are selected. */
    public void addShape(PhysicsShape.Kind kind) {
        Set<String> bones = selectedBones();
        if (bones.isEmpty()) {
            return;
        }
        List<PhysicsSelection> added = new ArrayList<>();
        edit("es.physics.edit.add_shape", () -> {
            for (String bone : bones) {
                int index = PhysicsAssetEdits.addShape(
                        state.asset(), bone, kind, PhysicsToolsPanel.SETTINGS.disableCollisionsByDefault);
                added.add(new PhysicsSelection.Shape(bone, index));
            }
        });
        state.select(added);
    }

    /** A copy of each selected shape beside it; the copies are selected. */
    public void duplicateSelectedShapes() {
        List<PhysicsSelection.Shape> shapes = state.selectedShapes();
        if (shapes.isEmpty()) {
            return;
        }
        List<PhysicsSelection> copies = new ArrayList<>();
        edit("es.physics.edit.duplicate", () -> {
            for (PhysicsSelection.Shape shape : shapes) {
                int index = PhysicsAssetEdits.duplicateShape(state.asset(), shape.bone(), shape.index());
                if (index >= 0) {
                    copies.add(new PhysicsSelection.Shape(shape.bone(), index));
                }
            }
        });
        state.select(copies);
    }

    /**
     * UE's Delete: the selected shapes out of their bodies (a body losing its last goes too), and the selected bodies out of
     * the asset, their children joined on to the body above.
     */
    public void deleteSelection() {
        Map<String, List<Integer>> shapes = new LinkedHashMap<>();
        for (PhysicsSelection.Shape shape : state.selectedShapes()) {
            shapes.computeIfAbsent(shape.bone(), bone -> new ArrayList<>()).add(shape.index());
        }
        List<String> bodies = new ArrayList<>();
        for (PhysicsSelection item : state.selection()) {
            if (item instanceof PhysicsSelection.Body body && !shapes.containsKey(body.bone())) {
                bodies.add(body.bone());
            }
        }
        // UE's Delete takes whatever is selected, joints included
        Set<String> joints = new LinkedHashSet<>(state.selectedConstraints());
        if (shapes.isEmpty() && bodies.isEmpty() && joints.isEmpty()) {
            return;
        }
        edit("es.physics.edit.delete", () -> {
            ConstraintEdits.delete(state.asset(), joints);
            shapes.forEach((bone, indices) -> PhysicsAssetEdits.deleteShapes(state.asset(), rig(), bone, indices));
            for (String bone : bodies) {
                PhysicsAssetEdits.deleteBody(state.asset(), rig(), bone);
            }
        });
        state.clearSelection();
    }

    /** UE's Delete All Bodies Below: the selected bodies and every body under them. */
    public void deleteBodiesBelow() {
        List<PhysicsBody> bodies = PhysicsAssetEdits.bodies(state.asset(), state.selectedBodies(), rig(), true);
        if (bodies.isEmpty()) {
            return;
        }
        edit("es.physics.edit.delete", () -> {
            for (PhysicsBody body : bodies) {
                PhysicsAssetEdits.deleteBody(state.asset(), rig(), body.bone);
            }
        });
        state.clearSelection();
    }

    // ------------------------------------------------------------------ bodies

    /** UE's Physics Type, and its Set All Bodies Below. */
    public void setPhysicsType(PhysicsType type, boolean below) {
        List<PhysicsBody> bodies = PhysicsAssetEdits.bodies(state.asset(), state.selectedBodies(), rig(), below);
        if (bodies.isEmpty()) {
            return;
        }
        edit(
                "es.physics.edit.physics_type",
                () -> bodies.forEach(body -> {
                    PhysicsBody before = body.copy();
                    body.physicsType = type;
                    PhysicsAssetEdits.bodyEdited(body, before);
                }));
    }

    /**
     * UE's Copy Properties: one selected body, onto the clipboard (as text, so another asset's editor can take it). Nothing
     * for more or fewer than one, as in UE.
     */
    public boolean copyProperties() {
        Set<String> bones = state.selectedBodies();
        PhysicsBody body =
                bones.size() == 1 ? state.asset().body(bones.iterator().next()) : null;
        if (body == null) {
            return false;
        }
        PhysicsAsset carrier = new PhysicsAsset();
        carrier.bodies.add(body.copy());
        CompoundTag tag = PhysicsAssetCodec.write(carrier);
        tag.putBoolean(CLIPBOARD_MARK, true);
        Minecraft.getInstance().keyboardHandler.setClipboard(tag.toString());
        return true;
    }

    /**
     * UE's Paste Properties onto every selected body: everything the copied one had, its shapes too
     * ({@code CopyBodyPropertiesFrom}) — each keeping its own bone, and its shapes counted as edited by hand.
     */
    public boolean pasteProperties() {
        PhysicsBody copied = clipboardBody();
        Set<String> bones = state.selectedBodies();
        if (copied == null || bones.isEmpty()) {
            return false;
        }
        edit("es.physics.edit.paste_properties", () -> {
            for (String bone : bones) {
                PhysicsBody body = state.asset().body(bone);
                if (body != null) {
                    // where it came from and what of it is the author's stay its own;
                    // what the paste changed is the author's
                    PhysicsBody before = body.copy();
                    body.set(copied);
                    body.bone = bone;
                    body.provenance.set(before.provenance);
                    PhysicsAssetEdits.shapesEdited(body);
                    PhysicsAssetEdits.bodyEdited(body, before);
                }
            }
        });
        return true;
    }

    @Nullable
    private static PhysicsBody clipboardBody() {
        return clipboard(CLIPBOARD_MARK);
    }

    /** UE's Copy Shapes: the selected shapes, as one body's, onto the clipboard. */
    public boolean copyShapes() {
        PhysicsBody carrier = new PhysicsBody("shapes");
        for (PhysicsSelection.Shape key : state.selectedShapes()) {
            PhysicsBody body = state.asset().body(key.bone());
            if (body != null && key.index() < body.shapes.size()) {
                carrier.shapes.add(body.shapes.get(key.index()).copy());
            }
        }
        if (carrier.shapes.isEmpty()) {
            return false;
        }
        PhysicsAsset asset = new PhysicsAsset();
        asset.bodies.add(carrier);
        CompoundTag tag = PhysicsAssetCodec.write(asset);
        tag.putBoolean(SHAPES_MARK, true);
        Minecraft.getInstance().keyboardHandler.setClipboard(tag.toString());
        return true;
    }

    /** UE's Paste Shapes: the copied shapes added to every selected body (or bone, which gets a body for them). */
    public boolean pasteShapes() {
        PhysicsBody copied = clipboard(SHAPES_MARK);
        Set<String> bones = selectedBones();
        if (copied == null || copied.shapes.isEmpty() || bones.isEmpty()) {
            return false;
        }
        edit("es.physics.edit.paste_shapes", () -> {
            for (String bone : bones) {
                PhysicsBody body = PhysicsAssetEdits.bodyFor(
                        state.asset(), bone, PhysicsToolsPanel.SETTINGS.disableCollisionsByDefault);
                copied.shapes.forEach(shape -> body.shapes.add(shape.copy()));
                PhysicsAssetEdits.shapesEdited(body);
            }
        });
        return true;
    }

    // ------------------------------------------------------------------ constraints

    /**
     * UE's Constrain Selected Bodies (Ctrl+Y, {@code OnConstrainChildBodiesToParentBody}): every selected body is joined
     * to the one selected last, a new joint each; the new joints are selected.
     */
    public boolean makeConstraints() {
        List<String> bodies = new ArrayList<>(state.selectedBodies());
        if (bodies.size() < 2) {
            return false;
        }
        String parent = bodies.removeLast();
        return constrainTo(parent, bodies);
    }

    /** UE's Create New Constraint With…: the selected bodies joined to {@code parent}. */
    public boolean constrainTo(String parent, List<String> children) {
        if (!state.writable || state.asset().body(parent) == null) {
            return false;
        }
        List<PhysicsSelection> made = new ArrayList<>();
        edit("es.physics.edit.add_constraint", () -> {
            for (String child : children) {
                if (state.asset().body(child) == null) {
                    continue;
                }
                PhysicsConstraint constraint = ConstraintEdits.make(state.asset(), rig(), child, parent);
                if (constraint != null) {
                    made.add(new PhysicsSelection.Constraint(constraint.name));
                }
            }
        });
        if (!made.isEmpty()) {
            state.select(made);
        }
        return !made.isEmpty();
    }

    private List<PhysicsConstraint> selectedConstraints() {
        List<PhysicsConstraint> out = new ArrayList<>();
        for (String name : state.selectedConstraints()) {
            PhysicsConstraint constraint = state.asset().constraint(name);
            if (constraint != null) {
                out.add(constraint);
            }
        }
        return out;
    }

    /**
     * Runs {@code change} on every selected joint as one step; nothing when none is selected or the asset is read-only. What
     * it changes of a generated joint is then the author's ({@link ConstraintEdits#edited}).
     */
    private boolean onConstraints(String nameKey, Consumer<PhysicsConstraint> change) {
        if (!state.writable || selectedConstraints().isEmpty()) {
            return false;
        }
        edit(nameKey, () -> {
            for (PhysicsConstraint constraint : selectedConstraints()) {
                PhysicsConstraint before = constraint.copy();
                change.accept(constraint);
                ConstraintEdits.edited(constraint, before);
            }
        });
        return true;
    }

    /** UE's Snap (Ctrl+P, and its four parts on the menu): the frames put back on the child bone. */
    public boolean snap(Set<ConstraintEdits.Snap> parts) {
        Skeleton rig = rig();
        return rig != null && onConstraints("es.physics.edit.snap", c -> ConstraintEdits.snap(c, rig, parts));
    }

    /** UE's Reset (Alt+P): the child frame onto the parent frame. */
    public boolean reset() {
        Skeleton rig = rig();
        return rig != null && onConstraints("es.physics.edit.reset", c -> ConstraintEdits.reset(c, rig));
    }

    /** UE's Q: the joint's axes moved round. */
    public boolean cycleOrientation() {
        Skeleton rig = rig();
        return rig != null
                && onConstraints("es.physics.edit.cycle_orientation", c -> ConstraintEdits.cycleOrientation(c, rig));
    }

    /** UE's 1 / 2 / 3: an angle locked or limited. */
    public boolean toggleLock(ConstraintEdits.Angle angle) {
        return onSettings("es.physics.edit.lock", p -> ConstraintEdits.toggleLock(p, angle));
    }

    /** UE's 4: one angle limited at a time, the next each press. */
    public boolean cycleActive() {
        return onSettings("es.physics.edit.cycle_active", ConstraintEdits::cycleActive);
    }

    /** UE's To Ball and Socket / Hinge / Prismatic / Skeletal, and ours. */
    public boolean applyPreset(ConstraintEdits.Preset preset) {
        return onSettings("es.physics.edit.preset", p -> ConstraintEdits.apply(p, preset));
    }

    /**
     * Runs {@code change} on the settings the editor edits now for every selected joint — the current profile's; a joint not
     * in that profile is left alone (UE's properties are read-only then).
     */
    private boolean onSettings(String nameKey, Consumer<ConstraintProfile> change) {
        return onConstraints(nameKey, c -> {
            ConstraintProfile settings = state.editableProfile(c);
            if (settings != null) {
                change.accept(settings);
            }
        });
    }

    /** UE's Copy Properties for a joint: the one selected, onto the clipboard — its settings as it shows them now (UE's buffer). */
    public boolean copyConstraint() {
        List<PhysicsConstraint> constraints = selectedConstraints();
        if (constraints.size() != 1) {
            return false;
        }
        PhysicsConstraint copied = constraints.getFirst().copy();
        copied.profile.set(state.shownProfile(constraints.getFirst()));
        copied.profiles.clear();
        PhysicsAsset carrier = new PhysicsAsset();
        carrier.constraints.add(copied);
        CompoundTag tag = PhysicsAssetCodec.write(carrier);
        tag.putBoolean(CONSTRAINT_MARK, true);
        Minecraft.getInstance().keyboardHandler.setClipboard(tag.toString());
        return true;
    }

    /**
     * UE's Paste Properties onto every selected joint: what the copied one did, into the settings being edited — each keeps
     * where it is, what it joins and its other profiles; one not in the profile being edited is left alone.
     */
    public boolean pasteConstraint() {
        PhysicsConstraint copied = clipboardConstraint();
        return copied != null
                && onSettings("es.physics.edit.paste_properties", p -> ConstraintEdits.copySettings(copied.profile, p));
    }

    boolean clipboardHasConstraint() {
        return clipboardConstraint() != null;
    }

    @Nullable
    private static PhysicsConstraint clipboardConstraint() {
        try {
            CompoundTag tag =
                    TagParser.parseTag(Minecraft.getInstance().keyboardHandler.getClipboard());
            if (!tag.getBoolean(CONSTRAINT_MARK)) {
                return null;
            }
            PhysicsAsset carrier = PhysicsAssetCodec.read(tag);
            return carrier.constraints.isEmpty() ? null : carrier.constraints.getFirst();
        } catch (Exception notOurs) {
            return null;
        }
    }

    /** What the clipboard holds under a mark of ours — the first body of the asset it carries — or null. */
    @Nullable
    private static PhysicsBody clipboard(String mark) {
        try {
            CompoundTag tag =
                    TagParser.parseTag(Minecraft.getInstance().keyboardHandler.getClipboard());
            if (!tag.getBoolean(mark)) {
                return null;
            }
            PhysicsAsset carrier = PhysicsAssetCodec.read(tag);
            return carrier.bodies.isEmpty() ? null : carrier.bodies.getFirst();
        } catch (Exception notOurs) {
            return null;
        }
    }

    // ------------------------------------------------------------------ collision

    /**
     * UE's Enable / Disable Collision ({@code [} / {@code ]}) between the selected bodies, two by two, and Enable / Disable
     * Collision All (Ctrl+{@code [} / Ctrl+{@code ]}) between each of them and every other body.
     */
    public boolean setCollision(boolean collide, boolean withAll) {
        Set<String> bones = state.selectedBodies();
        if (!state.writable || bones.isEmpty() || !withAll && bones.size() < 2) {
            return false;
        }
        edit(
                collide ? "es.physics.edit.enable_collision" : "es.physics.edit.disable_collision",
                () -> PhysicsAssetEdits.setCollision(state.asset(), bones, collide, withAll));
        return true;
    }

    /** A new collision group of the selected bodies (beyond UE). */
    public boolean newCollisionGroup() {
        Set<String> bones = state.selectedBodies();
        if (!state.writable || bones.isEmpty()) {
            return false;
        }
        edit("es.physics.edit.collision_group", () -> {
            PhysicsAssetEdits.newGroup(state.asset(), bones);
            groupedByHand(bones);
        });
        return true;
    }

    /** The selected bodies into the named group, out of any other; null takes them out of every group. */
    public boolean moveToCollisionGroup(@Nullable String name) {
        Set<String> bones = state.selectedBodies();
        if (!state.writable || bones.isEmpty()) {
            return false;
        }
        edit("es.physics.edit.collision_group", () -> {
            PhysicsAssetEdits.moveToGroup(state.asset(), bones, name);
            groupedByHand(bones);
        });
        return true;
    }

    /** A chain's bodies put in a group by hand stay in it when the chain is made again. */
    private void groupedByHand(Set<String> bones) {
        for (String bone : bones) {
            PhysicsBody body = state.asset().body(bone);
            if (body != null && body.provenance.isGenerated()) {
                body.provenance.override(Provenance.GROUP);
            }
        }
    }

    // ------------------------------------------------------------------ profiles

    /**
     * UE's current constraint profile — the one Details, the viewport and the commands edit; null for none. A view setting,
     * no undo step (UE keeps it transient).
     */
    public void setConstraintProfile(@Nullable String name) {
        state.setConstraintProfile(
                name == null || state.asset().constraintProfiles.contains(name) ? name : null);
    }

    /** UE's New: a profile named {@code New} (then {@code New_1}…) with no joint in it, edited from now on. */
    public boolean newConstraintProfile() {
        if (!state.writable) {
            return false;
        }
        // the current one is set inside the step: the step's end drops a current profile the asset does not have
        edit(
                "es.physics.edit.new_profile",
                () -> state.setConstraintProfile(ProfileEdits.newConstraintProfile(state.asset())));
        return true;
    }

    /** UE's Duplicate: the current profile under a new name, its joints with it, and the copy edited from now on. */
    public boolean duplicateConstraintProfile() {
        String current = state.constraintProfile();
        if (!state.writable || current == null) {
            return false;
        }
        edit(
                "es.physics.edit.duplicate_profile",
                () -> state.setConstraintProfile(ProfileEdits.duplicateConstraintProfile(state.asset(), current)));
        return true;
    }

    /** UE's Rename; a name another constraint profile has is refused. */
    public boolean renameConstraintProfile(String to) {
        String current = state.constraintProfile();
        String wanted = to.trim();
        if (!state.writable
                || current == null
                || wanted.isEmpty()
                || state.asset().constraintProfiles.contains(wanted)) {
            return false;
        }
        edit("es.physics.edit.rename_profile", () -> {
            if (ProfileEdits.renameConstraintProfile(state.asset(), current, wanted)) {
                state.setConstraintProfile(wanted);
            }
        });
        return true;
    }

    /** UE's Delete: the current profile gone from every joint, and none edited after. */
    public boolean deleteConstraintProfile() {
        String current = state.constraintProfile();
        if (!state.writable || current == null) {
            return false;
        }
        edit("es.physics.edit.delete_profile", () -> {
            ProfileEdits.deleteConstraintProfile(state.asset(), current);
            state.setConstraintProfile(null);
        });
        return true;
    }

    /** UE's {@code CanAddConstraintToCurrentConstraintProfile}: a profile is current and a selected joint is not in it. */
    public boolean canAssignConstraints() {
        String current = state.constraintProfile();
        return state.writable
                && current != null
                && selectedConstraints().stream().anyMatch(c -> !c.profiles.containsKey(current));
    }

    /** UE's Assign: the selected joints into the current profile, each with the settings it shows now. */
    public boolean assignConstraints() {
        if (!canAssignConstraints()) {
            return false;
        }
        String current = state.constraintProfile();
        edit("es.physics.edit.assign_profile", () -> ProfileEdits.assign(selectedConstraints(), current));
        return true;
    }

    public boolean canUnassignConstraints() {
        String current = state.constraintProfile();
        return state.writable
                && current != null
                && selectedConstraints().stream().anyMatch(c -> c.profiles.containsKey(current));
    }

    /** UE's Unassign: the selected joints out of the current profile, what they had in it gone. */
    public boolean unassignConstraints() {
        if (!canUnassignConstraints()) {
            return false;
        }
        String current = state.constraintProfile();
        edit("es.physics.edit.unassign_profile", () -> ProfileEdits.unassign(selectedConstraints(), current));
        return true;
    }

    /** UE's Select All for a constraint profile: the joints in the current one. */
    public boolean selectConstraintsInProfile() {
        String current = state.constraintProfile();
        if (current == null) {
            return false;
        }
        List<PhysicsSelection> picked = new ArrayList<>();
        for (PhysicsConstraint constraint : state.asset().constraints) {
            if (constraint.profiles.containsKey(current)) {
                picked.add(new PhysicsSelection.Constraint(constraint.name));
            }
        }
        state.select(picked);
        return true;
    }

    /** UE's current physical animation profile; null for none. A view setting, no undo step. */
    public void setAnimationProfile(@Nullable String name) {
        state.setAnimationProfile(
                name == null || state.asset().physicalAnimationProfiles.contains(name) ? name : null);
    }

    public boolean newAnimationProfile() {
        if (!state.writable) {
            return false;
        }
        edit(
                "es.physics.edit.new_profile",
                () -> state.setAnimationProfile(ProfileEdits.newAnimationProfile(state.asset())));
        return true;
    }

    public boolean duplicateAnimationProfile() {
        String current = state.animationProfile();
        if (!state.writable || current == null) {
            return false;
        }
        edit(
                "es.physics.edit.duplicate_profile",
                () -> state.setAnimationProfile(ProfileEdits.duplicateAnimationProfile(state.asset(), current)));
        return true;
    }

    public boolean renameAnimationProfile(String to) {
        String current = state.animationProfile();
        String wanted = to.trim();
        if (!state.writable
                || current == null
                || wanted.isEmpty()
                || state.asset().physicalAnimationProfiles.contains(wanted)) {
            return false;
        }
        edit("es.physics.edit.rename_profile", () -> {
            if (ProfileEdits.renameAnimationProfile(state.asset(), current, wanted)) {
                state.setAnimationProfile(wanted);
            }
        });
        return true;
    }

    public boolean deleteAnimationProfile() {
        String current = state.animationProfile();
        if (!state.writable || current == null) {
            return false;
        }
        edit("es.physics.edit.delete_profile", () -> {
            ProfileEdits.deleteAnimationProfile(state.asset(), current);
            state.setAnimationProfile(null);
        });
        return true;
    }

    /** The selected bodies, themselves or through a shape (UE's {@code UniqueSelectionReferencingBodies}). */
    private List<PhysicsBody> selectedBodyList() {
        List<PhysicsBody> out = new ArrayList<>();
        for (String bone : state.selectedBodies()) {
            PhysicsBody body = state.asset().body(bone);
            if (body != null) {
                out.add(body);
            }
        }
        return out;
    }

    public boolean canAssignBodies() {
        String current = state.animationProfile();
        return state.writable
                && current != null
                && selectedBodyList().stream().anyMatch(b -> !b.physicalAnimation.containsKey(current));
    }

    /** UE's Assign for bodies: a pull of their own in the current profile, starting at nothing. */
    public boolean assignBodies() {
        if (!canAssignBodies()) {
            return false;
        }
        String current = state.animationProfile();
        edit("es.physics.edit.assign_profile", () -> ProfileEdits.assignBodies(selectedBodyList(), current));
        return true;
    }

    public boolean canUnassignBodies() {
        String current = state.animationProfile();
        return state.writable
                && current != null
                && selectedBodyList().stream().anyMatch(b -> b.physicalAnimation.containsKey(current));
    }

    public boolean unassignBodies() {
        if (!canUnassignBodies()) {
            return false;
        }
        String current = state.animationProfile();
        edit("es.physics.edit.unassign_profile", () -> ProfileEdits.unassignBodies(selectedBodyList(), current));
        return true;
    }

    /** UE's Select All Bodies: the bodies in the current physical animation profile. */
    public boolean selectBodiesInProfile() {
        String current = state.animationProfile();
        if (current == null) {
            return false;
        }
        List<PhysicsSelection> picked = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            if (body.physicalAnimation.containsKey(current)) {
                picked.add(new PhysicsSelection.Body(body.bone));
            }
        }
        state.select(picked);
        return true;
    }

    // ------------------------------------------------------------------ selection and visibility

    public void selectAllBodies() {
        List<PhysicsSelection> all = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            all.add(new PhysicsSelection.Body(body.bone));
        }
        state.select(all);
    }

    /** UE's Select All Constraints (Ctrl+Shift+A). */
    public void selectAllConstraints() {
        List<PhysicsSelection> all = new ArrayList<>();
        for (PhysicsConstraint constraint : state.asset().constraints) {
            all.add(new PhysicsSelection.Constraint(constraint.name));
        }
        state.select(all);
    }

    /**
     * UE's Toggle Selection Type (Ctrl+T, {@code ToggleSelectionType}): selected constraints become their child bodies,
     * selected bodies the constraints they hang by.
     */
    public void toggleSelectionType() {
        List<String> joints = state.selectedConstraints();
        List<PhysicsSelection> next = new ArrayList<>();
        if (!joints.isEmpty()) {
            for (String name : joints) {
                PhysicsConstraint constraint = state.asset().constraint(name);
                PhysicsSelection body = constraint == null || state.asset().body(constraint.childBone) == null
                        ? null
                        : new PhysicsSelection.Body(constraint.childBone);
                if (body != null && !next.contains(body)) {
                    next.add(body);
                }
            }
        } else {
            Set<String> bodies = state.selectedBodies();
            for (PhysicsConstraint constraint : state.asset().constraints) {
                if (bodies.contains(constraint.childBone)) {
                    next.add(new PhysicsSelection.Constraint(constraint.name));
                }
            }
        }
        state.select(next);
    }

    /** UE's Select Simulated / Kinematic Bodies. */
    public void selectBodiesOfType(PhysicsType type) {
        List<PhysicsSelection> picked = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            if (body.physicsType == type) {
                picked.add(new PhysicsSelection.Body(body.bone));
            }
        }
        state.select(picked);
    }

    /** UE's H: hidden if any is shown, shown if all are hidden. */
    public void toggleSelectedShown() {
        Set<String> bones = state.selectedBodies();
        if (preview.hiddenBodies().containsAll(bones)) {
            preview.hiddenBodies().removeAll(bones);
        } else {
            preview.hiddenBodies().addAll(bones);
        }
    }

    public void showSelected() {
        preview.hiddenBodies().removeAll(state.selectedBodies());
    }

    public void hideSelected() {
        preview.hiddenBodies().addAll(state.selectedBodies());
    }

    /** UE's G: only the selected shown, or everything again when that is already how it is. */
    public void toggleIsolateSelected() {
        Set<String> others = new HashSet<>();
        for (PhysicsBody body : state.asset().bodies) {
            others.add(body.bone);
        }
        Set<String> selected = state.selectedBodies();
        others.removeAll(selected);
        if (!selected.isEmpty() && !preview.hiddenBodies().equals(others)) {
            preview.hiddenBodies().clear();
            preview.hiddenBodies().addAll(others);
        } else {
            preview.hiddenBodies().clear();
        }
    }

    public void showAll() {
        preview.hiddenBodies().clear();
    }

    public void hideAll() {
        for (PhysicsBody body : state.asset().bodies) {
            preview.hiddenBodies().add(body.bone);
        }
    }

    // ------------------------------------------------------------------ chains (doc 56 §17.14)

    @Nullable
    private ChainGenerator.Fits fits;

    /** What fitting found on the model shown, kept between makes of a chain; null with no model to fit to. */
    @Nullable
    ChainGenerator.Fits fits() {
        Skeleton skeleton = rig();
        List<Mesh> meshes = preview.previewedMeshes();
        if (skeleton == null || meshes.isEmpty()) {
            return null;
        }
        if (fits == null || !fits.isOf(skeleton, meshes)) {
            fits = new ChainGenerator.Fits(skeleton, meshes);
        }
        return fits;
    }

    // ------------------------------------------------------------------ left and right (doc 56 §17.14.3)

    @Nullable
    private Mirror.Opposites opposites;

    /** Each bone's other side in the rig shown — found again for another rig; null with none shown. */
    @Nullable
    Mirror.Opposites opposites() {
        Skeleton skeleton = rig();
        if (skeleton == null) {
            return null;
        }
        if (opposites == null || !opposites.isOf(skeleton)) {
            opposites = Mirror.Opposites.of(skeleton);
        }
        return opposites;
    }

    /** With symmetry on, the bodies across from the selected — what an edit to it changes too. */
    Set<String> following() {
        Mirror.Opposites found = PhysicsViewOptions.symmetry() ? opposites() : null;
        if (found == null) {
            return Set.of();
        }
        Set<String> selected = state.selectedBodies(), across = new HashSet<>();
        for (String bone : selected) {
            String other = found.of(bone);
            if (other != null && !selected.contains(other) && state.asset().body(other) != null) {
                across.add(other);
            }
        }
        return across;
    }

    public boolean canMirror() {
        return state.writable
                && rig() != null
                && (!state.selectedBodies().isEmpty()
                        || !state.selectedConstraints().isEmpty());
    }

    /** UE's Mirror: the selected bodies and joints — the chains of them as chains — made over on the other side, one step. */
    public void mirrorSelection() {
        List<String> joints = new ArrayList<>();
        for (String name : state.selectedConstraints()) {
            PhysicsConstraint constraint = state.asset().constraint(name);
            if (constraint != null) {
                joints.add(constraint.childBone);
            }
        }
        mirror(new ArrayList<>(state.selectedBodies()), joints);
    }

    /** The chain made over on the other side, as a chain set the same. */
    public void mirrorChain(String id) {
        PhysicsChain chain = state.asset().chain(id);
        if (chain != null) {
            mirror(new ArrayList<>(chain.roots), List.of());
        }
    }

    private void mirror(List<String> bodies, List<String> joints) {
        Mirror.Opposites found = opposites();
        if (!state.writable || found == null || bodies.isEmpty() && joints.isEmpty()) {
            return;
        }
        Symmetry.Report[] report = new Symmetry.Report[1];
        edits.edit(
                Component.translatable("es.physics.edit.mirror"),
                new Symmetry.BothSides(),
                () -> report[0] = Symmetry.mirror(state.asset(), found, bodies, joints, fits()));
        Symmetry.Report done = report[0];
        if (done == null) {
            return;
        }
        // what came of it, as UE's toast: the new side selected and named, and what had nothing to mirror to
        List<Component> lines = new ArrayList<>();
        List<PhysicsSelection> made = new ArrayList<>();
        done.made().forEach(bone -> {
            if (state.asset().body(bone) != null) {
                made.add(new PhysicsSelection.Body(bone));
            }
        });
        if (!made.isEmpty()) {
            state.select(made);
            lines.add(Component.translatable("es.physics.mirror.made", String.join(", ", done.made())));
        }
        if (!done.both().isEmpty()) {
            lines.add(Component.translatable("es.physics.mirror.both", String.join(", ", done.both())));
        }
        if (!done.alone().isEmpty()) {
            lines.add(Component.translatable("es.physics.mirror.alone", String.join(", ", done.alone())));
        }
        preview.notice(lines);
    }

    /** The selected bones a chain would start at: each one with no other selected bone above it. */
    List<String> chainRoots() {
        Skeleton skeleton = rig();
        List<String> roots = new ArrayList<>();
        if (skeleton == null) {
            return roots;
        }
        Set<String> bones = selectedBones();
        for (String bone : bones) {
            boolean under = false;
            for (String other : bones) {
                under |= !other.equals(bone) && PhysicsAssetEdits.isAtOrBelow(skeleton, bone, other);
            }
            if (!under && skeleton.indexOf(bone) >= 0) {
                roots.add(bone);
            }
        }
        return roots;
    }

    /** Whether chains can be made here at all: the asset writable and a model shown to fit them to. */
    public boolean canMakeChain() {
        return state.writable && fits() != null;
    }

    /**
     * Why a chain could not start at {@code roots}, or null when it could: none given, one the model has not got, or every
     * one already in a chain.
     */
    @Nullable
    Component whyNotChain(List<String> roots) {
        Skeleton skeleton = rig();
        if (!canMakeChain() || skeleton == null) {
            return Component.translatable("es.physics.chain.new.no_model");
        }
        if (roots.isEmpty()) {
            return Component.translatable("es.physics.chain.new.no_bones");
        }
        for (String root : roots) {
            if (skeleton.indexOf(root) < 0) {
                return Component.translatable("es.physics.chain.new.missing", root);
            }
        }
        for (String root : roots) {
            PhysicsBody body = state.asset().body(root);
            if (body == null || Provenance.chainId(body.provenance.source) == null) {
                return null;
            }
        }
        return Component.translatable("es.physics.chain.new.taken");
    }

    /** A chain called {@code name} from {@code roots}, with a preset's settings or the defaults; its bodies made and selected. */
    public void newChain(List<String> roots, String name, String presetName, @Nullable PhysicsChain preset) {
        ChainGenerator.Fits fits = fits();
        if (fits == null || whyNotChain(roots) != null) {
            return;
        }
        String[] id = new String[1];
        edit("es.physics.edit.new_chain", () -> {
            PhysicsAsset asset = state.asset();
            PhysicsChain chain = new PhysicsChain();
            chain.id = id[0] = ChainGenerator.newId(asset);
            if (preset != null) {
                chain.setSettings(preset);
                chain.preset = presetName;
            }
            chain.name = ProfileEdits.unique(chainNamesTaken(), name.isBlank() ? roots.getFirst() : name.trim());
            chain.roots.addAll(roots);
            asset.chains.add(chain);
            ChainGenerator.makeAll(asset, fits);
        });
        selectChain(id[0]);
    }

    /** The names a new chain may not take: the chains' and the collision groups' (a chain's group is named after it). */
    List<String> chainNamesTaken() {
        List<String> taken = new ArrayList<>();
        state.asset().chains.forEach(other -> taken.add(other.name));
        state.asset().collisionGroups.forEach(group -> taken.add(group.name));
        return taken;
    }

    /** Edits to a chain's settings: each made into its bodies and joints at once, in the same undo step. */
    FieldRows.Edits chainEdits(String id) {
        return (name, source, mutation) -> edits.edit(name, source, () -> {
            mutation.run();
            remakeChain(id);
        });
    }

    private void remakeChain(String id) {
        PhysicsChain chain = state.asset().chain(id);
        ChainGenerator.Fits fits = fits();
        if (chain != null && fits != null) {
            ChainGenerator.make(state.asset(), chain, fits);
        }
    }

    /**
     * A change to which bones a chain covers, in one undo step: every chain made again after it, each after those it hangs
     * inside — what it took from or gave back to another changes how that one is fitted.
     */
    private void reachEdit(String nameKey, Runnable mutation) {
        edit(nameKey, () -> {
            mutation.run();
            ChainGenerator.Fits fits = fits();
            if (fits != null) {
                ChainGenerator.makeAll(state.asset(), fits);
            }
        });
    }

    /**
     * Which bones the chain covers: those under {@code roots}, but {@code excluded} and what is below them. A bone is not
     * both: one made a start comes out of what is left out.
     */
    public void setChainBones(String id, List<String> wantedRoots, List<String> wantedExcluded) {
        // copied first: a caller changing one list hands the chain's own other list back, and clearing it to refill it
        // from itself emptied it
        List<String> roots = List.copyOf(wantedRoots), excluded = List.copyOf(wantedExcluded);
        PhysicsChain chain = state.asset().chain(id);
        if (chain == null || !canMakeChain() || chain.roots.equals(roots) && chain.excluded.equals(excluded)) {
            return;
        }
        boolean starts = !chain.roots.equals(roots);
        reachEdit(starts ? "es.physics.edit.chain_roots" : "es.physics.edit.chain_excluded", () -> {
            PhysicsChain now = state.asset().chain(id);
            now.roots.clear();
            now.roots.addAll(roots);
            now.excluded.clear();
            for (String bone : excluded) {
                if (!roots.contains(bone)) {
                    now.excluded.add(bone);
                }
            }
        });
    }

    /** The chain out, with every body and joint it made and its pair rules — its group, left empty. */
    public void deleteChain(String id) {
        if (state.asset().chain(id) == null) {
            return;
        }
        reachEdit(
                "es.physics.edit.delete_chain",
                () -> ChainGenerator.remove(state.asset(), state.asset().chain(id), rig()));
    }

    /** Its bodies selected: what it made, to look at or tune by hand. */
    public void selectChain(String id) {
        String source = Provenance.chain(id);
        List<PhysicsSelection> bodies = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            if (source.equals(body.provenance.source)) {
                bodies.add(new PhysicsSelection.Body(body.bone));
            }
        }
        state.select(bodies);
    }

    /** The chains of what is selected: bodies, their shapes, joints. */
    Set<String> selectedChains() {
        PhysicsAsset asset = state.asset();
        Set<String> chains = new LinkedHashSet<>();
        for (String bone : state.selectedBodies()) {
            PhysicsBody body = asset.body(bone);
            String id = body == null ? null : Provenance.chainId(body.provenance.source);
            if (id != null && asset.chain(id) != null) {
                chains.add(id);
            }
        }
        for (String name : state.selectedConstraints()) {
            PhysicsConstraint constraint = asset.constraint(name);
            String id = constraint == null ? null : Provenance.chainId(constraint.provenance.source);
            if (id != null && asset.chain(id) != null) {
                chains.add(id);
            }
        }
        return chains;
    }

    /** What of the selected bodies and joints was edited by hand given back to their chains, which make them again. */
    public void giveBackToChains() {
        Set<String> chains = selectedChains();
        if (chains.isEmpty() || !state.writable) {
            return;
        }
        edit("es.physics.edit.give_back", () -> {
            PhysicsAsset asset = state.asset();
            for (String bone : state.selectedBodies()) {
                PhysicsBody body = asset.body(bone);
                if (body != null && chains.contains(Provenance.chainId(body.provenance.source))) {
                    List.copyOf(body.provenance.overrides()).forEach(body.provenance::revert);
                }
            }
            for (String name : state.selectedConstraints()) {
                PhysicsConstraint constraint = asset.constraint(name);
                if (constraint != null && chains.contains(Provenance.chainId(constraint.provenance.source))) {
                    List.copyOf(constraint.provenance.overrides()).forEach(constraint.provenance::revert);
                }
            }
            chains.forEach(this::remakeChain);
        });
    }

    /** Ours, Ctrl+G: every body hidden, or every one shown again when that is already how it is — one key both ways. */
    public void toggleAllShown() {
        boolean allHidden = true;
        for (PhysicsBody body : state.asset().bodies) {
            allHidden &= preview.hiddenBodies().contains(body.bone);
        }
        if (allHidden) {
            showAll();
        } else {
            hideAll();
        }
    }

    // ------------------------------------------------------------------ the menu

    /** UE's right-click menu, for what is selected: shapes, bodies, bare bones — and the selection's own entries always. */
    TreeBuilder.Menu menu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        boolean writable = state.writable;
        boolean anyBone = !selectedBones().isEmpty();
        boolean bodies = !state.selectedBodies().isEmpty();
        boolean shapes = !state.selectedShapes().isEmpty();
        if (writable && anyBone) {
            menu.branch(Icons.ADD, "es.physics.menu.add_shape", sub -> {
                sub.leaf(Icons.ADD, "es.physics.menu.add_sphere", () -> addShape(PhysicsShape.Kind.SPHERE));
                sub.leaf(Icons.ADD, "es.physics.menu.add_capsule", () -> addShape(PhysicsShape.Kind.CAPSULE));
                sub.leaf(Icons.ADD, "es.physics.menu.add_box", () -> addShape(PhysicsShape.Kind.BOX));
                sub.leaf(
                        Icons.ADD,
                        "es.physics.menu.add_tapered_capsule",
                        () -> addShape(PhysicsShape.Kind.TAPERED_CAPSULE));
            });
        }
        if (writable && shapes) {
            menu.leaf(Icons.COPY, "es.physics.menu.duplicate", this::duplicateSelectedShapes);
        }
        if (shapes) {
            menu.leaf(Icons.COPY, "es.physics.menu.copy_shapes", this::copyShapes);
        }
        if (writable && anyBone && clipboard(SHAPES_MARK) != null) {
            menu.leaf(Icons.PASTE, "es.physics.menu.paste_shapes", this::pasteShapes);
        }
        if (writable && (shapes || bodies)) {
            menu.leaf(Icons.DELETE, "es.physics.menu.delete", this::deleteSelection);
        }
        // ours (doc 56 §17.14): a strip made from where it starts, and what a chain made given back to it
        if (canMakeChain() && anyBone) {
            menu.leaf(ESIcons.CHAIN_PRESET, "es.physics.menu.new_chain", () -> NewChainDialog.show(preview, this));
        }
        if (writable && !selectedChains().isEmpty()) {
            menu.leaf("es.physics.menu.give_back", this::giveBackToChains);
        }
        if (canMirror()) {
            menu.leaf("es.physics.menu.mirror", this::mirrorSelection);
        }
        if (writable && bodies) {
            menu.crossLine();
            menu.branch("es.physics.menu.physics_type", sub -> {
                for (PhysicsType type : PhysicsType.values()) {
                    sub.leaf(
                            Component.translatable(EnumAccessor.getEnumDisplayKey(type)),
                            () -> setPhysicsType(type, false));
                }
                sub.crossLine();
                for (PhysicsType type : PhysicsType.values()) {
                    sub.leaf(
                            Component.translatable(
                                    "es.physics.menu.physics_type.below",
                                    Component.translatable(EnumAccessor.getEnumDisplayKey(type))),
                            () -> setPhysicsType(type, true));
                }
            });
            menu.leaf(Icons.COPY, "es.physics.menu.copy_properties", this::copyProperties);
            menu.leaf(Icons.PASTE, "es.physics.menu.paste_properties", this::pasteProperties);
            menu.leaf(Icons.DELETE, "es.physics.menu.delete_below", this::deleteBodiesBelow);
            // UE's Create New Constraint With…: the bodies to hang the selected ones from
            Set<String> selected = state.selectedBodies();
            menu.branch("es.physics.menu.constrain_to", sub -> {
                for (PhysicsBody body : state.asset().bodies) {
                    if (!selected.contains(body.bone)) {
                        sub.leaf(Component.literal(body.bone), () -> constrainTo(body.bone, new ArrayList<>(selected)));
                    }
                }
            });
            if (selected.size() >= 2) {
                menu.leaf("es.physics.menu.constrain_selected", this::makeConstraints);
            }
            collisionMenu(menu, selected);
            if (canAssignBodies()) {
                menu.leaf(
                        Component.translatable("es.physics.menu.assign_profile", state.animationProfile()),
                        this::assignBodies);
            }
            if (canUnassignBodies()) {
                menu.leaf(
                        Component.translatable("es.physics.menu.unassign_profile", state.animationProfile()),
                        this::unassignBodies);
            }
        }
        if (!state.selectedConstraints().isEmpty()) {
            constraintMenu(menu, writable);
        }
        menu.crossLine();
        menu.branch("es.physics.menu.select", sub -> {
            sub.leaf("es.physics.menu.select_all", this::selectAllBodies);
            sub.leaf("es.physics.menu.select_simulated", () -> selectBodiesOfType(PhysicsType.SIMULATED));
            sub.leaf("es.physics.menu.select_kinematic", () -> selectBodiesOfType(PhysicsType.KINEMATIC));
            sub.leaf("es.physics.menu.select_constraints", this::selectAllConstraints);
            if (bodies || !state.selectedConstraints().isEmpty()) {
                sub.leaf("es.physics.menu.toggle_selection_type", this::toggleSelectionType);
            }
            sub.leaf("es.physics.menu.select_none", state::clearSelection);
        });
        menu.branch("es.physics.menu.visibility", sub -> {
            if (bodies) {
                sub.leaf("es.physics.menu.hide_selected", this::hideSelected);
                sub.leaf("es.physics.menu.show_selected", this::showSelected);
                sub.leaf("es.physics.menu.isolate", this::toggleIsolateSelected);
            }
            sub.leaf("es.physics.menu.show_all", this::showAll);
            sub.leaf("es.physics.menu.hide_all", this::toggleAllShown);
        });
        return menu;
    }

    /**
     * UE's Collision menu for bodies: collision on or off between them, or with every body; and our collision groups — a new
     * one of them, into one, out of all.
     */
    private void collisionMenu(TreeBuilder.Menu menu, Set<String> selected) {
        menu.branch("es.physics.menu.collision", sub -> {
            if (selected.size() >= 2) {
                sub.leaf("es.physics.menu.enable_collision", () -> setCollision(true, false));
            }
            sub.leaf("es.physics.menu.enable_collision_all", () -> setCollision(true, true));
            if (selected.size() >= 2) {
                sub.leaf("es.physics.menu.disable_collision", () -> setCollision(false, false));
            }
            sub.leaf("es.physics.menu.disable_collision_all", () -> setCollision(false, true));
            sub.crossLine();
            sub.leaf("es.physics.menu.new_collision_group", this::newCollisionGroup);
            for (CollisionGroup group : state.asset().collisionGroups) {
                String name = group.name;
                sub.leaf(
                        Component.translatable("es.physics.menu.move_to_group", name),
                        () -> moveToCollisionGroup(name));
            }
            if (selected.stream().anyMatch(bone -> state.asset().groupOf(bone) != null)) {
                sub.leaf("es.physics.menu.leave_groups", () -> moveToCollisionGroup(null));
            }
        });
    }

    /** UE's constraint menu: snap and reset, the presets, the locks, the axes, copy and paste, delete, the profile. */
    private void constraintMenu(TreeBuilder.Menu menu, boolean writable) {
        menu.crossLine();
        if (writable) {
            menu.branch("es.physics.menu.snap", sub -> {
                sub.leaf("es.physics.menu.snap_all", () -> snap(ConstraintEdits.SNAP_ALL));
                sub.crossLine();
                for (ConstraintEdits.Snap part : ConstraintEdits.Snap.values()) {
                    sub.leaf("es.physics.menu.snap." + part.name().toLowerCase(Locale.ROOT), () -> snap(Set.of(part)));
                }
            });
            menu.leaf("es.physics.menu.reset", this::reset);
            menu.branch("es.physics.menu.preset", sub -> {
                for (ConstraintEdits.Preset preset : ConstraintEdits.Preset.values()) {
                    sub.leaf(
                            "es.physics.menu.preset." + preset.name().toLowerCase(Locale.ROOT),
                            () -> applyPreset(preset));
                }
            });
            menu.branch("es.physics.menu.angles", sub -> {
                for (ConstraintEdits.Angle angle : ConstraintEdits.Angle.values()) {
                    sub.leaf("es.physics.menu.lock." + angle.name().toLowerCase(Locale.ROOT), () -> toggleLock(angle));
                }
                sub.leaf("es.physics.menu.cycle_active", this::cycleActive);
                sub.leaf("es.physics.menu.cycle_orientation", this::cycleOrientation);
            });
        }
        if (state.selectedConstraints().size() == 1) {
            menu.leaf(Icons.COPY, "es.physics.menu.copy_properties", this::copyConstraint);
        }
        if (writable && clipboardHasConstraint()) {
            menu.leaf(Icons.PASTE, "es.physics.menu.paste_properties", this::pasteConstraint);
        }
        if (canAssignConstraints()) {
            menu.leaf(
                    Component.translatable("es.physics.menu.assign_profile", state.constraintProfile()),
                    this::assignConstraints);
        }
        if (canUnassignConstraints()) {
            menu.leaf(
                    Component.translatable("es.physics.menu.unassign_profile", state.constraintProfile()),
                    this::unassignConstraints);
        }
        // one Delete for the whole selection: the bodies' entry already takes the joints with them
        if (writable && state.selectedBodies().isEmpty()) {
            menu.leaf(Icons.DELETE, "es.physics.menu.delete", this::deleteSelection);
        }
    }
}
