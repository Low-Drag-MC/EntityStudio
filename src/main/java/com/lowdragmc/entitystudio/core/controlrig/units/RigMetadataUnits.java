package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigOp;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigFamilies;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What is stored on the rig's elements by name, and their tags: what the making of a rig leaves for the solving of
 * it to find. A leg's bones tagged as a leg when the rig is constructed, a foot's length stored on its bone, and the
 * solve asks for every leg and each foot's length without the names being typed twice.
 *
 * <p>A value is stored as what Java has for it: a number as a {@code Float} or an {@code Integer}, a vector as a
 * {@code Vector3f}, a list as a {@code List} of those. So what a node stores, {@link RigHierarchy#getMetadata} reads,
 * and what {@link RigHierarchy#setMetadata} stores, a node reads. What is stored is the hierarchy's own: a node that
 * stores a value stores a copy, and one that reads gets a copy.
 *
 * <p>The nodes that store and read a value are families ({@link RigUnitFactory}), one node for each type of value.
 * A value stored as one type is not there for a node that asks for another.
 *
 * @implNote Unreal's {@code RigUnit_Metadata}. Its metadata has ten types and lists of them; here any type a pin can
 *     have. Its name spaces, which put a module's name before a metadata's, and its metadata of a module, come with
 *     modules. Unreal takes two numbers that are nearly the same for the same when it decides whether to store;
 *     here they are the same when they are.
 */
public final class RigMetadataUnits {

    private RigMetadataUnits() {}

    private static final String CATEGORY = "Hierarchy|Metadata";

    public static final String GET = "metadata.get";
    public static final String SET = "metadata.set";
    public static final String HAS = "metadata.has";
    public static final String FIND_ITEMS = "metadata.find_items";

    /** Registers the families. The nodes written as methods are registered by naming this class. */
    public static void register() {
        family(
                GET,
                "Get Metadata",
                "A value stored on an element by name; the value given for when there is none of that name and"
                        + " type.",
                type -> RigUnitInfo.builder(GET)
                        .keywords("read,stored,value")
                        .pure()
                        .context(RigContext.class)
                        .in("item", RigElementKey.TYPE, "", false, "the element")
                        .in("name", RigType.STRING, "", false, "what the value is stored as")
                        .in("default", type, "", false, "what to give when nothing of that name and type is stored")
                        .out("value", type)
                        .out("found", RigType.BOOL, "whether there was one")
                        .state("cache", CachedRigElement::new)
                        .op(get(type)));
        family(
                SET,
                "Set Metadata",
                "Stores a value on an element by name, in place of whatever was stored by that name. Stored for as"
                        + " long as the element is there: on an element the rig's construction makes, until it is"
                        + " constructed again.",
                type -> RigUnitInfo.builder(SET)
                        .keywords("write,store,value")
                        .context(RigContext.class)
                        .in("item", RigElementKey.TYPE, "", false, "the element")
                        .in("name", RigType.STRING, "", false, "what to store the value as")
                        .in("value", type)
                        .out("success", RigType.BOOL, "false when the rig has no such element or the name is empty")
                        .state("cache", CachedRigElement::new)
                        .op(set(type)));
        family(
                HAS,
                "Has Metadata",
                "Whether an element has a value of this type stored by a name.",
                type -> RigUnitInfo.builder(HAS)
                        .keywords("stored,exists")
                        .pure()
                        .context(RigContext.class)
                        .in("item", RigElementKey.TYPE, "", false, "the element")
                        .in("name", RigType.STRING, "", false, "what the value is stored as")
                        .out("found", RigType.BOOL)
                        .state("cache", CachedRigElement::new)
                        .op(has(type)));
        family(
                FIND_ITEMS,
                "Find Items with Metadata",
                "Every element with a value of this type stored by a name, each after what it hangs under.",
                type -> RigUnitInfo.builder(FIND_ITEMS)
                        .keywords("search,stored")
                        .pure()
                        .context(RigContext.class)
                        .in("name", RigType.STRING, "", false, "what the value is stored as")
                        .out("items", RigType.arrayOf(RigElementKey.TYPE))
                        .state("found", Found::new)
                        .op(find(type)));
    }

    private static void family(
            String id, String name, String doc, java.util.function.Function<RigType<?>, RigUnitInfo.Builder> member) {
        RigUnits.register(RigFamilies.family(id, name, CATEGORY, doc, member));
    }

    @Nullable
    private static RigElement element(RigMemory m, int key, int cache, Object context) {
        return ((CachedRigElement) m.o[cache])
                .setKey((RigElementKey) m.o[key])
                .resolve(((RigContext) context).hierarchy());
    }

    private static RigOp get(RigType<?> type) {
        return (m, a, c) -> {
            RigElement element = element(m, a[0], a[5], c);
            Object stored =
                    element == null ? null : ((RigContext) c).hierarchy().getMetadata(element, (String) m.o[a[1]]);
            if (stored != null && give(type, stored, m, a[3])) {
                m.i[a[4]] = 1;
            } else {
                hand(type, m, a[2], a[3]);
                m.i[a[4]] = 0;
            }
        };
    }

    private static RigOp set(RigType<?> type) {
        return (m, a, c) -> {
            RigElement element = element(m, a[0], a[4], c);
            String name = (String) m.o[a[1]];
            if (element == null || name.isEmpty()) {
                m.i[a[3]] = 0;
                return;
            }
            RigHierarchy h = ((RigContext) c).hierarchy();
            Object stored = h.getMetadata(element, name);
            // stored again only when it is another value: a node that stores the same every frame makes nothing
            if (stored == null || !holds(type, stored, m, a[2])) {
                h.setMetadata(element, name, kept(type, m, a[2]));
            }
            m.i[a[3]] = 1;
        };
    }

    private static RigOp has(RigType<?> type) {
        return (m, a, c) -> {
            RigElement element = element(m, a[0], a[3], c);
            Object stored =
                    element == null ? null : ((RigContext) c).hierarchy().getMetadata(element, (String) m.o[a[1]]);
            m.i[a[2]] = stored != null && isA(type, stored) ? 1 : 0;
        };
    }

    private static RigOp find(RigType<?> type) {
        return (m, a, c) -> {
            RigHierarchy h = ((RigContext) c).hierarchy();
            String name = (String) m.o[a[0]];
            Found state = (Found) m.o[a[2]];
            if (state.stale(h, name)) {
                List<RigElement> all = h.traversed();
                for (int i = 0, n = all.size(); i < n; i++) {
                    Object stored = h.getMetadata(all.get(i), name);
                    if (stored != null && isA(type, stored)) {
                        state.found.add(all.get(i).key());
                    }
                }
            }
            ((RigArray) m.o[a[1]]).set(state.found);
        };
    }

    // ------------------------------------------------------------------------------ a register and what is stored

    /** Whether what is stored is a value of the type. */
    static boolean isA(RigType<?> type, Object stored) {
        if (type.isArray()) {
            if (!(stored instanceof List<?> list)) {
                return false;
            }
            Class<?> wanted = type.elementType().valueClass();
            for (int i = 0, n = list.size(); i < n; i++) {
                if (!wanted.isInstance(list.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return type.valueClass().isInstance(stored);
    }

    /**
     * Writes what is stored into a register of the type.
     *
     * @return false, having written nothing, when what is stored is no value of the type
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean give(RigType<?> type, Object stored, RigMemory m, int register) {
        if (!isA(type, stored)) {
            return false;
        }
        switch (type.lane()) {
            case FLOAT -> m.f[register] = (Float) stored;
            case INT -> m.i[register] = number(stored);
            case OBJECT -> {
                if (type.isArray()) {
                    RigArray array = (RigArray) m.o[register];
                    List<?> list = (List<?>) stored;
                    array.clear();
                    for (int i = 0, n = list.size(); i < n; i++) {
                        array.add(list.get(i));
                    }
                } else if (type.isImmutable()) {
                    m.o[register] = stored;
                } else {
                    ((RigType) type).copy(m.o[register], stored);
                }
            }
        }
        return true;
    }

    private static int number(Object stored) {
        return stored instanceof Boolean flag
                ? (flag ? 1 : 0)
                : stored instanceof Enum<?> constant ? constant.ordinal() : (Integer) stored;
    }

    /** Hands the value of one register of the type on to another. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void hand(RigType<?> type, RigMemory m, int from, int to) {
        switch (type.lane()) {
            case FLOAT -> m.f[to] = m.f[from];
            case INT -> m.i[to] = m.i[from];
            case OBJECT -> {
                if (type.isImmutable()) {
                    m.o[to] = m.o[from];
                } else {
                    ((RigType) type).copy(m.o[to], m.o[from]);
                }
            }
        }
    }

    /** Whether what is stored is the value a register of the type has. Makes nothing. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean holds(RigType<?> type, Object stored, RigMemory m, int register) {
        if (!isA(type, stored)) {
            return false;
        }
        switch (type.lane()) {
            case FLOAT:
                return (Float) stored == m.f[register];
            case INT:
                return number(stored) == m.i[register];
            default:
                if (!type.isArray()) {
                    return ((RigType) type).same(stored, m.o[register]);
                }
                RigArray array = (RigArray) m.o[register];
                List<?> list = (List<?>) stored;
                if (list.size() != array.size()) {
                    return false;
                }
                RigType element = type.elementType();
                for (int i = 0, n = list.size(); i < n; i++) {
                    boolean same =
                            switch (element.lane()) {
                                case FLOAT -> (Float) list.get(i) == array.getFloat(i);
                                case INT -> number(list.get(i)) == array.getInt(i);
                                case OBJECT -> element.same(list.get(i), array.get(i));
                            };
                    if (!same) {
                        return false;
                    }
                }
                return true;
        }
    }

    /**
     * The value a register of the type has, as an object to store: a number boxed, a value that cannot change as it
     * is, any other copied, an array as a list of those that cannot be changed.
     */
    @SuppressWarnings({"rawtypes"})
    static Object kept(RigType<?> type, RigMemory m, int register) {
        switch (type.lane()) {
            case FLOAT:
                return m.f[register];
            case INT:
                return boxed(type, m.i[register]);
            default:
                if (!type.isArray()) {
                    return copyOf(type, m.o[register]);
                }
                RigArray array = (RigArray) m.o[register];
                RigType element = type.elementType();
                ArrayList<Object> list = new ArrayList<>(array.size());
                for (int i = 0, n = array.size(); i < n; i++) {
                    list.add(
                            switch (element.lane()) {
                                case FLOAT -> array.getFloat(i);
                                case INT -> boxed(element, array.getInt(i));
                                case OBJECT -> copyOf(element, array.get(i));
                            });
                }
                return Collections.unmodifiableList(list);
        }
    }

    private static Object boxed(RigType<?> type, int value) {
        if (type == RigType.BOOL) {
            return value != 0;
        }
        return type.isEnum() ? type.constants()[value] : (Object) value;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object copyOf(RigType type, Object value) {
        if (type.isImmutable()) {
            return value;
        }
        Object copy = type.create();
        type.copy(copy, value);
        return copy;
    }

    // ------------------------------------------------------------------------------------------- by name

    /**
     * Takes away what is stored on an element by a name.
     *
     * @param item the element
     * @param name what it is stored as
     * @return whether there was anything of that name
     */
    @RigUnit(
            id = "metadata.remove",
            name = "Remove Metadata",
            category = CATEGORY,
            keywords = "delete,clear",
            result = "removed")
    public static boolean remove(
            RigElementKey item,
            String name,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        return element != null && h.removeMetadata(element, name);
    }

    /**
     * Takes away everything stored on an element, its tags with the rest.
     *
     * @param item the element
     * @return whether there was anything
     */
    @RigUnit(
            id = "metadata.remove_all",
            name = "Remove All Metadata",
            category = CATEGORY,
            keywords = "delete,clear",
            result = "removed")
    public static boolean removeAll(
            RigElementKey item, @RigUnit.State CachedRigElement state, @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        return element != null && h.removeAllMetadata(element);
    }

    // ---------------------------------------------------------------------------------------------- tags

    /**
     * What a node that finds elements by what is stored on them remembers: the list it last made, and what it made
     * it for.
     */
    public static final class Found {
        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;
        private int metadata = -1;
        private int options = -1;

        @Nullable
        private String name;

        final RigArray names = new RigArray(RigType.STRING);
        final RigArray items = new RigArray(RigElementKey.TYPE);
        final RigArray found = new RigArray(RigElementKey.TYPE);

        /** Whether the list has to be made again; if so it is emptied, and what it is for is remembered. */
        boolean stale(RigHierarchy h, @Nullable String name) {
            return stale(h, name, null, null, 0);
        }

        boolean stale(
                RigHierarchy h,
                @Nullable String name,
                @Nullable RigArray names,
                @Nullable RigArray items,
                int options) {
            if (hierarchy == h
                    && topology == h.topologyVersion()
                    && metadata == h.metadataVersion()
                    && this.options == options
                    && (name == null || name.equals(this.name))
                    && (names == null || this.names.sameAs(names))
                    && (items == null || this.items.sameAs(items))) {
                return false;
            }
            hierarchy = h;
            topology = h.topologyVersion();
            metadata = h.metadataVersion();
            this.options = options;
            this.name = name;
            if (names != null) {
                this.names.set(names);
            }
            if (items != null) {
                this.items.set(items);
            }
            found.clear();
            return true;
        }
    }

    private static boolean hasAll(RigHierarchy h, RigElement element, RigArray tags) {
        List<String> has = h.tags(element);
        for (int i = 0, n = tags.size(); i < n; i++) {
            if (!has.contains(tags.<String>get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * An element's tags.
     *
     * @param item the element
     */
    @RigUnit(id = "metadata.get_tags", name = "Get Tags", category = CATEGORY, pure = true)
    public static void getTags(
            RigElementKey item,
            @RigUnit.Out @RigUnit.Pin(elements = String.class) RigArray tags,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        tags.clear();
        if (element != null) {
            List<String> has = h.tags(element);
            for (int i = 0, n = has.size(); i < n; i++) {
                tags.add(has.get(i));
            }
        }
    }

    /**
     * Tags an element: a word put on it to find it by, with every other element of the same word.
     *
     * @param item the element
     * @param tag  the word; an empty one tags nothing
     */
    @RigUnit(id = "metadata.add_tag", name = "Add Tag", category = CATEGORY, keywords = "set,mark,label")
    public static void addTag(
            RigElementKey item,
            String tag,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        if (element != null && !tag.isEmpty()) {
            h.setTag(element, tag);
        }
    }

    /**
     * Puts several tags on an element.
     *
     * @param item the element
     * @param tags the words
     */
    @RigUnit(id = "metadata.add_tags", name = "Add Multiple Tags", category = CATEGORY, keywords = "set,mark,label")
    public static void addTags(
            RigElementKey item,
            @RigUnit.Pin(elements = String.class) RigArray tags,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        if (element != null) {
            for (int i = 0, n = tags.size(); i < n; i++) {
                String tag = tags.get(i);
                if (!tag.isEmpty()) {
                    h.setTag(element, tag);
                }
            }
        }
    }

    /**
     * Takes a tag off an element.
     *
     * @param item the element
     * @param tag  the word
     * @return whether the element had it
     */
    @RigUnit(id = "metadata.remove_tag", name = "Remove Tag", category = CATEGORY, result = "removed")
    public static boolean removeTag(
            RigElementKey item,
            String tag,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        return element != null && h.removeTag(element, tag);
    }

    /**
     * Whether an element has a tag.
     *
     * @param item the element
     * @param tag  the word
     */
    @RigUnit(id = "metadata.has_tag", name = "Has Tag", category = CATEGORY, pure = true, result = "found")
    public static boolean hasTag(
            RigElementKey item,
            String tag,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        return element != null && h.hasTag(element, tag);
    }

    /**
     * Whether an element has every one of several tags.
     *
     * @param item the element
     * @param tags the words
     */
    @RigUnit(id = "metadata.has_tags", name = "Has Multiple Tags", category = CATEGORY, pure = true, result = "found")
    public static boolean hasTags(
            RigElementKey item,
            @RigUnit.Pin(elements = String.class) RigArray tags,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElement element = state.setKey(item).resolve(h);
        return element != null && hasAll(h, element, tags);
    }

    /**
     * Every element with a tag, each after what it hangs under.
     *
     * @param tag the word
     */
    @RigUnit(
            id = "metadata.find_items_with_tag",
            name = "Find Items with Tag",
            category = CATEGORY,
            keywords = "search,marked",
            pure = true)
    public static void findItemsWithTag(
            String tag,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Found state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, tag)) {
            List<RigElement> all = h.traversed();
            for (int i = 0, n = all.size(); i < n; i++) {
                if (h.hasTag(all.get(i), tag)) {
                    state.found.add(all.get(i).key());
                }
            }
        }
        items.set(state.found);
    }

    /**
     * Every element with every one of several tags, each after what it hangs under.
     *
     * @param tags the words
     */
    @RigUnit(
            id = "metadata.find_items_with_tags",
            name = "Find Items with multiple Tags",
            category = CATEGORY,
            keywords = "search,marked",
            pure = true)
    public static void findItemsWithTags(
            @RigUnit.Pin(elements = String.class) RigArray tags,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Found state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, null, tags, null, 0)) {
            List<RigElement> all = h.traversed();
            for (int i = 0, n = all.size(); i < n; i++) {
                if (hasAll(h, all.get(i), tags)) {
                    state.found.add(all.get(i).key());
                }
            }
        }
        items.set(state.found);
    }

    /**
     * Those of a list of elements that have every one of several tags, or those that have none of them.
     *
     * @param items     the elements; one the rig has not got is left out
     * @param tags      the words
     * @param inclusive whether to keep the elements that have every one of the tags, or to leave out the elements
     *                  that have any of them
     */
    @RigUnit(
            id = "metadata.filter_items_by_tags",
            name = "Filter Items by Tags",
            category = CATEGORY,
            keywords = "search,marked,keep,exclude",
            pure = true)
    public static void filterItemsByTags(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(elements = String.class) RigArray tags,
            @RigUnit.Pin(value = "true") boolean inclusive,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray result,
            @RigUnit.State Found state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, null, tags, items, inclusive ? 1 : 0)) {
            for (int i = 0, n = items.size(); i < n; i++) {
                RigElementKey key = items.get(i);
                RigElement element = h.find(key);
                if (element == null) {
                    if (key.isValid()) {
                        context.report(RigContext.Severity.WARNING, "Filter Items by Tags: the rig has no " + key);
                    }
                    continue;
                }
                boolean keep;
                if (inclusive) {
                    keep = hasAll(h, element, tags);
                } else {
                    keep = true;
                    List<String> has = h.tags(element);
                    for (int t = 0, count = tags.size(); keep && t < count; t++) {
                        keep = !has.contains(tags.<String>get(t));
                    }
                }
                if (keep) {
                    state.found.add(key);
                }
            }
        }
        result.set(state.found);
    }
}
