package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * An array value as a list of rows sees it, and back: what sits between an array a pin or a variable holds and the
 * list the editor draws a row for each element of.
 *
 * <p>The list is read every tick, and a row is made again for any element that is not the same object as the one it
 * was made for. So while the array is still what the list makes, the list is handed out again as it is, its objects
 * and all; only an array that changed some other way (an undo, the other place the same value is shown) is read into
 * a list anew. Each element read is a copy, so a row changing one changes nothing of the array it came from.
 *
 * <p>Going back, every change is written as a whole new array ({@link #write}). The list's own copy is not enough: an
 * element added to it and not written back is gone the next tick, when the list is read from the array again.
 */
public final class RigArrayItems {

    private final RigType<?> element;
    private List<Object> items = new ArrayList<>();

    /** The array {@link #items} was last read from or written as, kept apart from anything else's. */
    @Nullable
    private RigArray seen;

    public RigArrayItems(RigType<?> element) {
        this.element = element;
    }

    public RigType<?> elementType() {
        return element;
    }

    /**
     * The array's elements as a list: the same list, of the same objects, as last time while the array is still what
     * they make.
     *
     * @param now the array a pin or a variable holds now; anything else is taken for an empty one
     */
    public List<Object> items(@Nullable Object now) {
        RigArray array = now instanceof RigArray given && given.elementType() == element ? given : null;
        int size = array == null ? 0 : array.size();
        if (seen != null && (array == null ? seen.isEmpty() : seen.sameAs(array))) {
            return items;
        }
        List<Object> read = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            read.add(copyOf(element(array, i)));
        }
        items = read;
        seen = copyOfArray(array);
        return items;
    }

    /**
     * A new array of the elements as they are listed, holding copies of them: what is written back, whole, on every
     * change. The list is kept as it was handed in, so that the rows made for its objects stay.
     */
    public RigArray write(List<?> listed) {
        items = new ArrayList<>(listed);
        RigArray fresh = new RigArray(element);
        for (Object each : listed) {
            fresh.add(each == null ? newElement() : each);
        }
        seen = copyOfArray(fresh);
        return fresh;
    }

    /** What an element added to the list starts as: the element type's nothing. */
    public Object newElement() {
        return element.defaultValue();
    }

    /** An element of an array as an object: a number boxed, a flag, an enum's constant, or the array's own object. */
    @SuppressWarnings("rawtypes")
    public static Object element(RigArray array, int at) {
        RigType type = array.elementType();
        return switch (type.lane()) {
            case FLOAT -> array.getFloat(at);
            case INT -> {
                int raw = array.getInt(at);
                if (type == RigType.BOOL) {
                    yield raw != 0;
                }
                yield type.isEnum() ? type.constants()[raw] : raw;
            }
            case OBJECT -> array.get(at);
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object copyOf(Object value) {
        if (element.lane() != RigType.Lane.OBJECT || element.isImmutable()) {
            return value;
        }
        Object copy = element.create();
        ((RigType) element).copy(copy, value);
        return copy;
    }

    private RigArray copyOfArray(@Nullable RigArray array) {
        RigArray copy = new RigArray(element);
        if (array != null) {
            copy.set(array);
        }
        return copy;
    }
}
