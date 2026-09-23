package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * <b>Everything one occurrence of a nested prefab overrides, in one list</b> — Unity's Overrides
 * dropdown (doc 42 §6.3): changed values, components and objects added or taken away, and what did
 * not apply. Each can be reverted or applied to a level, and so can all of them.
 *
 * <p>Default overrides — the top's name, position and rotation — are not listed, as Unity does not
 * list them: every occurrence has its own, and neither Revert All nor Apply All touches them.
 *
 * <p>Each action closes the list and opens it again, worked out afresh: an Apply places the occurrence
 * again, so the objects the old list was about are not the ones on screen any more.
 */
public final class PrefabOverridesPanel {

    private PrefabOverridesPanel() {
    }

    /** Opens the list for the occurrence whose top is {@code instanceRoot}. */
    public static void show(ESEditor editor, ESObject instanceRoot, UIElement host, float x, float y) {
        PrefabOverrides overrides = PrefabOverrides.of(instanceRoot);
        if (overrides == null || !PrefabUtility.isOutermostInstanceRoot(instanceRoot)) {
            return;
        }
        UUID rootId = instanceRoot.uuid();
        // a model prefab takes no Apply: Unity says so in the title, says why once, and shows the
        // Apply buttons switched off rather than leaving them out
        boolean model = NestedPrefabEditing.isModel(PrefabUtility.instanceOf(instanceRoot).prefab());
        var dialog = new Dialog();
        dialog.setTitle(model ? "entitystudio.prefab.overrides.review_revert" : "entitystudio.prefab.overrides.review_revert_apply");
        dialog.setClickOutsideClose(true);
        // after an action: close, and open the list again on whatever now stands where the occurrence was
        Runnable after = () -> {
            dialog.close();
            ESObject document = editor.prefabRoot();
            ESObject now = document == null ? null : document.findByUuid(rootId);
            if (now != null && PrefabUtility.isOutermostInstanceRoot(now)) {
                show(editor, now, host, x, y);
            }
        };
        var nested = editor.prefabs;
        var list = new ScrollerView();
        list.layout(layout -> {
            layout.widthPercent(100);
            layout.height(160);
        });

        List<ResourceLocation> levels = PrefabUtility.applyTargets(instanceRoot);
        boolean any = false;
        for (PrefabInstanceRecord.Modification modification : overrides.record().modified()) {
            if (overrides.isDefaultOverride(modification) || overrides.isUnused(modification)) {
                continue;
            }
            ESObject object = overrides.liveObject(modification.target());
            if (object == null) {
                continue;
            }
            ESComponent component = modification.component() == null ? null : componentWithId(object, modification.component());
            if (modification.component() != null && component == null) {
                continue;
            }
            List<String> path = modification.change().path();
            Component what = Component.translatable("entitystudio.prefab.overrides.value", object.name(),
                    component == null ? Component.translatable("entitystudio.prefab.overrides.own")
                            : Component.translatable(component.componentType().displayName()),
                    modification.change().describePath());
            list.addScrollViewChild(row(what,
                    () -> {
                        nested.revertProperty(object, component, path);
                        after.run();
                    },
                    PrefabUtility.applyTargets(object), level -> {
                        nested.applyProperty(object, component, path, level);
                        after.run();
                    }));
            any = true;
        }
        for (ESObject object : membersOf(instanceRoot)) {
            for (ESComponent component : object.components()) {
                if (overrides.isAdded(component)) {
                    list.addScrollViewChild(row(Component.translatable("entitystudio.prefab.overrides.added_component",
                                    object.name(), Component.translatable(component.componentType().displayName())),
                            () -> {
                                nested.revertAddedComponent(component);
                                after.run();
                            },
                            PrefabUtility.applyTargets(object), level -> {
                                nested.applyAddedComponent(component, level);
                                after.run();
                            }));
                    any = true;
                }
            }
            for (UUID removed : overrides.removedComponents(object)) {
                ESComponent source = overrides.sourceComponent(object, removed);
                if (source == null) {
                    continue;
                }
                list.addScrollViewChild(row(Component.translatable("entitystudio.prefab.overrides.removed_component",
                                object.name(), Component.translatable(source.componentType().displayName())),
                        () -> {
                            nested.revertRemovedComponent(object, removed);
                            after.run();
                        },
                        PrefabUtility.applyTargets(object), level -> {
                            nested.applyRemovedComponent(object, removed, level);
                            after.run();
                        }));
                any = true;
            }
        }
        for (ESObject added : overrides.addedObjects()) {
            list.addScrollViewChild(row(Component.translatable("entitystudio.prefab.overrides.added_object", added.name()),
                    () -> {
                        nested.revertAddedObject(added);
                        after.run();
                    },
                    PrefabUtility.applyTargets(added), level -> {
                        nested.applyAddedObject(added, level);
                        after.run();
                    }));
            any = true;
        }
        for (UUID removed : overrides.removedObjects()) {
            ESObject source = overrides.sourceObject(removed);
            String name = source == null ? "?" : source.name();
            list.addScrollViewChild(row(Component.translatable("entitystudio.prefab.overrides.removed_object", name),
                    () -> {
                        nested.revertRemovedObject(instanceRoot, removed);
                        after.run();
                    },
                    levels, level -> {
                        nested.applyRemovedObject(instanceRoot, removed, level);
                        after.run();
                    }));
            any = true;
        }
        if (!any) {
            list.addScrollViewChild(new Label().setText("entitystudio.prefab.overrides.none")
                    .layout(layout -> layout.widthPercent(100)));
        }
        if (model && any) {
            var notPossible = new Label().setText("entitystudio.prefab.model.no_apply");
            notPossible.setId("es_overrides_model_note");
            notPossible.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                    .layout(layout -> layout.widthPercent(100));
            dialog.addContent(notPossible);
        }
        dialog.addContent(list);

        if (overrides.hasAnyOverrides(false)) {
            var revertAll = new Button().setText("entitystudio.prefab.revert_all");
            revertAll.setId("es_overrides_revert_all");
            revertAll.setOnClick(e -> {
                nested.revertAll(instanceRoot);
                after.run();
            });
            var applyAll = new Button().setText(Component.translatable("entitystudio.prefab.apply_all",
                    levels.isEmpty() ? "?" : levels.getFirst().toString()));
            applyAll.setId("es_overrides_apply_all");
            applyAll.setOnClick(e -> {
                nested.applyAll(instanceRoot);
                after.run();
            });
            applyAll.setActive(!model);
            dialog.addButton(revertAll);
            dialog.addButton(applyAll);
        }
        if (overrides.hasUnused()) {
            var unused = new Button().setText("entitystudio.prefab.remove_unused");
            unused.setId("es_overrides_remove_unused");
            unused.setOnClick(e -> {
                nested.removeUnused(instanceRoot);
                after.run();
            });
            dialog.addButton(unused);
        }
        var close = new Button().setText("ldlib.gui.tips.confirm");
        close.setOnClick(e -> dialog.close());
        dialog.addButton(close);
        dialog.show(editor.getModularUI());
    }

    /** One override: what it is, and putting it back or applying it to a level. */
    private static UIElement row(Component what, Runnable revert, List<ResourceLocation> levels, IntConsumer apply) {
        var row = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.widthPercent(100);
            layout.height(14);
        });
        var label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER))
                .setText(what).layout(layout -> {
                    layout.flex(1);
                    layout.heightPercent(100);
                });
        label.setOverflowVisible(false);
        var revertButton = new Button().setText("entitystudio.prefab.revert");
        revertButton.setOnClick(e -> revert.run());
        var applyButton = new Button().setText("entitystudio.prefab.overrides.apply");
        applyButton.setOnClick(e -> showLevels(applyButton, e.x, e.y, levels, apply));
        // off when every level it could go to is a model prefab — as Unity draws it
        applyButton.setActive(!levels.stream().allMatch(NestedPrefabEditing::isModel));
        return row.addChildren(label, revertButton, applyButton);
    }

    private static void showLevels(UIElement host, float x, float y, List<ResourceLocation> levels, IntConsumer apply) {
        var mui = host.getModularUI();
        if (mui == null || levels.isEmpty()) {
            return;
        }
        var menu = TreeBuilder.Menu.start();
        for (int level = 0; level < levels.size(); level++) {
            int at = level;
            if (NestedPrefabEditing.isModel(levels.get(level))) {
                menu.disabledLeaf(HierarchyView.applyLabel(levels, level));
            } else {
                menu.leaf(HierarchyView.applyLabel(levels, level), () -> apply.accept(at));
            }
        }
        var root = mui.ui.rootElement;
        var offset = root.worldToLocalLayoutOffset(new Vector2f(x, y));
        root.addChild(new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .layout(layout -> {
                    layout.left(offset.x);
                    layout.top(offset.y);
                }));
    }

    /** The occurrence's own objects, in document order. */
    private static List<ESObject> membersOf(ESObject instanceRoot) {
        var handle = PrefabUtility.instanceOf(instanceRoot);
        List<ESObject> members = new java.util.ArrayList<>();
        instanceRoot.forEachInSubtree(object -> {
            if (object.prefabLink() != null && object.prefabLink().instance() == handle) {
                members.add(object);
            }
        });
        return members;
    }

    @Nullable
    private static ESComponent componentWithId(ESObject object, UUID id) {
        for (ESComponent component : object.components()) {
            if (component.id().equals(id)) {
                return component;
            }
        }
        return null;
    }
}
