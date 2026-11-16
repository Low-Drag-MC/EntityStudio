package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector on one side's object of the running world (doc 63 §11.14, §11.18): this client's own, or the server's
 * own — the single-player server lives in this process. Its rows read the object every frame and write to it; the
 * server's through the server's thread ({@link ServerSide#writes}). An edit changes the side it is on alone. None of the
 * document's features: no Add Component, no overrides, no History.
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
        String key = copy == RuntimeCopy.SERVER
                ? "es.simulation.inspector.server_copy"
                : "es.simulation.inspector.client_copy";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, where));
        // a row's label is one line by default; the path can be long
        whereRow.label.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        whereRow.label.layout(l -> l.heightAuto().flex(1));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable(key + ".tips"));
        whereRow.setId("es_runtime_inspector_where");
        var enabledRow =
                new BooleanConfigurator("es.object.enabled", object::isEnabled, object::setEnabled, true, true);
        var visibleRow =
                new BooleanConfigurator("es.object.visible", object::isVisible, object::setVisible, true, true);
        enabledRow.setId("es_runtime_enabled");
        visibleRow.setId("es_runtime_visible");
        // what it draws in each perspective (doc 67): drawing only, so this copy's alone, like the two above
        var thirdPersonRow = ESObjectInspector.thirdPersonRow(object);
        var firstPersonRow = ESObjectInspector.firstPersonRow(object);
        father.addConfigurators(whereRow, enabledRow, visibleRow, thirdPersonRow, firstPersonRow);
        int before = father.getConfigurators().size();
        object.transform().buildConfigurator(father);
        List<Configurator> ownRows = new ArrayList<>(father.getConfigurators()
                .subList(before, father.getConfigurators().size()));
        ownRows.add(enabledRow);
        ownRows.add(visibleRow);
        ownRows.add(thirdPersonRow);
        ownRows.add(firstPersonRow);
        for (ESComponent component : built) {
            var group = new ConfiguratorGroup(component.type());
            // before its rows are built: building may already write (a component syncing what it shows)
            if (copy == RuntimeCopy.SERVER) {
                group.setWriteExecutor(ServerSide.writes(component));
            }
            group.addConfigurators(new BooleanConfigurator(
                    "es.component.enabled", component::isEnabled, component::setEnabled, true, true));
            component.buildConfigurator(group);
            father.addConfigurators(group);
            groups.put(component, group);
        }
        if (copy == RuntimeCopy.SERVER) {
            ownRows.forEach(own -> own.setWriteExecutor(ServerSide.writes(null)));
        }
    }

    /** Edits to the running world are not the document's to undo. */
    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
