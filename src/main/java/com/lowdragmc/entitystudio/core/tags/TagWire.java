package com.lowdragmc.entitystudio.core.tags;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;

/**
 * How a tag crosses the wire: by index into {@link GameplayTags#netTable()} when it is in it, by name when it is not
 * — and always by name going to disk ({@link ESStateOut#onDisk}), where the next load numbers its own table.
 *
 * <p>One varint: {@code 0} says "a name follows", {@code n + 1} says "table entry {@code n}" — Unreal's
 * {@code FGameplayTagNetIndex} ({@code GameplayTagContainer.h:33}). The by-name path lets a tag the server never
 * declared travel instead of failing.
 */
public final class TagWire {

    private TagWire() {
    }

    public static void write(ESStateOut out, @Nullable GameplayTag tag) {
        if (tag == null || tag.isNone()) {
            out.varInt(0);
            out.utf("");
            return;
        }
        // An index is never stale: GameplayTags.assign clears the previous table's before numbering
        // the next. ⚠️ Going to disk, the next load may number it differently, so a save names it.
        int index = out.onDisk() ? -1 : tag.netIndex();
        if (index >= 0) {
            out.varInt(index + 1);
        } else {
            out.varInt(0);
            out.utf(tag.name());
        }
    }

    public static GameplayTag read(ESStateIn in) {
        int code = in.varInt();
        if (code == 0) {
            return GameplayTag.of(in.utf());
        }
        GameplayTag tag = GameplayTags.byNetIndex(code - 1);
        if (tag == null) {
            throw new IllegalStateException("tag index " + (code - 1) + " is outside this side's table of "
                    + GameplayTags.netTable().size() + " — the two ends hold different tables");
        }
        return tag;
    }

    /** A container as a count and its explicit tags. */
    public static void write(ESStateOut out, GameplayTagContainer container) {
        out.varInt(container.size());
        if (container.isEmpty()) {
            return;   // most moves and modifiers carry none, and this runs on every publish of them
        }
        for (GameplayTag tag : container.explicit()) {
            write(out, tag);
        }
    }

    /** See {@link #write(ESStateOut, GameplayTagContainer)}; fills {@code into} after clearing it. */
    public static void read(ESStateIn in, GameplayTagContainer into) {
        into.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            into.add(read(in));
        }
    }
}
