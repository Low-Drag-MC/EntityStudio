package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import org.jetbrains.annotations.Nullable;

/**
 * The Inspector's view of one {@link ESObject} — object name, transform, one collapsible group per
 * component, and Unity's trailing "Add Component" row.
 *
 * <p>Here rather than on {@code ESObject}, because entity data has no business carrying dialogs
 * and buttons (design doc 17 §3'.4). It sits next to the scene proxy it shares a lifetime with.
 *
 * <p>The transform rows are the <i>proxy's</i> LDLib transform, not the data's: that is what the
 * gizmo drags, so editing either place goes through the same one-way reconciliation
 * ({@link ESObjectProxy#sync()}) and the two can never disagree about which is authoritative.
 */
public class ESObjectInspector implements IConfigurable {

    private final ESObject object;
    @Nullable
    private final ESObjectProxy proxy;

    public ESObjectInspector(ESObject object, @Nullable ESObjectProxy proxy) {
        this.object = object;
        this.proxy = proxy;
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
        father.addConfigurators(new StringConfigurator("name",
                object::name, object::setName, "Object", true));
        // The object's two saved switches, above the transform, where Unity and Unreal both put
        // them. NOT the Hierarchy's eye — that one is this session's and writes EditorVisibility;
        // these two go into the .esprefab, which is why they are here rather than on a row you can
        // hit while looking for something behind a mesh.
        father.addConfigurators(new BooleanConfigurator("es.object.enabled",
                object::isEnabled, object::setEnabled, true, true));
        father.addConfigurators(new BooleanConfigurator("es.object.visible",
                object::isVisible, object::setVisible, true, true));
        if (proxy != null) {
            proxy.transform().buildConfigurator(father);   // local TRS (Transform is IConfigurable)
        }
        for (ESComponent component : object.components()) {
            var group = new ConfiguratorGroup(component.type());
            component.buildConfigurator(group);
            group.addConfigurators(createRemoveComponentRow(component));
            father.addConfigurators(group);
        }
        father.addConfigurators(createAddComponentRow());
    }

    /** A label-less configurator row hosting one full-width button (Unity inspector footer style). */
    private static Configurator buttonRow(Button button) {
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }

    /** The trailing "Add Component" row: opens a dialog listing the not-yet-attached types. */
    private Configurator createAddComponentRow() {
        var button = new Button();
        button.setText("entitystudio.inspector.add_component");
        button.setOnClick(e -> showAddComponentDialog(button));
        return buttonRow(button);
    }

    /** The per-group "Remove Component" row. */
    private Configurator createRemoveComponentRow(ESComponent component) {
        var button = new Button();
        button.setText("entitystudio.inspector.remove_component");
        button.textStyle(style -> style.textColor(ColorPattern.RED.color));
        button.setOnClick(e -> {
            object.removeComponent(component);
            InspectorRefresh.request();
        });
        return buttonRow(button);
    }

    private void showAddComponentDialog(UIElement host) {
        var dialog = new Dialog();
        dialog.setTitle("entitystudio.inspector.add_component");
        var list = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(2);
        });
        for (String type : ESComponents.types()) {
            if (hasComponentOfType(type)) continue;   // one per class (addComponent enforces too)
            var entry = new Button();
            entry.setText(type);   // component type keys are lang keys ("animation", ...)
            entry.layout(layout -> {
                layout.widthPercent(100);
                layout.height(14);
            });
            entry.setOnClick(e -> {
                ESComponent component = ESComponents.create(type);
                if (component != null) {
                    object.addComponent(component);
                }
                dialog.close();
                InspectorRefresh.request();
            });
            list.addChild(entry);
        }
        dialog.addContent(list);
        dialog.addButton(new Button().setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.cancel").addClass("__cancel-button__"));
        dialog.show(host.getModularUI());
    }

    /** Whether adding this type would be rejected — so the menu does not offer a silent no-op. */
    private boolean hasComponentOfType(String type) {
        ESComponent probe = ESComponents.create(type);
        if (probe == null) {
            return true;   // unknown type -> never offer it
        }
        // one animation source per object: a second one would not blend with the first, it would
        // hide it (ESObject.addComponent rejects it), so it must not be offered either
        if (probe instanceof IPoseSource && object.getComponent(IPoseSource.class) != null) {
            return true;
        }
        for (ESComponent component : object.components()) {
            if (component.getClass() == probe.getClass()) {
                return true;
            }
        }
        return false;
    }
}
