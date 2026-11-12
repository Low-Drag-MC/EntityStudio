package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * <b>The State Tree editor's view settings</b> — Unreal's {@code UStateTreeEditorUserSettings}
 * ({@code StateTreeEditorUserSettings.h:8-86}): which lines a state's row shows, which Details categories count their items,
 * and the rows' heights; kept in the editor's preferences, one set for every State Tree editor. Unreal's flag combos never
 * save theirs (a bug: doc 52 §3.9); here every change is kept. Plus Unreal's {@code statetree.displayitemids} console variable
 * (Display Nodes IDs), which is not kept, as Unreal's is not.
 */
public final class StateTreeEditorSettings {

    /** Unreal's {@code EStateTreeEditorUserSettingsNodeType} bits ({@code StateTreeEditorUserSettings.h:8-20}). */
    public static final int CONDITION = 1;

    public static final int TASK = 2;
    public static final int TRANSITION = 4;
    public static final int FLAG = 8;
    public static final int PARAMETER = 16;
    public static final int UTILITY = 32;
    public static final int EVALUATOR = 64;
    static final int ALL = 127;

    /** The bits Display Node offers: Unreal's Parameter, Utility and Evaluator change nothing there and are not listed. */
    static final int[] NODE_BITS = {CONDITION, TASK, TRANSITION, FLAG};
    /** The bits Display Count offers: Unreal's Flag counts nothing and is not listed. */
    static final int[] COUNT_BITS = {CONDITION, TASK, TRANSITION, PARAMETER, UTILITY, EVALUATOR};

    public static final String DISPLAY_NODE = "state_tree.display_node";
    public static final String DISPLAY_COUNT = "state_tree.display_count";
    public static final String STATE_HEIGHT = "state_tree.state_height";
    public static final String NODE_HEIGHT = "state_tree.node_height";
    /** The default heights (Unreal's are 32 and 16 of its pixels). */
    public static final float DEFAULT_STATE_HEIGHT = 12f;

    public static final float DEFAULT_NODE_HEIGHT = 9f;
    /** Unreal's {@code ClampMin}. */
    static final float MIN_HEIGHT = 8f;

    private static boolean displayIds;
    private static int version;

    private StateTreeEditorSettings() {}

    /** Bumped on every change: the States rows are made again when it moves. */
    static int version() {
        return version;
    }

    public static int displayNode() {
        return (int) EditorPrefs.number(DISPLAY_NODE, ALL);
    }

    public static boolean showsNode(int bit) {
        return (displayNode() & bit) != 0;
    }

    /** One bit switched — Unreal's flag combo toggles one per click. */
    static void toggleDisplayNode(int bit) {
        EditorPrefs.setNumber(DISPLAY_NODE, displayNode() ^ bit);
        version++;
    }

    public static int displayCount() {
        return (int) EditorPrefs.number(DISPLAY_COUNT, ALL);
    }

    public static boolean counts(int bit) {
        return (displayCount() & bit) != 0;
    }

    static void toggleDisplayCount(int bit) {
        EditorPrefs.setNumber(DISPLAY_COUNT, displayCount() ^ bit);
        version++;
    }

    public static float stateHeight() {
        return Math.max(MIN_HEIGHT, EditorPrefs.number(STATE_HEIGHT, DEFAULT_STATE_HEIGHT));
    }

    static void setStateHeight(float height) {
        EditorPrefs.setNumber(STATE_HEIGHT, Math.max(MIN_HEIGHT, height));
        version++;
    }

    public static float nodeHeight() {
        return Math.max(MIN_HEIGHT, EditorPrefs.number(NODE_HEIGHT, DEFAULT_NODE_HEIGHT));
    }

    static void setNodeHeight(float height) {
        EditorPrefs.setNumber(NODE_HEIGHT, Math.max(MIN_HEIGHT, height));
        version++;
    }

    /** Unreal's {@code statetree.displayitemids}: ids beside the states and nodes, and as rows in Details. */
    public static boolean displayIds() {
        return displayIds;
    }

    public static void setDisplayIds(boolean on) {
        displayIds = on;
        version++;
    }

    /** A flag's name as the combo lists it — Unreal's enum entries have no display name, so their identifiers. */
    static Component flagName(int bit) {
        return Component.translatable(
                switch (bit) {
                    case CONDITION -> "es.state_tree.editor.view.flag.condition";
                    case TASK -> "es.state_tree.editor.view.flag.task";
                    case TRANSITION -> "es.state_tree.editor.view.flag.transition";
                    case FLAG -> "es.state_tree.editor.view.flag.flag";
                    case PARAMETER -> "es.state_tree.editor.view.flag.parameter";
                    case UTILITY -> "es.state_tree.editor.view.flag.utility";
                    default -> "es.state_tree.editor.view.flag.evaluator";
                });
    }

    /**
     * What a flag combo's button says — Unreal's {@code SEnumComboBox} in bit-flag mode ({@code SEnumCombo.cpp:24-237}): the
     * flags that are on, in the enum's order, joined by {@code " | "}; past three, three and {@code ...}; none,
     * "(No Flags Set)".
     */
    static Component flagsText(int[] bits, int value) {
        List<Component> on = new ArrayList<>();
        for (int bit : bits) {
            if ((value & bit) != 0) {
                on.add(flagName(bit));
            }
        }
        if (on.isEmpty()) {
            return Component.translatable("es.state_tree.editor.view.no_flags");
        }
        MutableComponent text = Component.empty();
        for (int i = 0; i < Math.min(3, on.size()); i++) {
            if (i > 0) {
                text.append(" | ");
            }
            text.append(on.get(i));
        }
        if (on.size() > 3) {
            text.append(" | ...");
        }
        return text;
    }

    /** The button's tooltip: every flag that is on, joined by {@code " | "}. */
    static Component flagsTooltip(int[] bits, int value) {
        MutableComponent text = Component.empty();
        boolean first = true;
        for (int bit : bits) {
            if ((value & bit) != 0) {
                if (!first) {
                    text.append(" | ");
                }
                text.append(flagName(bit));
                first = false;
            }
        }
        return text;
    }
}
