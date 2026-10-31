package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>What the physics asset editor can be told to do</b> — UE's commands with UE's keys: shapes added (Ctrl+1/2/3),
 * duplicated (Ctrl+D) and deleted (Delete), bodies deleted with their joints mended, physics types for bodies and all below,
 * selecting all / simulated / kinematic bodies (Ctrl+A/J/K), hiding, showing and isolating (H, G), a body's properties
 * copied and pasted (Ctrl+C/V). One place for the keys, the menus and a test to reach them by.
 */
public final class PhysicsAssetCommands {

    /** What a copied body is marked with on the clipboard, so a paste knows it is one */
    private static final String CLIPBOARD_MARK = "es_physics_body";
    private static final String SHAPES_MARK = "es_physics_shapes";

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
    private Skeleton rig() {
        return preview.previewedSkeleton();
    }

    /** Every bone the selection names: bones, bodies, and the bodies of selected shapes. */
    private Set<String> selectedBones() {
        Set<String> bones = new LinkedHashSet<>();
        for (PhysicsSelection item : state.selection()) {
            switch (item) {
                case PhysicsSelection.Bone bone -> bones.add(bone.bone());
                case PhysicsSelection.Body body -> bones.add(body.bone());
                case PhysicsSelection.Shape shape -> bones.add(shape.bone());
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
                int index = PhysicsAssetEdits.addShape(state.asset(), bone, kind, PhysicsToolsPanel.SETTINGS.disableCollisionsByDefault);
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
        if (shapes.isEmpty() && bodies.isEmpty()) {
            return;
        }
        edit("es.physics.edit.delete", () -> {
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
        edit("es.physics.edit.physics_type", () -> bodies.forEach(body -> body.physicsType = type));
    }

    /**
     * UE's Copy Properties: one selected body, onto the clipboard (as text, so another asset's editor can take it). Nothing
     * for more or fewer than one, as in UE.
     */
    public boolean copyProperties() {
        Set<String> bones = state.selectedBodies();
        PhysicsBody body = bones.size() == 1 ? state.asset().body(bones.iterator().next()) : null;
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
     * UE's Paste Properties onto every selected body: everything the copied one had, its shapes too ({@code
     * CopyBodyPropertiesFrom}) — each keeping its own bone, and its shapes counted as edited by hand.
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
                    String source = body.provenance.source;
                    body.set(copied);
                    body.bone = bone;
                    body.provenance.source = source;
                    PhysicsAssetEdits.shapesEdited(body);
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
                PhysicsBody body = PhysicsAssetEdits.bodyFor(state.asset(), bone, PhysicsToolsPanel.SETTINGS.disableCollisionsByDefault);
                copied.shapes.forEach(shape -> body.shapes.add(shape.copy()));
                PhysicsAssetEdits.shapesEdited(body);
            }
        });
        return true;
    }

    /** What the clipboard holds under a mark of ours — the first body of the asset it carries — or null. */
    @Nullable
    private static PhysicsBody clipboard(String mark) {
        try {
            CompoundTag tag = TagParser.parseTag(Minecraft.getInstance().keyboardHandler.getClipboard());
            if (!tag.getBoolean(mark)) {
                return null;
            }
            PhysicsAsset carrier = PhysicsAssetCodec.read(tag);
            return carrier.bodies.isEmpty() ? null : carrier.bodies.getFirst();
        } catch (Exception notOurs) {
            return null;
        }
    }

    // ------------------------------------------------------------------ selection and visibility

    public void selectAllBodies() {
        List<PhysicsSelection> all = new ArrayList<>();
        for (PhysicsBody body : state.asset().bodies) {
            all.add(new PhysicsSelection.Body(body.bone));
        }
        state.select(all);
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
        if (writable && bodies) {
            menu.crossLine();
            menu.branch("es.physics.menu.physics_type", sub -> {
                for (PhysicsType type : PhysicsType.values()) {
                    sub.leaf(Component.translatable(EnumAccessor.getEnumDisplayKey(type)), () -> setPhysicsType(type, false));
                }
                sub.crossLine();
                for (PhysicsType type : PhysicsType.values()) {
                    sub.leaf(Component.translatable("es.physics.menu.physics_type.below",
                            Component.translatable(EnumAccessor.getEnumDisplayKey(type))), () -> setPhysicsType(type, true));
                }
            });
            menu.leaf(Icons.COPY, "es.physics.menu.copy_properties", this::copyProperties);
            menu.leaf(Icons.PASTE, "es.physics.menu.paste_properties", this::pasteProperties);
            menu.leaf(Icons.DELETE, "es.physics.menu.delete_below", this::deleteBodiesBelow);
        }
        menu.crossLine();
        menu.branch("es.physics.menu.select", sub -> {
            sub.leaf("es.physics.menu.select_all", this::selectAllBodies);
            sub.leaf("es.physics.menu.select_simulated", () -> selectBodiesOfType(PhysicsType.SIMULATED));
            sub.leaf("es.physics.menu.select_kinematic", () -> selectBodiesOfType(PhysicsType.KINEMATIC));
            sub.leaf("es.physics.menu.select_none", state::clearSelection);
        });
        menu.branch("es.physics.menu.visibility", sub -> {
            if (bodies) {
                sub.leaf("es.physics.menu.hide_selected", this::hideSelected);
                sub.leaf("es.physics.menu.show_selected", this::showSelected);
                sub.leaf("es.physics.menu.isolate", this::toggleIsolateSelected);
            }
            sub.leaf("es.physics.menu.show_all", this::showAll);
            sub.leaf("es.physics.menu.hide_all", this::hideAll);
        });
        return menu;
    }
}
