package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.attributes.AuthoredAttributes;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector2f;

/**
 * <b>The attribute picker</b> — type part of a name and every attribute the project has is offered,
 * whoever declared it.
 *
 * <p>⚠️⚠️ <b>It was a dropdown.</b> A {@code SelectorConfigurator} is a fixed list you scroll, which
 * is fine for six operators and wrong for attributes: a project declares as many as it likes, and
 * the built-ins alone are already nine. The tag field next to it has been a search box all along —
 * an author should not have to learn that two fields of the same shape behave differently because
 * of how many entries each happened to have when it was written.
 *
 * <p>⚠️ The <b>field</b> shows the plain id and the <b>list</b> explains it — which set declares it,
 * what it starts at. The field holds the value, the list explains the choices; a field that held
 * "es:health — Vitals, 20" would be a field you cannot type into.
 *
 * <p>⚠️ An id nothing declares is still offered as itself, the same rule the tag picker follows: an
 * effect naming an attribute whose set has not been written yet says what it says rather than
 * blanking, and an author can write the two in either order.
 *
 * <p>An {@code es_attribute_set} can also be <b>dragged from the resource panel onto the field</b> —
 * see {@link #onDragPerform}.
 */
public class AttributeConfigurator extends SearchComponentConfigurator<String> {

    public AttributeConfigurator(
            String name, Supplier<String> supplier, Consumer<String> onUpdate, boolean forceUpdate) {
        this(name, supplier, onUpdate, forceUpdate, false);
    }

    /**
     * @param allowNone whether {@code ""} is a legal answer — a capture's attribute may be unset,
     *                  a modifier's may not
     */
    public AttributeConfigurator(
            String name, Supplier<String> supplier, Consumer<String> onUpdate, boolean forceUpdate, boolean allowNone) {
        this(name, supplier, onUpdate, forceUpdate, allowNone, id -> true);
    }

    /**
     * @param offered which ids this particular field may offer — Unreal's
     *                {@code InvalidScopedModifierAttributes}, which exists so that a formula can
     *                <b>capture</b> an attribute for its own arithmetic while refusing to let an
     *                effect reach in and move it. The predicate is consulted on every search rather
     *                than a list being snapshotted, because which formula the row names can change
     *                while the row is open.
     */
    public AttributeConfigurator(
            String name,
            Supplier<String> supplier,
            Consumer<String> onUpdate,
            boolean forceUpdate,
            boolean allowNone,
            java.util.function.Predicate<String> offered) {
        super(name, supplier, onUpdate, new Search(allowNone, offered), forceUpdate);
    }

    /**
     * The same picker as the editor of a script's attribute pin ({@code EsScriptTypeHandles.ATTRIBUTE}) — set from the
     * client, because the attributes an author wrote live in the editor's library. Unlabelled, as every inline pin
     * editor is; an empty pin is legal (it reads nothing), so empty is offered.
     */
    public static void registerPinEditor() {
        com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.setCustomConfigurable(
                com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles.ATTRIBUTE,
                (value, type) -> com.lowdragmc.lowdraglib2.configurator.IConfigurable.create(
                        group -> group.addConfigurator(new AttributeConfigurator(
                                "",
                                () -> value.getValue() instanceof String id ? id : "",
                                value::setValue,
                                true,
                                true))));
    }

    /**
     * What a <b>list row</b> reads: the id and what it is. Public for the same reason the tag
     * picker's {@link GameplayTagConfigurator#describe} is — the field/list split is the rule.
     */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.literal("<none>");
        }
        AttributeDef def = AttributeSets.findAttribute(id);
        if (def == null) {
            return Component.literal(id + "  (authored, or not declared yet)");
        }
        return Component.literal(id + "  — " + (def.meta() ? "meta" : "starts at " + def.base()));
    }

    // ---- dropping an attribute set on the field --------------------------------------------

    /**
     * ⚠️ <b>An attribute set can be dropped here.</b> A set is a <i>group</i> of attributes, so the
     * drop is only unambiguous when the set declares one; when it declares several, the drop asks
     * which — a menu at the pointer, the same one a right-click would raise — rather than silently
     * taking the first, which would be a coin toss dressed up as a feature.
     *
     * <p>A bare {@code String} is still droppable, which is what dragging one attribute field onto
     * another gives you; that is {@link com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator}'s
     * own behaviour and it is kept.
     */
    @Override
    protected boolean canDropObject(Object object) {
        if (object instanceof AttributeSetDocument document) {
            return !idsOf(document).isEmpty();
        }
        return super.canDropObject(object);
    }

    @Override
    protected void onDragPerform(UIEvent event) {
        Object dragged = event.dragHandler == null ? null : event.dragHandler.draggingObject;
        if (dragged instanceof AttributeSetDocument document && event.dragHandler.dragSource != this) {
            hideDroppableOverlay();
            List<String> ids = idsOf(document);
            if (ids.size() == 1) {
                take(ids.getFirst());
            } else if (ids.size() > 1) {
                askWhich(ids, event.x, event.y);
            }
            return;
        }
        super.onDragPerform(event);
    }

    private void take(String id) {
        onValueUpdatePassively(id);
        updateValue();
    }

    /** The set's attributes, in the order it declares them, minus the blank rows a new set starts with. */
    private static List<String> idsOf(AttributeSetDocument document) {
        List<String> ids = new ArrayList<>();
        for (AttributeSetDocument.Row row : document.rows()) {
            if (!row.id.isEmpty() && !ids.contains(row.id)) {
                ids.add(row.id);
            }
        }
        return ids;
    }

    private void askWhich(List<String> ids, float x, float y) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (String id : ids) {
            menu.leaf(id, () -> take(id));
        }
        Vector2f offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(x, y));
        Menu<?, ?> picker = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
        picker.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(picker.getLayout(), l -> l.left(offset.x).top(offset.y));
        mui.ui.rootElement.addChild(picker);
    }

    private record Search(boolean allowNone, java.util.function.Predicate<String> offered)
            implements ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return "";
        }

        /** What the <b>field</b> shows: the id, and nothing else, because it is the value. */
        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        /** What a <b>list row</b> shows: the id and where it comes from. */
        @Override
        public Component mapping(@NotNull String value) {
            return describe(value);
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (String id : AuthoredAttributes.allIds()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if ((wanted.isEmpty() || id.contains(wanted)) && offered.test(id)) {
                    handler.acceptResult(id);
                    exact |= id.equals(wanted);
                }
            }
            // what was typed, as an id of its own — for a set that has not been written yet.
            // ⚠️ Still filtered: a refused attribute must not come back through the free-text door.
            if (!exact && !wanted.isEmpty() && offered.test(wanted)) {
                handler.acceptResult(wanted);
            }
            if (allowNone && wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
