package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an input asset comes from: the built-ins first, then this client's library.</b>
 *
 * <p>One place, because there are two askers — {@code ESInputRuntime}, which binds the keys, and
 * {@code EsInputNodes}, which types a value pin from the action's declared shape. They have to agree
 * about what {@code es:jump} is, and a built-in that resolved for one and not the other would be a
 * graph whose pins are the wrong type for the values flowing through them.
 *
 * <p><b>Built-ins win, and cannot be shadowed.</b> An authored asset that happened to be named
 * {@code es:move} would otherwise replace the one every shipped script names, on that project only.
 * The {@code es:} namespace is ours; anything an author writes is named by its path in their
 * library and cannot collide.
 *
 * <p>⚠️ <b>The client's library, specifically.</b> Input is evaluated on the machine with the
 * keyboard and nowhere else, so there is no server-side question to answer here — a dedicated server
 * loads a prefab naming a script it will never run, and the request it receives was already decided.
 * Built-ins still resolve there, because they are code rather than files.
 */
public final class InputAssets {

    private InputAssets() {
    }

    /** An input action, or null when neither side of the lookup has it. */
    @Nullable
    public static InputActionDef action(String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        InputActionDef builtin = BuiltinInputs.action(ref);
        return builtin != null ? builtin : PrefabAssets.client().inputAction(ref);
    }

    /** An input context. See {@link #action}. */
    @Nullable
    public static InputContextDef context(String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        InputContextDef builtin = BuiltinInputs.context(ref);
        return builtin != null ? builtin : PrefabAssets.client().inputContext(ref);
    }

    /**
     * Every action reference an author may pick from — the built-ins plus this project's own.
     *
     * <p>What the "which action" menu on a binding offers. Built-ins first, because they are the
     * ones a reader recognises.
     */
    public static List<String> actionIds() {
        List<String> ids = new java.util.ArrayList<>(BuiltinInputs.actionIds());
        ids.addAll(PrefabAssets.client().inputActionIds());
        return List.copyOf(ids);
    }

    /**
     * Whether a reference names a built-in.
     *
     * <p>⚠️ <b>Nothing in the runtime asks</b>, and that is the design rather than an oversight: a
     * built-in answers the same object for ever, so the edit check that watches for a changed asset
     * skips it for free without needing to know what it is. It is here because "is this one of ours"
     * is a question an editor and a diagnostic will both want, and answering it two different ways
     * is how they come to disagree.
     */
    public static boolean isBuiltin(String ref) {
        return BuiltinInputs.action(ref) != null || BuiltinInputs.context(ref) != null;
    }
}
