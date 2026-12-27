package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountPreset;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.UnknownComponent;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabReplacingSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Inspector's view of one {@link ESObject}: name, transform, one collapsible group per component, and Unity's
 * trailing "Add Component" row. Here rather than on {@code ESObject} because entity data has no business carrying
 * dialogs and buttons (doc 17 §3'.4).
 *
 * <p>A component's group is its header bar, as Unity draws one: the switch at the start and a {@code ...} menu at the
 * end (move up, move down, remove), rather than an "Enabled" row and a remove button inside the fold. Both sit on
 * {@code lineContainer}, which also toggles the fold; see {@link #decorateComponentBar}.
 *
 * <p>Every edit made here is undoable: row edits through {@link #createHistoryRecorder}; adding, removing and moving
 * a component through {@link #pushEdit}.
 */
public class ESObjectInspector implements IConfigurable {

    /** The root's Worn As choices: left to the wearer, then each named way of wearing a prefab. */
    private static final List<Integer> WORN_AS = List.of(
            ESObject.WORN_AS_AUTO,
            ESMountFlags.SKIN,
            ESMountFlags.REPLACE,
            ESMountFlags.ADDITIVE,
            ESMountFlags.CONTROL_ONLY,
            ESMountFlags.LOGIC);

    private final ESObject object;

    /** The open prefab the object is in, where structural edits are recorded. Null outside an editor: no undo. */
    @Nullable
    private final PrefabSession session;

    public ESObjectInspector(ESObject object, @Nullable PrefabSession session) {
        this.object = object;
        this.session = session;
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
        if (session != null && session.selection().size() > 1 && session.selected() == object) {
            father.addConfigurators(multipleSelectedNote(session.selection().size()));
        }
        if (session != null && PrefabUtility.isOutermostInstanceRoot(object)) {
            father.addConfigurators(createPrefabHeader());
        }
        if (object.prefabLink() != null && !object.prefabLink().instance().isPlaced()) {
            // a stand-in saves back the record it was read from and nothing else: nothing to edit
            var note = new Configurator();
            note.setLabel(Component.translatable("es.prefab.missing.note"));
            note.setId("es_missing_prefab_note");
            father.addConfigurators(note);
            return;
        }
        var nameRow = new StringConfigurator("name", object::name, object::setName, "Object", true);
        nameRow.setId("es_own_name");
        nameRow.textField.setId("es_object_name");
        father.addConfigurators(nameRow);
        ownRows.put(nameRow, List.of("name"));
        // The object's saved switches, above the transform as in Unity and Unreal. Not the Hierarchy's eye,
        // which is this session's only (EditorVisibility): these go into the .esprefab, so they are here rather
        // than on a row you can hit while looking for something behind a mesh.
        var enabledRow =
                new BooleanConfigurator("es.object.enabled", object::isEnabled, object::setEnabled, true, true);
        var visibleRow =
                new BooleanConfigurator("es.object.visible", object::isVisible, object::setVisible, true, true);
        var distanceRow = visibleDistanceRow(object);
        var replicatesRow = new BooleanConfigurator(
                "es.object.replicates", object::isReplicated, object::setReplicated, false, true);
        enabledRow.setTips(Component.translatable("es.object.enabled.tips"));
        visibleRow.setTips(Component.translatable("es.object.visible.tips"));
        replicatesRow.setTips(Component.translatable("es.object.replicates.tips"));
        enabledRow.setId("es_own_enabled");
        visibleRow.setId("es_own_visible");
        distanceRow.setId("es_own_visible_distance");
        replicatesRow.setId("es_own_replicates");
        father.addConfigurators(enabledRow, visibleRow, distanceRow, replicatesRow);
        ownRows.put(enabledRow, List.of("enabled"));
        ownRows.put(visibleRow, List.of("visible"));
        ownRows.put(distanceRow, List.of("visibleDistance"));
        ownRows.put(replicatesRow, List.of("replicates"));
        Configurator attachRow = attachRow();
        father.addConfigurators(attachRow);
        ownRows.put(attachRow, List.of(ESObject.ATTACH_KEY));
        // the document's root: how the prefab is worn when nobody says (/es mount without flags, Play as Player)
        if (object.parent() == null) {
            var wornAsRow = new SelectorConfigurator<>(
                    "es.prefab.worn_as",
                    object::wornAs,
                    object::setWornAs,
                    ESObject.WORN_AS_AUTO,
                    true,
                    WORN_AS,
                    flags -> flags == ESObject.WORN_AS_AUTO
                            ? "es.prefab.worn_as.auto"
                            : MountPreset.of(flags).translationKey());
            wornAsRow.setTips(Component.translatable("es.prefab.worn_as.tips"));
            wornAsRow.setId("es_own_worn_as");
            father.addConfigurators(wornAsRow);
            ownRows.put(wornAsRow, List.of("wornAs"));
            Configurator preMountsRow = preMountsRow();
            father.addConfigurators(preMountsRow);
            ownRows.put(preMountsRow, List.of(PreMount.KEY));
        }
        int before = father.getConfigurators().size();
        object.transform().buildConfigurator(father);
        // keyed by the own-property key each transform field is saved (and overridden) under
        for (Configurator row : List.copyOf(father.getConfigurators()
                .subList(before, father.getConfigurators().size()))) {
            String key = transformKeyOf(row);
            if (key != null) {
                ownRows.put(row, List.of(key));
                nameStepsAfter(row, row.getLabel());
            }
        }
        father.addMenuContributor(this::ownPropertyMenu);
        detailsEpochs.clear();
        for (ESComponent component : object.components()) {
            var group = new ConfiguratorGroup(component.type());
            group.setLabel(component.componentType().label());
            component.buildConfigurator(group);
            if (group.getConfigurators().isEmpty()) {
                Configurator note = ComponentDescriptions.noRowsNote(component.componentType());
                if (note != null) {
                    note.setId("es_component_note_" + componentIdKey(component));
                    group.addConfigurators(note);
                }
            }
            // a stand-in writes back the bytes it read, so a switch set on it would not be kept
            if (!(component instanceof UnknownComponent)) {
                group.addConfigurators(replicatesRow(component));
            }
            decorateComponentBar(group, component);
            // a group the user opened stays open across a rebuild — a refresh (a script saved over,
            // a component switched) would otherwise fold every component away again
            group.setCollapse(!UNFOLDED.contains(foldKey(component)));
            pickAgain(component, group);
            father.addConfigurators(group);
            // capture phase: before a click opens or closes the group under the pointer
            group.addEventListener(UIEvents.MOUSE_DOWN, e -> touch(component, group, e.target, false), true);
            group.addEventListener(UIEvents.MOUSE_WHEEL, e -> touch(component, group, e.target, true), true);
            detailsEpochs.put(component, component.detailsEpoch());
            componentRows.put(component, new ComponentRows(group, pathsUnder(group)));
            group.addMenuContributor((clicked, menu) -> componentPropertyMenu(component, group, clicked, menu));
        }
        addRemovedComponentRows(father);
        father.addConfigurators(createAddComponentRow());
        father.addEventListener(UIEvents.TICK, e -> markOverrides());
        // capture phase: before the row under the pointer changes anything
        father.addEventListener(UIEvents.MOUSE_DOWN, e -> remember(), true);
        remember();
    }

    /**
     * Over the rows while several objects are selected: they edit only the active one, the last selected, which is
     * what Unreal does without saying so; Remove, Duplicate and the gizmo take them all.
     */
    private Configurator multipleSelectedNote(int count) {
        var note = new Configurator();
        note.setLabel(Component.translatable("es.inspector.multiple_selected", count, object.name()));
        // a row's label is one line by default
        note.label.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textColor(ColorPattern.YELLOW.color));
        note.label.layout(layout -> layout.heightAuto().flex(1));
        note.inlineContainer.setDisplay(false);
        note.setId("es_multiple_selected_note");
        return note;
    }

    // ---- nested prefab overrides (doc 42 §6.2) ----

    /**
     * Has the boxes inside {@code element} report their edits under {@code name}: a transform row's x, y and z are
     * rows of their own, so a History step was called "x" rather than which of the three rows it changed.
     */
    private static void nameStepsAfter(UIElement element, Component name) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof Configurator configurator) {
                configurator.setNotifyName(name);
            }
            nameStepsAfter(child, name);
        }
    }

    public static Configurator visibleDistanceRow(ESObject object) {
        var row = new NumberConfigurator(
                        "es.object.visible_distance",
                        object::visibleDistance,
                        distance -> object.setVisibleDistance(distance.floatValue()),
                        0f,
                        true)
                .setRange(0f, ESObject.MAX_VISIBLE_DISTANCE)
                .setWheel(1f)
                .setType(ConfigNumber.Type.FLOAT);
        row.setTips(Component.translatable(
                object.parent() == null ? "es.object.visible_distance.root.tips" : "es.object.visible_distance.tips"));
        return row;
    }

    /** Transform field → own-property key. */
    private static final Map<String, String> TRANSFORM_KEYS =
            Map.of("localPosition", "t", "localRotation", "r", "localScale", "s");

    /** The own-property key a transform row is saved (and overridden) under; null for a row of no such field. */
    @Nullable
    public static String transformKeyOf(Configurator row) {
        return row.getSourceField() == null
                ? null
                : TRANSFORM_KEYS.get(row.getSourceField().getName());
    }

    /** Own-property rows → their path. */
    private final Map<Configurator, List<String>> ownRows = new IdentityHashMap<>();

    /** The group {@code component} is drawn in, or null when it is not this object's. */
    @Nullable
    public ConfiguratorGroup groupOf(ESComponent component) {
        ComponentRows rows = componentRows.get(component);
        return rows == null ? null : rows.group();
    }

    /** Remembers {@code component}'s group as open, as a click on its bar does. */
    public static void unfold(ESComponent component) {
        UNFOLDED.add(foldKey(component));
    }

    /**
     * What {@code component}'s gizmo should draw: of its kind, the field whose group was last clicked (or wheeled over a
     * number) while that group is open here — {@code "bounds"}; in a list, the row picked in it, {@code "shapes#3"}.
     * Null when that group is shut or nothing of the kind has been worked on.
     *
     * <p>Kept by kind, outside this Inspector: one is built again for every selection, refresh and undo, and LDLib2
     * restores the open groups by label, so the group open on the rebuilt one is still the one drawn.
     */
    @Nullable
    public String focusOf(ESComponent component) {
        String focus = FOCUS.get(component.type());
        ComponentRows rows = focus == null ? null : componentRows.get(component);
        if (rows == null) {
            return null;
        }
        int item = focus.indexOf('#');
        String field = item < 0 ? focus : focus.substring(0, item);
        ConfiguratorGroup group = fieldGroup(rows.group(), field);
        if (group == null || group.isCollapse()) {
            return null;
        }
        // the selected row where it is now: a drag or an undo moves the row, not the index clicked
        if (group instanceof ArrayConfiguratorGroup<?> list) {
            int at = items(list).indexOf(list.getSelected());
            focus = at < 0 ? field : field + "#" + at;
            FOCUS.put(component.type(), focus);
        }
        return focus;
    }

    @Nullable
    private static ConfiguratorGroup fieldGroup(ConfiguratorGroup componentGroup, String field) {
        for (Configurator child : componentGroup.getConfigurators()) {
            if (child instanceof ConfiguratorGroup group
                    && group.getSourceField() != null
                    && group.getSourceField().getName().equals(field)) {
                return group;
            }
        }
        return null;
    }

    private static List<Configurator> items(ArrayConfiguratorGroup<?> list) {
        return list.getConfigurators().stream()
                .filter(ArrayConfiguratorGroup.ItemConfigurator.class::isInstance)
                .toList();
    }

    /** Selects the list row {@link #FOCUS} names in a rebuilt group, so the highlighted row is the one drawn. */
    private static void pickAgain(ESComponent component, ConfiguratorGroup componentGroup) {
        String focus = FOCUS.get(component.type());
        int item = focus == null ? -1 : focus.indexOf('#');
        if (item < 0) {
            return;
        }
        if (fieldGroup(componentGroup, focus.substring(0, item)) instanceof ArrayConfiguratorGroup<?> list) {
            try {
                select(list, Integer.parseInt(focus.substring(item + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void select(ArrayConfiguratorGroup<T> list, int at) {
        List<Configurator> rows = items(list);
        if (at >= 0 && at < rows.size()) {
            list.setSelected((ArrayConfiguratorGroup<T>.ItemConfigurator) rows.get(at));
        }
    }

    /** Component type → focus; see {@link #focusOf}. Bounded by the number of component types. */
    private static final Map<String, String> FOCUS = new HashMap<>();

    /**
     * Focuses the outermost field group under the pointer (and the list row in it). The component's own rows change
     * nothing, nor does a wheel turned anywhere but over a text field — that is the panel scrolling.
     */
    private static void touch(
            ESComponent component, ConfiguratorGroup componentGroup, @Nullable UIElement target, boolean wheel) {
        ConfiguratorGroup field = null;
        String focus = null;
        boolean overText = false;
        ArrayConfiguratorGroup<?>.ItemConfigurator row = null;
        ArrayConfiguratorGroup<?> pickedList = null;
        int picked = -1;
        for (UIElement at = target; at != null && at != componentGroup; at = at.getParent()) {
            overText |= at instanceof TextField;
            if (at instanceof ArrayConfiguratorGroup<?>.ItemConfigurator item) {
                row = item;
            }
            if (at instanceof ConfiguratorGroup group && group.getSourceField() != null) {
                field = group;
                focus = group.getSourceField().getName();
                pickedList = null;
                if (row != null && group instanceof ArrayConfiguratorGroup<?> list) {
                    picked = items(list).indexOf(row);
                    if (picked >= 0) {
                        focus += "#" + picked;
                        pickedList = list;
                    }
                }
                row = null;
            }
        }
        if (field != null && (!wheel || overText) && pickedList != null) {
            // a left click selects the row itself; a wheel or a right click does not, and the selection is what is
            // drawn
            select(pickedList, picked);
        }
        if (field != null && (!wheel || overText)) {
            FOCUS.put(component.type(), focus);
        }
    }

    private record ComponentRows(ConfiguratorGroup group, Map<Configurator, List<String>> rows) {}

    private final Map<ESComponent, ComponentRows> componentRows = new IdentityHashMap<>();

    /**
     * Field rows under {@code group} → path of saved keys (flattened fields add none). Hand-built rows
     * have no field and are skipped; their component is still marked.
     */
    public static Map<Configurator, List<String>> pathsUnder(ConfiguratorGroup group) {
        Map<Configurator, List<String>> paths = new IdentityHashMap<>();
        collectPaths(group, List.of(), paths);
        return paths;
    }

    private static void collectPaths(ConfiguratorGroup group, List<String> at, Map<Configurator, List<String>> into) {
        for (Configurator row : group.getConfigurators()) {
            List<String> path = at;
            Field field = row.getSourceField();
            if (field != null) {
                String key = PersistedParser.persistedKey(field);
                if (key == null) {
                    continue; // not saved, so never overridden
                }
                if (!PersistedParser.isPersistedFlat(field)) {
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

    /** Per tick; cheap since the editor caches the overrides snapshot. */
    private void markOverrides() {
        PrefabOverrides overrides = session == null ? null : session.prefabs.overridesOf(object);
        boolean linked = overrides != null && object.prefabLink() != null;
        ownRows.forEach((row, path) -> row.setOverridden(linked && overrides.isOverridden(object, null, path)));
        componentRows.forEach((component, rows) -> {
            boolean added = overrides != null && overrides.isAdded(component);
            rows.group().setOverridden(added || linked && overrides.isOverridden(object, component, List.of()));
            rows.rows()
                    .forEach((row, path) ->
                            row.setOverridden(linked && !added && overrides.isOverridden(object, component, path)));
        });
    }

    private void ownPropertyMenu(Configurator clicked, TreeBuilder.Menu menu) {
        List<String> path = ownRows.get(clicked);
        if (path == null || session == null) {
            return;
        }
        PrefabOverrides overrides = session.prefabs.overridesOf(object);
        if (object.prefabLink() == null || overrides == null || !overrides.isOverridden(object, null, path)) {
            return;
        }
        addRevertAndApply(
                menu,
                () -> session.prefabs.revertProperty(object, null, path),
                level -> session.prefabs.applyProperty(object, null, path, level));
    }

    /** Revert/Apply for a row or (on the bar) the whole component; apply/remove for an added component. */
    private void componentPropertyMenu(
            ESComponent component, ConfiguratorGroup group, Configurator clicked, TreeBuilder.Menu menu) {
        if (session == null) {
            return;
        }
        PrefabOverrides overrides = session.prefabs.overridesOf(object);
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
        List<String> path =
                clicked == group ? List.of() : rows == null ? null : rows.rows().get(clicked);
        if (path == null || object.prefabLink() == null || !overrides.isOverridden(object, component, path)) {
            return;
        }
        addRevertAndApply(
                menu,
                () -> session.prefabs.revertProperty(object, component, path),
                level -> session.prefabs.applyProperty(object, component, path, level));
    }

    private void addRevertAndApply(TreeBuilder.Menu menu, Runnable revert, IntConsumer apply) {
        List<ResourceLocation> levels = PrefabUtility.applyTargets(object);
        menu.crossLine();
        menu.leaf(Icons.REPLAY, Component.translatable("es.prefab.revert"), revert);
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(menu, level, HierarchyView.applyLabel(levels, level), apply);
        }
    }

    private void addAddedComponentEntries(TreeBuilder.Menu menu, ESComponent component) {
        List<ResourceLocation> levels = PrefabUtility.applyTargets(object);
        menu.crossLine();
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(
                    menu,
                    level,
                    HierarchyView.applyLabel(
                            "es.prefab.apply_added_component",
                            "es.prefab.apply_added_component.override",
                            levels,
                            level),
                    at -> session.prefabs.applyAddedComponent(component, at));
        }
        menu.leaf(
                Icons.REPLAY,
                Component.translatable("es.prefab.revert_added_component"),
                () -> session.prefabs.revertAddedComponent(component));
    }

    private static void addApplyLeaf(TreeBuilder.Menu menu, int level, Component label, IntConsumer apply) {
        menu.leaf(label, () -> apply.accept(level));
    }

    /** Unity's greyed "(Removed)" row per removed component, with Revert and Apply Removal. */
    private void addRemovedComponentRows(ConfiguratorGroup father) {
        PrefabOverrides overrides = session == null ? null : session.prefabs.overridesOf(object);
        if (overrides == null || object.prefabLink() == null) {
            return;
        }
        for (UUID id : overrides.removedComponents(object)) {
            ESComponent source = overrides.sourceComponent(object, id);
            if (source == null) {
                continue;
            }
            var row = new Configurator();
            row.setLabel(Component.translatable(
                    "es.prefab.removed_component", source.componentType().label()));
            row.label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
            var revert = new Button().setText("es.prefab.revert");
            revert.setId("es_revert_removed_" + source.type());
            revert.setOnClick(e -> session.prefabs.revertRemovedComponent(object, id));
            var apply = new Button().setText("es.prefab.apply_removal");
            apply.setId("es_apply_removed_" + source.type());
            apply.setOnClick(e -> showMenu(
                    apply, e.x, e.y, levelsMenu(level -> session.prefabs.applyRemovedComponent(object, id, level))));
            row.addInlineChildren(revert, apply);
            father.addConfigurators(row);
        }
    }

    private TreeBuilder.Menu levelsMenu(IntConsumer apply) {
        List<ResourceLocation> levels = PrefabUtility.applyTargets(object);
        var menu = TreeBuilder.Menu.start();
        for (int level = 0; level < levels.size(); level++) {
            addApplyLeaf(menu, level, HierarchyView.applyLabel(levels, level), apply);
        }
        return menu;
    }

    /** An occurrence top's header: Open, Overrides and Replace… (disabled on a variant's root). */
    private Configurator createPrefabHeader() {
        var handle = PrefabUtility.instanceOf(object);
        var header = new Configurator();
        header.setLabel(Component.translatable("es.prefab.header", PrefabLoader.displayName(handle.prefab())));
        var open = new Button().setText("es.prefab.header.open");
        open.setId("es_prefab_open");
        open.setOnClick(e -> session.editor.openPrefab(handle.prefab()));
        var overrides = new Button().setText("es.prefab.header.overrides");
        overrides.setId("es_prefab_overrides");
        overrides.setOnClick(e -> PrefabOverridesPanel.show(session, object));
        var replace = new Button().setText("es.prefab.replace");
        replace.setId("es_prefab_replace");
        replace.setOnClick(e -> session.prefabs.pickPrefab(
                prefab -> session.prefabs.replace(object, prefab, PrefabReplacingSettings.DEFAULT)));
        // a stand-in has nothing to open, list or replace
        boolean placed = handle.isPlaced();
        open.setActive(placed);
        overrides.setActive(placed);
        replace.setActive(placed && object.parent() != null);
        header.addInlineChildren(open, overrides, replace);
        return header;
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

    // ---- undo for row edits ----

    /**
     * The state a row edit undoes back to; refreshed on build, after each recorded edit and on every
     * pointer-down, so an undo never also reverts gizmo/script changes made in between.
     */
    @Nullable
    private ObjectState known;

    private void remember() {
        known = ObjectState.of(object);
    }

    /** Refreshes the baseline state after an external edit (such as a gizmo drag or its undo/redo). */
    public void syncKnownState() {
        remember();
    }

    /** Records each row edit as the object's state before and after, keeping only the components it changed. */
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return (stack, name, source) -> {
            if (source == this) {
                // LDLib2 also records the inspection itself, which is not an edit
                return new NoHandle();
            }
            ObjectState now = ObjectState.of(object);
            ObjectState was = known != null ? known : now;
            ObjectState before = was.changedFrom(now);
            ObjectState after = now.changedFrom(was);
            known = now;
            if (before.sameAs(after)) {
                // a row that reported a change and made none: a step that undoes nothing
                return new NoHandle();
            }
            Runnable[] onExecute = {null};
            Runnable[] onUndo = {null};
            stack.pushHistory(
                    name,
                    EditAction.of(
                            () -> {
                                boolean read = after.restore(object);
                                remember();
                                if (onExecute[0] != null) {
                                    onExecute[0].run();
                                }
                                if (read) {
                                    // the rows were built from the data before: a mesh's slots, a switch's state
                                    InspectorRefresh.request();
                                }
                            },
                            () -> {
                                boolean read = before.restore(object);
                                remember();
                                if (onUndo[0] != null) {
                                    onUndo[0].run();
                                }
                                if (read) {
                                    InspectorRefresh.request();
                                }
                            }),
                    source,
                    false);
            if (session != null) {
                session.prefabs.overridesChanged();
            }
            return new IConfigurableHistory.Handle() {
                @Override
                public IConfigurableHistory.Handle setOnExecute(@Nullable Runnable run) {
                    onExecute[0] = run;
                    return this;
                }

                @Override
                public IConfigurableHistory.Handle setOnUndo(@Nullable Runnable run) {
                    onUndo[0] = run;
                    return this;
                }
            };
        };
    }

    private static final class NoHandle implements IConfigurableHistory.Handle {
        @Override
        public IConfigurableHistory.Handle setOnExecute(@Nullable Runnable onExecute) {
            return this;
        }

        @Override
        public IConfigurableHistory.Handle setOnUndo(@Nullable Runnable onUndo) {
            return this;
        }
    }

    /** What each component's rows were built from — see {@link #detailsChanged()}. */
    private final Map<ESComponent, Integer> detailsEpochs = new HashMap<>();

    /**
     * Whether a component on show has new rows to build since the pane was built (a script saved over with another
     * exposed variable). The editor polls this every tick and asks for a refresh; the rows themselves cannot, since
     * the change may be that there are rows where there were none.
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
     * Which component groups are open, by object and component, for the session, as Unity remembers its foldouts.
     * Keyed by the component's place rather than the component, which a rebuild from a fresh instantiation replaces.
     */
    private static final Set<String> UNFOLDED = new HashSet<>();

    /**
     * Forgets the folds of {@code root}'s tree, as {@link EditorVisibility#forget} forgets its hides, for the same
     * reason: a window holds several documents, so wiping the whole set folded away every group in the other
     * editor's panel.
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
     * Puts the kind's icon and the component's switch at the start of its header bar and its {@code ...} menu at the
     * end.
     *
     * <p>The bar is {@code lineContainer}: {@code [folderIcon][name][inline][tip]}, so index 1 is just after the
     * arrow, the slot LDLib2's own {@code IToggleConfigurable} uses. Not that interface: its NBT contract writes its
     * own {@code _enable} key and skips serialising a disabled object, which is not our format.
     *
     * <p>The bar itself listens for MOUSE_DOWN and folds the group. Anything put on it must stop that event, or
     * pressing the switch also folds away the component.
     *
     * <p>Ids are keyed by component type; the second and later of a kind on one object take an ordinal ({@code _2},
     * {@code _3}…), the first keeps the bare id.
     *
     * <p>The icon is the one the Add Component library and the Hierarchy row show, as Unity's component header does,
     * so a component is recognised by shape before its name is read.
     */
    private void decorateComponentBar(ConfiguratorGroup group, ESComponent component) {
        String idKey = componentIdKey(component);
        // The name has to give way: a group's label sizes to its text, so in a narrow Inspector a long name pushed
        // the "..." menu outside the panel. Flex + no overflow + roll-on-hover, as LDLib2's own popup title does.
        group.label.layout(layout -> layout.flex(1));
        // the row's inline slot is flex 1 too and always empty here — left alone it took half the
        // free width and cut the name short beside a blank gap
        group.inlineContainer.layout(layout -> layout.flex(0));
        group.label.setOverflowVisible(false);
        group.label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL));
        // addressable, so a scenario unfolds a group by pressing its name as an author does
        group.label.setId("es_component_label_" + idKey);
        // The name is also where a component reference is dragged from (onto an ESComponent row or a script's
        // exposed ESComponent variable, as a Hierarchy row is dragged onto an ESObject row): press, then leave it
        // with the button held, as a resource tile starts its drag. The bar folds on the press, which would fold the
        // rows away under a drag just begun, so the press is taken here and the fold moved to the release: a click
        // without a move still folds, a drag does not.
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
                // drags the name, as a resource tile does: read at a glance, where the icon has to be recognised
                group.label.startDrag(
                        component, TextTexture.raw(group.label.getText().getString()));
            }
        });

        // [arrow][icon][switch][name], Unity's order; the icon square, as tall as the bar's row
        UIElement icon = new UIElement()
                .layout(layout -> {
                    layout.setAspectRatio(1);
                    layout.height(10);
                    layout.marginRight(2);
                    layout.alignSelf(AlignItems.CENTER);
                })
                .style(style -> style.backgroundTexture(ComponentIcons.of(component.componentType())));
        icon.setId("es_component_icon_" + idKey);
        // the kind's one-sentence summary on the name and the icon; the Add Component menu has the whole description
        Component summary = ComponentDescriptions.summary(component.componentType());
        if (summary != null) {
            group.label.style(style -> style.tooltips(summary));
            icon.style(style -> style.tooltips(summary));
        }
        group.lineContainer.addChildAt(icon, 1);

        var toggle = new Toggle().setOn(component.isEnabled(), false).setText("");
        // reported as a change of the group, as a row's edit is, so it is one History step under the component's name
        toggle.setOnToggleChanged(on -> {
            component.setEnabled(on);
            group.notifyChanges();
        });
        // both keys: the switch has no label of its own, so the tooltip names it before explaining it
        toggle.style(style -> style.appendTooltipsString("es.component.enabled", "es.component.enabled.tips"));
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

    /** {@code ESComponent.replicates}, so its row is marked and reverted like a field row. */
    @Nullable
    private static final Field REPLICATES = replicatesField();

    @Nullable
    private static Field replicatesField() {
        try {
            return ESComponent.class.getDeclaredField("replicates");
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /**
     * The root's Pre-mounts (doc 76 §9.20) as one line: how many prefabs are worn first, the list itself in its hover
     * text (doc 76 §9.21), in yellow how many of them would be left out, and a button opening them in their own dialog.
     */
    private Configurator preMountsRow() {
        Configurator row = new Configurator("es.prefab.pre_mounts");
        row.setTips(Component.translatable("es.prefab.pre_mounts.tips"));
        row.setId("es_own_pre_mounts");
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        // in the box the other values have, so it does not read on from the row's name
        UIElement value = new UIElement();
        value.layout(l -> {
            l.setPipelineState(StyleOrigin.DEFAULT);
            l.flex(1).minWidth(0).flexDirection(FlexDirection.ROW).gapAll(4).paddingHorizontal(3);
            l.setPipelineState(StyleOrigin.INLINE);
        });
        value.style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.backgroundTexture(Sprites.RECT_RD_SOLID);
            style.setPipelineState(StyleOrigin.INLINE);
        });
        value.addClass("configurator_preview_bg");
        Label summary = new Label();
        summary.setId("es_own_pre_mounts_summary");
        summary.setOverflowVisible(false);
        summary.textStyle(style ->
                style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        summary.layout(l -> l.flex(1).minWidth(0).heightPercent(100));
        Label skipped = new Label();
        skipped.setId("es_own_pre_mounts_skipped");
        skipped.textStyle(style ->
                style.textColor(ColorPattern.YELLOW.color).adaptiveWidth(true).textAlignVertical(Vertical.CENTER));
        skipped.layout(l -> l.heightPercent(100));
        value.addChildren(summary, skipped);
        // worked out again only when the list or the id is set anew: whether a prefab exists reads the library
        Object[] shownFor = {null, null};
        Runnable refresh = () -> {
            if (shownFor[0] == object.preMounts() && object.preMountedAs().equals(shownFor[1])) {
                return;
            }
            shownFor[0] = object.preMounts();
            shownFor[1] = object.preMountedAs();
            int count = object.preMounts().size();
            summary.setText(
                    count == 0
                            ? Component.translatable("es.prefab.pre_mounts.none")
                                    .withStyle(ChatFormatting.GRAY)
                            : Component.translatable(
                                    count == 1 ? "es.prefab.pre_mounts.count.one" : "es.prefab.pre_mounts.count",
                                    count));
            if (count == 0 && object.preMountedAs().isEmpty()) {
                summary.style(style -> style.tooltips(new Component[0]));
                skipped.setDisplay(false);
                return;
            }
            PreMounts.Plan plan = PreMountsDialog.plan(
                    preMountsSelf(), object.preMounts(), object.preMountedAs(), PreMountsDialog.installed());
            summary.style(style -> style.tooltips(preMountsList(object, plan.ownId())));
            // an own id that is not one leaves nothing out: the list says the id used instead
            Component[] left = plan.issues().stream()
                    .filter(issue -> issue.index() != PreMounts.OWN)
                    .map(PreMounts.Issue::describe)
                    .toArray(Component[]::new);
            skipped.setText(Component.translatable("es.prefab.pre_mounts.skipped", left.length));
            skipped.style(style -> style.tooltips(left));
            skipped.setDisplay(left.length > 0);
        };
        refresh.run();
        summary.addEventListener(UIEvents.TICK, e -> refresh.run());
        Button edit = new Button();
        edit.setText("es.prefab.pre_mounts.edit");
        edit.setId("es_own_pre_mounts_edit");
        edit.setOnClick(e -> PreMountsDialog.show(row, object, preMountsSelf(), (mounts, as) -> {
            remember();
            object.setPreMounts(mounts);
            object.setPreMountedAs(as);
            row.notifyChanges();
        }));
        row.inlineContainer.addChildren(value, edit);
        return row;
    }

    /**
     * Attach To (doc 76 §10.3) as one line, as the Pre-mounts are: where the object is attached, {@code es:player@body ·
     * grip_r}, in yellow when its mount is none of the Pre-mounts, and a button opening {@link AttachDialog}. Reads
     * names only: the pre-mounted prefab is built when the dialog picks an object of it, never by the row.
     */
    private Configurator attachRow() {
        Configurator row = new Configurator("es.object.attach_to");
        row.setTips(Component.translatable("es.object.attach_to.tips"));
        row.setId("es_own_attach");
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        UIElement value = new UIElement();
        value.layout(l -> {
            l.setPipelineState(StyleOrigin.DEFAULT);
            l.flex(1).minWidth(0).flexDirection(FlexDirection.ROW).gapAll(4).paddingHorizontal(3);
            l.setPipelineState(StyleOrigin.INLINE);
        });
        value.style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.backgroundTexture(Sprites.RECT_RD_SOLID);
            style.setPipelineState(StyleOrigin.INLINE);
        });
        value.addClass("configurator_preview_bg");
        Label summary = new Label();
        summary.setId("es_own_attach_summary");
        summary.setOverflowVisible(false);
        summary.textStyle(style ->
                style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        summary.layout(l -> l.flex(1).minWidth(0).heightPercent(100));
        value.addChild(summary);
        // the Pre-mounts list is replaced whenever it is set, so the same list means the same Pre-mounts
        Object[] shown = {null, null, null};
        Runnable refresh = () -> {
            String on = object.attachedMount();
            String at = object.attachedObjectName();
            List<PreMount> pres = object.root().preMounts();
            if (on.equals(shown[0]) && at.equals(shown[1]) && pres == shown[2]) {
                return;
            }
            shown[0] = on;
            shown[1] = at;
            shown[2] = pres;
            Component text;
            if (on.isEmpty()) {
                text = Component.translatable("es.object.attach_to.none").withStyle(ChatFormatting.GRAY);
            } else {
                text = Component.empty()
                        .append(AttachDialog.label(pres, on))
                        .append(" · ")
                        .append(
                                at.isEmpty()
                                        ? Component.translatable("es.object.attach_to.root")
                                        : Component.literal(at));
                if (AttachDialog.preMount(pres, on) == null) {
                    text = text.copy().withStyle(ChatFormatting.YELLOW);
                }
            }
            summary.setText(text);
            Component tip = on.isEmpty() || AttachDialog.preMount(pres, on) != null
                    ? text
                    : Component.translatable("es.attach_to.not_pre_mounted", on);
            summary.style(style -> style.tooltips(tip));
        };
        refresh.run();
        // on the row, which stays active: an undo, a revert or an apply changes the value under it
        row.addEventListener(UIEvents.TICK, e -> refresh.run());
        Button edit = new Button();
        edit.setText("es.object.attach_to.edit");
        edit.setId("es_own_attach_edit");
        edit.setOnClick(e -> AttachDialog.show(row, object, (mount, target) -> {
            if (mount.equals(object.attachedMount()) && target.equals(object.attachedObjectName())) {
                return;
            }
            remember();
            object.setAttachment(mount, target);
            row.notifyChanges();
        }));
        row.inlineContainer.addChildren(value, edit);
        return row;
    }

    /** The prefab this root is the root of, when it is the open document's: not to be worn under itself. */
    @Nullable
    private ResourceLocation preMountsSelf() {
        ESEditor editor = ESEditor.current();
        return editor != null && editor.prefabRoot() == object ? editor.prefabId() : null;
    }

    /**
     * One line for each prefab worn first, and a last for this one.
     *
     * @param as the id the prefab goes on under, as worked out: the simulation's when its own is none or not one
     */
    private static Component[] preMountsList(ESObject root, String as) {
        List<PreMount> mounts = root.preMounts();
        Component[] lines = new Component[mounts.size() + 1];
        for (int i = 0; i < mounts.size(); i++) {
            PreMount mount = mounts.get(i);
            lines[i] = Component.literal((i + 1) + ". " + (mount.prefab().isEmpty() ? "?" : mount.prefab()) + " @ "
                    + (mount.id().isEmpty() ? "?" : mount.id()));
        }
        lines[mounts.size()] = Component.translatable("es.prefab.pre_mounts.as", as);
        return lines;
    }

    /**
     * The Replicates switch every component has, last in its group: Unreal's Component Replicates sits under the
     * properties too. Not on the bar beside the on-off switch, where a second unlabelled toggle would read as the same.
     */
    private static Configurator replicatesRow(ESComponent component) {
        var row = new BooleanConfigurator(
                "es.component.replicates",
                component::isReplicated,
                component::setReplicated,
                component.replicatesByDefault(),
                true);
        row.setTips(Component.translatable("es.component.replicates.tips"));
        row.setSourceField(REPLICATES);
        row.setId("es_component_replicates_" + componentIdKey(component));
        return row;
    }

    private static void stopFoldingTheGroup(UIElement element) {
        element.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                e.stopPropagation();
            }
        });
    }

    /**
     * The {@code ...} menu, Unity's component header menu: move it, revert / apply its overrides on a nested prefab,
     * or take it off. Move Up and Move Down are left out at the ends rather than greyed out: an absent entry is the
     * honest way to say there is nothing above this one.
     */
    private void showComponentMenu(UIElement host, ESComponent component, float x, float y) {
        int index = object.components().indexOf(component);
        var menu = TreeBuilder.Menu.start();
        PrefabOverrides overrides = session == null ? null : session.prefabs.overridesOf(object);
        // a nested prefab's own components cannot be reordered (as in Unity); added ones can
        boolean movable = object.prefabLink() == null || overrides == null || overrides.isAdded(component);
        if (movable && index > 0) {
            menu.leaf(Icons.UP, Component.translatable("es.inspector.move_up"), () -> moveComponent(component, -1));
        }
        if (movable && index >= 0 && index < object.components().size() - 1) {
            menu.leaf(Icons.DOWN, Component.translatable("es.inspector.move_down"), () -> moveComponent(component, 1));
        }
        if (overrides != null && overrides.isAdded(component)) {
            addAddedComponentEntries(menu, component);
        } else if (overrides != null
                && object.prefabLink() != null
                && overrides.isOverridden(object, component, List.of())) {
            addRevertAndApply(
                    menu,
                    () -> session.prefabs.revertProperty(object, component, List.of()),
                    level -> session.prefabs.applyProperty(object, component, List.of(), level));
        }
        menu.crossLine();
        menu.leaf(
                Icons.REMOVE,
                Component.translatable("es.inspector.remove_component"),
                () -> removeComponent(component));
        showMenu(host, x, y, menu);
    }

    /**
     * A stable id for a menu row, from the translation key rather than the translated text, so a UI test does not
     * pass in one language and fail in the next.
     */
    private static String menuId(Component text) {
        String key = text.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey()
                : text.getString();
        return "es_menu_" + key.substring(key.lastIndexOf('.') + 1);
    }

    // ---- the three edits, all undoable ----

    /** Adds, removes and moves go on the History stack; with no editor the edit just happens. */
    private void pushEdit(String nameKey, EditAction action) {
        if (session == null) {
            action.execute();
            return;
        }
        session.editor.historyView.pushHistory(Component.translatable(nameKey), action);
    }

    /**
     * Undo / redo of an add or a remove cannot reuse the instance: {@code removeComponent} ends the component
     * ({@code onDestroy}, once ever, deliberately), so a redo builds a fresh one from the recorded NBT, as Unity does.
     * The snapshot is taken at the removal, not at the click, so a component edited and then removed comes back with
     * those edits; and it is the whole envelope, id included, so references and nested prefab records still find
     * the component after undo / redo.
     *
     * <p>So each step finds its component by that id when it runs ({@link #live}), never by the instance it saw: a
     * later step undone in between has put a fresh instance there.
     */
    private void addComponent(AddComponentLibrary.Pick pick) {
        ESComponentType type = pick.type();
        UUID[] live = {null};
        CompoundTag[] envelope = {null};
        // The companions missing at the click, so undo takes back exactly what the click added; recomputing them
        // on redo would drop one the author had since deleted.
        List<String> companions = missingCompanions(type);
        List<UUID> brought = new ArrayList<>(companions.size());
        List<CompoundTag> broughtEnvelopes = new ArrayList<>(companions.size());
        pushEdit(
                "es.inspector.history.add",
                EditAction.of(
                        () -> {
                            // the way it was picked makes it — a preset's starting values; a redo reads back the
                            // envelope the undo recorded, id included
                            ESComponent created = envelope[0] != null
                                    ? ESObject.readComponent(envelope[0], object.uuid(), 0)
                                    : pick.factory().get();
                            if (created == null) {
                                return;
                            }
                            object.addComponent(created);
                            live[0] = created.owner() == object ? created.id() : null;
                            brought.clear();
                            if (envelope[0] != null) {
                                for (CompoundTag companionEnvelope : broughtEnvelopes) {
                                    ESComponent companion = ESObject.readComponent(companionEnvelope, object.uuid(), 0);
                                    object.addComponent(companion);
                                    if (companion.owner() == object) {
                                        brought.add(companion.id());
                                    }
                                }
                            } else {
                                for (String companionId : companions) {
                                    ESComponent companion = ESComponents.create(companionId);
                                    if (companion == null) {
                                        WarnOnce.warn(
                                                "unregistered-companion:" + type.id() + ":" + companionId,
                                                "'{}' names companion '{}', which nothing registered — not added",
                                                type.id(),
                                                companionId);
                                        continue;
                                    }
                                    object.addComponent(companion);
                                    if (companion.owner() == object) {
                                        brought.add(companion.id());
                                    }
                                }
                            }
                            InspectorRefresh.request();
                        },
                        () -> {
                            // companions first, so the thing that asked for them is still there while they go
                            broughtEnvelopes.clear();
                            for (UUID companionId : brought) {
                                ESComponent companion = live(companionId);
                                if (companion != null) {
                                    broughtEnvelopes.add(ESObject.writeComponent(companion));
                                    object.removeComponent(companion);
                                }
                            }
                            brought.clear();
                            ESComponent added = live(live[0]);
                            if (added != null) {
                                envelope[0] = ESObject.writeComponent(added);
                                object.removeComponent(added);
                            }
                            live[0] = null;
                            InspectorRefresh.request();
                        }));
    }

    /** The component with {@code id} on the object now, or null: see {@link #addComponent}. */
    @Nullable
    private ESComponent live(@Nullable UUID id) {
        return id == null ? null : object.componentById(id);
    }

    /**
     * The companions ({@link ESComponentType#companions()}) this object does not already carry. Asked of the object
     * rather than added blindly, so a second producer does not bring a second input context: {@code addComponent}
     * refuses a duplicate only of a {@code disallowMultiple} type, and most types take several, which would leave the
     * author an empty row they did not ask for.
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
        UUID id = component.id();
        // the envelope, id included: see addComponent
        CompoundTag[] envelope = {ESObject.writeComponent(component)};
        pushEdit(
                "es.inspector.history.remove",
                EditAction.of(
                        () -> {
                            ESComponent removed = live(id);
                            if (removed != null) {
                                envelope[0] = ESObject.writeComponent(removed);
                                object.removeComponent(removed);
                                InspectorRefresh.request();
                            }
                        },
                        () -> {
                            if (live(id) != null) {
                                return;
                            }
                            ESComponent restored = ESObject.readComponent(envelope[0], object.uuid(), 0);
                            object.addComponent(restored);
                            object.setComponentIndex(restored, index);
                            InspectorRefresh.request();
                        }));
    }

    /**
     * Moves a component one place, found by id when the step runs (see {@link #addComponent}); a step reached after a
     * later edit removed the component does nothing, as {@code setComponentIndex} answers for one not on the object.
     */
    private void moveComponent(ESComponent component, int delta) {
        int from = object.components().indexOf(component);
        int to = from + delta;
        UUID id = component.id();
        pushEdit(
                "es.inspector.history.move",
                EditAction.of(
                        () -> {
                            ESComponent moved = live(id);
                            if (moved != null) {
                                object.setComponentIndex(moved, to);
                            }
                            InspectorRefresh.request();
                        },
                        () -> {
                            ESComponent moved = live(id);
                            if (moved != null) {
                                object.setComponentIndex(moved, from);
                            }
                            InspectorRefresh.request();
                        }));
    }

    // ---- add ----

    /** The trailing "Add Component" row: opens the searchable library at the cursor. */
    private Configurator createAddComponentRow() {
        var button = new Button();
        button.setText("es.inspector.add_component");
        button.setId("es_add_component");
        button.setOnClick(e -> AddComponentLibrary.show(object, button, e.x, e.y, this::addComponent));
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }
}
