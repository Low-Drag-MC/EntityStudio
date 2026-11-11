package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PropertyPath;
import com.lowdragmc.entitystudio.runtime.simulation.ServerCopies;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Inspector on one copy of an object of the running world (doc 63 §11.14, §11.15): this client's live object, or a
 * detached copy of what the server sends, kept up to date as it is sent again, with edits sent back. Rows re-read their
 * values every tick. None of the document's features: no Add Component, no overrides, no History.
 */
public final class RuntimeObjectInspector implements IConfigurable {

    private final DebugHierarchyNode row;
    private final RuntimeCopy copy;
    /** Null for this client's copy. */
    @Nullable
    private final ObjectAddress address;
    private final ESObject object;
    /** The components when built: any change means a rebuild. */
    private final List<ESComponent> built;
    private final Map<ESComponent, ConfiguratorGroup> groups = new IdentityHashMap<>();
    private final Map<Configurator, ESComponent> switches = new IdentityHashMap<>();
    @Nullable
    private Configurator enabledRow;
    @Nullable
    private Configurator visibleRow;
    /** The component it was opened at, opened again after its tree is rebuilt. */
    @Nullable
    private UUID revealed;
    @Nullable
    private CompoundTag lastSent;

    public RuntimeObjectInspector(DebugHierarchyNode row, ESObject object, @Nullable ESComponent revealed) {
        this(row, RuntimeCopy.CLIENT, null, object, revealed == null ? null : revealed.id());
    }

    private RuntimeObjectInspector(DebugHierarchyNode row, RuntimeCopy copy, @Nullable ObjectAddress address,
                                   ESObject object, @Nullable UUID revealed) {
        this.row = row;
        this.copy = copy;
        this.address = address;
        this.object = object;
        this.built = List.copyOf(object.components());
        this.revealed = revealed;
    }

    public static RuntimeObjectInspector server(DebugHierarchyNode row, ObjectAddress address, CompoundTag sent,
                                                @Nullable UUID revealed) {
        return new RuntimeObjectInspector(row, RuntimeCopy.SERVER, address, ESObject.deserialize(sent), revealed);
    }

    /** A new instance, so the Inspector builds its rows again. */
    public RuntimeObjectInspector rebuilt() {
        return new RuntimeObjectInspector(row, copy, address, object, revealed);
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

    /** This client's copy only: still the row's object, with the same components. */
    public boolean isCurrent() {
        return row.resolveObject() == object && object.components().equals(built);
    }

    /** Whether a copy the server sent has the same components, so it can be refreshed in place. */
    public boolean sameShape(CompoundTag sent) {
        ListTag components = sent.getList("components", Tag.TAG_COMPOUND);
        if (components.size() != built.size()) {
            return false;
        }
        for (int i = 0; i < built.size(); i++) {
            if (!built.get(i).id().toString().equals(components.getCompound(i).getString("id"))) {
                return false;
            }
        }
        return true;
    }

    /** The next copy is put in even if it is the last again: an edit the server did not take is then undone here. */
    public void sent() {
        lastSent = null;
    }

    public void refresh(CompoundTag sent) {
        if (sent.equals(lastSent)) {
            return;
        }
        lastSent = sent;
        object.applyOwnProperties(sent);
        ListTag components = sent.getList("components", Tag.TAG_COMPOUND);
        for (int i = 0; i < built.size(); i++) {
            built.get(i).deserialize(components.getCompound(i).getCompound("data"));
        }
    }

    /** Null for the object's own rows. */
    @Nullable
    public ESComponent componentOf(Configurator row) {
        for (UIElement at = row; at != null; at = at.getParent()) {
            for (Map.Entry<ESComponent, ConfiguratorGroup> entry : groups.entrySet()) {
                if (entry.getValue() == at) {
                    return entry.getKey();
                }
            }
        }
        return null;
    }

    /**
     * The field names a row edits, from its component or the object's transform. Null for a hand-built row with no field
     * behind it, which the server's copy cannot be edited through.
     */
    @Nullable
    public List<String> pathOf(Configurator row) {
        if (row == enabledRow || switches.containsKey(row)) {
            return List.of(ServerCopies.SWITCH);
        }
        if (row == visibleRow) {
            return List.of(ServerCopies.VISIBLE);
        }
        if (row.getSourceField() == null) {
            return null;
        }
        ESComponent component = componentOf(row);
        UIElement stop = component == null ? null : groups.get(component);
        List<String> names = new ArrayList<>();
        for (UIElement at = row; at != null && at != stop; at = at.getParent()) {
            if (at instanceof Configurator configurator && configurator.getSourceField() != null) {
                names.addFirst(configurator.getSourceField().getName());
            }
        }
        return names;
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
        String key = copy == RuntimeCopy.SERVER ? "entitystudio.simulation.inspector.server_copy"
                : "entitystudio.simulation.inspector.client_copy";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, where));
        // a row's label is one line by default; the path can be long
        whereRow.label.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        whereRow.label.layout(l -> l.heightAuto().flex(1));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable(key + ".tips"));
        whereRow.setId("es_runtime_inspector_where");
        enabledRow = new BooleanConfigurator("es.object.enabled", object::isEnabled, object::setEnabled, true, true);
        visibleRow = new BooleanConfigurator("es.object.visible", object::isVisible, object::setVisible, true, true);
        enabledRow.setId("es_runtime_enabled");
        visibleRow.setId("es_runtime_visible");
        father.addConfigurators(whereRow, enabledRow, visibleRow);
        int before = father.getConfigurators().size();
        object.transform().buildConfigurator(father);
        List<Configurator> transformRows = List.copyOf(father.getConfigurators().subList(before,
                father.getConfigurators().size()));
        switches.clear();
        for (ESComponent component : built) {
            var group = new ConfiguratorGroup(component.type());
            var onOff = new BooleanConfigurator("es.component.enabled", component::isEnabled, component::setEnabled,
                    true, true);
            group.addConfigurators(onOff);
            switches.put(onOff, component);
            component.buildConfigurator(group);
            father.addConfigurators(group);
            groups.put(component, group);
        }
        if (copy == RuntimeCopy.SERVER) {
            transformRows.forEach(this::greyWhatTheServerCannotSet);
            groups.values().forEach(this::greyWhatTheServerCannotSet);
        }
    }

    /**
     * ⚠️ A row the server could not set, greyed rather than edited for nothing: one under a group its component builds
     * by hand (a mover's settings, modes and transitions) or of a list's element has no path of fields to it.
     */
    private void greyWhatTheServerCannotSet(UIElement at) {
        if (at instanceof Configurator row && !(row instanceof ConfiguratorGroup) && !settable(row)) {
            row.inlineContainer.setActive(false);
        }
        for (UIElement child : at.getChildren()) {
            greyWhatTheServerCannotSet(child);
        }
    }

    private boolean settable(Configurator row) {
        if (row == enabledRow || row == visibleRow || switches.containsKey(row)) {
            return true;
        }
        List<String> path = pathOf(row);
        if (path == null || path.equals(List.of(ServerCopies.SWITCH)) || path.equals(List.of(ServerCopies.VISIBLE))) {
            return false;
        }
        ESComponent component = componentOf(row);
        List<Field> fields = PropertyPath.resolve(component != null ? component : object.transform(), path);
        return fields != null && fields.getLast().equals(row.getSourceField());
    }

    /** Edits to the running world are not the document's to undo. */
    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
