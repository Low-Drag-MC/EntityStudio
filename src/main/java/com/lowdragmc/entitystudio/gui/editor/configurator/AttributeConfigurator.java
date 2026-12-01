package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.attributes.AuthoredAttributes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The attribute picker: type part of a name and every attribute the project has is offered, whoever declared it.
 *
 * <p>A search box, not a dropdown (it was one): a fixed list to scroll suits six operators, not attributes, which a
 * project declares as many of as it likes. The tag field beside it is a search box too, and two fields of the same
 * shape should not behave differently because of how many entries each had when it was written.
 *
 * <p>The field shows the plain id and the list explains it (its name, what it starts at, and on hover what it is for):
 * a field that held "es:health — Vitals, 20" could not be typed into.
 *
 * <p>An id nothing declares is still offered as itself, as in the tag picker, so an effect naming an attribute whose
 * set has not been written yet keeps it rather than blanking, and the two can be written in either order.
 *
 * <p>An {@code es_attribute_set} can also be dragged from the resource panel onto the field ({@link #onDragPerform}).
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
     * @param offered which ids this field may offer — Unreal's {@code InvalidScopedModifierAttributes}, so a formula
     *                can capture an attribute for its own arithmetic while refusing to let an effect move it. Asked on
     *                every search rather than snapshotted, because which formula the row names can change while the
     *                row is open.
     */
    public AttributeConfigurator(
            String name,
            Supplier<String> supplier,
            Consumer<String> onUpdate,
            boolean forceUpdate,
            boolean allowNone,
            Predicate<String> offered) {
        super(name, supplier, onUpdate, new Search(allowNone, offered), forceUpdate);
    }

    /**
     * The same picker as the editor of a script's attribute pin ({@code EsScriptTypeHandles.ATTRIBUTE}) — set from the
     * client, because the attributes an author wrote live in the editor's library. Unlabelled, as every inline pin
     * editor is; an empty pin is legal (it reads nothing), so empty is offered.
     */
    public static void registerPinEditor() {
        TypeHandleHelpers.setCustomConfigurable(
                EsScriptTypeHandles.ATTRIBUTE,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(new AttributeConfigurator(
                        "", () -> value.getValue() instanceof String id ? id : "", value::setValue, true, true))));
    }

    /**
     * What a list row reads: the attribute's name and id, and what it is. Public, as
     * {@link GameplayTagConfigurator#describe} is.
     */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.translatable("es.attribute.picker.none");
        }
        Component named = named(id);
        // every set that declares it, registered and in the library: a copy of a built-in set may start it elsewhere
        List<AttributeDef> declared = AuthoredAttributes.declarations(id);
        if (declared.isEmpty()) {
            return Component.translatable("es.attribute.picker.undeclared", named);
        }
        AttributeDef first = declared.getFirst();
        for (AttributeDef other : declared) {
            if (other.meta() != first.meta() || (!first.meta() && other.base() != first.base())) {
                return Component.translatable("es.attribute.picker.differs", named);
            }
        }
        return first.meta()
                ? Component.translatable("es.attribute.picker.meta", named)
                : Component.translatable("es.attribute.picker.starts_at", named, first.base());
    }

    /** The attribute's name and its id, or its id alone when the language does not name it. */
    private static Component named(String id) {
        String key = AttributeSets.nameKey(id);
        return I18n.exists(key)
                ? Component.translatable("es.attribute.picker.named", Component.translatable(key), id)
                : Component.literal(id);
    }

    /** What the attribute is for, in the language — a list row's and the field's tooltip — or null for none. */
    @Nullable
    public static Component descriptionOf(String id) {
        String key = AttributeSets.nameKey(id) + ".desc";
        return !id.isEmpty() && I18n.exists(key) ? Component.translatable(key) : null;
    }

    // ---- dropping an attribute set on the field --------------------------------------------

    /**
     * An attribute set can be dropped here. A set declaring several attributes asks which, with a menu at the pointer,
     * rather than silently taking the first.
     *
     * <p>A bare {@code String} (another attribute field dragged onto this one) is still droppable, as
     * {@link com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator}'s own behaviour.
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

    private record Search(boolean allowNone, Predicate<String> offered) implements ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return "";
        }

        /** What the field shows: the id, and nothing else, because it is the value. */
        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        /** What a list row shows: the id and where it comes from. */
        @Override
        public Component mapping(@NotNull String value) {
            return describe(value);
        }

        /** Each row, and the closed field (drawn with the same row), says on hover what the attribute is for. */
        @Override
        public UIElementProvider<String> candidateUIProvider() {
            UIElementProvider<String> row = ISearchConfigurator.super.candidateUIProvider();
            return candidate -> {
                UIElement element = row.createUI(candidate);
                Component description = candidate == null ? null : descriptionOf(candidate);
                if (description != null) {
                    element.style(style -> style.tooltips(description));
                }
                return element;
            };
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
            // what was typed, as an id of its own, for a set not written yet. Still filtered: a refused attribute must
            // not come back through free text
            if (!exact && !wanted.isEmpty() && offered.test(wanted)) {
                handler.acceptResult(wanted);
            }
            if (allowNone && wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
