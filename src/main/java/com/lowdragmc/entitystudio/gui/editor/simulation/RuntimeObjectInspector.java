package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.gui.editor.prefab.AddComponentLibrary;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector on one side's object of the running world (doc 63 §11.14, §11.18): this client's own, or the server's
 * own — the single-player server lives in this process. Its rows read the object every frame and write to it; the
 * server's through the server's thread ({@link ServerSide#writes}). An edit changes the side it is on alone. None of the
 * document's features: no Add Component, no History.
 *
 * <p>Except in a scene's edit level, on this client's copy of a prefab it carries: there a value set is the scene's,
 * what the prefab's mount changes of it ({@link MountAuthoring}, doc 65 §10.18) — marked on its row, revertible, a step
 * of the scene's History — and so are components added and taken off, and the list of all it changes (§10.19).
 */
public final class RuntimeObjectInspector implements IConfigurable {

    private final DebugHierarchyNode row;
    private final RuntimeCopy copy;
    /** Where the server's object is looked for again; null for this client's. */
    @Nullable
    private final ObjectAddress address;

    private final ESObject object;
    /** The components when built — on the server's side, as read on its thread: any change means a rebuild. */
    private final List<ESComponent> built;

    private final Map<ESComponent, ConfiguratorGroup> groups = new IdentityHashMap<>();
    /** The component it was opened at, opened again after its tree is rebuilt. */
    @Nullable
    private UUID revealed;

    /** This client's body's UUID: a scene's undo makes it again under another id, and the object is found there. */
    @Nullable
    private final UUID body;

    private RuntimeObjectInspector(
            DebugHierarchyNode row,
            RuntimeCopy copy,
            @Nullable ObjectAddress address,
            ESObject object,
            List<ESComponent> built,
            @Nullable UUID revealed) {
        this.row = row;
        this.copy = copy;
        this.address = address;
        this.object = object;
        this.built = built;
        this.revealed = revealed;
        Entity host = copy == RuntimeCopy.CLIENT ? row.resolveEntity() : null;
        this.body = host == null ? null : host.getUUID();
    }

    public static RuntimeObjectInspector client(
            DebugHierarchyNode row, ESObject object, @Nullable ESComponent revealed) {
        return new RuntimeObjectInspector(
                row,
                RuntimeCopy.CLIENT,
                null,
                object,
                List.copyOf(object.components()),
                revealed == null ? null : revealed.id());
    }

    public static RuntimeObjectInspector server(
            DebugHierarchyNode row, ObjectAddress address, ServerSide.Found found, @Nullable UUID revealed) {
        return new RuntimeObjectInspector(
                row, RuntimeCopy.SERVER, address, found.object(), found.components(), revealed);
    }

    /** A new instance, so the Inspector builds its rows again. */
    public RuntimeObjectInspector rebuilt() {
        return new RuntimeObjectInspector(row, copy, address, object, built, revealed);
    }

    public void reveal(@Nullable ESComponent component) {
        this.revealed = component == null ? null : component.id();
    }

    @Nullable
    public UUID revealed() {
        return revealed;
    }

    public DebugHierarchyNode row() {
        return row;
    }

    public RuntimeCopy copy() {
        return copy;
    }

    @Nullable
    public ObjectAddress address() {
        return address;
    }

    public ESObject object() {
        return object;
    }

    /** This client's only: still the row's object, with the same components. */
    public boolean isCurrent() {
        return row.resolveObject() == object && object.components().equals(built);
    }

    /** This client's body's UUID; null for the server's copy. */
    @Nullable
    public UUID body() {
        return body;
    }

    /** This client's only: its body gone — which a scene's undo and redo make again under its UUID. */
    public boolean bodyGone() {
        Entity host = row.resolveEntity();
        return body != null && (host == null || host.isRemoved());
    }

    /** The server's only: what was found there again is still this, with the same components. */
    public boolean isCurrent(ServerSide.Found now) {
        return now.object() == object && now.components().equals(built);
    }

    @Nullable
    public ConfiguratorGroup groupOf(ESComponent component) {
        return groups.get(component);
    }

    @Override
    public String getConfigurableName() {
        return object.name();
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        groups.clear();
        Entity body = row.resolveEntity();
        String where = (body == null ? "" : DebugNames.entity(body) + "  #" + body.getId() + DebugNames.STEP)
                + DebugNames.path(row.resolveObject() == null ? object : row.resolveObject());
        boolean authoring = copy == RuntimeCopy.CLIENT && MountAuthoring.authors(object);
        // complete keys, as the localisation check reads them
        String key = copy == RuntimeCopy.SERVER
                ? "es.simulation.inspector.server_copy"
                : authoring ? "es.scene.overrides.inspector" : "es.simulation.inspector.client_copy";
        String tips = copy == RuntimeCopy.SERVER
                ? "es.simulation.inspector.server_copy.tips"
                : authoring ? "es.scene.overrides.inspector.tips" : "es.simulation.inspector.client_copy.tips";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, where));
        // a row's label is one line by default; the path can be long
        whereRow.label.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        whereRow.label.layout(l -> l.heightAuto().flex(1));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable(tips));
        whereRow.setId("es_runtime_inspector_where");
        var enabledRow =
                new BooleanConfigurator("es.object.enabled", object::isEnabled, object::setEnabled, true, true);
        var visibleRow =
                new BooleanConfigurator("es.object.visible", object::isVisible, object::setVisible, true, true);
        enabledRow.setId("es_runtime_enabled");
        visibleRow.setId("es_runtime_visible");
        father.addConfigurators(whereRow);
        if (authoring) {
            father.addConfigurators(prefabHeader());
        }
        father.addConfigurators(enabledRow, visibleRow);
        int before = father.getConfigurators().size();
        object.transform().buildConfigurator(father);
        List<Configurator> transformRows = List.copyOf(father.getConfigurators()
                .subList(before, father.getConfigurators().size()));
        List<Configurator> ownRows = new ArrayList<>(transformRows);
        ownRows.add(enabledRow);
        ownRows.add(visibleRow);
        parts.clear();
        seen.clear();
        if (authoring) {
            parts.put(enabledRow, new Part(null, List.of("enabled")));
            parts.put(visibleRow, new Part(null, List.of("visible")));
            for (Configurator transformRow : transformRows) {
                String saved = ESObjectInspector.transformKeyOf(transformRow);
                if (saved != null) {
                    parts.put(transformRow, new Part(null, List.of(saved)));
                }
            }
            seenOwn = object.ownProperties();
        }
        for (ESComponent component : built) {
            var group = new ConfiguratorGroup(component.type());
            // before its rows are built: building may already write (a component syncing what it shows)
            if (copy == RuntimeCopy.SERVER) {
                group.setWriteExecutor(ServerSide.writes(component));
            }
            var enabledToggle = new BooleanConfigurator(
                    "es.component.enabled", component::isEnabled, component::setEnabled, true, true);
            group.addConfigurators(enabledToggle);
            component.buildConfigurator(group);
            father.addConfigurators(group);
            groups.put(component, group);
            if (authoring) {
                parts.put(group, new Part(component, List.of()));
                // a field of the component's own, saved under its name, as the rest
                parts.put(enabledToggle, new Part(component, List.of("enabled")));
                ESObjectInspector.pathsUnder(group).forEach((row, path) -> parts.put(row, new Part(component, path)));
                seen.put(component, component.serialize());
            }
        }
        if (copy == RuntimeCopy.SERVER) {
            ownRows.forEach(own -> own.setWriteExecutor(ServerSide.writes(null)));
        }
        if (authoring) {
            addRemovedComponentRows(father);
            father.addConfigurators(addComponentRow());
            // the hook the Inspector's own History takes a change by
            father.addEventListener(Configurator.CHANGE_EVENT, e -> {
                Part part = e.target instanceof Configurator changed ? partOf(changed) : null;
                if (part != null) {
                    authored(part.component(), father);
                }
            });
            // a value comes to rest as its field is left or the pointer let go: said at once, not a tick on — an Undo
            // clicked straight after it is then undone after it
            father.addEventListener(UIEvents.FOCUS_OUT, e -> MountAuthoring.sendAll());
            father.addEventListener(UIEvents.MOUSE_UP, e -> MountAuthoring.sendAll());
            father.addEventListener(UIEvents.TICK, e -> markOverrides());
            father.addMenuContributor(this::authoringMenu);
        }
    }

    /** The prefab the object is of, and the list of what the scene changes of it. */
    private Configurator prefabHeader() {
        var header = new Configurator();
        var tree = object.tree();
        header.setLabel(Component.translatable(
                "es.prefab.header",
                tree == null || tree.prefabRef() == null ? "?" : PrefabLoader.displayName(tree.prefabRef())));
        var list = new Button().setText("es.prefab.header.overrides");
        list.setId("es_scene_overrides_open");
        list.setOnClick(e -> {
            var ui = list.getModularUI();
            if (ui != null) {
                SceneOverridesPanel.show(ui, object);
            }
        });
        header.addInlineChildren(list);
        header.setTips(Component.translatable("es.scene.overrides.header.tips"));
        return header;
    }

    /** Unity's greyed "(Removed)" row per component of the prefab's taken off here, with Revert. */
    private void addRemovedComponentRows(ConfiguratorGroup father) {
        MountOverrides overrides = MountAuthoring.overridesOf(object);
        var tree = object.tree();
        ESObject source =
                tree == null || tree.template() == null ? null : tree.template().findByUuid(object.uuid());
        if (overrides == null || source == null) {
            return;
        }
        for (var removed : overrides.removedComponents()) {
            ESComponent was = removed.target().equals(object.uuid()) ? source.componentById(removed.component()) : null;
            if (was == null) {
                continue;
            }
            var row = new Configurator();
            row.setLabel(Component.translatable(
                    "es.prefab.removed_component",
                    Component.translatable(was.componentType().displayName())));
            row.label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
            var revert = new Button().setText("es.prefab.revert");
            revert.setId("es_scene_restore_" + was.type());
            UUID id = removed.component();
            revert.setOnClick(
                    e -> MountAuthoring.restoreComponent(object, object.uuid(), id, why -> tell(revert, why)));
            row.addInlineChildren(revert);
            father.addConfigurators(row);
        }
    }

    /** The trailing "Add Component" row: the prefab Inspector's searchable library, its pick the scene's. */
    private Configurator addComponentRow() {
        var button = new Button();
        button.setText("es.inspector.add_component");
        button.setId("es_scene_add_component");
        button.setOnClick(e -> AddComponentLibrary.show(
                object,
                button,
                e.x,
                e.y,
                pick -> MountAuthoring.addComponent(object, pick.type(), pick.factory(), why -> tell(button, why))));
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }

    /**
     * What a change made in this Inspector changed of {@code component} — of the object's own properties when null —
     * told by what it was the last time it was looked at, said to be the scene's. Not what the row shows: a row built
     * by hand names no saved field, and a field may set others; nor the whole of it, which the running copy has had a
     * tick to change on its own.
     */
    private void authored(@Nullable ESComponent component, UIElement near) {
        CompoundTag was = component == null ? seenOwn : seen.get(component);
        if (was == null) {
            return;
        }
        CompoundTag now = component == null ? object.ownProperties() : component.serialize();
        if (component == null) {
            seenOwn = now;
        } else {
            seen.put(component, now);
        }
        List<List<String>> touched = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(was, now)) {
            touched.add(change.path());
        }
        if (!touched.isEmpty()) {
            MountAuthoring.changed(object, component, touched, near.getModularUI(), why -> tell(near, why));
        }
    }

    /**
     * {@code changed}'s own properties said to be the scene's by other means than its rows — the Game view's gizmo: what
     * the next change of its rows is told by, so that change is all its step holds.
     */
    public void ownSaidElsewhere(ESObject changed) {
        if (changed == object && seenOwn != null) {
            seenOwn = object.ownProperties();
        }
    }

    /** What of the object a row shows: its own properties when {@code component} is null. */
    private record Part(@Nullable ESComponent component, List<String> path) {}

    /** Rows → what of the object they show, while its values are the scene's. */
    private final Map<Configurator, Part> parts = new IdentityHashMap<>();

    /** Each component's data as last looked at, while its values are the scene's — see {@link #authored}. */
    private final Map<ESComponent, CompoundTag> seen = new IdentityHashMap<>();

    /** The object's own properties, the same. */
    @Nullable
    private CompoundTag seenOwn;

    /** The part a row, or the nearest row around it, shows; null for one showing nothing saved. */
    @Nullable
    private Part partOf(Configurator row) {
        for (UIElement at = row; at != null; at = at.getParent()) {
            if (at instanceof Configurator configurator && parts.containsKey(configurator)) {
                return parts.get(configurator);
            }
        }
        return null;
    }

    /** A changed value's row marked, and the bar of a component the scene added. */
    private void markOverrides() {
        MountOverrides overrides = MountAuthoring.overridesOf(object);
        parts.forEach((row, part) -> {
            ESComponent component = part.component();
            boolean added = overrides != null
                    && component != null
                    && part.path().isEmpty()
                    && overrides.isAddedComponent(object.uuid(), component.id());
            row.setOverridden(added
                    || overrides != null
                            && overrides.isOverridden(
                                    object.uuid(), component == null ? null : component.id(), part.path()));
        });
    }

    /** Revert on a changed value's row; on a component's bar, Remove Component too. */
    private void authoringMenu(Configurator clicked, TreeBuilder.Menu menu) {
        Part part = partOf(clicked);
        if (part == null) {
            return;
        }
        ESComponent component = part.component();
        boolean overridden = MountAuthoring.isOverridden(object, component, part.path());
        boolean bar = component != null && clicked == groups.get(component);
        if (!overridden && !bar) {
            return;
        }
        menu.crossLine();
        if (overridden) {
            menu.leaf(
                    Icons.REPLAY,
                    Component.translatable("es.prefab.revert"),
                    () -> MountAuthoring.revert(object, component, part.path(), why -> tell(clicked, why)));
        }
        if (bar) {
            menu.leaf(
                    Icons.REMOVE,
                    Component.translatable("es.inspector.remove_component"),
                    () -> MountAuthoring.removeComponent(object, component, why -> tell(clicked, why)));
        }
    }

    private static void tell(UIElement near, Component why) {
        var ui = near.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.scene.overrides.refused", why.getString(), null)
                    .show(ui);
        }
    }

    /** Edits to the running world are not the document's to undo. */
    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
