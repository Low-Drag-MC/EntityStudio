package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Inspector's view of one {@link ESObject} — object name, transform, one collapsible group per
 * component, and Unity's trailing "Add Component" row.
 *
 * <p>Here rather than on {@code ESObject}, because entity data has no business carrying dialogs
 * and buttons (design doc 17 §3'.4). It sits next to the scene proxy it shares a lifetime with.
 *
 * <p><b>A component's group is its header bar</b>, the way Unity draws one: the switch at the start
 * of the bar and a {@code ...} menu at the end (move up, move down, remove), rather than an "Enabled"
 * row and a red button buried inside the fold. Both of those are on {@code lineContainer}, which is
 * also what toggles the fold — see {@link #decorateComponentBar}, and the warning in it.
 *
 * <p><b>The three edits that change the panel's shape are undoable</b> — see {@link #pushEdit}, and
 * the note there about what was and was not on the History stack before.
 */
public class ESObjectInspector implements IConfigurable {

    private final ESObject object;
    @Nullable
    private final ESObjectProxy proxy;
    /** Where the structural edits are recorded. Null outside an editor, where there is no undo. */
    @Nullable
    private final ESEditor editor;

    public ESObjectInspector(ESObject object, @Nullable ESObjectProxy proxy, @Nullable ESEditor editor) {
        this.object = object;
        this.proxy = proxy;
        this.editor = editor;
    }

    public ESObject object() {
        return object;
    }

    @Override
    public String getConfigurableName() {
        return object.name();
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ownRows.clear();
        componentRows.clear();
        if (editor != null && PrefabUtility.isOutermostInstanceRoot(object)) {
            father.addConfigurators(createPrefabHeader());
        }
        var nameRow = new StringConfigurator("name", object::name, object::setName, "Object", true);
        nameRow.setId("es_own_name");
        nameRow.textField.setId("es_object_name");
        father.addConfigurators(nameRow);
        ownRows.put(nameRow, List.of("name"));
        // The object's two saved switches, above the transform, where Unity and Unreal both put
        // them. NOT the Hierarchy's eye — that one is this session's and writes EditorVisibility;
        // these two go into the .esprefab, which is why they are here rather than on a row you can
        // hit while looking for something behind a mesh.
        var enabledRow = new BooleanConfigurator("es.object.enabled",
                object::isEnabled, object::setEnabled, true, true);
        var visibleRow = new BooleanConfigurator("es.object.visible",
                object::isVisible, object::setVisible, true, true);
        enabledRow.setId("es_own_enabled");
        visibleRow.setId("es_own_visible");
        father.addConfigurators(enabledRow, visibleRow);
        ownRows.put(enabledRow, List.of("enabled"));
        ownRows.put(visibleRow, List.of("visible"));
        if (proxy != null) {
            int before = father.getConfigurators().size();
            proxy.data().transform().buildConfigurator(father);   // the object's own local TRS
            // each by the field it edits, which is what the transform is saved as among the own
            // properties — the key an override of it is written under
            for (Configurator row : List.copyOf(father.getConfigurators().subList(before, father.getConfigurators().size()))) {
                String key = row.getSourceField() == null ? null : TRANSFORM_KEYS.get(row.getSourceField().getName());
                if (key != null) {
                    ownRows.put(row, List.of(key));
                }
            }
        }
        father.addMenuContributor(this::ownPropertyMenu);
        detailsEpochs.clear();
        for (ESComponent component : object.components()) {
            var group = new ConfiguratorGroup(component.type());
            component.buildConfigurator(group);
            decorateComponentBar(group, component);
            // a group the user opened stays open across a rebuild — a refresh (a script saved over,
            // a component switched) would otherwise fold every component away again
            group.setCollapse(!UNFOLDED.contains(foldKey(component)));
            father.addConfigurators(group);
            detailsEpochs.put(component, component.detailsEpoch());
            componentRows.put(component, new ComponentRows(group, pathsUnder(group)));
            group.addMenuContributor((clicked, menu) -> componentPropertyMenu(component, group, clicked, menu));
        }
        addRemovedComponentRows(father);
        father.addConfigurators(createAddComponentRow());
        // what differs from the nested prefab this object came from, kept marked as values change
        father.addEventListener(UIEvents.TICK, e -> markOverrides());
        // capture, so it runs before the row the pointer went down on changes anything
        father.addEventListener(UIEvents.MOUSE_DOWN, e -> remember(), true);
        remember();
    }

    // ---- nested prefabs: what differs from the source, and what can be done about it (doc 42 §6.2) ----

    /** The transform's fields, by the own-property key each is saved as. */
    private static final Map<String, String> TRANSFORM_KEYS =
            Map.of("localPosition", "t", "localRotation", "r", "localScale", "s");

    /** The rows of the object's own properties, each with its path among them. */
    private final Map<Configurator, List<String>> ownRows = new java.util.IdentityHashMap<>();

    /** A component's group, and each of its rows made from a field with that field's path in the component's data. */
    private record ComponentRows(ConfiguratorGroup group, Map<Configurator, List<String>> rows) {
    }

    private final Map<ESComponent, ComponentRows> componentRows = new java.util.IdentityHashMap<>();

    /**
     * Every row under {@code group} that edits a field, with the path to that field's value in the
     * component's saved data: the saved key of each field on the way down, a flattened one adding
     * none. A row built by hand has no field and so no path — its component is still marked.
     */
    private static Map<Configurator, List<String>> pathsUnder(ConfiguratorGroup group) {
        Map<Configurator, List<String>> paths = new java.util.IdentityHashMap<>();
        collectPaths(group, List.of(), paths);
        return paths;
    }

    private static void collectPaths(ConfiguratorGroup group, List<String> at, Map<Configurator, List<String>> into) {
        for (Configurator row : group.getConfigurators()) {
            List<String> path = at;
            java.lang.reflect.Field field = row.getSourceField();
            if (field != null) {
                String key = com.lowdragmc.lowdraglib2.utils.PersistedParser.persistedKey(field);
                if (key == null) {
                    continue;   // not saved, so never overridden
                }
                if (!com.lowdragmc.lowdraglib2.utils.PersistedParser.isPersistedFlat(field)) {
                    List<String> longer = new ArrayList<>(at);
                    longer.add(key);
                    path = List.copyOf(longer);
                }
                into.put(row, path);
            }
            if (row instanceof ConfiguratorGroup inner) {
                collectPaths(inner, path, into);
            }
        }
    }

    /** Sets every marker to what the object's occurrence says now — cheap: the answer is the editor's, kept a few frames. */
    private void markOverrides() {
        PrefabOverrides overrides = editor == null ? null : editor.prefabs.overridesOf(object);
        boolean linked = overrides != null && object.prefabLink() != null;
        ownRows.forEach((row, path) -> row.setOverridden(linked && overrides.isOverridden(object, null, path)));
        componentRows.forEach((component, rows) -> {
            boolean added = overrides != null && overrides.isAdded(component);
            rows.group().setOverridden(added || linked && overrides.isOverridden(object, component, List.of()));
            rows.rows().forEach((row, path) -> row.setOverridden(linked && !added
                    && overrides.isOverridden(object, component, path)));
        });
    }

    /** Revert and Apply beside an own-property row that differs from the source. */
    private void ownPropertyMenu(Configurator clicked, TreeBuilder.Menu menu) {
        List<String> path = ownRows.get(clicked);
        if (path == null || editor == null) {
            return;
        }
        PrefabOverrides overrides = editor.prefabs.overridesOf(object);
        if (object.prefabLink() == null || overrides == null || !overrides.isOverridden(object, null, path)) {
            return;
        }
        addRevertAndApply(menu, () -> editor.prefabs.revertProperty(object, null, path),
                level -> editor.prefabs.applyProperty(object, null, path, level));
    }

    /**
     * Revert and Apply beside a component row that differs from the source — or, on the component's
     * own bar, for the whole component; and for a component the occurrence added, applying the
     * component itself or taking it off.
     */
    private void componentPropertyMenu(ESComponent component, ConfiguratorGroup group, Configurator clicked,
                                       TreeBuilder.Menu menu) {
        if (editor == null) {
            return;
        }
        PrefabOverrides overrides = editor.prefabs.overridesOf(object);
        if (overrides == null) {
            return;
        }
        if (overrides.isAdded(component)) {
            if (clicked == group) {
                addAddedComponentEntries(menu, component);
            }
            return;
        }
        ComponentRows rows = componentRows.get(component);
        List<String> path = clicked == group ? List.of() : rows == null ? null : rows.rows().get(clicked);
        if (path == null || object.prefabLink() == null || !overrides.isOverridden(object, component, path)) {
            return;
        }
        addRevertAndApply(menu, () -> editor.prefabs.revertProperty(object, component, path),
                level -> editor.prefabs.applyProperty(object, component, path, level));
    }

    private void addRevertAndApply(TreeBuilder.Menu menu, Runnable revert, java.util.function.IntConsumer apply) {
        List<net.minecraft.resources.ResourceLocation> levels = PrefabUtility.applyTargets(object);
        menu.crossLine();
        menu.leaf(Icons.REPLAY, Component.translatable("entitystudio.prefab.revert"), revert);
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(menu, levels, level, com.lowdragmc.entitystudio.gui.editor.view.HierarchyView.applyLabel(levels, level), apply);
        }
    }

    private void addAddedComponentEntries(TreeBuilder.Menu menu, ESComponent component) {
        List<net.minecraft.resources.ResourceLocation> levels = PrefabUtility.applyTargets(object);
        menu.crossLine();
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(menu, levels, level, com.lowdragmc.entitystudio.gui.editor.view.HierarchyView.applyLabel(
                            "entitystudio.prefab.apply_added_component", "entitystudio.prefab.apply_added_component.override",
                            levels, level),
                    at -> editor.prefabs.applyAddedComponent(component, at));
        }
        menu.leaf(Icons.REPLAY, Component.translatable("entitystudio.prefab.revert_added_component"),
                () -> editor.prefabs.revertAddedComponent(component));
    }

    /** An Apply entry for one level — a model prefab's shown and off, as Unity draws it. */
    private static void addApplyLeaf(TreeBuilder.Menu menu, List<net.minecraft.resources.ResourceLocation> levels, int level,
                                     Component label, java.util.function.IntConsumer apply) {
        if (NestedPrefabEditing.isModel(levels.get(level))) {
            menu.disabledLeaf(label);
        } else {
            menu.leaf(label, () -> apply.accept(level));
        }
    }

    /**
     * A row per component the occurrence took off its source — Unity's greyed "(Removed)" header — with
     * putting it back and applying the removal to a level.
     */
    private void addRemovedComponentRows(ConfiguratorGroup father) {
        PrefabOverrides overrides = editor == null ? null : editor.prefabs.overridesOf(object);
        if (overrides == null || object.prefabLink() == null) {
            return;
        }
        for (java.util.UUID id : overrides.removedComponents(object)) {
            ESComponent source = overrides.sourceComponent(object, id);
            if (source == null) {
                continue;
            }
            var row = new Configurator();
            row.setLabel(Component.translatable("entitystudio.prefab.removed_component",
                    Component.translatable(source.componentType().displayName())));
            row.label.textStyle(style -> style.textColor(com.lowdragmc.lowdraglib2.gui.ColorPattern.LIGHT_GRAY.color));
            var revert = new Button().setText("entitystudio.prefab.revert");
            revert.setId("es_revert_removed_" + source.type());
            revert.setOnClick(e -> editor.prefabs.revertRemovedComponent(object, id));
            var apply = new Button().setText("entitystudio.prefab.apply_removal");
            apply.setId("es_apply_removed_" + source.type());
            apply.setOnClick(e -> showMenu(apply, e.x, e.y, levelsMenu(level -> editor.prefabs.applyRemovedComponent(object, id, level))));
            row.addInlineChildren(revert, apply);
            father.addConfigurators(row);
        }
    }

    /** One entry per level an Apply can go to — a model prefab's shown and off, as Unity draws it. */
    private TreeBuilder.Menu levelsMenu(java.util.function.IntConsumer apply) {
        List<net.minecraft.resources.ResourceLocation> levels = PrefabUtility.applyTargets(object);
        var menu = TreeBuilder.Menu.start();
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(menu, levels, level, com.lowdragmc.entitystudio.gui.editor.view.HierarchyView.applyLabel(levels, level), apply);
        }
        return menu;
    }

    /**
     * The top of an occurrence says which prefab it is, with the way into it and into what it
     * overrides — and, as Unity's prefab field there, a way to swap the prefab for another, keeping
     * what it overrides (by name, Unity's defaults). Not for the root of a variant being edited: what
     * it is a variant of is not replaced from inside it.
     */
    private Configurator createPrefabHeader() {
        var handle = PrefabUtility.instanceOf(object);
        var header = new Configurator();
        header.setLabel(Component.translatable("entitystudio.prefab.header", handle.prefab().toString()));
        boolean model = NestedPrefabEditing.isModel(handle.prefab());
        var open = new Button().setText("entitystudio.prefab.header.open");
        open.setId("es_prefab_open");
        if (model) {
            // Unity's Open on a model prefab's occurrence: the model, in the program that opens it
            open.setOnClick(e -> {
                if (editor != null) {
                    editor.prefabs.openModelOf(handle.prefab());
                }
            });
            open.style(style -> style.tooltips(Component.translatable("entitystudio.prefab.open_model.tip")));
        } else {
            open.setOnClick(e -> editor.openPrefab(handle.prefab()));
        }
        var overrides = new Button().setText("entitystudio.prefab.header.overrides");
        overrides.setId("es_prefab_overrides");
        overrides.setOnClick(e -> PrefabOverridesPanel.show(editor, object, overrides, e.x, e.y));
        var replace = new Button().setText("entitystudio.prefab.replace");
        replace.setId("es_prefab_replace");
        replace.setOnClick(e -> pickPrefab(prefab -> editor.prefabs.replace(object, prefab,
                com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabReplacingSettings.DEFAULT)));
        replace.setActive(object.parent() != null);
        header.addInlineChildren(open, overrides, replace);
        return header;
    }

    /** Unity's object picker, for a prefab: the file dialog, taking prefabs only. */
    private void pickPrefab(java.util.function.Consumer<net.minecraft.resources.ResourceLocation> picked) {
        var mui = editor.getModularUI();
        if (mui == null) {
            return;
        }
        com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.showFileDialog("entitystudio.prefab.replace.pick",
                com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader.assetsRoot(), true,
                com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.suffixFilter(com.lowdragmc.entitystudio.runtime.prefab.PrefabFile.EXTENSION),
                file -> {
                    var prefab = file == null ? null : com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader.idFor(file);
                    if (prefab != null) {
                        picked.accept(prefab);
                    }
                }).show(mui);
    }

    private void showMenu(UIElement host, float x, float y, TreeBuilder.Menu menu) {
        var mui = host.getModularUI();
        if (mui == null || menu.isEmpty()) {
            return;
        }
        var root = mui.ui.rootElement;
        var offset = root.worldToLocalLayoutOffset(new Vector2f(x, y));
        root.addChild(new Menu<>(menu.build(), key -> {
                    var ui = TreeBuilder.Menu.uiProvider(key);
                    ui.setId(TreeBuilder.Menu.isCrossLine(key) ? "es_menu_separator" : menuId(key.getB()));
                    return ui;
                })
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .layout(layout -> {
                    layout.left(offset.x);
                    layout.top(offset.y);
                }));
    }

    // ---- undo for what is typed into a row ----

    /**
     * The object as it was the last time the panel knew it — what an edit made in a row is undone
     * back to. Taken when the panel is built and after every recorded edit, and again whenever the
     * pointer goes down in the panel: something else may have changed the object in between (the
     * gizmo, a script, a Revert), and an undo of the next row edit must not undo that too.
     */
    @Nullable
    private ObjectSnapshot known;

    private void remember() {
        known = ObjectSnapshot.of(object);
    }

    /**
     * <b>Row edits are undoable</b> (doc 42 §6.4). LDLib2 asks the inspected configurable for a
     * recorder and this one used to have none, because it is not an {@code INBTSerializable} — so
     * nothing typed into this panel ever went on the History stack, while its structural edits did.
     * Each edit is recorded as the object before and after it: own properties and each component's
     * data, by id.
     */
    @Override
    public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory createHistoryRecorder() {
        return (stack, name, source) -> {
            if (source == this) {
                // LDLib2 records the inspection itself too; selecting an object is not an edit
                return new NoHandle();
            }
            ObjectSnapshot before = known != null ? known : ObjectSnapshot.of(object);
            ObjectSnapshot after = ObjectSnapshot.of(object);
            known = after;
            Runnable[] onExecute = {null};
            Runnable[] onUndo = {null};
            stack.pushHistory(name, EditAction.of(
                    () -> {
                        after.restore(object);
                        known = after;
                        if (onExecute[0] != null) {
                            onExecute[0].run();
                        }
                    },
                    () -> {
                        before.restore(object);
                        known = before;
                        if (onUndo[0] != null) {
                            onUndo[0].run();
                        }
                    }), source, false);
            if (editor != null) {
                editor.prefabs.overridesChanged();
            }
            return new com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle() {
                @Override
                public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle setOnExecute(@Nullable Runnable run) {
                    onExecute[0] = run;
                    return this;
                }

                @Override
                public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle setOnUndo(@Nullable Runnable run) {
                    onUndo[0] = run;
                    return this;
                }
            };
        };
    }

    /** What the inspection's own record gets: nothing to wire. */
    private static final class NoHandle implements com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle {
        @Override
        public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle setOnExecute(@Nullable Runnable onExecute) {
            return this;
        }

        @Override
        public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory.Handle setOnUndo(@Nullable Runnable onUndo) {
            return this;
        }
    }

    /** An object's own properties and each component's data, by component id. */
    private record ObjectSnapshot(CompoundTag own, Map<java.util.UUID, CompoundTag> components) {

        static ObjectSnapshot of(ESObject object) {
            Map<java.util.UUID, CompoundTag> components = new HashMap<>();
            for (ESComponent component : object.components()) {
                components.put(component.id(), component.serialize());
            }
            return new ObjectSnapshot(object.ownProperties(), components);
        }

        void restore(ESObject object) {
            object.applyOwnProperties(own);
            for (ESComponent component : object.components()) {
                CompoundTag data = components.get(component.id());
                if (data != null && !data.equals(component.serialize())) {
                    component.deserialize(data);
                }
            }
        }
    }

    /** What each component's rows were built from — see {@link #detailsChanged()}. */
    private final Map<ESComponent, Integer> detailsEpochs = new HashMap<>();

    /**
     * Whether a component on show has new rows to build since the pane was built — a script saved
     * over with another exposed variable. The editor polls this every tick for the object on show
     * and asks for a refresh when it says so; the rows themselves cannot, since the change may be
     * that there are rows where there were none.
     */
    public boolean detailsChanged() {
        for (var entry : detailsEpochs.entrySet()) {
            if (entry.getKey().detailsEpoch() != entry.getValue()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Which component groups are open, by object and component, for the session — Unity remembers
     * its foldouts the same way. Keyed by the component's place rather than the component, which
     * a rebuild from a fresh instantiation replaces.
     */
    private static final Set<String> UNFOLDED = new HashSet<>();

    /**
     * Forgets the folds of {@code root}'s tree, as {@link EditorVisibility#forget} forgets its hides
     * — and ⚠️ for the same reason: a window holds several documents, so wiping the whole set folded
     * away every group in the other editor's panel.
     */
    public static void forgetFolds(@Nullable ESObject root) {
        if (root == null || UNFOLDED.isEmpty()) {
            return;
        }
        Set<String> closing = new HashSet<>();
        collectUuids(root, closing);
        UNFOLDED.removeIf(key -> {
            int slash = key.indexOf('/');
            return slash > 0 && closing.contains(key.substring(0, slash));
        });
    }

    private static void collectUuids(ESObject object, Set<String> into) {
        into.add(object.uuid().toString());
        for (ESObject child : object.childObjects()) {
            collectUuids(child, into);
        }
    }

    private static String foldKey(ESComponent component) {
        ESObject owner = component.owner();
        int index = 0;
        if (owner != null) {
            for (ESComponent other : owner.components()) {
                if (other == component) {
                    break;
                }
                if (other.type().equals(component.type())) {
                    index++;
                }
            }
        }
        return (owner == null ? "?" : owner.uuid().toString()) + "/" + component.type() + "#" + index;
    }

    // ---- the component header bar ----

    /**
     * Puts the component's switch at the start of its header bar and its {@code ...} menu at the end.
     *
     * <p>The bar is {@code lineContainer}: {@code [folderIcon][name][inline][tip]}, so index 1 is
     * "just after the arrow" — the same slot LDLib2's own {@code IToggleConfigurable} uses. (Not that
     * interface: it comes with an NBT contract that writes its own {@code _enable} key and skips
     * serialising a disabled object, which is not what our format says.)
     *
     * <p>⚠️ <b>The bar itself listens for MOUSE_DOWN and folds the group.</b> Anything put on it must
     * stop that event, or pressing the switch also folds away the component you were about to look at.
     *
     * <p>The ids are keyed by component type, and for a kind that declares
     * {@link ESComponentType#allowMultiple()} the second and later of that kind on the object take
     * an ordinal ({@code _2}, {@code _3}…) — a script, an input context, an FX player. The first keeps
     * the bare id, so a test of a single component reads as before.
     *
     * <p>The bar opens with the kind's icon, the way Unity's component header does: the same picture
     * the Add Component library and the Hierarchy row show for it, so a component is recognised by
     * shape before its name is read.
     */
    private void decorateComponentBar(ConfiguratorGroup group, ESComponent component) {
        String idKey = componentIdKey(component);
        // ⚠️ The name has to give way, or it pushes the trailing button off the pane. A group's label
        // sizes to its text, so in a narrow Inspector "Skinned Mesh Renderer" ran past the right edge
        // and took the "..." with it — the menu was not merely hard to hit, it was outside the panel.
        // Flex + no overflow + roll-on-hover is what LDLib2's own popup title does for the same reason.
        group.label.layout(layout -> layout.flex(1));
        group.label.setOverflowVisible(false);
        group.label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL));
        // addressable, so a scenario unfolds a group by pressing its name as an author does
        group.label.setId("es_component_label_" + idKey);
        // the bar is also where a component reference is dragged from: onto an ESComponent row of
        // another component, or an exposed ESComponent variable of a script — the way a Hierarchy
        // row is dragged onto an ESObject row. Press, then leave the bar with the button held, the
        // way a resource tile starts its drag. The bar's own fold fires on the press, which would
        // fold the rows away under a drag that has only just begun, so the press is taken here and
        // the fold moved to the release: a click without a move still folds, a drag does not.
        boolean[] pressed = new boolean[1];
        group.label.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                pressed[0] = true;
                e.stopPropagation();
            }
        });
        group.label.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (pressed[0] && e.button == 0) {
                pressed[0] = false;
                boolean open = group.isCollapse();
                group.setCollapse(!open);
                String key = foldKey(component);
                if (open) {
                    UNFOLDED.add(key);
                } else {
                    UNFOLDED.remove(key);
                }
            }
        });
        group.label.addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            if (pressed[0]) {
                pressed[0] = false;
                group.label.startDrag(component,
                        com.lowdragmc.entitystudio.client.prefab.ComponentIcons.of(component.componentType()));
            }
        });

        // [arrow][icon][switch][name] — Unity's order. The icon is the kind's, as the Hierarchy row
        // draws it; square, as tall as the bar's row
        UIElement icon = new UIElement().layout(layout -> {
            layout.setAspectRatio(1);
            layout.height(10);
            layout.marginRight(2);
        }).style(style -> style.backgroundTexture(
                com.lowdragmc.entitystudio.client.prefab.ComponentIcons.of(component.componentType())));
        icon.setId("es_component_icon_" + idKey);
        group.lineContainer.addChildAt(icon, 1);

        var toggle = new Toggle()
                .setOn(component.isEnabled(), false)
                .setText("");
        toggle.setOnToggleChanged(component::setEnabled);
        // both keys: the switch has no label of its own now, so the tooltip has to name it before it
        // explains it — otherwise "Enabled" was a lang entry nothing read any more
        toggle.style(style -> style.appendTooltipsString(
                "es.component.enabled", "es.component.enabled.tips"));
        // addressable, so a UI test presses the actual switch rather than calling setEnabled
        toggle.setId("es_component_enabled_" + idKey);
        stopFoldingTheGroup(toggle);
        group.lineContainer.addChildAt(toggle, 2);

        var overflow = new Button().setText("...", false);
        overflow.layout(layout -> {
            layout.width(12);
            layout.height(12);
        });
        overflow.setOnClick(e -> showComponentMenu(overflow, component, e.x, e.y));
        overflow.setId("es_component_menu_" + idKey);
        stopFoldingTheGroup(overflow);
        group.lineContainer.addChild(overflow);
    }

    /**
     * The type id, plus an ordinal for the second and later component of that type on the object —
     * what tells two FX players' switches apart. Position among its own kind, not among all
     * components, so moving an unrelated component above it does not rename it.
     */
    static String componentIdKey(ESComponent component) {
        ESObject owner = component.owner();
        int ordinal = 0;
        if (owner != null) {
            for (ESComponent other : owner.components()) {
                if (other == component) {
                    break;
                }
                if (other.componentType() == component.componentType()) {
                    ordinal++;
                }
            }
        }
        return ordinal == 0 ? component.type() : component.type() + "_" + (ordinal + 1);
    }

    private static void stopFoldingTheGroup(UIElement element) {
        element.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                e.stopPropagation();
            }
        });
    }

    /**
     * The {@code ...} menu — Unity's component header menu: move it, or take it off.
     *
     * <p>Move Up and Move Down are simply absent at the ends rather than greyed out, because the
     * entry that is not there is the honest rendering of "there is nothing above this one".
     */
    private void showComponentMenu(UIElement host, ESComponent component, float x, float y) {
        var mui = host.getModularUI();
        if (mui == null) {
            return;
        }
        int index = object.components().indexOf(component);
        var menu = TreeBuilder.Menu.start();
        PrefabOverrides overrides = editor == null ? null : editor.prefabs.overridesOf(object);
        // a nested prefab's own component stays where its prefab put it, as in Unity; one the
        // occurrence added goes where it likes, and is saved after the source component before it
        boolean movable = object.prefabLink() == null || overrides == null || overrides.isAdded(component);
        if (movable && index > 0) {
            menu.leaf(Icons.UP, Component.translatable("entitystudio.inspector.move_up"),
                    () -> moveComponent(component, -1));
        }
        if (movable && index >= 0 && index < object.components().size() - 1) {
            menu.leaf(Icons.DOWN, Component.translatable("entitystudio.inspector.move_down"),
                    () -> moveComponent(component, 1));
        }
        if (overrides != null && overrides.isAdded(component)) {
            addAddedComponentEntries(menu, component);
        } else if (overrides != null && object.prefabLink() != null
                && overrides.isOverridden(object, component, List.of())) {
            addRevertAndApply(menu, () -> editor.prefabs.revertProperty(object, component, List.of()),
                    level -> editor.prefabs.applyProperty(object, component, List.of(), level));
        }
        menu.crossLine();
        menu.leaf(Icons.REMOVE, Component.translatable("entitystudio.inspector.remove_component"),
                () -> removeComponent(component));
        var root = mui.ui.rootElement;
        var offset = root.worldToLocalLayoutOffset(new Vector2f(x, y));
        root.addChild(new Menu<>(menu.build(), key -> {
                    var ui = TreeBuilder.Menu.uiProvider(key);
                    ui.setId(TreeBuilder.Menu.isCrossLine(key) ? "es_menu_separator" : menuId(key.getB()));
                    return ui;
                })
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .layout(layout -> {
                    layout.left(offset.x);
                    layout.top(offset.y);
                }));
    }

    /**
     * A stable id for a menu row, taken from the <b>translation key</b> rather than the translated
     * text — a UI test that named the English string would go green in one language and red in the
     * next, which is the least useful way for a test to fail.
     */
    private static String menuId(Component text) {
        String key = text.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey() : text.getString();
        return "es_menu_" + key.substring(key.lastIndexOf('.') + 1);
    }

    // ---- the three edits, all undoable ----

    /**
     * <b>Every structural edit goes on the History stack</b>, the way the Hierarchy's drag-reparent
     * already did.
     *
     * <p>Without this the panel was half undoable and half not, in a way nothing announced: LDLib2's
     * {@code Inspector} records a row edit through {@code IConfigurable.createHistoryRecorder()},
     * whose default wants an {@code INBTSerializable} — and {@code ESObjectInspector} is not one, so
     * the recorder is null and <b>nothing typed into this panel was ever undoable</b>. Explicit
     * actions with a real inverse are the answer for the three edits that change the panel's shape;
     * the rows are a separate question (see {@code docs/design/README.md} §7.2.2).
     *
     * <p>With no editor open the edit still happens — a headless or test caller is not asking for an
     * undo stack, it is asking for the component to move.
     */
    private void pushEdit(String nameKey, EditAction action) {
        if (editor == null) {
            action.execute();
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey), action);
    }

    /**
     * ⚠️ <b>Undo/redo of an add or a remove cannot reuse the instance.</b> {@code removeComponent}
     * ends the component ({@code onDestroy}, once ever, deliberately), so a redo has to build a fresh
     * one and pour the recorded NBT back into it — which is also what Unity does. The snapshot is
     * taken at the moment of removal, not of the click, so a component that was edited and then
     * removed comes back with those edits.
     *
     * <p>⚠️ The snapshot is the object's <b>envelope</b> of it, not its data alone: the envelope carries
     * its id, which a reference to it and a nested prefab's record name it by. Brought back under a new
     * id it was another component — every reference to it pointed at nothing, and an occurrence read
     * one of its prefab's components taken off and one of the kind added.
     */
    private void addComponent(AddComponentLibrary.Pick pick) {
        ESComponentType type = pick.type();
        ESComponent[] live = {null};
        CompoundTag[] envelope = {null};
        // ⚠️ Whichever companions were MISSING at the moment of the click, so undo takes back exactly
        // what the click added. Recomputing them on redo would drop one the author had since deleted.
        List<String> companions = missingCompanions(type);
        List<ESComponent> brought = new ArrayList<>(companions.size());
        List<CompoundTag> broughtEnvelopes = new ArrayList<>(companions.size());
        pushEdit("entitystudio.inspector.history.add", EditAction.of(
                () -> {
                    // the way it was picked makes it — a preset's starting values; a redo reads back the
                    // envelope the undo recorded, id included
                    ESComponent created = envelope[0] != null ? ESObject.readComponent(envelope[0], object.uuid(), 0)
                            : pick.factory().get();
                    if (created == null) {
                        return;
                    }
                    object.addComponent(created);
                    live[0] = created.owner() == object ? created : null;
                    brought.clear();
                    if (envelope[0] != null) {
                        for (CompoundTag companionEnvelope : broughtEnvelopes) {
                            ESComponent companion = ESObject.readComponent(companionEnvelope, object.uuid(), 0);
                            object.addComponent(companion);
                            if (companion.owner() == object) {
                                brought.add(companion);
                            }
                        }
                    } else {
                        for (String companionId : companions) {
                            ESComponent companion = ESComponents.create(companionId);
                            if (companion != null) {
                                object.addComponent(companion);
                                if (companion.owner() == object) {
                                    brought.add(companion);
                                }
                            }
                        }
                    }
                    InspectorRefresh.request();
                },
                () -> {
                    // companions first, so the thing that asked for them is still there while they go
                    broughtEnvelopes.clear();
                    for (ESComponent companion : brought) {
                        broughtEnvelopes.add(ESObject.writeComponent(companion));
                        object.removeComponent(companion);
                    }
                    brought.clear();
                    if (live[0] != null) {
                        envelope[0] = ESObject.writeComponent(live[0]);
                        object.removeComponent(live[0]);
                        live[0] = null;
                    }
                    InspectorRefresh.request();
                }));
    }

    /**
     * The companions this object does not already carry — see {@link ESComponentType#companions()}.
     *
     * <p>Asked of the object rather than added blindly, so adding a second producer to a prefab that
     * already declares an input context does not declare it twice. {@code addComponent} would refuse
     * a duplicate of a unique type anyway, but a type that {@code allowsMultiple} would not, and the
     * author would get a second empty row they did not ask for.
     */
    private List<String> missingCompanions(ESComponentType type) {
        if (type.companions().isEmpty()) {
            return List.of();
        }
        List<String> missing = new ArrayList<>(type.companions().size());
        for (String companionId : type.companions()) {
            if (object.components().stream().noneMatch(c -> c.type().equals(companionId))) {
                missing.add(companionId);
            }
        }
        return List.copyOf(missing);
    }

    private void removeComponent(ESComponent component) {
        int index = object.components().indexOf(component);
        ESComponent[] live = {component};
        // its envelope, id and all: see addComponent
        CompoundTag[] envelope = {ESObject.writeComponent(component)};
        pushEdit("entitystudio.inspector.history.remove", EditAction.of(
                () -> {
                    if (live[0] != null) {
                        envelope[0] = ESObject.writeComponent(live[0]);
                        object.removeComponent(live[0]);
                        live[0] = null;
                        InspectorRefresh.request();
                    }
                },
                () -> {
                    ESComponent restored = ESObject.readComponent(envelope[0], object.uuid(), 0);
                    object.addComponent(restored);
                    object.setComponentIndex(restored, index);
                    live[0] = restored.owner() == object ? restored : null;
                    InspectorRefresh.request();
                }));
    }

    /**
     * Moves a component one place. Unlike add and remove this keeps the instance, so the action can
     * name it — {@code setComponentIndex} answers false for one that is no longer on the object,
     * which is what an undo reached after the component was removed by a later edit should do.
     */
    private void moveComponent(ESComponent component, int delta) {
        int from = object.components().indexOf(component);
        int to = from + delta;
        pushEdit("entitystudio.inspector.history.move", EditAction.of(
                () -> {
                    object.setComponentIndex(component, to);
                    InspectorRefresh.request();
                },
                () -> {
                    object.setComponentIndex(component, from);
                    InspectorRefresh.request();
                }));
    }

    // ---- add ----

    /** The trailing "Add Component" row: opens the searchable library at the cursor. */
    private Configurator createAddComponentRow() {
        var button = new Button();
        button.setText("entitystudio.inspector.add_component");
        button.setId("es_add_component");
        button.setOnClick(e -> AddComponentLibrary.show(object, button, e.x, e.y, this::addComponent));
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }
}
