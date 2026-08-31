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
 * {@code bone:depth}:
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
            if (!bone.isEmpty()) {
                entries.add(new Entry(bone, depth));
            }
        }
        return entries;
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

    /**
     * The packed string with one layer replaced.
     *
     * <p>⚠️ Padded to {@code layers} segments. Writing layer 2 of a three-layer node into a string
     * that only has one segment would otherwise land it on layer 0 — the same trap the mask list
     * documents, and the reason neither is edited by hand.
     */
    public static String withLayer(String filters, int layer, List<Entry> entries, int layers) {
        String[] segments = filters.split(";", -1);
        List<String> out = new ArrayList<>(Math.max(layers, segments.length));
        for (int i = 0; i < Math.max(layers, segments.length); i++) {
            out.add(i < segments.length ? segments[i] : "");
        }
        if (layer >= 0 && layer < out.size()) {
            out.set(layer, write(entries));
        }
        return String.join(";", out);
    }
}
