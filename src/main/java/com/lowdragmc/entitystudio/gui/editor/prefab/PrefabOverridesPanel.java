package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.view.HierarchyView;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Unity's Overrides dropdown for one occurrence (doc 42 §6.3): each override with Revert and Apply, then
 * Revert All / Apply All. Default overrides (the top's name, position, rotation) are not listed. An
 * action on one row reopens the list, since an Apply places the occurrence again.
 */
public final class PrefabOverridesPanel {

    private static final float MIN_WIDTH = 200;
    /** Taller than this, the list scrolls. */
    private static final float MAX_LIST_HEIGHT = 240;

    private PrefabOverridesPanel() {}

    /** Opens the list for the occurrence whose top is {@code instanceRoot}; nothing for a stand-in. */
    public static void show(PrefabSession session, ESObject instanceRoot) {
        ESEditor editor = session.editor;
        PrefabOverrides overrides = PrefabOverrides.of(instanceRoot);
        if (overrides == null
                || !PrefabUtility.isOutermostInstanceRoot(instanceRoot)
                || !PrefabUtility.instanceOf(instanceRoot).isPlaced()) {
            return;
        }
        UUID rootId = instanceRoot.uuid();
        ResourceLocation prefab = PrefabUtility.instanceOf(instanceRoot).prefab();
        var dialog = new Dialog();
        dialog.setTitle("es.prefab.overrides.review_revert_apply");
        dialog.setClickOutsideClose(true);
        dialog.overlay.layout(layout -> {
            layout.widthAuto();
            layout.minWidth(MIN_WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.contentContainer.layout(layout -> layout.alignItems(AlignItems.FLEX_START));
        Runnable after = () -> {
            dialog.close();
            ESObject now = session.isClosed() ? null : session.root().findByUuid(rootId);
            if (now != null) {
                show(session, now);
            }
        };
        var nested = session.prefabs;

        // Unity's header: the prefab the occurrence is of, and the prefab it sits in
        ResourceLocation document = session.id();
        ESObject documentRoot = session.root();
        dialog.addContent(headerLine("es.prefab.overrides.on", PrefabLoader.displayName(prefab)));
        dialog.addContent(headerLine(
                "es.prefab.overrides.in",
                document != null
                        ? PrefabLoader.displayName(document)
                        : documentRoot == null ? "?" : documentRoot.name()));

        var list = new ScrollerView();
        // as wide as the widest row, the rest stretched to it; vertical only, or a sideways bar shown
        // before the width settles stays in the height as a blank row
        list.scrollerStyle(
                style -> style.mode(ScrollerMode.VERTICAL).adaptiveWidth(true).adaptiveHeight(true));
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
            ESComponent component =
                    modification.component() == null ? null : object.componentById(modification.component());
            if (modification.component() != null && component == null) {
                continue;
            }
            List<String> path = modification.change().path();
            Component what = Component.translatable(
                    "es.prefab.overrides.value",
                    object.name(),
                    component == null
                            ? Component.translatable("es.prefab.overrides.own")
                            : component.componentType().label(),
                    describe(component, modification.change()));
            list.addScrollViewChild(row(
                    editor,
                    what,
                    () -> {
                        nested.revertProperty(object, component, path);
                        after.run();
                    },
                    PrefabUtility.applyTargets(object),
                    level -> {
                        nested.applyProperty(object, component, path, level);
                        after.run();
                    }));
            any = true;
        }
        for (ESObject object : membersOf(instanceRoot)) {
            for (ESComponent component : object.components()) {
                if (overrides.isAdded(component)) {
                    list.addScrollViewChild(row(
                            editor,
                            Component.translatable(
                                    "es.prefab.overrides.added_component",
                                    object.name(),
                                    component.componentType().label()),
                            () -> {
                                nested.revertAddedComponent(component);
                                after.run();
                            },
                            PrefabUtility.applyTargets(object),
                            level -> {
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
                list.addScrollViewChild(row(
                        editor,
                        Component.translatable(
                                "es.prefab.overrides.removed_component",
                                object.name(),
                                source.componentType().label()),
                        () -> {
                            nested.revertRemovedComponent(object, removed);
                            after.run();
                        },
                        PrefabUtility.applyTargets(object),
                        level -> {
                            nested.applyRemovedComponent(object, removed, level);
                            after.run();
                        }));
                any = true;
            }
        }
        for (ESObject added : overrides.addedObjects()) {
            list.addScrollViewChild(row(
                    editor,
                    Component.translatable("es.prefab.overrides.added_object", added.name()),
                    () -> {
                        nested.revertAddedObject(added);
                        after.run();
                    },
                    PrefabUtility.applyTargets(added),
                    level -> {
                        nested.applyAddedObject(added, level);
                        after.run();
                    }));
            any = true;
        }
        for (UUID removed : overrides.removedObjects()) {
            ESObject source = overrides.sourceObject(removed);
            String name = source == null ? "?" : source.name();
            list.addScrollViewChild(row(
                    editor,
                    Component.translatable("es.prefab.overrides.removed_object", name),
                    () -> {
                        nested.revertRemovedObject(instanceRoot, removed);
                        after.run();
                    },
                    levels,
                    level -> {
                        nested.applyRemovedObject(instanceRoot, removed, level);
                        after.run();
                    }));
            any = true;
        }
        if (any) {
            dialog.addContent(list);
        } else if (!overrides.hasUnused()) {
            // Unity says "No overrides" and nothing more — and with unused ones, only offers to remove them
            dialog.addContent(
                    new Label().setText("es.prefab.overrides.none").textStyle(style -> style.adaptiveWidth(true)));
        }

        // Unity's bottom row: its unused-overrides entry on the left, Revert All and Apply All on the right
        if (overrides.hasUnused()) {
            var unused = new Button().setText("es.prefab.overrides.remove_unused");
            unused.setId("es_overrides_remove_unused");
            unused.style(style -> style.tooltips("es.prefab.overrides.remove_unused.tip"));
            unused.setOnClick(e -> {
                nested.removeUnused(instanceRoot);
                after.run();
            });
            dialog.addButton(unused);
        }
        if (overrides.hasAnyOverrides(false)) {
            dialog.addButton(new UIElement().layout(layout -> layout.flex(1)));
            var revertAll = new Button().setText("es.prefab.revert_all");
            revertAll.setId("es_overrides_revert_all");
            revertAll.style(style -> style.tooltips("es.prefab.overrides.revert_all.tip"));
            revertAll.setOnClick(e -> {
                nested.revertAll(instanceRoot);
                dialog.close();
            });
            var applyAll = new Button().setText("es.prefab.overrides.apply_all");
            applyAll.setId("es_overrides_apply_all");
            applyAll.style(style -> style.tooltips(
                    Component.translatable("es.prefab.overrides.apply_all.tip", PrefabLoader.displayName(prefab))));
            applyAll.setOnClick(e -> {
                nested.applyAll(instanceRoot);
                dialog.close();
            });
            dialog.addButton(revertAll);
            dialog.addButton(applyAll);
        }
        dialog.show(editor.getModularUI());
    }

    /** One line of the header: "on" or "in", and a prefab's name. */
    /**
     * A component value by its Inspector row's name — the field saved under the path's first key — not the saved
     * path ({@code stack/id} is the Item row). The path when no row names it; an object's own keys (name, enabled,
     * position...) are plain words already.
     */
    private static Component describe(@Nullable ESComponent component, NbtPatch.Change change) {
        if (component != null && !change.path().isEmpty()) {
            Configurable row = rowSavedUnder(component.getClass(), change.path().getFirst());
            if (row != null && !row.name().isEmpty()) {
                return Component.translatable(row.name());
            }
        }
        return Component.literal(change.describePath());
    }

    /** The {@code @Configurable} of the field saved under {@code key}, looking into flattened sub-objects too. */
    @Nullable
    private static Configurable rowSavedUnder(Class<?> type, String key) {
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (PersistedParser.isPersistedFlat(field)) {
                    Configurable inner = rowSavedUnder(field.getType(), key);
                    if (inner != null) {
                        return inner;
                    }
                } else if (key.equals(PersistedParser.persistedKey(field))) {
                    return field.getAnnotation(Configurable.class);
                }
            }
        }
        return null;
    }

    private static UIElement headerLine(String key, String name) {
        return new Label().setText(Component.translatable(key, name)).textStyle(style -> style.adaptiveWidth(true));
    }

    /** One override: what it is, and putting it back or applying it to a level. */
    private static UIElement row(
            ESEditor editor, Component what, Runnable revert, List<ResourceLocation> levels, IntConsumer apply) {
        // at least as wide as the list; a wider one widens the list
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
        revertButton.setOnClick(e -> revert.run());
        var applyButton = new Button().setText("es.prefab.overrides.apply");
        applyButton.setOnClick(e -> editor.openMenu(applyButton, e.x, e.y, levelsMenu(levels, apply)));
        var gap = new UIElement().layout(layout -> layout.flex(1).minWidth(8));
        return row.addChildren(label, gap, revertButton, applyButton);
    }

    private static TreeBuilder.Menu levelsMenu(List<ResourceLocation> levels, IntConsumer apply) {
        var menu = TreeBuilder.Menu.start();
        for (int level = 0; level < levels.size(); level++) {
            int at = level;
            menu.leaf(HierarchyView.applyLabel(levels, level), () -> apply.accept(at));
        }
        return menu;
    }

    /** The occurrence's own objects, in document order. */
    private static List<ESObject> membersOf(ESObject instanceRoot) {
        var handle = PrefabUtility.instanceOf(instanceRoot);
        List<ESObject> members = new ArrayList<>();
        instanceRoot.forEachInSubtree(object -> {
            if (object.prefabLink() != null && object.prefabLink().instance() == handle) {
                members.add(object);
            }
        });
        return members;
    }
}
