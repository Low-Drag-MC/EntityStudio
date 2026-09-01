package com.lowdragmc.entitystudio.gui.editor.animgraph;

import java.util.ArrayList;
import java.util.List;

/**
 * The <b>inline branch filter</b> a Layered Blend Per Bone node carries when it is not using a
 * shared mask — Unreal's {@code FInputBlendPose}, written on the node rather than on the skeleton.
 *
 * <h2>The encoding, and why it is one string</h2>
 *
 * <p>Layers are separated by {@code ';'}, entries within a layer by {@code ','}, and each entry is
 * {@code bone:depth}. The number of {@code ';'}-separated segments <b>is</b> the node's layer
 * count — see {@code LayeredBlendPerBoneEditorNode#layerCount}, which is the only thing that reads
 * it that way and {@code setLayers} the only thing that writes it:
 *
 * <pre>arm_l:0, arm_r:0; head:0</pre>
 *
 * <p>{@code depth 0} includes the bone and its subtree; {@code -1} excludes it again — Unreal's
 * {@code BlendDepth}, and the two values an author ever writes. It is <b>one option</b> rather than
 * one per layer for the reason the mask list is: a node's option set is fixed when the node is
 * defined and its layer count is not.
 *
 * <p>⚠️ <b>This class is the only thing that knows that encoding.</b> The front-end parsed it inline
 * and the details pane offered a bare text field to type it into by hand, so an author's only way to
 * write a filter was to know the grammar — and the validator, which has to read the same bones to
 * check them against a rig, would have been a second parser to drift from the first.
 */
public final class BranchFilters {

    private BranchFilters() {
    }

    /** {@code BlendDepth 0} — this bone and its whole subtree, at full weight straight away. */
    public static final int INCLUDE = 0;
    /** {@code BlendDepth -1} — take this bone and its subtree back out again. */
    public static final int EXCLUDE = -1;

    /**
     * One bone in one layer's filter.
     *
     * <p>{@code depth} is Unreal's {@code BlendDepth} and is a <b>falloff length</b>, not a flag:
     * {@code 3} ramps the weight in over three joints (the named bone 1/3, its child 2/3, its
     * grandchild 1). {@code 0} means the whole subtree at once and {@code -1} takes it back out —
     * the two values an author writes most, which is why they have names here. See
     * {@link com.lowdragmc.entitystudio.core.skeleton.BranchFilterWeights} for the arithmetic.
     */
    public record Entry(String bone, int depth) {
        public boolean isExclude() {
            return depth < 0;
        }
    }

    /** The entries of one layer, in the order they were written (later ones win). */
    public static List<Entry> parse(String layerSegment) {
        List<Entry> entries = new ArrayList<>();
        for (String raw : layerSegment.split(",")) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colon = trimmed.lastIndexOf(':');
            String bone = colon < 0 ? trimmed : trimmed.substring(0, colon).trim();
            int depth = INCLUDE;
            if (colon >= 0) {
                try {
                    depth = Integer.parseInt(trimmed.substring(colon + 1).trim());
                } catch (NumberFormatException ignored) {
                    // a depth nobody can read is a depth of 0, which is what an author meant by
                    // writing the bone at all
                }
            }
            // ⚠️ An entry with no bone name is KEPT. It is the row an author has just added and not
            // filled in yet, and the rows are re-read from this string on the next frame — so
            // dropping it here made the {@code +} button do nothing at all: the row appeared and was
            // swept away again before anyone could type in it. Everything downstream goes through
            // {@link #named} instead, which is where an unfilled row stops counting.
            entries.add(new Entry(bone, depth));
        }
        return entries;
    }

    /**
     * The entries that actually name a bone — what the compiler and the rig check read.
     *
     * <p>The one place an unfilled row stops existing. Filtering at the two boundaries rather than
     * on the way in is what lets a row survive long enough to be typed into, without a blank name
     * ever reaching a weight table or being reported as a bone the rig is missing.
     */
    public static List<Entry> named(List<Entry> entries) {
        List<Entry> out = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            if (!entry.bone().isEmpty()) {
                out.add(entry);
            }
        }
        return out;
    }

    /** One layer's slice of the packed string, or {@code ""} when the node has fewer. */
    public static String segmentAt(String filters, int layer) {
        String[] segments = filters.split(";", -1);
        return layer < segments.length ? segments[layer] : "";
    }

    /** The entries of one layer, straight from the packed string. */
    public static List<Entry> entriesAt(String filters, int layer) {
        return parse(segmentAt(filters, layer));
    }

    /** One layer's entries, packed back into the segment form. */
    public static String write(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        for (Entry entry : entries) {
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append(entry.bone()).append(':').append(entry.depth());
        }
        return out.toString();
    }

}
