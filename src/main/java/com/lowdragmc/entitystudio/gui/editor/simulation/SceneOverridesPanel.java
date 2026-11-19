package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Everything one prefab in a scene changes of it, each with Revert, and Revert All (doc 65 §10.19) — the prefab
 * editor's Overrides list ({@code PrefabOverridesPanel}) for a mount, without Apply: what is set here is the scene's.
 * Rows say what each change is as the tree has it now; one whose part the prefab no longer has says so.
 */
final class SceneOverridesPanel {

    private static final float MIN_WIDTH = 200;
    /** Taller than this, the list scrolls. */
    private static final float MAX_LIST_HEIGHT = 240;

    private SceneOverridesPanel() {}

    /** The list for the mount whose tree {@code anyObject} is in, over {@code ui}. */
    static void show(ModularUI ui, ESObject anyObject) {
        PrefabInstance tree = anyObject.tree();
        Entity body = tree == null ? null : tree.host();
        if (body != null) {
            show(ui, body, anyObject.mountId());
        }
    }

    private static void show(ModularUI ui, Entity body, String mountId) {
        ESObject root = rootOf(body, mountId);
        MountAuthoring.Mounted mounted = root == null ? null : MountAuthoring.mounted(root);
        if (mounted == null) {
            return;
        }
        var dialog = new Dialog();
        dialog.setTitle("es.scene.overrides.title");
        dialog.setClickOutsideClose(true);
        dialog.overlay.layout(layout -> {
            layout.widthAuto();
            layout.minWidth(MIN_WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.contentContainer.layout(layout -> layout.alignItems(AlignItems.FLEX_START));
        // the tree as it is when acted on: one made again since the list was opened is found by the mount
        Consumer<Consumer<ESObject>> act = action -> {
            dialog.close();
            ESObject now = rootOf(body, mountId);
            if (now != null) {
                action.accept(now);
            }
            show(ui, body, mountId);
        };
        Consumer<Component> refused =
                why -> Dialog.showNotification("es.scene.overrides.refused", why.getString(), null)
                        .show(ui);
        dialog.addContent(new Label()
                .setText(Component.translatable("es.prefab.overrides.on", PrefabLoader.displayName(mounted.prefab())))
                .textStyle(style -> style.adaptiveWidth(true)));

        var list = new ScrollerView();
        list.scrollerStyle(
                style -> style.mode(ScrollerMode.VERTICAL).adaptiveWidth(true).adaptiveHeight(true));
        list.layout(layout -> {
            layout.alignSelf(AlignItems.STRETCH);
            layout.minWidthPercent(100);
            layout.maxWidthPercent(100);
            layout.maxHeight(MAX_LIST_HEIGHT);
        });
        MountOverrides overrides = mounted.overrides();
        int rows = 0;
        for (PrefabInstanceRecord.Modification modification : overrides.modified()) {
            UUID target = modification.target();
            UUID component = modification.component();
            Component what = Component.translatable(
                    "es.prefab.overrides.value",
                    objectName(mounted, target),
                    component == null
                            ? Component.translatable("es.prefab.overrides.own")
                            : componentName(mounted, target, component),
                    modification.change().describePath());
            list.addScrollViewChild(row(
                    what,
                    "es_scene_override_" + rows,
                    () -> act.accept(now -> MountAuthoring.revert(
                            now, target, component, modification.change().path(), refused))));
            rows++;
        }
        for (PrefabInstanceRecord.AddedComponent added : overrides.addedComponents()) {
            String type = added.component().getString("type");
            UUID id = idOf(added.component().getString("id"));
            String named = ESComponents.of(type).displayName();
            Component what = Component.translatable(
                    "es.prefab.overrides.added_component",
                    objectName(mounted, added.target()),
                    Component.translatable(named));
            list.addScrollViewChild(row(
                    what,
                    "es_scene_override_" + rows,
                    () -> act.accept(now -> {
                        if (id != null) {
                            MountAuthoring.revertAddedComponent(now, added.target(), id, named, refused);
                        }
                    })));
            rows++;
        }
        for (PrefabInstanceRecord.ComponentKey removed : overrides.removedComponents()) {
            Component what = Component.translatable(
                    "es.prefab.overrides.removed_component",
                    objectName(mounted, removed.target()),
                    componentName(mounted, removed.target(), removed.component()));
            list.addScrollViewChild(row(
                    what,
                    "es_scene_override_" + rows,
                    () -> act.accept(now ->
                            MountAuthoring.restoreComponent(now, removed.target(), removed.component(), refused))));
            rows++;
        }
        for (PrefabInstanceRecord.AddedObject added : overrides.addedObjects()) {
            String named = added.object().getString("name");
            UUID id = idOf(added.object().getString("uuid"));
            Component what = Component.translatable("es.prefab.overrides.added_object", named);
            list.addScrollViewChild(row(
                    what,
                    "es_scene_override_" + rows,
                    () -> act.accept(now -> {
                        if (id != null) {
                            MountAuthoring.revertAddedObject(now, id, named, refused);
                        }
                    })));
            rows++;
        }
        for (UUID removed : overrides.removedObjects()) {
            Component what = Component.translatable("es.prefab.overrides.removed_object", objectName(mounted, removed));
            list.addScrollViewChild(row(
                    what,
                    "es_scene_override_" + rows,
                    () -> act.accept(now -> MountAuthoring.restoreObject(now, removed, refused))));
            rows++;
        }
        if (rows > 0) {
            dialog.addContent(list);
            dialog.addButton(new UIElement().layout(layout -> layout.flex(1)));
            var revertAll = new Button().setText("es.prefab.revert_all");
            revertAll.setId("es_scene_overrides_revert_all");
            revertAll.style(style -> style.tooltips("es.prefab.overrides.revert_all.tip"));
            revertAll.setOnClick(e -> {
                dialog.close();
                ESObject now = rootOf(body, mountId);
                if (now != null) {
                    MountAuthoring.revertAll(now, refused);
                }
            });
            dialog.addButton(revertAll);
        } else {
            dialog.addContent(
                    new Label().setText("es.prefab.overrides.none").textStyle(style -> style.adaptiveWidth(true)));
        }
        dialog.setId("es_scene_overrides");
        dialog.show(ui);
    }

    /** One change: what it is, and Revert. */
    private static UIElement row(Component what, String id, Runnable revert) {
        var row = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.alignSelf(AlignItems.FLEX_START);
            layout.minWidthPercent(100);
            layout.height(14);
        });
        var label = new Label();
        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER).adaptiveWidth(true))
                .setText(what)
                .layout(layout -> {
                    layout.flexShrink(0);
                    layout.heightPercent(100);
                });
        var revertButton = new Button().setText("es.prefab.revert");
        revertButton.setId(id);
        revertButton.setOnClick(e -> revert.run());
        var gap = new UIElement().layout(layout -> layout.flex(1).minWidth(8));
        return row.addChildren(label, gap, revertButton);
    }

    /** The mount's tree on {@code body} as it is now; null once it has none. */
    @Nullable
    private static ESObject rootOf(Entity body, String mountId) {
        PrefabInstance tree = body.isRemoved() ? null : ESEntityRuntime.instance(body, mountId);
        return tree == null ? null : tree.root();
    }

    /** What the tree, else the prefab, calls the object; said to be gone when neither has it. */
    private static Component objectName(MountAuthoring.Mounted mounted, UUID id) {
        ESObject object = mounted.root().findByUuid(id);
        if (object == null) {
            object = mounted.template().findByUuid(id);
        }
        return object == null ? Component.translatable("es.scene.overrides.gone") : Component.literal(object.name());
    }

    private static Component componentName(MountAuthoring.Mounted mounted, UUID object, UUID id) {
        for (ESObject in : new ESObject[] {
            mounted.root().findByUuid(object), mounted.template().findByUuid(object)
        }) {
            ESComponent component = in == null ? null : in.componentById(id);
            if (component != null) {
                return Component.translatable(component.componentType().displayName());
            }
        }
        return Component.translatable("es.scene.overrides.gone");
    }

    @Nullable
    private static UUID idOf(String id) {
        try {
            return id.isEmpty() ? null : UUID.fromString(id);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }
}
