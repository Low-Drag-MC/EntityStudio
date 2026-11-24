package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The rows a value of a rig type is typed on, wherever one is typed in the rig editor: on a node's pin, in the
 * Details pane of a selected node, as what a variable starts at. One table of them by type, so a type has the same
 * rows in all three places, and a type registered here by anybody ({@link #register}) has them there too.
 *
 * <p>Without a row of its own, a type gets the row the editor has for its class when it has one (a number box, a
 * tick, three boxes for a vector, a list for an enum), and otherwise its own text, which is how the value is written
 * in a graph and in a file. An array is a list of its elements' rows, with buttons to add, take away and put in
 * order. A type with no text has no row: it is wired, never typed.
 */
public final class RigValueRows {

    private RigValueRows() {}

    /**
     * Where a row is made, for the rows that need more than the value.
     *
     * @param hierarchy the rig's elements, for a row that picks one; null where there is no rig
     * @param names     the names a text is picked from, by set ({@code RigUnit.Pin#choices}); null for a set there
     *                  is no list of
     * @param folded    whether a value of several rows starts folded under its name: on a node, where every row is
     *                  open on the canvas, and not in the Details pane, which is there to be read
     */
    public record Context(
            Supplier<@Nullable RigHierarchy> hierarchy,
            Function<String, @Nullable List<String>> names,
            boolean folded) {

        /** No rig, no names, nothing folded. */
        public static final Context NONE = new Context(() -> null, set -> null, false);

        public static Context of(Supplier<@Nullable RigHierarchy> hierarchy, boolean folded) {
            return new Context(hierarchy, set -> null, folded);
        }

        public Context folded(boolean folded) {
            return folded == this.folded ? this : new Context(hierarchy, names, folded);
        }
    }

    /** Makes the row, or the rows under one name, a value of one type is typed on. */
    @FunctionalInterface
    public interface Factory {

        /**
         * @param name    what the row is called: a lang key, or empty where the name is drawn beside the row
         * @param type    the value's type
         * @param get     the value now: the one the pin or the variable holds, which the row reads and never changes
         * @param set     takes a changed value; for a value that is an object, always another object than the one
         *                {@code get} handed out, so that what holds the value sees that it changed
         * @param context where the row is
         */
        Configurator create(String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, Context context);
    }

    private static final Map<RigType<?>, Factory> REGISTERED = new ConcurrentHashMap<>();

    /** An enum's constants, as a list. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final Factory ENUM = (name, type, get, set, context) -> {
        List<Enum> constants =
                Arrays.stream(type.constants()).map(Enum.class::cast).toList();
        return EnumAccessor.<Enum>create(
                name, constants, () -> (Enum) valueOr(type, get), set::accept, constants.getFirst(), true);
    };

    /** Where, turned how, how big: not ten numbers in a row. */
    public static final Factory TRANSFORM = (name, type, get, set, context) -> RigTransformRows.rows(
            name.isEmpty() ? "es.rig.type.transform" : name,
            context.folded(),
            () -> (Trs) valueOr(type, get),
            set::accept);

    /** A colour to pick. */
    public static final Factory COLOR = (name, type, get, set, context) -> new ColorConfigurator(
            name,
            () -> ((RigColor) valueOr(type, get)).argb(),
            argb -> set.accept(new RigColor().setArgb(argb)),
            ((RigColor) type.defaultValue()).argb(),
            true);

    /** An element picked from the rig's tree, never typed. */
    public static final Factory ELEMENT = (name, type, get, set, context) -> new RigElementRefConfigurator(
            name,
            () -> get.get() instanceof RigElementKey key ? key : RigElementKey.NONE,
            set::accept,
            context.hierarchy());

    /** The editor's own row for the value's class when it has one, and the type's text when it has not. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final Factory VALUE = (name, type, get, set, context) -> {
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(type.valueClass());
        if (accessor != IConfiguratorAccessor.DEFAULT) {
            return accessor.create(name, () -> valueOr(type, get), set, true, null, null);
        }
        return text(name, type, get, set);
    };

    /** The type's text, typed in a box. */
    public static final Factory TEXT = (name, type, get, set, context) -> text(name, type, get, set);

    /** A list of the elements' rows ({@link #array}). */
    public static final Factory ARRAY = RigValueRows::array;

    static {
        FullBodyIkRows.register();
    }

    /** Gives a rig type rows of its own, in place of what it would have; for every place a value of it is typed. */
    public static void register(RigType<?> type, Factory factory) {
        REGISTERED.put(type, factory);
    }

    /**
     * What a type's rows are made by: what was registered for it, or the stock rows for what it is. Null for a type
     * with no text, which has no rows.
     */
    @Nullable
    public static Factory factory(RigType<?> type) {
        Factory registered = REGISTERED.get(type);
        if (registered != null) {
            return registered;
        }
        if (!type.hasText()) {
            return null;
        }
        if (type.isArray()) {
            return ARRAY;
        }
        if (type.isEnum()) {
            return ENUM;
        }
        if (type == RigType.TRANSFORM) {
            return TRANSFORM;
        }
        if (type == RigType.COLOR) {
            return COLOR;
        }
        if (type == RigElementKey.TYPE) {
            return ELEMENT;
        }
        return VALUE;
    }

    /**
     * The row a value of a type is typed on.
     *
     * @param get the value now, or null for the type's own default
     * @return the row, or null for a type whose values cannot be typed at all (a pose, an array of poses)
     */
    @Nullable
    public static Configurator row(
            String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, Context context) {
        Factory factory = factory(type);
        return factory == null ? null : factory.create(name, type, get, set, context);
    }

    /** {@link #row} where there is no rig to pick from and nothing folded. */
    @Nullable
    public static Configurator row(String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set) {
        return row(name, type, get, set, Context.NONE);
    }

    /** The value now, or the type's own default where there is none, for a row to read. */
    static Object valueOr(RigType<?> type, Supplier<Object> get) {
        Object now = get.get();
        return now != null ? now : type.defaultValue();
    }

    private static Configurator text(String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set) {
        return new StringConfigurator(
                name,
                () -> type.format(valueOr(type, get)),
                text -> {
                    try {
                        set.accept(type.parse(text));
                    } catch (IllegalArgumentException e) {
                        // half typed: kept as it was until the text is a value again
                    }
                },
                type.format(type.defaultValue()),
                true);
    }

    // ---------------------------------------------------------------------------------------------- arrays

    /** The id of an array's button that adds an element: for a test to press. */
    public static final String ADD_ID = "es_rig_value_add";

    /**
     * An array as a list of its elements' rows, each by the element type's own factory, with buttons to add one, take
     * the selected one away and drag them into another order.
     *
     * <p>Every change, an element's row's included, writes the whole array back as a new one ({@link RigArrayItems}):
     * the list is read from the value every tick, and an element added to the list alone would be gone the next.
     */
    private static Configurator array(
            String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, Context context) {
        RigType<?> element = type.elementType();
        RigArrayItems items = new RigArrayItems(element);
        ArrayRows rows = new ArrayRows(name, context.folded(), () -> items.items(get.get()), (getter, setter) -> {
            Configurator row = row("", element, getter::get, setter::accept, context);
            return row != null ? row : text("", element, getter::get, setter::accept);
        });
        rows.setAddDefault(items::newElement);
        rows.addButton.setId(ADD_ID);
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(listed -> set.accept(items.write(listed)));
        return rows;
    }

    /**
     * The list, called by how many it holds where it has no name of its own: on a node, where the pin's name is
     * beside it.
     */
    private static final class ArrayRows extends ArrayConfiguratorGroup<Object> {

        private final boolean counted;
        private int shownCount = -1;

        ArrayRows(String name, boolean folded, Supplier<List<Object>> source, IConfiguratorProvider<Object> provider) {
            super(name, folded, source, provider, true);
            this.counted = name.isEmpty();
            if (counted) {
                showCount(source.get().size());
            }
        }

        @Override
        public void screenTick() {
            super.screenTick();
            if (counted) {
                showCount(source.get().size());
            }
        }

        private void showCount(int count) {
            if (count != shownCount) {
                shownCount = count;
                setLabel(Component.translatable("es.control_rig.value.items", count));
            }
        }
    }
}
