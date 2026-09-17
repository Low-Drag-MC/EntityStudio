package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A node option holding a <b>list of rows</b>: the packed string on one side, parsed row objects on
 * the other, and a cache so the two only cross when the string actually changed.
 *
 * <p>Six nodes carry a list like this — the legs of Leg IK and of Foot Placement, the feet of Stride
 * Warping, the limits of Apply Limits, the control points of Spline IK, the bodies and limits of
 * Anim Dynamics — and five of them had a verbatim copy of the same thirty lines. The sixth copy was
 * written this round, which is what made this worth extracting: the copies had already started to
 * differ in their comments while agreeing in their code.
 *
 * <p><b>Why the cache is not an optimization.</b> A configurator row edits the object it was handed;
 * if every {@code get()} parsed afresh, the object the row is editing would be replaced underneath
 * it between frames and the edit would land on a copy nobody reads. So while the packed string is
 * unchanged, {@code get()} must return the <i>same</i> objects, not equal ones.
 */
public final class RowListOption<T> {

    /**
     * The rows of a list travel as ONE string option, separated by {@code ;} — which no bone name
     * and no number contains. A list option would read better and the toolkit has no type handle for
     * one: its options are the scalars a pin can carry. The row format is already a codec
     * ({@code AnimPhysSphericalLimit.write}), so this is the same text the compiler reads.
     */
    public static final String SEPARATOR = ";";

    private final AnimEditorNode node;
    private final String optionId;
    private final Function<String, T> parse;
    private final Function<T, String> write;

    private List<T> cache = List.of();
    private String cacheFor = null;

    public RowListOption(AnimEditorNode node, String optionId,
                         Function<String, T> parse, Function<T, String> write) {
        this.node = node;
        this.optionId = optionId;
        this.parse = parse;
        this.write = write;
    }

    /** ⚠️ The same objects while the option has not changed — see the class comment. */
    public List<T> get() {
        String packed = node.readStringOption(optionId, "");
        if (!packed.equals(cacheFor)) {
            cache = parse(packed, parse);
            cacheFor = packed;
        }
        return cache;
    }

    /**
     * Packs {@code rows} back into the option.
     *
     * <p>Writes without re-defining the node ({@code setOptions}, not {@code writeOptions}): none of
     * these lists changes the node's ports, and re-defining rebuilds the node element — which takes
     * the keyboard away from the field being typed in.
     */
    public void set(List<T> rows) {
        cache = new ArrayList<>(rows);
        cacheFor = pack(rows, write);
        if (node.getNodeModel() instanceof NodeModel model) {
            AnimEditorNode.setOptions(model, Map.of(optionId, cacheFor));
        }
    }

    /** Rows out of a packed string, blanks dropped — so a trailing separator is not a row. */
    public static <T> List<T> parse(String packed, Function<String, T> row) {
        List<T> rows = new ArrayList<>();
        for (String part : packed.split(SEPARATOR)) {
            if (!part.isBlank()) {
                rows.add(row.apply(part.trim()));
            }
        }
        return rows;
    }

    /** Rows into a packed string — the inverse of {@link #parse}. */
    public static <T> String pack(List<T> rows, Function<T, String> row) {
        StringBuilder packed = new StringBuilder();
        for (T item : rows) {
            if (!packed.isEmpty()) {
                packed.append(SEPARATOR);
            }
            packed.append(row.apply(item));
        }
        return packed.toString();
    }
}
