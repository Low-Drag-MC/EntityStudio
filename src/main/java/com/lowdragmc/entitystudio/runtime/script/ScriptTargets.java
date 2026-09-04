package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves a node's {@code target} pin the way Unreal resolves a {@code Target} pin.
 *
 * <ul>
 *   <li><b>Not wired</b>: the script's owner — the object the script component sits on. Unreal's
 *       {@code self} default; a script that only ever acts on its own character never wires it.</li>
 *   <li><b>Wired, and what arrives is null</b>: <b>null</b>. The caller does nothing and says so
 *       once. Not the owner: a reference to a weapon that has not been set must not quietly turn
 *       "play the weapon's montage" into "play mine" (design doc 14 §7.4.3 — the same rule the
 *       animation blueprint's reference variables follow).</li>
 * </ul>
 *
 * Wired-or-not is read off the node model, which is what the graph is; the value alone cannot
 * tell the two apart.
 */
public final class ScriptTargets {

    /** The pin's id on every node that has one. */
    public static final String PORT = "target";

    private ScriptTargets() {
    }

    @Nullable
    public static ESObject of(ExecContext ctx, @Nullable ScriptContext context, String node) {
        return resolve(ctx.getNode(), ctx.getInput(PORT, ESObject.class, null), context, node);
    }

    @Nullable
    public static ESObject of(EvalContext ctx, @Nullable ScriptContext context, String node) {
        return resolve(ctx.getNode(), ctx.getInput(PORT, ESObject.class, null), context, node);
    }

    @Nullable
    private static ESObject resolve(@Nullable NodeModel node, @Nullable ESObject arrived,
                                    @Nullable ScriptContext context, String what) {
        if (node == null) {
            // no model to read the wiring off — the one case that is neither "unwired" nor
            // "wired to nothing". Dropping is the failure the design allows; the owner is not
            ESRpc.warnOnce("target-no-model:" + what, "{} ran without a node model, so its target could not be read — the call was dropped", what);
            return null;
        }
        if (!wired(node, PORT)) {
            return context == null ? null : context.owner();
        }
        if (arrived == null) {
            // keyed on the owner too: two prefabs with the same unset reference each get told
            String owner = context == null || context.owner() == null ? "?" : context.owner().name();
            ESRpc.warnOnce("target-null:" + what + ":" + owner,
                    "{}'s target on '{}' is wired but nothing arrived on it — the call was dropped", what, owner);
        }
        return arrived;
    }

    /** Whether the node's target pin has a wire into it. A node without the pin counts as unwired. */
    public static boolean wired(@Nullable NodeModel node) {
        return wired(node, PORT);
    }

    /** Whether the named input pin of the node has a wire into it. */
    public static boolean wired(@Nullable NodeModel node, String pin) {
        if (node == null) {
            return false;
        }
        PortModel port = node.getInputsById().get(pin);
        return port != null && !port.getConnectedWires().isEmpty();
    }
}
