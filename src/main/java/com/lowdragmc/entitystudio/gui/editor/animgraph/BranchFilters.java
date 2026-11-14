package com.lowdragmc.entitystudio.gui.editor.animgraph;

import java.util.ArrayList;
import java.util.List;

/**
 * The inline branch filter a Layered Blend Per Bone node carries when it is not using a shared mask — Unreal's
 * {@code FInputBlendPose}, written on the node rather than on the skeleton.
 *
 * <p>Layers are separated by {@code ';'}, entries within a layer by {@code ','}, and each entry is {@code bone:depth}.
 * The number of {@code ';'}-separated segments is the node's layer count:
 * {@code LayeredBlendPerBoneEditorNode#layerCount} is the only thing that reads it that way and {@code setLayers} the
 * only thing that writes it.
 *
 * <pre>arm_l:0, arm_r:0; head:0</pre>
 *
 * <p>Depth {@code 0} includes the bone and its subtree, {@code -1} excludes it again (Unreal's {@code BlendDepth}).
 * One option rather than one per layer, as with the mask list: a node's option set is fixed when it is defined and its
 * layer count is not.
 *
 * <p>This class is the only thing that knows the encoding: the front-end, the details pane and the rig check all read
 * it through here, so no second parser can drift from the first.
 */
public final class BranchFilters {

    private BranchFilters() {}

    /** {@code BlendDepth 0} — this bone and its whole subtree, at full weight straight away. */
    public static final int INCLUDE = 0;
    /** {@code BlendDepth -1} — take this bone and its subtree back out again. */
    public static final int EXCLUDE = -1;

    /**
     * One bone in one layer's filter. {@code depth} is Unreal's {@code BlendDepth}, a falloff length rather than a
     * flag: {@code 3} ramps the weight in over three joints (the named bone 1/3, its child 2/3, its grandchild 1).
     * {@code 0} (the whole subtree at once) and {@code -1} (take it back out) are the values written most, hence their
     * names here. See {@link com.lowdragmc.entitystudio.core.skeleton.BranchFilterWeights} for the arithmetic.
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
                    // an unreadable depth is 0, which is what writing the bone at all means
                }
            }
            // An entry with no bone name is kept: it is the row an author has just added, and the rows
            // are re-read from this string on the next frame, so dropping it here would sweep it away
            // before anyone could type in it (the + button would do nothing). Readers go through
            // named() instead.
            entries.add(new Entry(bone, depth));
        }
        return entries;
    }

    /**
     * The entries that actually name a bone — what the compiler and the rig check read. Filtering at those two
     * boundaries rather than on the way in lets a new row survive long enough to be typed into, without a blank name
     * reaching a weight table or being reported as a bone the rig is missing.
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
