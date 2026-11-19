package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The channels of a post effect's row, kept as the effect itself says its numbers are: one channel a number, there
 * from the moment the effect is picked. So what an effect can be made to do is read off its row — a bloom's
 * threshold, a vignette's darkness — and not looked up somewhere else and typed in.
 *
 * <p>A channel with no key on it changes nothing: the effect's own value stands, and nothing of the channel is
 * saved.
 *
 * <p>In the effect's own order, always: a number is the same row down whether or not it is keyed. What the timeline
 * knows of a row — whether its curves are open, which of its keys are picked — it knows by where the row is, and a
 * number that moved up the list for having been keyed would be handed another's.
 */
final class SequencePostEffects {

    private SequencePostEffects() {}

    /**
     * Makes the channels of {@code track} its weight, then one for each number its effect has in the effect's order —
     * the ones it had kept, the rest new and empty — then any keyed for a number the effect has not got.
     *
     * @param drop takes those last away instead: the numbers of the effect it was before another was picked. Not for
     *             a sequence as it is opened — a number keyed for an effect this client cannot find is its author's,
     *             and stays to be seen
     * @return whether the channels are other than they were
     */
    static boolean sync(Row track, boolean drop) {
        return track.type == SequenceRowTypes.POST_EFFECT
                && order(
                        track, FxPickers.postEffectNumbers(track.text("effect")).keySet(), drop);
    }

    /**
     * {@link #sync}, for an effect whose numbers are called {@code numbers}, in the effect's order.
     *
     * @return whether the channels are other than they were
     */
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

    /** {@link #sync} for every post effect of {@code document}, nothing taken away: as a sequence is opened. */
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
     * The value the effect gives the number {@code channel} keys when nothing keys it: what its first key starts
     * from. Null for a channel that is not a post effect's number, or a number the effect has not got.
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
