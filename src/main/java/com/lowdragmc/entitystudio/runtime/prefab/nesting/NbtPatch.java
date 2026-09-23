package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * <b>The difference between two saved values</b>, as a list of changes that turns one into the other
 * — which is what a nested prefab's override <i>is</i> (doc 42 §5).
 *
 * <h2>The granularity is the whole point</h2>
 *
 * <p>An override has to be as narrow as the edit, because everything it does not cover keeps
 * following the source prefab. So:
 *
 * <ul>
 *   <li><b>A compound is compared key by key, all the way down.</b> Changing one setting of a
 *       mover's settings block overrides that setting; the others go on tracking the source. The maps
 *       a component keeps under {@code _additional} — movement modes by id, variables by name — are
 *       compounds, so they are keyed for free, the way Unreal saves a {@code TMap}.</li>
 *   <li><b>A list is compared by position</b>, the way Unity's {@code Array.data[i]} is: one changed
 *       material slot is one change. A shorter list is recorded as a {@link #SIZE} change that
 *       truncates; a longer one as the extra elements appended in order. ⚠️ Unity's own manual warns
 *       what this costs, and it costs the same here: if the source list is restructured, a positional
 *       override lands on whatever is at that position now.</li>
 *   <li><b>Anything else is replaced whole</b> — a number, a string, a packed array.</li>
 * </ul>
 *
 * <h2>What cannot be applied is kept, not dropped</h2>
 *
 * <p>{@link #apply} reports every change it could not make — its path no longer exists in the
 * source, an index is past the end, an element is of another type — so the caller can keep it as an
 * unused override instead of losing it (doc 42 §5.4). Unity keeps those too, and says why: the
 * source may come back.
 */
public final class NbtPatch {

    /** The segment of a list's path that names its length rather than one of its elements. */
    public static final String SIZE = "size";

    private NbtPatch() {
    }

    /**
     * One change: set the value at {@code path}, or remove the compound key it ends at.
     *
     * <p>A path is read against the structure it walks, which is what keeps it unambiguous with no
     * escaping: in a compound a segment is a key (any string — a key may well contain {@code /} or
     * {@code :}), in a list it is a decimal index or {@link #SIZE}.
     */
    public record Change(List<String> path, @Nullable Tag value, boolean remove) {

        public Change {
            path = List.copyOf(path);
        }

        public static Change set(List<String> path, Tag value) {
            return new Change(path, value, false);
        }

        public static Change remove(List<String> path) {
            return new Change(path, null, true);
        }

        public CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            ListTag segments = new ListTag();
            for (String segment : path) {
                segments.add(StringTag.valueOf(segment));
            }
            tag.put("path", segments);
            if (remove) {
                tag.putBoolean("remove", true);
            } else if (value != null) {
                tag.put("value", value.copy());
            }
            return tag;
        }

        /** Null for a tag that is not a change at all — a damaged file, read as "no change". */
        @Nullable
        public static Change read(CompoundTag tag) {
            ListTag segments = tag.getList("path", Tag.TAG_STRING);
            if (segments.isEmpty()) {
                return null;
            }
            List<String> path = new ArrayList<>(segments.size());
            for (int i = 0; i < segments.size(); i++) {
                path.add(segments.getString(i));
            }
            if (tag.getBoolean("remove")) {
                return remove(path);
            }
            Tag value = tag.get("value");
            return value == null ? null : set(path, value.copy());
        }

        /** The path as a person reads it, for a log line or an Overrides list. */
        public String describePath() {
            return String.join("/", path);
        }
    }

    /** What {@link #apply} made, and what it could not make. */
    public record Result(CompoundTag tag, List<Change> unused) {
    }

    // ---- diff ----

    /** The changes that turn {@code from} into {@code to}. Empty when they are equal. */
    public static List<Change> diff(CompoundTag from, CompoundTag to) {
        List<Change> out = new ArrayList<>();
        diffCompound(new ArrayList<>(), from, to, out);
        return out;
    }

    private static void diffCompound(List<String> path, CompoundTag from, CompoundTag to, List<Change> out) {
        // sorted, so the same two values always produce the same list — an override written twice
        // must not look like two different overrides
        for (String key : new TreeSet<>(to.getAllKeys())) {
            Tag target = to.get(key);
            Tag source = from.get(key);
            List<String> at = append(path, key);
            if (source == null) {
                out.add(Change.set(at, target.copy()));
            } else if (!source.equals(target)) {
                diffValue(at, source, target, out);
            }
        }
        for (String key : new TreeSet<>(from.getAllKeys())) {
            if (!to.contains(key)) {
                out.add(Change.remove(append(path, key)));
            }
        }
    }

    private static void diffValue(List<String> path, Tag source, Tag target, List<Change> out) {
        if (source instanceof CompoundTag a && target instanceof CompoundTag b) {
            diffCompound(path, a, b, out);
        } else if (source instanceof ListTag a && target instanceof ListTag b && sameElementType(a, b)) {
            diffList(path, a, b, out);
        } else {
            out.add(Change.set(path, target.copy()));
        }
    }

    private static void diffList(List<String> path, ListTag from, ListTag to, List<Change> out) {
        if (to.size() < from.size()) {
            out.add(Change.set(append(path, SIZE), IntTag.valueOf(to.size())));
        }
        int shared = Math.min(from.size(), to.size());
        for (int i = 0; i < shared; i++) {
            if (!from.get(i).equals(to.get(i))) {
                diffValue(append(path, Integer.toString(i)), from.get(i), to.get(i), out);
            }
        }
        for (int i = from.size(); i < to.size(); i++) {
            out.add(Change.set(append(path, Integer.toString(i)), to.get(i).copy()));
        }
    }

    /** An empty list has no element type yet, so it agrees with anything. */
    private static boolean sameElementType(ListTag a, ListTag b) {
        return a.isEmpty() || b.isEmpty() || a.getElementType() == b.getElementType();
    }

    private static List<String> append(List<String> path, String segment) {
        List<String> longer = new ArrayList<>(path.size() + 1);
        longer.addAll(path);
        longer.add(segment);
        return longer;
    }

    // ---- apply ----

    /**
     * {@code onto} with {@code changes} made, in order. {@code onto} itself is not modified — it is
     * usually a template's data.
     */
    public static Result apply(CompoundTag onto, List<Change> changes) {
        CompoundTag result = onto.copy();
        List<Change> unused = new ArrayList<>();
        for (Change change : changes) {
            if (!applyOne(result, change)) {
                unused.add(change);
            }
        }
        return new Result(result, unused);
    }

    private static boolean applyOne(CompoundTag root, Change change) {
        List<String> path = change.path();
        if (path.isEmpty()) {
            return false;
        }
        Tag at = root;
        for (int i = 0; i < path.size() - 1; i++) {
            at = child(at, path.get(i));
            if (at == null) {
                return false;   // the source no longer has what this change was made inside
            }
        }
        String last = path.getLast();
        if (at instanceof CompoundTag compound) {
            if (change.remove()) {
                if (!compound.contains(last)) {
                    return false;
                }
                compound.remove(last);
                return true;
            }
            compound.put(last, change.value().copy());
            return true;
        }
        if (at instanceof ListTag list && !change.remove()) {
            return applyToList(list, last, change.value());
        }
        return false;
    }

    private static boolean applyToList(ListTag list, String segment, Tag value) {
        if (SIZE.equals(segment)) {
            if (!(value instanceof NumericTag number)) {
                return false;
            }
            int size = Math.max(0, number.getAsInt());
            // only ever shortens: a longer list is written as the elements appended after it
            while (list.size() > size) {
                list.remove(list.size() - 1);
            }
            return true;
        }
        int index = index(segment);
        if (index < 0 || index > list.size()) {
            return false;   // past the end by more than one: the source list is shorter than it was
        }
        Tag copy = value.copy();
        return index == list.size() ? list.addTag(index, copy) : list.setTag(index, copy);
    }

    @Nullable
    private static Tag child(Tag parent, String segment) {
        if (parent instanceof CompoundTag compound) {
            return compound.get(segment);
        }
        if (parent instanceof ListTag list) {
            int index = index(segment);
            return index >= 0 && index < list.size() ? list.get(index) : null;
        }
        return null;
    }

    private static int index(String segment) {
        if (segment.isEmpty() || segment.length() > 9) {
            return -1;
        }
        for (int i = 0; i < segment.length(); i++) {
            if (!Character.isDigit(segment.charAt(i))) {
                return -1;
            }
        }
        return Integer.parseInt(segment);
    }
}
