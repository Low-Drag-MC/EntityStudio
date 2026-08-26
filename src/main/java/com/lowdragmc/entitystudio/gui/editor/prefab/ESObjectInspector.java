package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Inspector's view of one {@link ESObject} — object name, transform, one collapsible group per
 * component, and Unity's trailing "Add Component" row.
 *
 * <p>Here rather than on {@code ESObject}, because entity data has no business carrying dialogs
 * and buttons (design doc 17 §3'.4). It sits next to the scene proxy it shares a lifetime with.
 *
 * <p><b>A component's group is its header bar</b>, the way Unity draws one: the switch at the start
 * of the bar and a {@code ...} menu at the end, rather than an "Enabled" row and a red button buried
 * inside the fold. Both of those are on {@code lineContainer}, which is also what toggles the fold —
 * see {@link #decorateComponentBar}, and the warning in it.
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
            proxy.data().transform().buildConfigurator(father);   // the object's own local TRS
        }
        for (ESComponent component : object.components()) {
            var group = new ConfiguratorGroup(component.type());
            component.buildConfigurator(group);
            decorateComponentBar(group, component);
            father.addConfigurators(group);
        }
        father.addConfigurators(createAddComponentRow());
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
     * <p>The ids are keyed by component type, which is unique per object for every type that ships —
     * a kind that declares {@link ESComponentType#allowMultiple()} would produce two rows with one id.
     * That is a loud failure rather than a quiet one: the UI test's element query rejects a selector
     * that matches more than one thing.
     */
    private void decorateComponentBar(ConfiguratorGroup group, ESComponent component) {
        var toggle = new Toggle()
                .setOn(component.isEnabled(), false)
                .setText("");
        toggle.setOnToggleChanged(component::setEnabled);
        // both keys: the switch has no label of its own now, so the tooltip has to name it before it
        // explains it — otherwise "Enabled" was a lang entry nothing read any more
        toggle.style(style -> style.appendTooltipsString(
                "es.component.enabled", "es.component.enabled.tips"));
        // addressable, so a UI test presses the actual switch rather than calling setEnabled
        toggle.setId("es_component_enabled_" + component.type());
        stopFoldingTheGroup(toggle);
        group.lineContainer.addChildAt(toggle, 1);

        var overflow = new Button().setText("...", false);
        overflow.layout(layout -> {
            layout.width(12);
            layout.height(12);
        });
        overflow.setOnClick(e -> showComponentMenu(overflow, component, e.x, e.y));
        overflow.setId("es_component_menu_" + component.type());
        stopFoldingTheGroup(overflow);
        group.lineContainer.addChild(overflow);
    }

    private static void stopFoldingTheGroup(UIElement element) {
        element.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                e.stopPropagation();
            }
        });
    }

    /** The {@code ...} menu. One entry today; it is the place the rest of Unity's header menu goes. */
    private void showComponentMenu(UIElement host, ESComponent component, float x, float y) {
        var mui = host.getModularUI();
        if (mui == null) {
            return;
        }
        var menu = TreeBuilder.Menu.start();
        menu.leaf(Icons.REMOVE, Component.translatable("entitystudio.inspector.remove_component"), () -> {
            object.removeComponent(component);
            InspectorRefresh.request();
        });
        var root = mui.ui.rootElement;
        var offset = root.worldToLocalLayoutOffset(new Vector2f(x, y));
        root.addChild(new Menu<>(menu.build(), key -> {
                    var ui = TreeBuilder.Menu.uiProvider(key);
                    ui.setId(menuId(key.getB()));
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

    // ---- add ----

    /** The trailing "Add Component" row: opens the searchable library at the cursor. */
    private Configurator createAddComponentRow() {
        var button = new Button();
        button.setText("entitystudio.inspector.add_component");
        button.setId("es_add_component");
        button.setOnClick(e -> AddComponentLibrary.show(object, button, e.x, e.y));
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }
}
