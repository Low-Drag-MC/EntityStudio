package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What is selected in the curve asset editor</b> — Unreal's {@code FCurveEditorSelection} ({@code CurveEditorSelection.cpp})
 * for one curve: per key, which of its parts — the key itself, its arriving handle, its leaving handle — are selected, the keys
 * in the order first selected. A key is its own handle, so a key moved in time stays selected.
 *
 * <p>Unreal leaves an empty entry behind when the last part of a curve's selection is taken away ({@code Remove}), which then
 * counts as "something selected"; here nothing selected is nothing selected.
 */
public final class CurveEditorSelection {

    /** Unreal's {@code ECurvePointType}. */
    public static final int KEY = 1;
    public static final int ARRIVE = 2;
    public static final int LEAVE = 4;
    public static final int TANGENTS = ARRIVE | LEAVE;

    /** One part of one key — Unreal's {@code FCurvePointHandle}: {@link #KEY}, {@link #ARRIVE} or {@link #LEAVE}. */
    public record Handle(RichCurveKey key, int type) {
    }

    private final List<RichCurveKey> keys = new ArrayList<>();
    private final List<Integer> flags = new ArrayList<>();

    private int indexOf(RichCurveKey key) {
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i) == key) {
                return i;
            }
        }
        return -1;
    }

    public boolean isEmpty() {
        return keys.isEmpty();
    }

    /** Unreal's {@code Count}: how many keys have a part selected. */
    public int count() {
        return keys.size();
    }

    /** The keys with a part selected, in the order first selected. */
    public List<RichCurveKey> keys() {
        return List.copyOf(keys);
    }

    /** Which parts of {@code key} are selected ({@link #KEY}, {@link #ARRIVE}, {@link #LEAVE}), 0 for none. */
    public int flagsOf(RichCurveKey key) {
        int index = indexOf(key);
        return index < 0 ? 0 : flags.get(index);
    }

    /** Whether any of {@code parts} of {@code key} is selected. */
    public boolean isSelected(RichCurveKey key, int parts) {
        return (flagsOf(key) & parts) != 0;
    }

    /** Whether any key has one of {@code parts} selected. */
    public boolean any(int parts) {
        for (int flag : flags) {
            if ((flag & parts) != 0) {
                return true;
            }
        }
        return false;
    }

    /** Unreal's {@code Add}: the parts or-ed in. */
    public void add(RichCurveKey key, int parts) {
        int index = indexOf(key);
        if (index < 0) {
            keys.add(key);
            flags.add(parts);
        } else {
            flags.set(index, flags.get(index) | parts);
        }
    }

    /** Unreal's {@code Remove}: the parts taken away; a key with none left goes. */
    public void remove(RichCurveKey key, int parts) {
        int index = indexOf(key);
        if (index < 0) {
            return;
        }
        int left = flags.get(index) & ~parts;
        if (left == 0) {
            keys.remove(index);
            flags.remove(index);
        } else {
            flags.set(index, left);
        }
    }

    /**
     * Unreal's {@code Toggle} ({@code CurveEditorSelection.cpp:331-353}): a key selected in any part has the parts taken
     * away — never added, so Ctrl on a selected key's handle selects nothing more — and a key not selected gets them.
     */
    public void toggle(RichCurveKey key, int parts) {
        if (indexOf(key) >= 0) {
            remove(key, parts);
        } else {
            add(key, parts);
        }
    }

    public void clear() {
        keys.clear();
        flags.clear();
    }

    /** Takes the given parts off every key — what a Shift marquee does before it adds. */
    public void removeEverywhere(int parts) {
        for (RichCurveKey key : List.copyOf(keys)) {
            remove(key, parts);
        }
    }

    /** Unreal's {@code FSelectionCleanser}: keys no longer in the curve dropped. */
    public void retainKeysOf(RichCurve curve) {
        for (int i = keys.size() - 1; i >= 0; i--) {
            if (!curve.contains(keys.get(i))) {
                keys.remove(i);
                flags.remove(i);
            }
        }
    }
}
