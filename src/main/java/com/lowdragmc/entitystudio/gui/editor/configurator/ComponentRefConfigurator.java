package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A reference to a component of the same prefab — the companion of {@link ObjectRefConfigurator}. Picked from the
 * prefab's tree, or dropped: a component's bar dragged out of the Inspector, or a Hierarchy row — the object's one
 * component this row takes, or a menu of them when it has several. An object with none of them is refused.
 */
public class ComponentRefConfigurator extends PrefabRefConfigurator<ESComponent> {

    private final List<Class<? extends ESComponent>> accepts;
    private float dropX;
    private float dropY;

    public ComponentRefConfigurator(
            String name,
            Supplier<@Nullable ESComponent> supplier,
            Consumer<@Nullable ESComponent> onUpdate,
            List<Class<? extends ESComponent>> accepts,
            Supplier<@Nullable ESObject> root) {
        super(name, supplier, onUpdate, root);
        this.accepts = List.copyOf(accepts);
        setCanDropPredicate(object -> object instanceof ESComponent component
                ? InspectorFields.takes(accepts, component) && component.owner() != null && inPrefab(component.owner())
                : object instanceof ESObject dropped
                        && inPrefab(dropped)
                        && !taken(dropped).isEmpty());
    }

    /** The components of {@code object} this row takes, in its order. */
    private List<ESComponent> taken(ESObject object) {
        return object.components().stream()
                .filter(component -> InspectorFields.takes(accepts, component))
                .toList();
    }

    @Override
    protected void onDragPerform(UIEvent event) {
        dropX = event.x;
        dropY = event.y;
        super.onDragPerform(event);
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (!canDropObject(object)) {
            return;
        }
        if (object instanceof ESComponent component) {
            updateValueActively(component);
            return;
        }
        List<ESComponent> offered = taken((ESObject) object);
        if (offered.size() == 1) {
            updateValueActively(offered.getFirst());
            return;
        }
        var menu = TreeBuilder.Menu.start();
        for (ESComponent component : offered) {
            menu.leaf(
                    ComponentIcons.of(component.componentType()),
                    RefPicker.nameOf(component),
                    () -> updateValueActively(component));
        }
        openMenu(menu);
    }

    private void openMenu(TreeBuilder.Menu menu) {
        Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor != null) {
            editor.openMenu(dropX, dropY, menu);
            return;
        }
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var at = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(dropX, dropY));
        var popup = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        Style.importantPipeline(popup.getLayout(), l -> l.left(at.x).top(at.y));
        mui.ui.rootElement.addChild(popup);
    }

    @Override
    protected IGuiTexture iconOf(ESComponent value) {
        return ComponentIcons.of(value.componentType());
    }

    @Override
    protected Component describe(ESComponent value) {
        ESObject owner = value.owner();
        return owner == null
                ? Component.literal(ESComponentRef.describe(value))
                : Component.literal(owner.name() + " · ").append(RefPicker.nameOf(value));
    }

    @Nullable
    @Override
    protected ESObject objectOf(ESComponent value) {
        return value.owner();
    }

    @Override
    protected ESComponent componentOf(ESComponent value) {
        return value;
    }

    @Override
    protected List<Class<? extends ESComponent>> picks() {
        return accepts;
    }
}
