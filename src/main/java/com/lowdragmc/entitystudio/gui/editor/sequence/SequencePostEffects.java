package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A post effect's row has one channel per number of its effect from the moment the effect is picked, so what an effect
 * can do (a bloom's threshold, a vignette's darkness) is read off its row, not looked up and typed in. A channel with
 * no key changes nothing and is not saved, so the channels are made again on open and after every restore.
 *
 * <p>Always in the effect's own order, keyed or not: the timeline knows a row's state (curves open, keys picked) by its
 * position, and a number that moved up the list for having been keyed would be handed another's.
 */
final class SequencePostEffects {

    private SequencePostEffects() {}

    /**
     * Orders {@code track}'s channels: its weight, then one per number of its effect in the effect's order (kept, or
     * new and empty), then any keyed for a number the effect has not got.
     *
     * @param drop removes that last group instead (the numbers of the effect picked before). Not on open: a number
     *             keyed for an effect this client cannot find is its author's and stays to be seen
     * @return whether the channels changed
     */
    static boolean sync(Row track, boolean drop) {
        return track.type == SequenceRowTypes.POST_EFFECT
                && order(
                        track, FxPickers.postEffectNumbers(track.text("effect")).keySet(), drop);
    }

    /** {@link #sync} with the effect's numbers given, in the effect's order. */
    static boolean order(Row track, Collection<String> numbers, boolean drop) {
        List<Row> ordered = new ArrayList<>();
        for (Row child : track.children) {
            if (child.type != SequenceRowTypes.PARAMETER) {
                ordered.add(child);
            }
        }
        for (String name : numbers) {
            Row channel = named(track, name);
            if (channel == null) {
                channel = SequenceRowTypes.parameter(name);
                channel.document = track.document;
            }
            ordered.add(channel);
        }
        if (!drop) {
            for (Row child : track.children) {
                if (child.type == SequenceRowTypes.PARAMETER && !numbers.contains(child.label)) {
                    ordered.add(child);
                }
            }
        }
        if (ordered.equals(track.children)) {
            return false;
        }
        track.children.clear();
        track.children.addAll(ordered);
        return true;
    }

    /** On open and after every restore; drops nothing. */
    static void syncAll(SequenceDocument document) {
        for (Row row : document.allRows()) {
            sync(row, false);
        }
    }

    @Nullable
    private static Row named(Row track, String name) {
        for (Row channel : track.children) {
            if (channel.type == SequenceRowTypes.PARAMETER && channel.label.equals(name)) {
                return channel;
            }
        }
        return null;
    }

    /**
     * The effect's own value for the number while unkeyed, which a first key starts from. Null for a channel that is
     * not a post effect's number, or a number the effect has not got.
     */
    @Nullable
    static Float ownValue(SequenceDocument document, Row channel) {
        if (channel.type != SequenceRowTypes.PARAMETER) {
            return null;
        }
        Row track = document.trackOf(channel);
        return track == null
                ? null
                : FxPickers.postEffectNumbers(track.text("effect")).get(channel.label);
    }
}
