package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementFilter;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigSocketElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * What there is in the rig and what hangs under what: an element's parent, its children, the bones of a limb, every
 * element with something in its name; and what can be told of a key by itself.
 *
 * <p>A node that gives a list keeps the one it last made ({@link Listed}) and makes it again only when the rig's
 * elements change or it is asked for another: asked every frame for the same, it costs the handing over.
 *
 * <p><b>Default and followed.</b> A null or a control may have several parents and follow one of them at a time,
 * which is what switching its space changes. The nodes that go by parents ask which is meant: by default the first
 * parent, the one the element was made under, which does not change while the rig runs; otherwise the parent it
 * follows right now.
 *
 * @implNote Unreal's {@code RigUnit_Hierarchy}, {@code RigUnit_Collection} and {@code RigUnit_Item}. Where this
 *     departs from it:
 *     <ul>
 *       <li>Get Children with a type: Unreal's default children are not looked under when they are of another type,
 *           so controls under a bone under the parent are not found; here every child is looked under and the type
 *           only chooses what is listed, as Unreal's followed children already do.
 *       <li>Get Chain from an element to itself: Unreal gives nothing; here that one element.
 *       <li>Item Name Search: Unreal's plain search takes a small letter for its capital and its search with
 *           wildcards does not; here both do.
 *       <li>Get Parents, Get Chain, Replace Items: Unreal's remembered answer does not notice the options changing;
 *           here it does.
 *       <li>Get Parent Indices: for an element with several parents Unreal takes the last that counts; here the one
 *           it follows, the one Get Parent gives.
 *       <li>The world's followed children: Unreal counts curves among them; here only what has a transform.
 *       <li>Collection from Items and Get Items from Collection are not here: there is one kind of list.
 *     </ul>
 */
public final class RigItemUnits {

    private RigItemUnits() {}

    private static final String CATEGORY = "Hierarchy";
    private static final String ITEMS = "Items";

    /** What a node that lists elements remembers: the list it last made, and what it made it for. */
    public static final class Listed {
        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;
        private int weights = -1;
        private int options = -1;

        @Nullable
        private Object first;

        @Nullable
        private Object second;

        final RigArray found = new RigArray(RigElementKey.TYPE);
        /** Working room for a walk over the elements. */
        final ArrayList<RigTransformElement> queue = new ArrayList<>();

        private boolean[] reached = new boolean[0];

        /**
         * Whether the list has to be made again; if so it is emptied, and what it is for is remembered.
         *
         * @param followed whether the list goes by which parent each element follows right now
         */
        boolean stale(RigHierarchy h, boolean followed, @Nullable Object first, @Nullable Object second, int options) {
            int weights = followed ? h.parentWeightVersion() : 0;
            if (hierarchy == h
                    && topology == h.topologyVersion()
                    && this.weights == weights
                    && this.options == options
                    && Objects.equals(this.first, first)
                    && Objects.equals(this.second, second)) {
                return false;
            }
            hierarchy = h;
            topology = h.topologyVersion();
            this.weights = weights;
            this.options = options;
            this.first = first;
            this.second = second;
            found.clear();
            return true;
        }

        void startWalk(RigHierarchy h) {
            if (reached.length < h.size()) {
                reached = new boolean[h.size()];
            } else {
                Arrays.fill(reached, 0, h.size(), false);
            }
            queue.clear();
        }

        /** Whether the walk comes to this element for the first time. */
        boolean reach(RigElement element) {
            if (reached[element.index()]) {
                return false;
            }
            reached[element.index()] = true;
            return true;
        }
    }

    private static int options(boolean a, boolean b, boolean c) {
        return (a ? 1 : 0) | (b ? 2 : 0) | (c ? 4 : 0);
    }

    @Nullable
    private static RigTransformElement parentOf(RigHierarchy h, RigTransformElement element, boolean defaultParent) {
        return defaultParent ? element.firstParent() : h.activeParent(element);
    }

    // ---------------------------------------------------------------------------------------- what there is

    /** Whether the rig has an element of that key. */
    @RigUnit(id = "hierarchy.item_exists", name = "Item Exists", category = ITEMS, pure = true, result = "exists")
    public static boolean itemExists(
            RigElementKey item, @RigUnit.State CachedRigElement state, @RigUnit.Context RigContext context) {
        return state.setKey(item).resolve(context.hierarchy()) != null;
    }

    /**
     * Every element of the rig, each after what it hangs under.
     *
     * @param typeToSearch which elements to list
     */
    @RigUnit(id = "hierarchy.get_all", name = "Get All", category = CATEGORY, keywords = "every,elements", pure = true)
    public static void getAll(
            RigElementFilter typeToSearch,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, false, typeToSearch, null, 0)) {
            List<RigElement> all = h.traversed();
            for (int i = 0, n = all.size(); i < n; i++) {
                RigElement element = all.get(i);
                if (typeToSearch.accepts(element.type())) {
                    state.found.add(element.key());
                }
            }
        }
        items.set(state.found);
    }

    /**
     * Every element with something in its name, each after what it hangs under. A small letter is taken for its
     * capital.
     *
     * @param partialName  what the name has in it; with {@code *} for any run of letters and {@code ?} for any one,
     *                     what the whole name is like; nothing for every element
     * @param typeToSearch which elements to list
     */
    @RigUnit(
            id = "hierarchy.name_search",
            name = "Item Name Search",
            category = ITEMS,
            keywords = "find,contains,wildcard",
            pure = true)
    public static void nameSearch(
            String partialName,
            RigElementFilter typeToSearch,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, false, partialName, typeToSearch, 0)) {
            String wanted = partialName.toLowerCase(Locale.ROOT);
            boolean pattern = wanted.indexOf('*') >= 0 || wanted.indexOf('?') >= 0;
            List<RigElement> all = h.traversed();
            for (int i = 0, n = all.size(); i < n; i++) {
                RigElement element = all.get(i);
                if (!typeToSearch.accepts(element.type())) {
                    continue;
                }
                String name = element.name().toLowerCase(Locale.ROOT);
                if (pattern ? isLike(wanted, name) : name.contains(wanted)) {
                    state.found.add(element.key());
                }
            }
        }
        items.set(state.found);
    }

    /** Whether a text is what a pattern describes: {@code *} any run of characters, {@code ?} any one. */
    static boolean isLike(String pattern, String text) {
        int p = 0;
        int t = 0;
        int star = -1;
        int resume = 0;
        while (t < text.length()) {
            if (p < pattern.length() && (pattern.charAt(p) == '?' || pattern.charAt(p) == text.charAt(t))) {
                p++;
                t++;
            } else if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                resume = t;
            } else if (star >= 0) {
                // let the last run take one more and try again from there
                p = star + 1;
                t = ++resume;
            } else {
                return false;
            }
        }
        while (p < pattern.length() && pattern.charAt(p) == '*') {
            p++;
        }
        return p == pattern.length();
    }

    // ------------------------------------------------------------------------------------------ up and down

    /**
     * The element another hangs under; a key that names nothing for an element at the top.
     *
     * @param child         the element
     * @param defaultParent whether to give the parent it was made under, or the one it follows right now
     */
    @RigUnit(id = "hierarchy.get_parent", name = "Get Parent", category = CATEGORY, pure = true, result = "parent")
    public static RigElementKey getParent(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean defaultParent,
            @RigUnit.State RigHierarchyUnits.Item state,
            @RigUnit.Context RigContext context) {
        if (!(state.find(context, child, "Get Parent") instanceof RigTransformElement element)) {
            return RigElementKey.NONE;
        }
        RigTransformElement parent = parentOf(context.hierarchy(), element, defaultParent);
        return parent == null ? RigElementKey.NONE : parent.key();
    }

    /**
     * Everything an element hangs under, the nearest first: its parent, its parent's parent, and so on to the top.
     *
     * @param child         the element
     * @param includeChild  whether the element itself comes first in the list
     * @param reverse       whether to give the list the other way round, the top first
     * @param defaultParent whether to go by the parents things were made under, or the ones they follow right now
     */
    @RigUnit(
            id = "hierarchy.get_parents",
            name = "Get Parents",
            category = CATEGORY,
            keywords = "ancestors,above",
            pure = true)
    public static void getParents(
            RigElementKey child,
            boolean includeChild,
            boolean reverse,
            @RigUnit.Pin(value = "true") boolean defaultParent,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, !defaultParent, child, null, options(includeChild, reverse, defaultParent))) {
            RigElement element = h.find(child);
            if (element == null) {
                if (child.isValid()) {
                    context.report(RigContext.Severity.WARNING, "Get Parents: the rig has no " + child);
                }
            } else {
                if (includeChild) {
                    state.found.add(child);
                }
                if (element instanceof RigTransformElement from) {
                    for (RigTransformElement up = parentOf(h, from, defaultParent);
                            up != null;
                            up = parentOf(h, up, defaultParent)) {
                        state.found.add(up.key());
                    }
                }
                if (reverse) {
                    state.found.reverse();
                }
            }
        }
        parents.set(state.found);
    }

    /**
     * What hangs under an element, the nearest first.
     *
     * @param parent          the element
     * @param includeParent   whether the element itself comes first in the list
     * @param recursive       whether to go on down: what hangs under what hangs under it, to the bottom
     * @param defaultChildren whether to list everything that names the element a parent, or only what follows it
     *                        right now
     * @param typeToSearch    which elements to list; the others are still looked under
     */
    @RigUnit(
            id = "hierarchy.get_children",
            name = "Get Children",
            category = CATEGORY,
            keywords = "descendants,below",
            pure = true)
    public static void getChildren(
            RigElementKey parent,
            boolean includeParent,
            boolean recursive,
            @RigUnit.Pin(value = "true") boolean defaultChildren,
            RigElementFilter typeToSearch,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        int options = options(includeParent, recursive, defaultChildren);
        if (state.stale(h, !defaultChildren, parent, typeToSearch, options)) {
            RigElement element = h.find(parent);
            if (element == null) {
                if (parent.isValid()) {
                    context.report(RigContext.Severity.WARNING, "Get Children: the rig has no " + parent);
                }
            } else {
                if (includeParent) {
                    state.found.add(parent);
                }
                if (element instanceof RigTransformElement from) {
                    listChildren(h, from, recursive, !defaultChildren, typeToSearch, state);
                }
            }
        }
        items.set(state.found);
    }

    /**
     * Adds what hangs under an element to a node's list, breadth first.
     *
     * @param from     the element; null for the world, under which is whatever follows nothing
     * @param followed whether only what follows the element right now counts
     */
    private static void listChildren(
            RigHierarchy h,
            @Nullable RigTransformElement from,
            boolean recursive,
            boolean followed,
            RigElementFilter filter,
            Listed state) {
        state.startWalk(h);
        RigTransformElement world = h.findTransform(RigHierarchy.WORLD_SPACE);
        if (from == null) {
            from = world;
        }
        if (from != null) {
            state.reach(from);
            state.queue.add(from);
        }
        boolean looseToo = followed && from == world;
        int at = 0;
        do {
            if (at < state.queue.size()) {
                RigTransformElement under = state.queue.get(at);
                for (int i = 0, n = under.childCount(); i < n; i++) {
                    RigTransformElement child = under.child(i);
                    if (!followed || h.activeParent(child) == under) {
                        take(child, recursive, filter, state);
                    }
                }
            }
            if (at == 0 && looseToo) {
                List<RigElement> all = h.traversed();
                for (int i = 0, n = all.size(); i < n; i++) {
                    if (all.get(i) instanceof RigTransformElement loose
                            && loose.type() != RigElementType.REFERENCE
                            && h.activeParent(loose) == null) {
                        take(loose, recursive, filter, state);
                    }
                }
            }
            at++;
        } while (at < state.queue.size());
    }

    private static void take(RigTransformElement child, boolean recursive, RigElementFilter filter, Listed state) {
        if (!state.reach(child)) {
            return;
        }
        if (filter.accepts(child.type())) {
            state.found.add(child.key());
        }
        if (recursive) {
            state.queue.add(child);
        }
    }

    /**
     * What hangs under the same parent as an element.
     *
     * @param item            the element
     * @param includeItem     whether the element itself is in the list
     * @param defaultSiblings whether to go by the parent the element was made under and everything that names it a
     *                        parent, or by the parent it follows right now and what else follows it; what follows
     *                        nothing is taken to follow the world
     */
    @RigUnit(
            id = "hierarchy.get_siblings",
            name = "Get Siblings",
            category = CATEGORY,
            keywords = "brothers,sisters,beside",
            pure = true)
    public static void getSiblings(
            RigElementKey item,
            boolean includeItem,
            @RigUnit.Pin(value = "true") boolean defaultSiblings,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray siblings,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, !defaultSiblings, item, null, options(includeItem, defaultSiblings, false))) {
            RigElement element = h.find(item);
            if (element == null) {
                if (item.isValid()) {
                    context.report(RigContext.Severity.WARNING, "Get Siblings: the rig has no " + item);
                }
            } else if (element instanceof RigTransformElement of) {
                RigTransformElement parent = parentOf(h, of, defaultSiblings);
                if (parent != null || !defaultSiblings) {
                    listChildren(h, parent, false, !defaultSiblings, RigElementFilter.ALL, state);
                }
                int own = state.found.indexOf(item);
                if (includeItem && own < 0) {
                    state.found.add(item);
                } else if (!includeItem && own >= 0) {
                    state.found.removeAt(own);
                }
            } else if (includeItem) {
                state.found.add(item);
            }
        }
        siblings.set(state.found);
    }

    /**
     * The elements from one down to another that hangs under it, the upper one first: the bones of a limb, to hand
     * to a solver. Empty when the second does not hang under the first. A socket at either end stands for the
     * element it is on.
     *
     * @param first        the upper end
     * @param last         the lower end
     * @param includeFirst whether the upper end is in the list
     * @param includeLast  whether the lower end is in the list
     * @param reverse      whether to give the list the other way round, the lower end first
     */
    @RigUnit(id = "hierarchy.get_chain", name = "Get Chain", category = CATEGORY, keywords = "limb,bones", pure = true)
    public static void getChain(
            RigElementKey first,
            RigElementKey last,
            @RigUnit.Pin(value = "true") boolean includeFirst,
            @RigUnit.Pin(value = "true") boolean includeLast,
            boolean reverse,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State Listed state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.stale(h, false, first, last, options(includeFirst, includeLast, reverse))) {
            RigElement top = onWhat(h.find(first));
            RigElement bottom = onWhat(h.find(last));
            boolean chained = false;
            // gathered from the bottom up, turned round after
            for (RigElement up = bottom; up instanceof RigTransformElement transform; up = transform.firstParent()) {
                if ((up != bottom || includeLast) && (up != top || includeFirst)) {
                    state.found.add(up.key());
                }
                if (up == top) {
                    chained = true;
                    break;
                }
            }
            if (!chained) {
                state.found.clear();
                if (first.isValid() && last.isValid()) {
                    String why = top == null
                            ? first + " is not in the rig"
                            : bottom == null ? last + " is not in the rig" : last + " does not hang under " + first;
                    context.report(RigContext.Severity.WARNING, "Get Chain: " + why);
                }
            } else if (!reverse) {
                state.found.reverse();
            }
        }
        items.set(state.found);
    }

    @Nullable
    private static RigElement onWhat(@Nullable RigElement element) {
        return element instanceof RigSocketElement socket ? socket.firstParent() : element;
    }

    /** What {@link #getParentIndices} remembers: the answer it last gave, and the elements it gave it for. */
    public static final class ParentIndices {
        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;
        private int weights = -1;
        final RigArray items = new RigArray(RigElementKey.TYPE);
        final RigArray found = new RigArray(RigType.INT);
        /** For each element of the rig, where it is in the list, or {@code -1}. */
        int[] place = new int[0];
    }

    /**
     * For each element of a list, where in the list the element it hangs under is: its parent if that is in the
     * list, else the nearest thing above it that is. {@code -1} for an element with nothing above it in the list,
     * for a curve, and for one the rig has not got. What a solver that works on a list of bones wants to know.
     *
     * @param items the elements
     */
    @RigUnit(
            id = "hierarchy.get_parent_indices",
            name = "Get Parent Indices",
            category = ITEMS,
            keywords = "index,above",
            pure = true)
    public static void getParentIndices(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Out @RigUnit.Pin(elements = int.class) RigArray parentIndices,
            @RigUnit.State ParentIndices state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.hierarchy != h
                || state.topology != h.topologyVersion()
                || state.weights != h.parentWeightVersion()
                || !state.items.sameAs(items)) {
            state.hierarchy = h;
            state.topology = h.topologyVersion();
            state.weights = h.parentWeightVersion();
            state.items.set(items);
            int count = items.size();
            if (state.place.length < h.size()) {
                state.place = new int[h.size()];
            }
            Arrays.fill(state.place, 0, h.size(), -1);
            // the first of two of the same is the one found, as a search from the front finds it
            for (int i = count - 1; i >= 0; i--) {
                RigElement element = h.find(items.get(i));
                if (element != null) {
                    state.place[element.index()] = i;
                }
            }
            state.found.resize(count);
            for (int i = 0; i < count; i++) {
                int found = -1;
                if (h.find(items.get(i)) instanceof RigTransformElement element) {
                    for (RigTransformElement up = h.activeParent(element);
                            up != null && found < 0;
                            up = up.firstParent()) {
                        found = state.place[up.index()];
                    }
                }
                state.found.setInt(i, found);
            }
        }
        parentIndices.set(state.found);
    }

    // -------------------------------------------------------------------------------------------- of a key

    /** A key, to be typed once and wired to every pin that is to have it. */
    @RigUnit(id = "item.item", name = "Item", category = ITEMS, keywords = "key,constant", pure = true)
    public static RigElementKey item(RigElementKey item) {
        return item;
    }

    /** What {@link #make} and {@link #replace} remember: the key they last made, and what from. */
    public static final class Made {
        @Nullable
        Object from;

        @Nullable
        String first;

        @Nullable
        String second;

        RigElementKey key = RigElementKey.NONE;
    }

    /**
     * The key of an element of a type and a name: for a name that is worked out, a bone's name with an ending
     * added.
     */
    @RigUnit(
            id = "item.make",
            name = "Make Item",
            category = ITEMS,
            keywords = "key,type,name",
            pure = true,
            result = "item")
    public static RigElementKey make(RigElementType type, String name, @RigUnit.State Made state) {
        if (state.from != type || !name.equals(state.first)) {
            state.from = type;
            state.first = name;
            state.key = new RigElementKey(type, name);
        }
        return state.key;
    }

    /** What an element of that key is: a bone, a null, a control. */
    @RigUnit(id = "item.type", name = "Item Type", category = ITEMS, pure = true, result = "type")
    public static RigElementType type(RigElementKey item) {
        return item.type();
    }

    /** The name in a key. */
    @RigUnit(id = "item.to_name", name = "To Name", category = ITEMS, keywords = "cast,convert,string", pure = true)
    public static String toName(RigElementKey value) {
        return value.name();
    }

    /** Whether two keys are of the same type of element, whatever their names. */
    @RigUnit(id = "item.type_equals", name = "Item Type Equals", category = ITEMS, pure = true)
    public static boolean typeEquals(RigElementKey a, RigElementKey b) {
        return a.type() == b.type();
    }

    /** Whether two keys are of different types of element. */
    @RigUnit(id = "item.type_not_equals", name = "Item Type Not Equals", category = ITEMS, pure = true)
    public static boolean typeNotEquals(RigElementKey a, RigElementKey b) {
        return a.type() != b.type();
    }

    /**
     * A key with part of its name changed: the left arm's bone for the right arm's. A small letter is not its
     * capital.
     *
     * @param item        the key
     * @param old         the part of the name to change, wherever it comes; nothing changes nothing
     * @param replacement what to put for it
     */
    @RigUnit(
            id = "item.replace",
            name = "Item Replace",
            category = ITEMS,
            keywords = "rename,mirror,substitute",
            pure = true)
    public static RigElementKey replace(
            RigElementKey item, String old, @RigUnit.Pin(name = "new") String replacement, @RigUnit.State Made state) {
        if (old.isEmpty() || !item.name().contains(old)) {
            return item;
        }
        if (!item.equals(state.from) || !old.equals(state.first) || !replacement.equals(state.second)) {
            state.from = item;
            state.first = old;
            state.second = replacement;
            state.key = new RigElementKey(item.type(), item.name().replace(old, replacement));
        }
        return state.key;
    }

    /** What {@link #replaceItems} remembers: the list it last made, and what from. */
    public static final class Replaced {
        final Listed listed = new Listed();
        final RigArray items = new RigArray(RigElementKey.TYPE);
    }

    /**
     * A list of keys with part of each name changed: the left arm's bones for the right arm's.
     *
     * @param items              the keys
     * @param old                the part of each name to change
     * @param replacement        what to put for it
     * @param removeInvalidItems whether a key the rig has no element of is left out, or stays in the list as a key
     *                           that names nothing so that the rest keep their places
     * @param allowDuplicates    whether a key may be in the list more than once
     */
    @RigUnit(
            id = "hierarchy.replace_items",
            name = "Replace Items",
            category = ITEMS,
            keywords = "rename,mirror,substitute",
            pure = true)
    public static void replaceItems(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            String old,
            @RigUnit.Pin(name = "new") String replacement,
            boolean removeInvalidItems,
            boolean allowDuplicates,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray result,
            @RigUnit.State Replaced state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        Listed listed = state.listed;
        boolean stale = listed.stale(h, false, old, replacement, options(removeInvalidItems, allowDuplicates, false));
        if (stale || !state.items.sameAs(items)) {
            state.items.set(items);
            listed.found.clear();
            for (int i = 0, n = items.size(); i < n; i++) {
                RigElementKey key = items.get(i);
                if (!old.isEmpty() && key.name().contains(old)) {
                    key = new RigElementKey(key.type(), key.name().replace(old, replacement));
                }
                if (h.contains(key)) {
                    if (allowDuplicates || listed.found.indexOf(key) < 0) {
                        listed.found.add(key);
                    }
                } else if (!removeInvalidItems) {
                    listed.found.add(RigElementKey.NONE);
                }
            }
        }
        result.set(listed.found);
    }
}
