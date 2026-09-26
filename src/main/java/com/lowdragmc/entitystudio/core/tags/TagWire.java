package com.lowdragmc.entitystudio.core.tags;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How a tag crosses the wire</b>: by index into {@link GameplayTags#netTable()} when it is in
 * it, by name when it is not — and always by name going to disk ({@link ESStateOut#onDisk}), where
 * the next load numbers its own table.
 *
 * <p>One varint either way: {@code 0} says "a name follows", {@code n + 1} says "table entry
 * {@code n}". A table of four thousand tags costs two bytes a tag, which is what Unreal's
 * {@code FGameplayTagNetIndex} costs and the reason it exists ({@code GameplayTagContainer.h:33});
 * the by-name path costs the name, and exists so that a tag the server never declared —
 * a client's own, in a test, in the editor — is not a crash but a longer packet.
 *
 * <p>Read and written through {@link ESStateOut}/{@link ESStateIn}, the one encoder every
 * replicated field already goes through, so a tag in a component's {@code custom} field costs
 * nothing new.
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
        // An index is never stale: the one place that assigns indices clears the previous table's
        // before numbering the next (GameplayTags.assign), so "has an index" is "is in the table".
        // ⚠️ But only for this session's wire: going to disk, the next load's table may number it
        // differently, so a save names it.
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
