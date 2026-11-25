package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Details of the physics asset editor — UE's: the asset with nothing selected, the selected bodies' fields, the selected
 * shapes' fields; several selected are edited together.
 *
 * <p>The skeleton editor's rule for when to rebuild: only when what the pane is built of changes (which kinds of thing are
 * selected, a switch that shows or hides rows) and never while a field holds the keyboard — every value on a row follows
 * the asset on its own.
 */
public class PhysicsDetailsPanel extends UIElement {

    static final int TEXT_DIM = 0xFF9A9A9A;
    static final int WARNING = 0xFFE8C14A;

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

    /** The asset's own settings and collision groups whatever is selected — the page of its own UE's Profiles tab is. */
    public PhysicsDetailsPanel showingTheAsset() {
        assetOnly = true;
        removeClass("es-physics-details");
        addClass("es-physics-asset-page");
        return this;
    }

    private boolean assetOnly;

    /** The asset page's rows told apart from the same rows in the Details (nothing selected there): their ids end so. */
    private String id(String base) {
        return assetOnly ? base + "_page" : base;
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
        out.append(state.writable)
                .append('|')
                .append(state.document.previewSubject())
                .append('|')
                .append(preview.previewedSkeleton() == null)
                .append('|');
        if (assetOnly || state.selection().isEmpty()) {
            out.append(missingBones().isEmpty());
            for (CollisionGroup group : state.asset().collisionGroups) {
                out.append('|').append(group.name);
            }
            for (PhysicsWarnings.Warning warning : warnings()) {
                out.append('|').append(warning.kind()).append(warning.select().size());
            }
            if (assetOnly) {
                return out.toString();
            }
        }
        out.append(state.selection()).append('|');
        for (PhysicsBody body : bodies()) {
            out.append(body.overrideMass)
                    .append(body.sleepFamily == PhysicsBody.SleepFamily.CUSTOM)
                    .append(body.shapes.isEmpty())
                    .append(body.provenance.source)
                    .append(body.provenance.overrides())
                    .append(';');
        }
        // what a chain made: which parts are the author's shows on their rows
        for (PhysicsConstraint constraint : constraints()) {
            out.append(constraint.provenance.source)
                    .append(constraint.provenance.overrides())
                    .append(';');
        }
        out.append('|')
                .append(shapeKinds())
                .append(anyExtruded())
                .append('|')
                .append(missingBones().isEmpty());
        out.append('|').append(state.constraintProfile()).append('|').append(state.animationProfile());
        for (PhysicsBody body : bodies()) {
            PhysicalAnimationSettings pull =
                    state.animationProfile() == null ? null : body.physicalAnimation.get(state.animationProfile());
            out.append(
                    pull == null
                            ? "-"
                            : pull.local + "" + pull.orientation.mode.ordinal() + pull.position.mode.ordinal());
        }
        // the group rows list the groups: one added, removed or renamed is another set of rows
        for (CollisionGroup group : state.asset().collisionGroups) {
            out.append('|').append(group.name);
        }
        List<PhysicsConstraint> constraints = constraints();
        if (!constraints.isEmpty()) {
            // which rows a constraint's pane has: the drives its mode uses, and each spring's two numbers by its mode
            ConstraintProfile p = profiles().getLast();
            out.append('|')
                    .append(allEditable())
                    .append(wording())
                    .append(p.angularDriveMode)
                    .append(p.swingLimitSettings.soft)
                    .append(p.twistLimitSettings.soft)
                    .append(p.linearLimitSettings.soft);
            for (SpringSetting spring : List.of(
                    p.swingLimitSettings.spring,
                    p.twistLimitSettings.spring,
                    p.linearLimitSettings.spring,
                    p.slerpDrive.spring,
                    p.twistDrive.spring,
                    p.swingDrive.spring,
                    p.linearDriveX.spring,
                    p.linearDriveY.spring,
                    p.linearDriveZ.spring)) {
                out.append(spring.mode.ordinal());
            }
        }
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
            if (assetOnly || state.selection().isEmpty()) {
                assetGroups(father);
                return;
            }
            if (!shapes.isEmpty()) {
                father.addConfigurator(shapeGroup());
            }
            if (!bodies.isEmpty()) {
                bodyGroups(father);
            }
            if (!constraints().isEmpty()) {
                constraintGroups(father);
            }
            List<String> bare = state.selectedBonesWithoutBody();
            if (!bare.isEmpty()) {
                father.addConfigurator(note(
                        () -> Component.translatable("es.physics.bone.no_body", String.join(", ", bare)), TEXT_DIM));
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

    /** The selected constraints as they are now. */
    private List<PhysicsConstraint> constraints() {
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
     * The settings the pane shows: each selected constraint's under the profile being edited — its default with none (UE's
     * edit buffer is the current profile's). While a selected joint is not in that profile, what each one runs on there —
     * shown, not edited ({@link #settingEdits}).
     */
    private List<ConstraintProfile> profiles() {
        boolean editable = allEditable();
        List<ConstraintProfile> out = new ArrayList<>();
        for (PhysicsConstraint constraint : constraints()) {
            out.add(editable ? state.editableProfile(constraint) : state.shownProfile(constraint));
        }
        return out;
    }

    /**
     * Edits to the selected joints: what one changes of a generated joint's frames or angles is then the author's, and
     * generating again leaves it ({@link ConstraintEdits#edited}).
     */
    private final FieldRows.Edits jointEdits = (name, source, mutation) -> edits.edit(name, source, () -> {
        List<PhysicsConstraint> constraints = constraints();
        List<PhysicsConstraint> before = new ArrayList<>(constraints.size());
        for (PhysicsConstraint constraint : constraints) {
            before.add(constraint.copy());
        }
        mutation.run();
        for (int i = 0; i < constraints.size(); i++) {
            ConstraintEdits.edited(constraints.get(i), before.get(i));
        }
    });

    /**
     * Edits to the joints' settings: none while a selected joint is not in the profile being edited. Stricter than UE,
     * whose rows still take the change — into an edit buffer that switching profile throws away unless it is assigned first.
     */
    private final FieldRows.Edits settingEdits = (name, source, mutation) -> {
        if (allEditable()) {
            jointEdits.edit(name, source, mutation);
        }
    };

    /** Every selected joint is in the profile being edited — UE's condition for its constraint rows to be editable. */
    private boolean allEditable() {
        for (PhysicsConstraint constraint : constraints()) {
            if (state.editableProfile(constraint) == null) {
                return false;
            }
        }
        return true;
    }

    private <T> Supplier<List<T>> part(Function<ConstraintProfile, T> part) {
        return () -> {
            List<T> out = new ArrayList<>();
            for (ConstraintProfile profile : profiles()) {
                out.add(part.apply(profile));
            }
            return out;
        };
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
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(PreviewRows.subjectRow(
                "es.preview.subject", () -> state.document.previewSubject(), this::choosePreview)));
        Configurator animation = InspectorFields.assetRef(
                "es.physics.asset.preview_animation",
                ESAssetKinds.CLIP,
                () -> state.document.previewAnimation(),
                this::choosePreviewAnimation);
        animation.setTips("es.physics.asset.preview_animation.tips");
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(animation));
        group.addConfigurator(note(
                () -> preview.previewedSkeleton() == null
                        ? Component.translatable("es.physics.asset.no_preview")
                        : Component.empty(),
                WARNING));
        group.addConfigurator(note(this::summary, TEXT_DIM));
        group.addConfigurator(FieldRows.row(
                PhysicsAsset.class, "solverType", () -> List.of(state.asset()), edits, assetOnly ? "page" : ""));
        group.addConfigurator(FieldRows.row(
                PhysicsAsset.class,
                "notForDedicatedServer",
                () -> List.of(state.asset()),
                edits,
                assetOnly ? "page" : ""));
        group.addConfigurator(materialForAllRow());
        List<String> missing = missingBones();
        if (!missing.isEmpty()) {
            // UE offers to delete these when the asset opens; here they stay until the author says so
            group.addConfigurator(note(
                    () -> PhysicsText.counted(
                            "es.physics.asset.missing_bones", missingBones().size(), String.join(", ", missingBones())),
                    WARNING));
            group.addConfigurator(button(
                    "es.physics.asset.remove_missing",
                    id("es_physics_remove_missing"),
                    () -> edits.edit(Component.translatable("es.physics.edit.delete"), new Object(), () -> {
                        for (String bone : missingBones()) {
                            PhysicsAssetEdits.deleteBody(state.asset(), null, bone);
                        }
                    })));
        }
        father.addConfigurator(group);
        father.addConfigurator(warningsGroup());
        father.addConfigurator(collisionGroupsGroup());
    }

    // ------------------------------------------------------------------ what may shake or fly apart (doc 56 §17.14.4)

    private List<PhysicsWarnings.Warning> warnings() {
        return preview.warnings();
    }

    private ConfiguratorGroup warningsGroup() {
        List<PhysicsWarnings.Warning> found = warnings();
        return group(
                () -> PhysicsText.counted("es.physics.warn.title", warnings().size()),
                "es.physics.warn.title",
                false,
                g -> {
                    if (found.isEmpty()) {
                        g.addConfigurator(note(() -> Component.translatable("es.physics.warn.none"), TEXT_DIM));
                    }
                    for (int i = 0; i < found.size(); i++) {
                        PhysicsWarnings.Warning warning = found.get(i);
                        g.addConfigurator(clickableNote(
                                warning::text, id("es_physics_warning_" + i), () -> state.select(warning.select())));
                        if (state.writable && !warning.pairs().isEmpty()) {
                            // these pairs alone: ] on the selection would part every pair in it
                            g.addConfigurator(button(
                                    "es.physics.warn.overlap.fix",
                                    id("es_physics_warning_fix_" + i),
                                    () -> edits.edit(
                                            Component.translatable("es.physics.warn.overlap.fix"),
                                            new Object(),
                                            () -> warning.pairs().forEach(pair -> state.asset()
                                                    .setPairRule(pair[0], pair[1], false)))));
                        }
                    }
                });
    }

    /** A warning's line: a click selects what it is about. */
    private static Configurator clickableNote(Supplier<Component> text, String id, Runnable onClick) {
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(text));
        label.textStyle(style -> style.textColor(WARNING)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        label.style(style -> style.tooltips(Component.translatable("es.physics.warn.select.tips")));
        label.setId(id);
        label.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                onClick.run();
                e.stopPropagation();
            }
        });
        return new PanelConfigurator(label);
    }

    /**
     * The asset's collision groups (doc 56 §17.2, beyond UE — Ragdoll Dynamics'): each one's name, colour, whether its
     * members collide with each other, its members picked with a click, merged into another or taken away.
     */
    private ConfiguratorGroup collisionGroupsGroup() {
        return group(
                () -> PhysicsText.counted(
                        "es.physics.group.collision_groups",
                        state.asset().collisionGroups.size()),
                "es.physics.group.collision_groups",
                false,
                g -> {
                    // an empty one, whose bodies are picked from each body's Collision Group row; above the list (UE's
                    // + on an array's header), so the new group does not push it from under the cursor
                    if (state.writable) {
                        g.addConfigurator(button(
                                "es.physics.collision_group.add",
                                id("es_physics_collision_group_add"),
                                () -> edits.edit(
                                        Component.translatable("es.physics.edit.collision_group"),
                                        new Object(),
                                        () -> PhysicsAssetEdits.newGroup(state.asset(), List.of()))));
                    }
                    List<CollisionGroup> groups = state.asset().collisionGroups;
                    if (groups.isEmpty()) {
                        g.addConfigurator(
                                note(() -> Component.translatable("es.physics.collision_group.none_yet"), TEXT_DIM));
                    }
                    for (int i = 0; i < groups.size(); i++) {
                        g.addConfigurator(collisionGroup(i));
                    }
                });
    }

    private ConfiguratorGroup collisionGroup(int index) {
        Supplier<CollisionGroup> group =
                () -> index < state.asset().collisionGroups.size()
                        ? state.asset().collisionGroups.get(index)
                        : new CollisionGroup();
        return group(
                () -> PhysicsText.counted(
                        "es.physics.collision_group.title", group.get().bones.size(), group.get().name),
                "es.physics.collision_group.title",
                false,
                g -> {
                    g.addConfigurator(groupNameRow(group, index));
                    Object source = new Object();
                    Component colorName = Component.translatable(
                            "es.physics.edit.set", Component.translatable("es.physics.group_field.color"));
                    var color = new ColorConfigurator(
                            "es.physics.group_field.color",
                            () -> 0xFF000000 | group.get().color,
                            argb -> edits.edit(colorName, source, () -> group.get().color = argb & 0xFFFFFF),
                            0xFF5B8DEF,
                            true);
                    color.setId(id("es_physics_collision_group_color_" + index));
                    g.addConfigurator(ConfiguratorLayouts.shrinkLabel(color));
                    g.addConfigurator(FieldRows.row(
                            CollisionGroup.class,
                            "selfCollide",
                            () -> List.of(group.get()),
                            edits,
                            id(Integer.toString(index))));
                    g.addConfigurator(button(
                            "es.physics.collision_group.select",
                            id("es_physics_collision_group_select_" + index),
                            () -> {
                                List<PhysicsSelection> members = new ArrayList<>();
                                for (String bone : group.get().bones) {
                                    if (state.asset().body(bone) != null) {
                                        members.add(new PhysicsSelection.Body(bone));
                                    }
                                }
                                state.select(members);
                            }));
                    if (state.writable && state.asset().collisionGroups.size() > 1) {
                        g.addConfigurator(mergeRow(group, index));
                    }
                    if (state.writable) {
                        g.addConfigurator(button(
                                "es.physics.collision_group.delete",
                                id("es_physics_collision_group_delete_" + index),
                                () -> edits.edit(
                                        Component.translatable("es.physics.edit.collision_group"),
                                        new Object(),
                                        () -> PhysicsAssetEdits.deleteGroup(state.asset(), group.get().name))));
                    }
                });
    }

    /** A group's name, once typed; one another group has is not taken — groups are told apart by it. */
    private Configurator groupNameRow(Supplier<CollisionGroup> group, int index) {
        Component editName =
                Component.translatable("es.physics.edit.set", Component.translatable("es.physics.group_field.name"));
        Configurator row = CommitTextRow.row("es.physics.group_field.name", () -> group.get().name, wanted -> {
            if (wanted.isEmpty() || PhysicsAssetEdits.group(state.asset(), wanted) != null) {
                return;
            }
            edits.edit(editName, new Object(), () -> group.get().name = wanted);
        });
        row.setTips("es.physics.group_field.name.tips");
        row.setId(id("es_physics_collision_group_name_" + index));
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** "Merge into": every member of this group into the one picked, this one gone. */
    private Configurator mergeRow(Supplier<CollisionGroup> group, int index) {
        List<String> others = new ArrayList<>();
        others.add("");
        for (CollisionGroup other : state.asset().collisionGroups) {
            if (other != group.get()) {
                others.add(other.name);
            }
        }
        var row = new SelectorConfigurator<>(
                "es.physics.collision_group.merge",
                () -> "",
                into -> {
                    if (into == null || into.isEmpty()) {
                        return;
                    }
                    String from = group.get().name;
                    edits.edit(
                            Component.translatable("es.physics.edit.collision_group"),
                            new Object(),
                            () -> PhysicsAssetEdits.mergeGroup(state.asset(), from, into));
                },
                "",
                true,
                others,
                name -> name.isEmpty() ? "es.physics.collision_group.merge.pick" : name);
        row.setTips("es.physics.collision_group.merge.tips");
        row.setId(id("es_physics_collision_group_merge_" + index));
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** The selected bodies' group: picking one moves them into it, out of any other; none takes them out of every group. */
    private Configurator bodyGroupRow(PhysicsAssetCommands run) {
        List<String> names = new ArrayList<>();
        names.add("");
        for (CollisionGroup group : state.asset().collisionGroups) {
            names.add(group.name);
        }
        var row = new SelectorConfigurator<>(
                "es.physics.body.collision_group",
                () -> {
                    List<PhysicsBody> bodies = bodies();
                    CollisionGroup group =
                            bodies.isEmpty() ? null : state.asset().groupOf(bodies.getLast().bone);
                    return group == null ? "" : group.name;
                },
                chosen -> run.moveToCollisionGroup(chosen == null || chosen.isEmpty() ? null : chosen),
                "",
                true,
                names,
                name -> name.isEmpty() ? "es.physics.collision_group.no_group" : name);
        row.setTips("es.physics.body.collision_group.tips");
        row.setId("es_physics_body_collision_group");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** UE's toolbar Physical Material: one material for every body at once; it reads blank while they differ. */
    private Configurator materialForAllRow() {
        Object source = new Object();
        Component name = Component.translatable(
                "es.physics.edit.set", Component.translatable("es.physics.asset.material_for_all"));
        Configurator row = InspectorFields.assetRef(
                "es.physics.asset.material_for_all",
                ESAssetKinds.PHYSICAL_MATERIAL,
                () -> {
                    List<PhysicsBody> bodies = state.asset().bodies;
                    String first = bodies.isEmpty() ? null : bodies.getFirst().physicalMaterial;
                    for (PhysicsBody body : bodies) {
                        if (!Objects.equals(first, body.physicalMaterial)) {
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

    static Configurator button(String textKey, String id, Runnable onClick) {
        Button button = new Button();
        button.setText(textKey).setOnClick(e -> onClick.run()).setId(id);
        button.layout(l -> l.widthPercent(100));
        return new PanelConfigurator(button);
    }

    /** A button saying on hover what it does — one that throws something away. */
    static Configurator button(String textKey, String tipsKey, String id, Runnable onClick) {
        Button button = new Button();
        button.setText(textKey).setOnClick(e -> onClick.run()).setId(id);
        button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        button.layout(l -> l.widthPercent(100));
        return new PanelConfigurator(button);
    }

    private void choosePreview(PreviewSubject subject) {
        state.document.setPreviewSubject(subject);
        EditorMeta.setPreview(assetPath.get(), subject, "");
    }

    /** A view setting the sidecar keeps, as the subject is: no undo, no dirty flag. */
    private void choosePreviewAnimation(@Nullable String clipRef) {
        state.document.setPreviewAnimation(clipRef);
        EditorMeta.setPreviewAnimation(assetPath.get(), clipRef);
    }

    private Component summary() {
        PhysicsAsset asset = state.asset();
        int shapes = 0;
        float mass = 0;
        for (PhysicsBody body : asset.bodies) {
            shapes += body.shapes.size();
            mass += PhysicsMasses.of(body);
        }
        return Component.translatable(
                "es.physics.asset.summary",
                asset.bodies.size(),
                shapes,
                asset.constraints.size(),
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
            chainRows(g, () -> bodies().isEmpty() ? null : bodies().getLast().provenance);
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
                g.addConfigurator(note(
                        () -> {
                            List<PhysicsBody> bodies = bodies();
                            return bodies.isEmpty()
                                    ? Component.empty()
                                    : Component.translatable(
                                            "es.physics.body.mass.computed",
                                            PhysicsMasses.format(PhysicsMasses.of(bodies.getLast())));
                        },
                        TEXT_DIM));
            }
            g.addConfigurator(bodyRow("massScale"));
            g.addConfigurator(bodyRow("centerOfMassNudge"));
            g.addConfigurator(bodyRow("inertiaScale"));
            g.addConfigurator(bodyRow("inertiaConditioning"));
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
            if (commands != null) {
                g.addConfigurator(bodyGroupRow(commands));
                if (state.writable) {
                    g.addConfigurator(button(
                            "es.physics.collision_group.new",
                            "es_physics_collision_group_new",
                            commands::newCollisionGroup));
                }
            }
        }));
        animationGroup(father);
        father.addConfigurator(group(null, "es.physics.group.sleep", g -> {
            g.addConfigurator(bodyRow("sleepFamily"));
            if (bodies().getLast().sleepFamily == PhysicsBody.SleepFamily.CUSTOM) {
                g.addConfigurator(bodyRow("sleepThresholdMultiplier"));
            }
            g.addConfigurator(bodyRow("skipScaleFromAnimation"));
        }));
    }

    /**
     * UE's Physical Animation category: shown while a physical animation profile is being edited, its fields for the bodies
     * in it (UE hides it for a body not in the profile; here a line says so).
     */
    private void animationGroup(ConfiguratorGroup father) {
        String profile = state.animationProfile();
        if (profile == null) {
            return;
        }
        List<PhysicsBody> bodies = bodies();
        boolean allIn = bodies.stream().allMatch(body -> body.physicalAnimation.containsKey(profile));
        father.addConfigurator(group(
                () -> Component.translatable("es.physics.group.physical_animation.of", profile),
                "es.physics.group.physical_animation",
                false,
                g -> {
                    if (!allIn) {
                        g.addConfigurator(note(
                                () -> Component.translatable("es.physics.animation.not_in_profile", profile), WARNING));
                        return;
                    }
                    Supplier<List<PhysicalAnimationSettings>> settings = () -> {
                        List<PhysicalAnimationSettings> out = new ArrayList<>();
                        for (PhysicsBody body : bodies()) {
                            PhysicalAnimationSettings own = body.physicalAnimation.get(profile);
                            if (own != null) {
                                out.add(own);
                            }
                        }
                        return out;
                    };
                    PhysicalAnimationSettings last =
                            bodies.getLast().physicalAnimation.get(profile);
                    g.addConfigurator(FieldRows.row(PhysicalAnimationSettings.class, "local", settings, edits));
                    g.addConfigurator(note(() -> Component.translatable("es.physics.animation.orientation"), TEXT_DIM));
                    springRows(
                            g,
                            "animation_orientation",
                            () -> mapped(settings, s -> s.orientation),
                            last.orientation,
                            edits);
                    if (!last.local) {
                        g.addConfigurator(
                                note(() -> Component.translatable("es.physics.animation.position"), TEXT_DIM));
                        springRows(
                                g, "animation_position", () -> mapped(settings, s -> s.position), last.position, edits);
                    }
                    g.addConfigurator(
                            FieldRows.row(PhysicalAnimationSettings.class, "maxLinearForce", settings, edits));
                    g.addConfigurator(
                            FieldRows.row(PhysicalAnimationSettings.class, "maxAngularForce", settings, edits));
                }));
    }

    private static <A, B> List<B> mapped(Supplier<List<A>> from, Function<A, B> part) {
        List<B> out = new ArrayList<>();
        for (A each : from.get()) {
            out.add(part.apply(each));
        }
        return out;
    }

    private Supplier<Component> bodiesTitle() {
        return () -> {
            List<PhysicsBody> bodies = bodies();
            return bodies.size() == 1
                    ? Component.translatable("es.physics.group.body.one", bodies.getFirst().bone)
                    : Component.translatable("es.physics.group.body.many", bodies.size());
        };
    }

    private Configurator bodyRow(String field) {
        Configurator row = FieldRows.row(PhysicsBody.class, field, this::bodies, bodyEdits);
        List<PhysicsBody> bodies = bodies();
        return bodies.isEmpty() ? row : marked(row, BODY_PARTS.get(field), bodies.getLast().provenance);
    }

    /** What made a body writes, by its rows' fields — a row's label bold where it is the author's (doc 56 §17.14) */
    private static final Map<String, String> BODY_PARTS = Map.of(
            "physicsType",
            Provenance.TYPE,
            "overrideMass",
            Provenance.MASS,
            "massKg",
            Provenance.MASS,
            "massScale",
            Provenance.MASS,
            "linearDamping",
            Provenance.DAMPING,
            "angularDamping",
            Provenance.DAMPING,
            "gravityScale",
            Provenance.GRAVITY);

    private static final Map<String, String> JOINT_PARTS = Map.of(
            "twistMotion",
            Provenance.TWIST,
            "lowerTwistLimit",
            Provenance.TWIST,
            "upperTwistLimit",
            Provenance.TWIST,
            "swing1Motion",
            Provenance.SWING1,
            "swing1Limit",
            Provenance.SWING1,
            "swing2Motion",
            Provenance.SWING2,
            "swing2Limit",
            Provenance.SWING2,
            "angularDriveMode",
            Provenance.DRIVE);
    /** Each such part as the Details name it */
    private static final Map<String, String> PART_NAMES = Map.ofEntries(
            Map.entry(Provenance.SHAPES, "es.physics.part.shapes"),
            Map.entry(Provenance.TYPE, "es.physics.part.type"),
            Map.entry(Provenance.MASS, "es.physics.part.mass"),
            Map.entry(Provenance.DAMPING, "es.physics.part.damping"),
            Map.entry(Provenance.GRAVITY, "es.physics.part.gravity"),
            Map.entry(Provenance.GROUP, "es.physics.part.group"),
            Map.entry(Provenance.FRAMES, "es.physics.part.frames"),
            Map.entry(Provenance.TWIST, "es.physics.part.twist"),
            Map.entry(Provenance.SWING1, "es.physics.part.swing1"),
            Map.entry(Provenance.SWING2, "es.physics.part.swing2"),
            Map.entry(Provenance.DRIVE, "es.physics.part.drive"));

    /** The row's label bold when that part of what a chain made is the author's now — Unity's prefab overrides. */
    private static Configurator marked(Configurator row, @Nullable String part, Provenance provenance) {
        if (part != null && provenance.isOverridden(part) && Provenance.chainId(provenance.source) != null) {
            row.setLabel(row.getLabel().copy().withStyle(ChatFormatting.BOLD));
        }
        return row;
    }

    /**
     * Which chain made the last selected body or joint, and what of it was edited by hand since — what stays when the chain
     * is made again — with the button that gives that back, and the one that selects the chain's bodies.
     */
    private void chainRows(ConfiguratorGroup g, Supplier<Provenance> last) {
        Provenance provenance = last.get();
        PhysicsChain chain = provenance == null ? null : state.asset().chainOf(provenance);
        if (chain == null || commands == null) {
            return;
        }
        String chainId = chain.id;
        g.addConfigurator(note(
                () -> {
                    Provenance now = last.get();
                    PhysicsChain of = now == null ? null : state.asset().chainOf(now);
                    if (of == null) {
                        return Component.empty();
                    }
                    if (now.overrides().isEmpty()) {
                        return Component.translatable("es.physics.chain.member", of.name);
                    }
                    List<String> parts = new ArrayList<>();
                    for (String part : now.overrides()) {
                        parts.add(Component.translatable(PART_NAMES.getOrDefault(part, part))
                                .getString());
                    }
                    return Component.translatable("es.physics.chain.member_edited", of.name, String.join(", ", parts));
                },
                TEXT_DIM));
        if (state.writable && !provenance.overrides().isEmpty()) {
            g.addConfigurator(button(
                    "es.physics.chain.give_back",
                    "es.physics.chain.give_back.tips",
                    id("es_physics_chain_give_back"),
                    commands::giveBackToChains));
        }
        g.addConfigurator(button(
                "es.physics.chain.select_member",
                id("es_physics_chain_select_member"),
                () -> commands.selectChain(chainId)));
    }

    /** Edits to the selected bodies: what of a chain's or the generator's body they change is the author's after. */
    private final FieldRows.Edits bodyEdits = (name, source, mutation) -> edits.edit(name, source, () -> {
        List<PhysicsBody> bodies = bodies();
        List<PhysicsBody> before = new ArrayList<>(bodies.size());
        for (PhysicsBody body : bodies) {
            before.add(body.copy());
        }
        mutation.run();
        for (int i = 0; i < bodies.size(); i++) {
            PhysicsAssetEdits.bodyEdited(bodies.get(i), before.get(i));
        }
    });

    private Configurator materialRow() {
        Object source = new Object();
        Component name = Component.translatable(
                "es.physics.edit.set", Component.translatable("es.physics.body.physical_material"));
        Configurator row = InspectorFields.assetRef(
                "es.physics.body.physical_material",
                ESAssetKinds.PHYSICAL_MATERIAL,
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
        return group(
                () -> {
                    List<PhysicsShape> shapes = shapes();
                    if (shapes.size() != 1) {
                        return Component.translatable("es.physics.group.shape.many", shapes.size());
                    }
                    PhysicsShape shape = shapes.getFirst();
                    return Component.translatable("es.physics.group.shape.one", PhysicsTreePanel.kindName(shape.kind));
                },
                "es.physics.group.shape",
                g -> {
                    g.addConfigurator(shapeRow("name"));
                    g.addConfigurator(shapeRow("center"));
                    g.addConfigurator(rotationRow());
                    Set<PhysicsShape.Kind> kinds = shapeKinds();
                    // only the sizes every selected shape has:
                    // a row that changes nothing on half the selection is a trap
                    if (kinds.equals(EnumSet.of(PhysicsShape.Kind.BOX))) {
                        g.addConfigurator(shapeRow("halfExtents"));
                    }
                    if (!kinds.isEmpty()
                            && EnumSet.of(PhysicsShape.Kind.SPHERE, PhysicsShape.Kind.CAPSULE)
                                    .containsAll(kinds)) {
                        g.addConfigurator(shapeRow("radius"));
                    }
                    if (kinds.equals(EnumSet.of(PhysicsShape.Kind.CAPSULE))) {
                        g.addConfigurator(shapeRow("halfHeight"));
                    }
                    if (kinds.equals(EnumSet.of(PhysicsShape.Kind.TAPERED_CAPSULE))) {
                        g.addConfigurator(FieldRows.row(
                                PhysicsShape.class,
                                "radius",
                                this::shapes,
                                shapeEdits(),
                                "top",
                                "es.physics.shape.top_radius",
                                "es.physics.shape.top_radius.tips"));
                        g.addConfigurator(shapeRow("bottomRadius"));
                        // not the capsule's "half the straight part": the ends' centres, whatever their radii
                        g.addConfigurator(FieldRows.row(
                                PhysicsShape.class,
                                "halfHeight",
                                this::shapes,
                                shapeEdits(),
                                "",
                                "es.physics.shape.half_height",
                                "es.physics.shape.half_height.tapered.tips"));
                        g.addConfigurator(shapeRow("halfWidth"));
                        // UE: EditCondition "Width <= 0.00000001" (TaperedCapsuleElem.h:44); a row that does nothing
                        // is not shown
                        if (!anyExtruded()) {
                            g.addConfigurator(shapeRow("oneSided"));
                        }
                    }
                    if (kinds.contains(PhysicsShape.Kind.CONVEX)) {
                        g.addConfigurator(note(() -> Component.translatable("es.physics.shape.convex_note"), TEXT_DIM));
                    }
                    g.addConfigurator(shapeRow("contributeToMass"));
                    g.addConfigurator(shapeRow("collisionEnabled"));
                });
    }

    /** Whether a selected shape is widened, which makes One Sided do nothing. */
    private boolean anyExtruded() {
        for (PhysicsShape shape : shapes()) {
            if (shape.extruded()) {
                return true;
            }
        }
        return false;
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

    private Configurator rotationRow() {
        return eulerRow(
                "es.physics.shape.rotation",
                "",
                () -> {
                    List<Quaternionf> rotations = new ArrayList<>();
                    for (PhysicsShape shape : shapes()) {
                        rotations.add(shape.rotation);
                    }
                    return rotations;
                },
                shapeEdits(),
                typedEuler);
    }

    /**
     * Degrees about X, Y, Z in that order — what every rotation row in this editor shows. The angles typed are kept as typed
     * ({@code draft}) while they still make the rotation, so a row does not jump to another triple that turns the same way.
     *
     * @param rotations the selected objects' rotations themselves, set in place
     */
    private static Configurator eulerRow(
            String nameKey,
            String idSuffix,
            Supplier<List<Quaternionf>> rotations,
            FieldRows.Edits edits,
            Vector3f draft) {
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set", Component.translatable(nameKey));
        @SuppressWarnings("unchecked")
        var accessor = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        Configurator row = accessor.create(
                nameKey,
                () -> {
                    List<Quaternionf> all = rotations.get();
                    if (all.isEmpty()) {
                        return new Vector3f();
                    }
                    Quaternionf rotation = all.getLast();
                    if (!sameRotation(
                            AdditiveBake.eulerToQuaternion(new float[] {draft.x, draft.y, draft.z}), rotation)) {
                        float[] euler = AdditiveBake.quaternionToEuler(rotation);
                        draft.set(euler[0], euler[1], euler[2]);
                    }
                    return new Vector3f(draft);
                },
                degrees -> edits.edit(name, source, () -> {
                    // only the axis that was typed: each other selected object keeps its own angles about the rest
                    Vector3f shown = new Vector3f(draft);
                    List<Quaternionf> all = rotations.get();
                    for (Quaternionf rotation : all) {
                        float[] own = rotation == all.getLast()
                                ? new float[] {shown.x, shown.y, shown.z}
                                : AdditiveBake.quaternionToEuler(rotation);
                        for (int axis = 0; axis < 3; axis++) {
                            if (degrees.get(axis) != shown.get(axis)) {
                                own[axis] = degrees.get(axis);
                            }
                        }
                        rotation.set(AdditiveBake.eulerToQuaternion(own));
                    }
                    draft.set(degrees);
                }),
                true,
                null,
                null);
        row.setTips(nameKey + ".tips");
        String id = nameKey.replace('.', '_');
        row.setId(idSuffix.isEmpty() ? id : id + "_" + idSuffix);
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    // ------------------------------------------------------------------ constraints

    /** What the constraint rotation rows show as typed, as {@link #typedEuler} is for shapes */
    private final Vector3f childEuler = new Vector3f();

    private final Vector3f parentEuler = new Vector3f();
    private final Vector3f targetEuler = new Vector3f();

    /** UE's constraint Details, its categories in its order (Behavior aside): the joint, its frames, its limits, its drives. */
    private void constraintGroups(ConfiguratorGroup father) {
        father.addConfigurator(group(constraintsTitle(), "es.physics.group.constraint", false, g -> {
            List<PhysicsConstraint> constraints = constraints();
            if (constraints.size() == 1) {
                g.addConfigurator(constraintNameRow());
            }
            g.addConfigurator(note(
                    () -> {
                        List<PhysicsConstraint> now = constraints();
                        if (now.size() != 1) {
                            return Component.empty();
                        }
                        return Component.translatable(
                                "es.physics.constraint.ends", now.getFirst().childBone, now.getFirst().parentBone);
                    },
                    TEXT_DIM));
            chainRows(g, () -> constraints().isEmpty() ? null : constraints().getLast().provenance);
            if (state.constraintProfile() != null) {
                // UE's Constraint category header: whether the joints are in the profile being edited
                boolean in = allEditable();
                g.addConfigurator(note(
                        () -> Component.translatable(
                                in ? "es.physics.constraint.in_profile" : "es.physics.constraint.not_in_profile",
                                String.valueOf(state.constraintProfile())),
                        in ? TEXT_DIM : WARNING));
            }
        }));
        father.addConfigurator(group(null, "es.physics.group.constraint_frames", false, g -> {
            g.addConfigurator(FieldRows.row(PhysicsConstraint.class, "childPosition", this::constraints, jointEdits));
            g.addConfigurator(eulerRow(
                    "es.physics.constraint.child_rotation",
                    "",
                    rotations(c -> c.childRotation),
                    jointEdits,
                    childEuler));
            g.addConfigurator(FieldRows.row(PhysicsConstraint.class, "parentPosition", this::constraints, jointEdits));
            g.addConfigurator(eulerRow(
                    "es.physics.constraint.parent_rotation",
                    "",
                    rotations(c -> c.parentRotation),
                    jointEdits,
                    parentEuler));
            if (state.writable && commands != null) {
                // UE's Snap (Ctrl+P) and Reset (Alt+P); the four parts of a snap are on the right-click menu
                PhysicsAssetCommands run = commands;
                g.addConfigurator(button(
                        "es.physics.constraint.snap",
                        "es_physics_constraint_snap",
                        () -> run.snap(ConstraintEdits.SNAP_ALL)));
                g.addConfigurator(button("es.physics.constraint.reset", "es_physics_constraint_reset", run::reset));
            }
        }));
        // the settings' groups, shown but taking no input while a selected joint is not in the profile being edited.
        // Not dimmed with opacity: below 1 LDLib2 draws the group through a layer,
        // and in this pane that layer came out empty
        boolean editable = allEditable();
        Consumer<ConfiguratorGroup> add = g -> {
            if (!editable) {
                g.setActive(false);
            }
            father.addConfigurator(g);
        };
        add.accept(group(null, "es.physics.group.angular_limits", false, g -> {
            g.addConfigurator(wordingRow());
            switch (wording()) {
                case CONE -> {
                    g.addConfigurator(
                            angleRow("es.physics.constraint.cone_angle", "cone", 0, 180, p -> p.swing1Limit, (p, v) -> {
                                p.swing1Limit = v;
                                p.swing2Limit = v;
                            }));
                    twistRows(g);
                }
                case HINGE -> {
                    g.addConfigurator(note(() -> Component.translatable("es.physics.constraint.hinge_note"), TEXT_DIM));
                    g.addConfigurator(profileRow("lowerTwistLimit"));
                    g.addConfigurator(profileRow("upperTwistLimit"));
                }
                case PATCH -> {
                    g.addConfigurator(angleRow(
                            "es.physics.constraint.patch_yaw",
                            "yaw",
                            0,
                            180,
                            p -> p.swing1Limit,
                            (p, v) -> p.swing1Limit = v));
                    g.addConfigurator(angleRow(
                            "es.physics.constraint.patch_pitch",
                            "pitch",
                            0,
                            180,
                            p -> p.swing2Limit,
                            (p, v) -> p.swing2Limit = v));
                    twistRows(g);
                }
                case THREE_ANGLES -> {
                    g.addConfigurator(profileRow("swing1Motion"));
                    g.addConfigurator(profileRow("swing1Limit"));
                    g.addConfigurator(profileRow("swing2Motion"));
                    g.addConfigurator(profileRow("swing2Limit"));
                    g.addConfigurator(profileRow("swingShape"));
                    twistRows(g);
                }
            }
            g.addConfigurator(limitGroup("swing", p -> p.swingLimitSettings));
            g.addConfigurator(limitGroup("twist", p -> p.twistLimitSettings));
        }));
        add.accept(group(null, "es.physics.group.linear_limits", false, g -> {
            g.addConfigurator(profileRow("linearXMotion"));
            g.addConfigurator(profileRow("linearYMotion"));
            g.addConfigurator(profileRow("linearZMotion"));
            g.addConfigurator(profileRow("linearLimit"));
            g.addConfigurator(
                    FieldRows.row(PhysicsConstraint.class, "scaleLinearLimits", this::constraints, jointEdits));
            g.addConfigurator(limitGroup("linear", p -> p.linearLimitSettings));
        }));
        add.accept(group(null, "es.physics.group.angular_motor", true, g -> {
            g.addConfigurator(profileRow("angularDriveMode"));
            g.addConfigurator(eulerRow(
                    "es.physics.constraint.orientation_target",
                    "",
                    () -> {
                        List<Quaternionf> out = new ArrayList<>();
                        for (ConstraintProfile profile : profiles()) {
                            out.add(profile.orientationTarget);
                        }
                        return out;
                    },
                    settingEdits,
                    targetEuler));
            g.addConfigurator(profileRow("angularVelocityTarget"));
            if (profiles().getLast().angularDriveMode == AngularDriveMode.SLERP) {
                g.addConfigurator(driveGroup("slerp", p -> p.slerpDrive));
            } else {
                g.addConfigurator(driveGroup("twist", p -> p.twistDrive));
                g.addConfigurator(driveGroup("swing", p -> p.swingDrive));
            }
        }));
        add.accept(group(null, "es.physics.group.linear_motor", true, g -> {
            g.addConfigurator(profileRow("linearPositionTarget"));
            g.addConfigurator(profileRow("linearVelocityTarget"));
            g.addConfigurator(driveGroup("linear_x", p -> p.linearDriveX));
            g.addConfigurator(driveGroup("linear_y", p -> p.linearDriveY));
            g.addConfigurator(driveGroup("linear_z", p -> p.linearDriveZ));
        }));
        add.accept(group(null, "es.physics.group.constraint_behavior", true, g -> {
            for (String field : List.of(
                    "disableCollision",
                    "parentDominates",
                    "massConditioning",
                    "projection",
                    "projectionLinearTolerance",
                    "projectionAngularTolerance",
                    "projectionLinearAlpha",
                    "projectionAngularAlpha",
                    "linearBreakable",
                    "linearBreakThreshold",
                    "angularBreakable",
                    "angularBreakThreshold",
                    "linearPlasticity",
                    "linearPlasticityThreshold",
                    "linearPlasticityType",
                    "angularPlasticity",
                    "angularPlasticityThreshold")) {
                g.addConfigurator(profileRow(field));
            }
        }));
    }

    private void twistRows(ConfiguratorGroup g) {
        g.addConfigurator(profileRow("twistMotion"));
        g.addConfigurator(profileRow("lowerTwistLimit"));
        g.addConfigurator(profileRow("upperTwistLimit"));
    }

    /** The author picked UE's three angles while the settings read as another way: shown so until the selection moves */
    private boolean threeAngles;

    private int wordingFor = -1;

    private LimitWording wording() {
        if (wordingFor != state.selectionVersion()) {
            wordingFor = state.selectionVersion();
            threeAngles = false;
        }
        List<ConstraintProfile> profiles = profiles();
        return threeAngles || profiles.isEmpty() ? LimitWording.THREE_ANGLES : LimitWording.of(profiles.getLast());
    }

    /** How the limits are written (doc 56 §17.2): choosing one rewrites every selected joint that way, as one step. */
    private Configurator wordingRow() {
        Object source = new Object();
        Component name =
                Component.translatable("es.physics.edit.set", Component.translatable("es.physics.constraint.wording"));
        @SuppressWarnings("unchecked")
        var accessor = (IConfiguratorAccessor<LimitWording>) ConfiguratorAccessors.findByType(LimitWording.class);
        // with the class: there is no field to read the constants off, and without one the row is a bare label
        Configurator row = accessor.create(
                "es.physics.constraint.wording",
                LimitWording.class,
                this::wording,
                chosen -> {
                    if (chosen == LimitWording.THREE_ANGLES) {
                        threeAngles = true;
                        return;
                    }
                    threeAngles = false;
                    settingEdits.edit(name, source, () -> profiles().forEach(chosen::applyTo));
                },
                true,
                null,
                null);
        row.setTips("es.physics.constraint.wording.tips");
        row.setId("es_physics_constraint_wording");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** A number of degrees that is not one field: written to every selected joint by {@code set}. */
    private Configurator angleRow(
            String nameKey,
            String id,
            float min,
            float max,
            Function<ConstraintProfile, Float> get,
            BiConsumer<ConstraintProfile, Float> set) {
        Object source = new Object();
        Component name = Component.translatable("es.physics.edit.set", Component.translatable(nameKey));
        // built as a float row here:
        // the number accessor takes its type from a field, and with none it counts in whole numbers
        var row = new NumberConfigurator(
                nameKey,
                () -> {
                    List<ConstraintProfile> profiles = profiles();
                    return profiles.isEmpty() ? 0f : get.apply(profiles.getLast());
                },
                value -> settingEdits.edit(name, source, () -> {
                    float clamped = Math.max(min, Math.min(max, value.floatValue()));
                    profiles().forEach(p -> set.accept(p, clamped));
                }),
                0f,
                true);
        row.setRange(min, max).setWheel(1);
        row.setTips(nameKey + ".tips");
        row.setId("es_physics_constraint_" + id);
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private Supplier<Component> constraintsTitle() {
        return () -> {
            List<PhysicsConstraint> constraints = constraints();
            return constraints.size() == 1
                    ? Component.translatable(
                            "es.physics.group.constraint.one",
                            constraints.getFirst().parentBone,
                            constraints.getFirst().childBone)
                    : Component.translatable("es.physics.group.constraint.many", constraints.size());
        };
    }

    private Supplier<List<Quaternionf>> rotations(Function<PhysicsConstraint, Quaternionf> of) {
        return () -> {
            List<Quaternionf> out = new ArrayList<>();
            for (PhysicsConstraint constraint : constraints()) {
                out.add(of.apply(constraint));
            }
            return out;
        };
    }

    private Configurator profileRow(String field) {
        Configurator row = FieldRows.row(ConstraintProfile.class, field, this::profiles, settingEdits);
        List<PhysicsConstraint> constraints = constraints();
        return constraints.isEmpty() ? row : marked(row, JOINT_PARTS.get(field), constraints.getLast().provenance);
    }

    /** How a limit gives: hard (with its bounce) or soft (with its spring). */
    private ConfiguratorGroup limitGroup(String which, Function<ConstraintProfile, LimitSettings> of) {
        return group(null, "es.physics.group." + which + "_limit_softness", true, g -> {
            g.addConfigurator(FieldRows.row(LimitSettings.class, "soft", part(of), settingEdits, which));
            if (of.apply(profiles().getLast()).soft) {
                springRows(g, which, p -> of.apply(p).spring);
            } else {
                g.addConfigurator(FieldRows.row(LimitSettings.class, "restitution", part(of), settingEdits, which));
            }
        });
    }

    private ConfiguratorGroup driveGroup(String which, Function<ConstraintProfile, DriveSettings> of) {
        return group(null, "es.physics.group." + which + "_drive", false, g -> {
            g.addConfigurator(FieldRows.row(DriveSettings.class, "positionDrive", part(of), settingEdits, which));
            g.addConfigurator(FieldRows.row(DriveSettings.class, "velocityDrive", part(of), settingEdits, which));
            springRows(g, which, p -> of.apply(p).spring);
            g.addConfigurator(FieldRows.row(DriveSettings.class, "maxForce", part(of), settingEdits, which));
        });
    }

    /** A spring as it is written (doc 56 §17.2): Hz and a damping ratio, or in physical units. */
    private void springRows(ConfiguratorGroup g, String which, Function<ConstraintProfile, SpringSetting> of) {
        springRows(g, which, part(of), of.apply(profiles().getLast()), settingEdits);
    }

    /** @param last the spring whose mode decides the two numbers shown — the last selected's, as every row reads */
    private static void springRows(
            ConfiguratorGroup g,
            String which,
            Supplier<List<SpringSetting>> targets,
            SpringSetting last,
            FieldRows.Edits edits) {
        g.addConfigurator(FieldRows.row(SpringSetting.class, "mode", targets, edits, which));
        if (last.mode == SpringSetting.Mode.FREQUENCY) {
            g.addConfigurator(FieldRows.row(SpringSetting.class, "frequency", targets, edits, which));
            g.addConfigurator(FieldRows.row(SpringSetting.class, "dampingRatio", targets, edits, which));
        } else {
            g.addConfigurator(FieldRows.row(SpringSetting.class, "stiffness", targets, edits, which));
            g.addConfigurator(FieldRows.row(SpringSetting.class, "damping", targets, edits, which));
        }
    }

    /**
     * The joint's name (UE's Joint Name) — one constraint at a time, once typed. The selection holds constraints by name,
     * so a rename moves the selection with it; a name another joint has is refused, or a click would pick either.
     */
    private Configurator constraintNameRow() {
        Component editName =
                Component.translatable("es.physics.edit.set", Component.translatable("es.physics.constraint.name"));
        Configurator row = CommitTextRow.row(
                "es.physics.constraint.name",
                () -> {
                    List<PhysicsConstraint> constraints = constraints();
                    return constraints.isEmpty() ? "" : constraints.getFirst().name;
                },
                wanted -> {
                    List<PhysicsConstraint> constraints = constraints();
                    if (constraints.size() != 1
                            || wanted.isEmpty()
                            || state.asset().constraint(wanted) != null) {
                        return;
                    }
                    String old = constraints.getFirst().name;
                    List<PhysicsSelection> renamed = new ArrayList<>();
                    for (PhysicsSelection item : state.selection()) {
                        renamed.add(
                                item.equals(new PhysicsSelection.Constraint(old))
                                        ? new PhysicsSelection.Constraint(wanted)
                                        : item);
                    }
                    edits.edit(editName, new Object(), () -> {
                        PhysicsConstraint constraint = state.asset().constraint(old);
                        if (constraint != null) {
                            constraint.name = wanted;
                        }
                    });
                    // a read-only asset took no rename: the selection stays on the joint there is
                    if (state.asset().constraint(wanted) != null) {
                        state.select(renamed);
                    }
                });
        row.setTips("es.physics.constraint.name.tips");
        row.setId("es_physics_constraint_name");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private static boolean sameRotation(Quaternionf a, Quaternionf b) {
        return Math.abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w) > 1 - 1e-5f;
    }

    // ------------------------------------------------------------------ building blocks

    /** A group whose title follows the selection, or the plain one. */
    private static ConfiguratorGroup group(
            @Nullable Supplier<Component> title, String nameKey, Consumer<ConfiguratorGroup> rows) {
        return group(title, nameKey, false, rows);
    }

    /** @param folded starts closed — a group most constraints never use */
    static ConfiguratorGroup group(
            @Nullable Supplier<Component> title, String nameKey, boolean folded, Consumer<ConfiguratorGroup> rows) {
        ConfiguratorGroup group = new ConfiguratorGroup(nameKey, folded);
        if (title != null) {
            group.label.bindDataSource(SupplierDataSource.of(title));
        }
        rows.accept(group);
        return group;
    }

    /** A wrapped sentence, following its supplier. */
    static Configurator note(Supplier<Component> text, int color) {
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(text));
        label.textStyle(style -> style.textColor(color)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
        return new PanelConfigurator(label);
    }
}
