package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Inspector's view of one {@link ESObject} — object name, transform, one collapsible group per
 * component, and Unity's trailing "Add Component" row.
 *
 * <p>Here rather than on {@code ESObject}, because entity data has no business carrying dialogs
 * and buttons (design doc 17 §3'.4). It sits next to the scene proxy it shares a lifetime with.
 *
 * <p><b>A component's group is its header bar</b>, the way Unity draws one: the switch at the start
 * of the bar and a {@code ...} menu at the end (move up, move down, remove), rather than an "Enabled"
 * row and a red button buried inside the fold. Both of those are on {@code lineContainer}, which is
 * also what toggles the fold — see {@link #decorateComponentBar}, and the warning in it.
 *
 * <p><b>The three edits that change the panel's shape are undoable</b> — see {@link #pushEdit}, and
 * the note there about what was and was not on the History stack before.
 */
public class ESObjectInspector implements IConfigurable {

    private final ESObject object;
    @Nullable
    private final ESObjectProxy proxy;
    /** Where the structural edits are recorded. Null outside an editor, where there is no undo. */
    @Nullable
    private final ESEditor editor;

    public ESObjectInspector(ESObject object, @Nullable ESObjectProxy proxy, @Nullable ESEditor editor) {
        this.object = object;
        this.proxy = proxy;
        this.editor = editor;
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
        detailsEpochs.clear();
        for (ESComponent component : object.components()) {
            var group = new ConfiguratorGroup(component.type());
            component.buildConfigurator(group);
            decorateComponentBar(group, component);
            // a group the user opened stays open across a rebuild — a refresh (a script saved over,
            // a component switched) would otherwise fold every component away again
            group.setCollapse(!UNFOLDED.contains(foldKey(component)));
            father.addConfigurators(group);
            detailsEpochs.put(component, component.detailsEpoch());
        }
        father.addConfigurators(createAddComponentRow());
    }

    /** What each component's rows were built from — see {@link #detailsChanged()}. */
    private final Map<ESComponent, Integer> detailsEpochs = new HashMap<>();

    /**
     * Whether a component on show has new rows to build since the pane was built — a script saved
     * over with another exposed variable. The editor polls this every tick for the object on show
     * and asks for a refresh when it says so; the rows themselves cannot, since the change may be
     * that there are rows where there were none.
     */
    public boolean detailsChanged() {
        for (var entry : detailsEpochs.entrySet()) {
            if (entry.getKey().detailsEpoch() != entry.getValue()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Which component groups are open, by object and component, for the session — Unity remembers
     * its foldouts the same way. Keyed by the component's place rather than the component, which
     * a rebuild from a fresh instantiation replaces.
     */
    private static final Set<String> UNFOLDED = new HashSet<>();

    /**
     * Forgets the folds of {@code root}'s tree, as {@link EditorVisibility#forget} forgets its hides
     * — and ⚠️ for the same reason: a window holds several documents, so wiping the whole set folded
     * away every group in the other editor's panel.
     */
    public static void forgetFolds(@Nullable ESObject root) {
        if (root == null || UNFOLDED.isEmpty()) {
            return;
        }
        Set<String> closing = new HashSet<>();
        collectUuids(root, closing);
        UNFOLDED.removeIf(key -> {
            int slash = key.indexOf('/');
            return slash > 0 && closing.contains(key.substring(0, slash));
        });
    }

    private static void collectUuids(ESObject object, Set<String> into) {
        into.add(object.uuid().toString());
        for (ESObject child : object.childObjects()) {
            collectUuids(child, into);
        }
    }

    private static String foldKey(ESComponent component) {
        ESObject owner = component.owner();
        int index = 0;
        if (owner != null) {
            for (ESComponent other : owner.components()) {
                if (other == component) {
                    break;
                }
                if (other.type().equals(component.type())) {
                    index++;
                }
            }
        }
        return (owner == null ? "?" : owner.uuid().toString()) + "/" + component.type() + "#" + index;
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
     * <p>The ids are keyed by component type, and for a kind that declares
     * {@link ESComponentType#allowMultiple()} the second and later of that kind on the object take
     * an ordinal ({@code _2}, {@code _3}…) — a script, an input context, an FX player. The first keeps
     * the bare id, so a test of a single component reads as before.
     *
     * <p>The bar opens with the kind's icon, the way Unity's component header does: the same picture
     * the Add Component library and the Hierarchy row show for it, so a component is recognised by
     * shape before its name is read.
     */
    private void decorateComponentBar(ConfiguratorGroup group, ESComponent component) {
        String idKey = componentIdKey(component);
        // ⚠️ The name has to give way, or it pushes the trailing button off the pane. A group's label
        // sizes to its text, so in a narrow Inspector "Skinned Mesh Renderer" ran past the right edge
        // and took the "..." with it — the menu was not merely hard to hit, it was outside the panel.
        // Flex + no overflow + roll-on-hover is what LDLib2's own popup title does for the same reason.
        group.label.layout(layout -> layout.flex(1));
        group.label.setOverflowVisible(false);
        group.label.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL));
        // addressable, so a scenario unfolds a group by pressing its name as an author does
        group.label.setId("es_component_label_" + idKey);
        // the bar is also where a component reference is dragged from: onto an ESComponent row of
        // another component, or an exposed ESComponent variable of a script — the way a Hierarchy
        // row is dragged onto an ESObject row. Press, then leave the bar with the button held, the
        // way a resource tile starts its drag. The bar's own fold fires on the press, which would
        // fold the rows away under a drag that has only just begun, so the press is taken here and
        // the fold moved to the release: a click without a move still folds, a drag does not.
        boolean[] pressed = new boolean[1];
        group.label.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                pressed[0] = true;
                e.stopPropagation();
            }
        });
        group.label.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (pressed[0] && e.button == 0) {
                pressed[0] = false;
                boolean open = group.isCollapse();
                group.setCollapse(!open);
                String key = foldKey(component);
                if (open) {
                    UNFOLDED.add(key);
                } else {
                    UNFOLDED.remove(key);
                }
            }
        });
        group.label.addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            if (pressed[0]) {
                pressed[0] = false;
                group.label.startDrag(component,
                        com.lowdragmc.entitystudio.client.prefab.ComponentIcons.of(component.componentType()));
            }
        });

        // [arrow][icon][switch][name] — Unity's order. The icon is the kind's, as the Hierarchy row
        // draws it; square, as tall as the bar's row
        UIElement icon = new UIElement().layout(layout -> {
            layout.setAspectRatio(1);
            layout.height(10);
            layout.marginRight(2);
        }).style(style -> style.backgroundTexture(
                com.lowdragmc.entitystudio.client.prefab.ComponentIcons.of(component.componentType())));
        icon.setId("es_component_icon_" + idKey);
        group.lineContainer.addChildAt(icon, 1);

        var toggle = new Toggle()
                .setOn(component.isEnabled(), false)
                .setText("");
        toggle.setOnToggleChanged(component::setEnabled);
        // both keys: the switch has no label of its own now, so the tooltip has to name it before it
        // explains it — otherwise "Enabled" was a lang entry nothing read any more
        toggle.style(style -> style.appendTooltipsString(
                "es.component.enabled", "es.component.enabled.tips"));
        // addressable, so a UI test presses the actual switch rather than calling setEnabled
        toggle.setId("es_component_enabled_" + idKey);
        stopFoldingTheGroup(toggle);
        group.lineContainer.addChildAt(toggle, 2);

        var overflow = new Button().setText("...", false);
        overflow.layout(layout -> {
            layout.width(12);
            layout.height(12);
        });
        overflow.setOnClick(e -> showComponentMenu(overflow, component, e.x, e.y));
        overflow.setId("es_component_menu_" + idKey);
        stopFoldingTheGroup(overflow);
        group.lineContainer.addChild(overflow);
    }

    /**
     * The type id, plus an ordinal for the second and later component of that type on the object —
     * what tells two FX players' switches apart. Position among its own kind, not among all
     * components, so moving an unrelated component above it does not rename it.
     */
    static String componentIdKey(ESComponent component) {
        ESObject owner = component.owner();
        int ordinal = 0;
        if (owner != null) {
            for (ESComponent other : owner.components()) {
                if (other == component) {
                    break;
                }
                if (other.componentType() == component.componentType()) {
                    ordinal++;
                }
            }
        }
        return ordinal == 0 ? component.type() : component.type() + "_" + (ordinal + 1);
    }

    private static void stopFoldingTheGroup(UIElement element) {
        element.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 0) {
                e.stopPropagation();
            }
        });
    }

    /**
     * The {@code ...} menu — Unity's component header menu: move it, or take it off.
     *
     * <p>Move Up and Move Down are simply absent at the ends rather than greyed out, because the
     * entry that is not there is the honest rendering of "there is nothing above this one".
     */
    private void showComponentMenu(UIElement host, ESComponent component, float x, float y) {
        var mui = host.getModularUI();
        if (mui == null) {
            return;
        }
        int index = object.components().indexOf(component);
        var menu = TreeBuilder.Menu.start();
        if (index > 0) {
            menu.leaf(Icons.UP, Component.translatable("entitystudio.inspector.move_up"),
                    () -> moveComponent(component, -1));
        }
        if (index >= 0 && index < object.components().size() - 1) {
            menu.leaf(Icons.DOWN, Component.translatable("entitystudio.inspector.move_down"),
                    () -> moveComponent(component, 1));
        }
        menu.crossLine();
        menu.leaf(Icons.REMOVE, Component.translatable("entitystudio.inspector.remove_component"),
                () -> removeComponent(component));
        var root = mui.ui.rootElement;
        var offset = root.worldToLocalLayoutOffset(new Vector2f(x, y));
        root.addChild(new Menu<>(menu.build(), key -> {
                    var ui = TreeBuilder.Menu.uiProvider(key);
                    ui.setId(TreeBuilder.Menu.isCrossLine(key) ? "es_menu_separator" : menuId(key.getB()));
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

    // ---- the three edits, all undoable ----

    /**
     * <b>Every structural edit goes on the History stack</b>, the way the Hierarchy's drag-reparent
     * already did.
     *
     * <p>Without this the panel was half undoable and half not, in a way nothing announced: LDLib2's
     * {@code Inspector} records a row edit through {@code IConfigurable.createHistoryRecorder()},
     * whose default wants an {@code INBTSerializable} — and {@code ESObjectInspector} is not one, so
     * the recorder is null and <b>nothing typed into this panel was ever undoable</b>. Explicit
     * actions with a real inverse are the answer for the three edits that change the panel's shape;
     * the rows are a separate question (see {@code docs/design/README.md} §7.2.2).
     *
     * <p>With no editor open the edit still happens — a headless or test caller is not asking for an
     * undo stack, it is asking for the component to move.
     */
    private void pushEdit(String nameKey, EditAction action) {
        if (editor == null) {
            action.execute();
            return;
        }
        editor.historyView.pushHistory(Component.translatable(nameKey), action);
    }

    /**
     * ⚠️ <b>Undo/redo of an add or a remove cannot reuse the instance.</b> {@code removeComponent}
     * ends the component ({@code onDestroy}, once ever, deliberately), so a redo has to build a fresh
     * one and pour the recorded NBT back into it — which is also what Unity does. The snapshot is
     * taken at the moment of removal, not of the click, so a component that was edited and then
     * removed comes back with those edits.
     */
    private void addComponent(AddComponentLibrary.Pick pick) {
        ESComponentType type = pick.type();
        ESComponent[] live = {null};
        CompoundTag[] snapshot = {null};
        // ⚠️ Whichever companions were MISSING at the moment of the click, so undo takes back exactly
        // what the click added. Recomputing them on redo would drop one the author had since deleted.
        List<String> companions = missingCompanions(type);
        List<ESComponent> brought = new ArrayList<>(companions.size());
        pushEdit("entitystudio.inspector.history.add", EditAction.of(
                () -> {
                    // the way it was picked makes it — a preset's starting values — and a redo pours the
                    // recorded state over that
                    ESComponent created = pick.factory().get();
                    if (created == null) {
                        return;
                    }
                    if (snapshot[0] != null) {
                        created.deserialize(snapshot[0]);
                    }
                    object.addComponent(created);
                    live[0] = created.owner() == object ? created : null;
                    brought.clear();
                    for (String companionId : companions) {
                        ESComponent companion = ESComponents.create(companionId);
                        if (companion != null) {
                            object.addComponent(companion);
                            if (companion.owner() == object) {
                                brought.add(companion);
                            }
                        }
                    }
                    InspectorRefresh.request();
                },
                () -> {
                    // companions first, so the thing that asked for them is still there while they go
                    for (ESComponent companion : brought) {
                        object.removeComponent(companion);
                    }
                    brought.clear();
                    if (live[0] != null) {
                        snapshot[0] = live[0].serialize();
                        object.removeComponent(live[0]);
                        live[0] = null;
                    }
                    InspectorRefresh.request();
                }));
    }

    /**
     * The companions this object does not already carry — see {@link ESComponentType#companions()}.
     *
     * <p>Asked of the object rather than added blindly, so adding a second producer to a prefab that
     * already declares an input context does not declare it twice. {@code addComponent} would refuse
     * a duplicate of a unique type anyway, but a type that {@code allowsMultiple} would not, and the
     * author would get a second empty row they did not ask for.
     */
    private List<String> missingCompanions(ESComponentType type) {
        if (type.companions().isEmpty()) {
            return List.of();
        }
        List<String> missing = new ArrayList<>(type.companions().size());
        for (String companionId : type.companions()) {
            if (object.components().stream().noneMatch(c -> c.type().equals(companionId))) {
                missing.add(companionId);
            }
        }
        return List.copyOf(missing);
    }

    private void removeComponent(ESComponent component) {
        String typeId = component.type();
        int index = object.components().indexOf(component);
        ESComponent[] live = {component};
        CompoundTag[] snapshot = {component.serialize()};
        pushEdit("entitystudio.inspector.history.remove", EditAction.of(
                () -> {
                    if (live[0] != null) {
                        snapshot[0] = live[0].serialize();
                        object.removeComponent(live[0]);
                        live[0] = null;
                        InspectorRefresh.request();
                    }
                },
                () -> {
                    ESComponent restored = ESComponents.create(typeId);
                    if (restored == null) {
                        return;
                    }
                    restored.deserialize(snapshot[0]);
                    object.addComponent(restored);
                    object.setComponentIndex(restored, index);
                    live[0] = restored.owner() == object ? restored : null;
                    InspectorRefresh.request();
                }));
    }

    /**
     * Moves a component one place. Unlike add and remove this keeps the instance, so the action can
     * name it — {@code setComponentIndex} answers false for one that is no longer on the object,
     * which is what an undo reached after the component was removed by a later edit should do.
     */
    private void moveComponent(ESComponent component, int delta) {
        int from = object.components().indexOf(component);
        int to = from + delta;
        pushEdit("entitystudio.inspector.history.move", EditAction.of(
                () -> {
                    object.setComponentIndex(component, to);
                    InspectorRefresh.request();
                },
                () -> {
                    object.setComponentIndex(component, from);
                    InspectorRefresh.request();
                }));
    }

    // ---- add ----

    /** The trailing "Add Component" row: opens the searchable library at the cursor. */
    private Configurator createAddComponentRow() {
        var button = new Button();
        button.setText("entitystudio.inspector.add_component");
        button.setId("es_add_component");
        button.setOnClick(e -> AddComponentLibrary.show(object, button, e.x, e.y, this::addComponent));
        button.layout(layout -> {
            layout.widthPercent(100);
            layout.height(14);
        });
        return new Configurator().addInlineChild(button);
    }
}
