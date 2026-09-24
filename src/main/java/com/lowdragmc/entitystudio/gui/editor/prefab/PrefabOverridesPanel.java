package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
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
 * <p>Each action on one override closes the list and opens it again, worked out afresh: an Apply
 * places the occurrence again, so the objects the old list was about are not the ones on screen any
 * more. Revert All and Apply All just close it, as Unity's do.
 *
 * <p>As wide as what it lists, as Unity sizes its window, with the buttons as wide as their words.
 */
public final class PrefabOverridesPanel {

    /** Never narrower than this, however little it lists (Unity's: 300 of its pixels). */
    private static final float MIN_WIDTH = 200;
    /** Taller than this, the list scrolls. */
    private static final float MAX_LIST_HEIGHT = 240;

    private PrefabOverridesPanel() {
    }

    /** Opens the list for the occurrence whose top is {@code instanceRoot}. */
    public static void show(ESEditor editor, ESObject instanceRoot, UIElement host, float x, float y) {
        PrefabOverrides overrides = PrefabOverrides.of(instanceRoot);
        if (overrides == null || !PrefabUtility.isOutermostInstanceRoot(instanceRoot)) {
            return;
        }
        UUID rootId = instanceRoot.uuid();
        ResourceLocation prefab = PrefabUtility.instanceOf(instanceRoot).prefab();
        // a model prefab takes no Apply: Unity says so in the title, says why once, and shows the
        // Apply buttons switched off rather than leaving them out
        boolean model = NestedPrefabEditing.isModel(prefab);
        var dialog = new Dialog();
        dialog.setTitle(model ? "entitystudio.prefab.overrides.review_revert" : "entitystudio.prefab.overrides.review_revert_apply");
        dialog.setClickOutsideClose(true);
        dialog.overlay.layout(layout -> {
            layout.widthAuto();
            layout.minWidth(MIN_WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.contentContainer.layout(layout -> layout.alignItems(AlignItems.FLEX_START));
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

        // Unity's header: the prefab the occurrence is of, and the prefab it sits in
        ResourceLocation document = ESPrefabProject.idOf(editor.getCurrentProjectFile());
        ESObject documentRoot = editor.prefabRoot();
        dialog.addContent(headerLine("entitystudio.prefab.overrides.on", PrefabLoader.displayName(prefab)));
        dialog.addContent(headerLine("entitystudio.prefab.overrides.in", document != null ? PrefabLoader.displayName(document)
                : documentRoot == null ? "?" : documentRoot.name()));

        var list = new ScrollerView();
        // as wide and as tall as its rows, up to a height; the widest row decides, and the rest
        // stretch to it so their buttons line up. Vertical only: a sideways bar shown before the
        // width fits would stay in the height, as a blank row
        list.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL).adaptiveWidth(true).adaptiveHeight(true));
        list.layout(layout -> {
            layout.alignSelf(AlignItems.STRETCH);
            layout.minWidthPercent(100);
            layout.maxWidthPercent(100);
            layout.maxHeight(MAX_LIST_HEIGHT);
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
        if (any) {
            dialog.addContent(list);
        } else if (!overrides.hasUnused()) {
            // Unity says "No overrides" and nothing more — and with unused ones, only offers to remove them
            dialog.addContent(new Label().setText("entitystudio.prefab.overrides.none")
                    .textStyle(style -> style.adaptiveWidth(true)));
        }
        if (model && any) {
            var notPossible = new Label().setText("entitystudio.prefab.model.no_apply");
            notPossible.setId("es_overrides_model_note");
            notPossible.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                    .layout(layout -> layout.widthPercent(100));
            dialog.addContent(notPossible);
        }

        // Unity's bottom row: its unused-overrides entry on the left, Revert All and Apply All on the right
        if (overrides.hasUnused()) {
            var unused = new Button().setText("entitystudio.prefab.overrides.remove_unused");
            unused.setId("es_overrides_remove_unused");
            unused.style(style -> style.tooltips("entitystudio.prefab.overrides.remove_unused.tip"));
            unused.setOnClick(e -> {
                nested.removeUnused(instanceRoot);
                after.run();
            });
            dialog.addButton(unused);
        }
        if (overrides.hasAnyOverrides(false)) {
            dialog.addButton(new UIElement().layout(layout -> layout.flex(1)));
            var revertAll = new Button().setText("entitystudio.prefab.revert_all");
            revertAll.setId("es_overrides_revert_all");
            revertAll.style(style -> style.tooltips("entitystudio.prefab.overrides.revert_all.tip"));
            revertAll.setOnClick(e -> {
                nested.revertAll(instanceRoot);
                dialog.close();
            });
            var applyAll = new Button().setText("entitystudio.prefab.overrides.apply_all");
            applyAll.setId("es_overrides_apply_all");
            applyAll.style(style -> style.tooltips(Component.translatable("entitystudio.prefab.overrides.apply_all.tip",
                    PrefabLoader.displayName(prefab))));
            applyAll.setOnClick(e -> {
                nested.applyAll(instanceRoot);
                dialog.close();
            });
            applyAll.setActive(!model);
            dialog.addButton(revertAll);
            dialog.addButton(applyAll);
        }
        dialog.show(editor.getModularUI());
    }

    /** One line of the header: "on" or "in", and a prefab's name. */
    private static UIElement headerLine(String key, String name) {
        return new Label().setText(Component.translatable(key, name))
                .textStyle(style -> style.adaptiveWidth(true));
    }

    /** One override: what it is, and putting it back or applying it to a level. */
    private static UIElement row(Component what, Runnable revert, List<ResourceLocation> levels, IntConsumer apply) {
        // at least as wide as the list, and wider when what it says needs it: the list then grows to the widest
        var row = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.alignSelf(AlignItems.FLEX_START);
            layout.minWidthPercent(100);
            layout.height(14);
        });
        var label = new Label();
        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER).adaptiveWidth(true))
                .setText(what).layout(layout -> {
                    layout.flexShrink(0);
                    layout.heightPercent(100);
                });
        var revertButton = new Button().setText("entitystudio.prefab.revert");
        revertButton.setOnClick(e -> revert.run());
        var applyButton = new Button().setText("entitystudio.prefab.overrides.apply");
        applyButton.setOnClick(e -> showLevels(applyButton, e.x, e.y, levels, apply));
        // off when every level it could go to is a model prefab — as Unity draws it
        applyButton.setActive(!levels.stream().allMatch(NestedPrefabEditing::isModel));
        var gap = new UIElement().layout(layout -> layout.flex(1).minWidth(8));
        return row.addChildren(label, gap, revertButton, applyButton);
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
