package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * <b>Details</b> of the physics asset editor — UE's: the asset with nothing selected, the selected bodies' fields, the
 * selected shapes' fields; several selected are edited together.
 *
 * <p>The skeleton editor's rule for when to rebuild: only when what the pane is built of changes (which kinds of thing are
 * selected, a switch that shows or hides rows) and never while a field holds the keyboard — every value on a row follows
 * the asset on its own.
 */
public class PhysicsDetailsPanel extends UIElement {

    private static final int TEXT_DIM = 0xFF9A9A9A;
    private static final int WARNING = 0xFFE8C14A;

    private final PhysicsAssetEditorState state;
    private final PhysicsPreviewPanel preview;
    private final Inspector inspector = new Inspector();
    private FieldRows.Edits edits = (name, source, mutation) -> mutation.run();
    private Supplier<@Nullable IResourcePath> assetPath = () -> null;
    @Nullable
    private String builtSignature;
    /**
     * The rotation rows' degrees while the shape still turns that way: an euler typed in comes back out of the quaternion as
     * a different triple that means the same, and the row would jump to it ({@code JointPoseHandle}'s lesson).
     */
    private final Vector3f typedEuler = new Vector3f();

    public PhysicsDetailsPanel(PhysicsAssetEditorState state, PhysicsPreviewPanel preview) {
        this.state = state;
        this.preview = preview;
        addClass("es-physics-details");
        layout(l -> l.widthPercent(100).heightPercent(100));
        inspector.layout(l -> l.widthPercent(100).heightPercent(100));
        addChild(inspector);
        addEventListener(UIEvents.TICK, e -> refresh());
    }

    public PhysicsDetailsPanel setEdits(FieldRows.Edits edits) {
        this.edits = edits;
        return this;
    }

    public PhysicsDetailsPanel setAssetPath(Supplier<@Nullable IResourcePath> assetPath) {
        this.assetPath = assetPath;
        return this;
    }

    public PhysicsDetailsPanel setCommands(PhysicsAssetCommands commands) {
        this.commands = commands;
        return this;
    }

    @Nullable
    private PhysicsAssetCommands commands;

    public void refresh() {
        String signature = signature();
        if (signature.equals(builtSignature) || isChildFocused()) {
            return;
        }
        rebuild(signature);
    }

    /** After an undo: every value moved behind the rows' backs. */
    public void reload() {
        rebuild(signature());
    }

    /** What the rows are built of — not their values, which the rows read for themselves. */
    private String signature() {
        StringBuilder out = new StringBuilder();
        out.append(state.writable).append('|').append(state.document.previewSubject()).append('|')
                .append(preview.previewedSkeleton() == null).append('|').append(state.selection()).append('|');
        for (PhysicsBody body : bodies()) {
            out.append(body.overrideMass).append(body.sleepFamily == PhysicsBody.SleepFamily.CUSTOM)
                    .append(body.shapes.isEmpty()).append(';');
        }
        out.append('|').append(shapeKinds()).append('|').append(missingBones().isEmpty());
        return out.toString();
    }

    private void rebuild(String signature) {
        builtSignature = signature;
        inspector.inspect(IConfigurable.create(father -> {
            if (!state.writable) {
                father.addConfigurator(note(() -> Component.translatable("es.physics.read_only"), WARNING));
            }
            List<PhysicsShape> shapes = shapes();
            List<PhysicsBody> bodies = bodies();
            if (state.selection().isEmpty()) {
                assetGroups(father);
                return;
            }
            if (!shapes.isEmpty()) {
                father.addConfigurator(shapeGroup());
            }
            if (!bodies.isEmpty()) {
                bodyGroups(father);
            }
            List<String> bare = state.selectedBonesWithoutBody();
            if (!bare.isEmpty()) {
                father.addConfigurator(note(() -> Component.translatable("es.physics.bone.no_body", String.join(", ", bare)),
                        TEXT_DIM));
            }
        }));
    }

    // ------------------------------------------------------------------ the selection, read live

    /** The selected bodies, themselves or through a shape, as they are now — rows look them up again on every read. */
    private List<PhysicsBody> bodies() {
        List<PhysicsBody> out = new ArrayList<>();
        for (String bone : state.selectedBodies()) {
            PhysicsBody body = state.asset().body(bone);
            if (body != null) {
                out.add(body);
            }
        }
        return out;
    }

    private List<PhysicsShape> shapes() {
        List<PhysicsShape> out = new ArrayList<>();
        for (PhysicsSelection.Shape key : state.selectedShapes()) {
            PhysicsBody body = state.asset().body(key.bone());
            if (body != null && key.index() < body.shapes.size()) {
                out.add(body.shapes.get(key.index()));
            }
        }
        return out;
    }

    private Set<PhysicsShape.Kind> shapeKinds() {
        Set<PhysicsShape.Kind> kinds = EnumSet.noneOf(PhysicsShape.Kind.class);
        for (PhysicsShape shape : shapes()) {
            kinds.add(shape.kind);
        }
        return kinds;
    }

    // ------------------------------------------------------------------ the asset

    private void assetGroups(ConfiguratorGroup father) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.physics.group.asset", false);
        // a view setting the sidecar keeps, not an edit: no undo, no dirty flag
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(PreviewRows.subjectRow("es.preview.subject",
                () -> state.document.previewSubject(), this::choosePreview)));
        group.addConfigurator(note(() -> preview.previewedSkeleton() == null
                ? Component.translatable("es.physics.asset.no_preview") : Component.empty(), WARNING));
        group.addConfigurator(note(this::summary, TEXT_DIM));
        group.addConfigurator(FieldRows.row(PhysicsAsset.class, "notForDedicatedServer",
                () -> List.of(state.asset()), edits));
        group.addConfigurator(materialForAllRow());
        List<String> missing = missingBones();
        if (!missing.isEmpty()) {
            // UE offers to delete these when the asset opens; here they stay until the author says so
            group.addConfigurator(note(() -> PhysicsText.counted("es.physics.asset.missing_bones", missingBones().size(),
                    String.join(", ", missingBones())), WARNING));
            group.addConfigurator(button("es.physics.asset.remove_missing", "es_physics_remove_missing", () ->
                    edits.edit(Component.translatable("es.physics.edit.delete"), new Object(), () -> {
                        for (String bone : missingBones()) {
                            PhysicsAssetEdits.deleteBody(state.asset(), null, bone);
                        }
                    })));
        }
        father.addConfigurator(group);
    }

    /** UE's toolbar Physical Material: one material for every body at once; it reads blank while they differ. */
    private Configurator materialForAllRow() {
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set",
                Component.translatable("es.physics.asset.material_for_all"));
        Configurator row = InspectorFields.assetRef("es.physics.asset.material_for_all", ESAssetKinds.PHYSICAL_MATERIAL,
                () -> {
                    List<PhysicsBody> bodies = state.asset().bodies;
                    String first = bodies.isEmpty() ? null : bodies.getFirst().physicalMaterial;
                    for (PhysicsBody body : bodies) {
                        if (!java.util.Objects.equals(first, body.physicalMaterial)) {
                            return "";
                        }
                    }
                    return first == null ? "" : first;
                },
                ref -> edits.edit(name, source, () -> {
                    for (PhysicsBody body : state.asset().bodies) {
                        body.physicalMaterial = ref == null || ref.isEmpty() ? null : ref;
                    }
                }));
        row.setTips("es.physics.asset.material_for_all.tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** Bodies on bones the preview model does not have. */
    private List<String> missingBones() {
        var rig = preview.previewedSkeleton();
        List<String> missing = new ArrayList<>();
        if (rig == null) {
            return missing;
        }
        for (PhysicsBody body : state.asset().bodies) {
            if (rig.indexOf(body.bone) < 0) {
                missing.add(body.bone);
            }
        }
        return missing;
    }

    private static Configurator button(String textKey, String id, Runnable onClick) {
        com.lowdragmc.lowdraglib2.gui.ui.elements.Button button = new com.lowdragmc.lowdraglib2.gui.ui.elements.Button();
        button.setText(textKey).setOnClick(e -> onClick.run()).setId(id);
        button.layout(l -> l.widthPercent(100));
        return new PanelConfigurator(button);
    }

    private void choosePreview(PreviewSubject subject) {
        state.document.setPreviewSubject(subject);
        EditorMeta.setPreview(assetPath.get(), subject, "");
    }

    private Component summary() {
        PhysicsAsset asset = state.asset();
        int shapes = 0;
        float mass = 0;
        for (PhysicsBody body : asset.bodies) {
            shapes += body.shapes.size();
            mass += PhysicsMasses.of(body);
        }
        return Component.translatable("es.physics.asset.summary", asset.bodies.size(), shapes, asset.constraints.size(),
                PhysicsMasses.format(mass));
    }

    // ------------------------------------------------------------------ bodies

    private void bodyGroups(ConfiguratorGroup father) {
        father.addConfigurator(group(bodiesTitle(), "es.physics.group.body", g -> {
            if (bodies().stream().anyMatch(body -> body.shapes.isEmpty())) {
                // UE puts a box on such a body when the asset opens; here the author is told and offered one
                g.addConfigurator(note(() -> Component.translatable("es.physics.body.no_shapes"), WARNING));
                g.addConfigurator(button("es.physics.body.add_box", "es_physics_add_box", () -> {
                    List<PhysicsSelection> empty = new ArrayList<>();
                    for (PhysicsBody body : bodies()) {
                        if (body.shapes.isEmpty()) {
                            empty.add(new PhysicsSelection.Body(body.bone));
                        }
                    }
                    state.select(empty);
                    if (commands != null) {
                        commands.addShape(PhysicsShape.Kind.BOX);
                    }
                }));
            }
            g.addConfigurator(bodyRow("physicsType"));
            g.addConfigurator(bodyRow("collisionEnabled"));
            g.addConfigurator(materialRow());
        }));
        father.addConfigurator(group(null, "es.physics.group.mass", g -> {
            g.addConfigurator(bodyRow("overrideMass"));
            PhysicsBody last = bodies().getLast();
            if (last.overrideMass) {
                g.addConfigurator(bodyRow("massKg"));
            } else {
                g.addConfigurator(note(() -> {
                    List<PhysicsBody> bodies = bodies();
                    return bodies.isEmpty() ? Component.empty() : Component.translatable("es.physics.body.mass.computed",
                            PhysicsMasses.format(PhysicsMasses.of(bodies.getLast())));
                }, TEXT_DIM));
            }
            g.addConfigurator(bodyRow("massScale"));
            g.addConfigurator(bodyRow("centerOfMassNudge"));
            g.addConfigurator(bodyRow("inertiaScale"));
        }));
        father.addConfigurator(group(null, "es.physics.group.motion", g -> {
            g.addConfigurator(bodyRow("linearDamping"));
            g.addConfigurator(bodyRow("angularDamping"));
            g.addConfigurator(bodyRow("enableGravity"));
            g.addConfigurator(bodyRow("gravityScale"));
            g.addConfigurator(bodyRow("gravityFalloff"));
        }));
        father.addConfigurator(group(null, "es.physics.group.collision", g -> {
            g.addConfigurator(bodyRow("collideBlocks"));
            g.addConfigurator(bodyRow("collideRigidBodies"));
            g.addConfigurator(bodyRow("collideEntities"));
            g.addConfigurator(bodyRow("useCcd"));
            g.addConfigurator(bodyRow("considerForBounds"));
        }));
        father.addConfigurator(group(null, "es.physics.group.sleep", g -> {
            g.addConfigurator(bodyRow("sleepFamily"));
            if (bodies().getLast().sleepFamily == PhysicsBody.SleepFamily.CUSTOM) {
                g.addConfigurator(bodyRow("sleepThresholdMultiplier"));
            }
            g.addConfigurator(bodyRow("skipScaleFromAnimation"));
        }));
    }

    private Supplier<Component> bodiesTitle() {
        return () -> {
            List<PhysicsBody> bodies = bodies();
            return bodies.size() == 1 ? Component.translatable("es.physics.group.body.one", bodies.getFirst().bone)
                    : Component.translatable("es.physics.group.body.many", bodies.size());
        };
    }

    private Configurator bodyRow(String field) {
        return FieldRows.row(PhysicsBody.class, field, this::bodies, edits);
    }

    private Configurator materialRow() {
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set", Component.translatable("es.physics.body.physical_material"));
        Configurator row = InspectorFields.assetRef("es.physics.body.physical_material", ESAssetKinds.PHYSICAL_MATERIAL,
                () -> {
                    List<PhysicsBody> bodies = bodies();
                    String ref = bodies.isEmpty() ? null : bodies.getLast().physicalMaterial;
                    return ref == null ? "" : ref;
                },
                ref -> edits.edit(name, source, () -> {
                    for (PhysicsBody body : bodies()) {
                        body.physicalMaterial = ref == null || ref.isEmpty() ? null : ref;
                    }
                }));
        row.setTips("es.physics.body.physical_material.tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    // ------------------------------------------------------------------ shapes

    private ConfiguratorGroup shapeGroup() {
        return group(() -> {
            List<PhysicsShape> shapes = shapes();
            if (shapes.size() != 1) {
                return Component.translatable("es.physics.group.shape.many", shapes.size());
            }
            PhysicsShape shape = shapes.getFirst();
            return Component.translatable("es.physics.group.shape.one", PhysicsTreePanel.kindName(shape.kind));
        }, "es.physics.group.shape", g -> {
            g.addConfigurator(shapeRow("name"));
            g.addConfigurator(shapeRow("center"));
            g.addConfigurator(rotationRow());
            Set<PhysicsShape.Kind> kinds = shapeKinds();
            // only the sizes every selected shape has: a row that changes nothing on half the selection is a trap
            if (kinds.equals(EnumSet.of(PhysicsShape.Kind.BOX))) {
                g.addConfigurator(shapeRow("halfExtents"));
            }
            if (!kinds.isEmpty() && EnumSet.of(PhysicsShape.Kind.SPHERE, PhysicsShape.Kind.CAPSULE).containsAll(kinds)) {
                g.addConfigurator(shapeRow("radius"));
            }
            if (kinds.equals(EnumSet.of(PhysicsShape.Kind.CAPSULE))) {
                g.addConfigurator(shapeRow("halfHeight"));
            }
            if (kinds.contains(PhysicsShape.Kind.CONVEX)) {
                g.addConfigurator(note(() -> Component.translatable("es.physics.shape.convex_note"), TEXT_DIM));
            }
            g.addConfigurator(shapeRow("contributeToMass"));
            g.addConfigurator(shapeRow("collisionEnabled"));
        });
    }

    private Configurator shapeRow(String field) {
        return FieldRows.row(PhysicsShape.class, field, this::shapes, shapeEdits());
    }

    /** A shape changed by hand is one the generator then leaves alone (doc 56 §17.2): its body is marked as it is edited. */
    private FieldRows.Edits shapeEdits() {
        return (name, source, mutation) -> edits.edit(name, source, () -> {
            mutation.run();
            for (PhysicsBody body : bodies()) {
                PhysicsAssetEdits.shapesEdited(body);
            }
        });
    }

    /** Degrees about X, Y, Z in that order — what every rotation row in this editor shows. */
    private Configurator rotationRow() {
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set", Component.translatable("es.physics.shape.rotation"));
        @SuppressWarnings("unchecked")
        var accessor = (com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor<Vector3f>)
                ConfiguratorAccessors.findByType(Vector3f.class);
        Configurator row = accessor.create("es.physics.shape.rotation", () -> {
            List<PhysicsShape> shapes = shapes();
            if (shapes.isEmpty()) {
                return new Vector3f();
            }
            Quaternionf rotation = shapes.getLast().rotation;
            if (!sameRotation(AdditiveBake.eulerToQuaternion(new float[]{typedEuler.x, typedEuler.y, typedEuler.z}), rotation)) {
                float[] euler = AdditiveBake.quaternionToEuler(rotation);
                typedEuler.set(euler[0], euler[1], euler[2]);
            }
            return new Vector3f(typedEuler);
        }, degrees -> shapeEdits().edit(name, source, () -> {
            // only the axis that was typed: each other selected shape keeps its own angles about the rest
            Vector3f shown = new Vector3f(typedEuler);
            List<PhysicsShape> shapes = shapes();
            for (PhysicsShape shape : shapes) {
                float[] own = shape == shapes.getLast() ? new float[]{shown.x, shown.y, shown.z}
                        : AdditiveBake.quaternionToEuler(shape.rotation);
                for (int axis = 0; axis < 3; axis++) {
                    if (degrees.get(axis) != shown.get(axis)) {
                        own[axis] = degrees.get(axis);
                    }
                }
                shape.rotation.set(AdditiveBake.eulerToQuaternion(own));
            }
            typedEuler.set(degrees);
        }), true, null, null);
        row.setTips("es.physics.shape.rotation.tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private static boolean sameRotation(Quaternionf a, Quaternionf b) {
        return Math.abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w) > 1 - 1e-5f;
    }

    // ------------------------------------------------------------------ building blocks

    /** A group whose title follows the selection, or the plain one. */
    private static ConfiguratorGroup group(@Nullable Supplier<Component> title, String nameKey,
                                           java.util.function.Consumer<ConfiguratorGroup> rows) {
        ConfiguratorGroup group = new ConfiguratorGroup(nameKey, false);
        if (title != null) {
            group.label.bindDataSource(SupplierDataSource.of(title));
        }
        rows.accept(group);
        return group;
    }

    /** A wrapped sentence, following its supplier. */
    private static Configurator note(Supplier<Component> text, int color) {
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(text));
        label.textStyle(style -> style.textColor(color).textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return new PanelConfigurator(label);
    }
}
