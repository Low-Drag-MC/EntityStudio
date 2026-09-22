package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.kilagraph.graph.type.KGGraphModel;

/**
 * Connection rules for the Event Graph.
 *
 * <p><b>Extends {@link KGGraphModel}, not {@code CustomGraphModelImpl}.</b> KilaGraph's model is
 * where Int↔Float, {@code UNKNOWN}↔anything and anything→String are relaxed, and its nodes are
 * written expecting those. Subclassing the plain model instead would make KilaGraph's own nodes
 * <i>stricter</i> inside EntityStudio than in KilaGraph's editor — the same node refusing a wire
 * here that it accepts there, with nothing to explain why.
 *
 * <p>The wide-to-wide rule EntityStudio used to add here moved into {@code KGGraphModel} along
 * with the vector types themselves, so this class now exists only to close the blackboard.
 */
public class EsEventGraphModel extends KGGraphModel {

    public EsEventGraphModel(Graph graph) {
        super(graph);
    }

    /**
     * Every type a pin may carry, <b>plus a reference into each asset library</b>.
     *
     * <p>⚠️ This used to answer {@code List.of()} — and this override, not the {@code Graph}-level
     * one, is what the blackboard actually asks ({@code Blackboard:439}) — on the reasoning that the
     * ABP's own table was the single declaration site. The blackboard <i>is</i> that table now
     * (design doc 39 §6), so emptying it would close the only one there is.
     *
     * <p><b>The asset kinds are what make a blueprint reusable</b>: a {@code Clip} variable is
     * "which animation does this play", and swapping it on the component swaps the animation without
     * touching the graph. Their value is the library path — a plain {@code String}, so it lands in
     * the reference lane — and the handle carries that library's picker, so the row an author edits
     * comes for free ({@code EsAssetTypeHandles}). Asked per call rather than listed once: an
     * add-on's kind gets a handle the first time anything wants one.
     *
     * <p>The same arrangement {@code EsScriptGraph} has for a script's exposed variables.
     */
    @Override
    public java.util.List<com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle>
            getVariableSupportTypes() {
        var types = new java.util.ArrayList<com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle>();
        for (var type : super.getVariableSupportTypes()) {
            if (declarable(type)) {
                types.add(type);
            }
        }
        for (var asset : com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.all()) {
            if (!types.contains(asset)) {
                types.add(asset);
            }
        }
        return types;
    }

    /**
     * Whether a type is something an author may declare a blackboard variable of.
     *
     * <p>⚠️⚠️⚠️ <b>The list this filters is the whole graph toolkit's, and most of it is plumbing.</b>
     * Opening the variable type up to "everything the Event Graph carries" was right for a mod's own
     * types and for asset kinds — and it also put {@code EXECUTION_FLOW}, {@code NODE_REF},
     * {@code UNKNOWN}, {@code ModularUI}, {@code Stylesheet}, {@code RPCEmitter} and a dozen other
     * UI and wiring types in a picker an animator reads. Measured: 56 offered, 24 of which no
     * Details row could be built for. A type nobody can give a value to is not a variable; offering
     * it is offering a dead end that looks like a feature.
     *
     * <p>⚠️ What is deliberately KEPT is the runtime-only reference — {@code MovementView},
     * {@code Entity}, {@code Level}. Those have no authored value either, and that is correct: they
     * are filled by whoever decides what the graph is about, which is the whole point of a reference
     * variable. The rule is "can this name a thing", not "can this be typed in".
     */
    private static boolean declarable(
            com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle type) {
        if (type == null || !type.isValid()) {
            return false;
        }
        var toolkit = com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.class;
        // the graph's own wiring, not data: an execution wire, a reference to another node, and the
        // placeholder a broken type resolves to
        if (type == com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.EXECUTION_FLOW
                || type == com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.UNKNOWN) {
            return false;
        }
        String id = type.getIdentification();
        if ("NODE_REF".equals(id) || "MAP".equals(id) || "UNKNOWN".equals(id)
                || "EXECUTION_FLOW".equals(id)) {
            return false;
        }
        java.lang.reflect.Type resolved = type.resolve();
        String name = resolved == null ? id : resolved.getTypeName();
        // ⚠️ By package, because the set is open — LDLib2's UI and sync layers keep growing, and a
        // list of class names here would go stale silently, which is the failure this whole filter
        // exists to stop.
        return !name.startsWith("com.lowdragmc.lowdraglib2.gui.")
                && !Object.class.getName().equals(name);
    }

    /**
     * The Event Graph's own declaration, which carries the <b>replicate</b> tick (doc 39 §7).
     *
     * <p>Honoured on the way back in as well as on the way out — that took a LDLib2 fix
     * ({@code 2.2.41.1}), without which the flag would have survived exactly until the first
     * reload.
     */
    @Override
    public Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel>
            getVariableDeclarationModelType() {
        return EsVariableDeclarationModel.class;
    }

    // ⚠️ canCreateVariableNode is NOT overridden any more. It used to answer false, because
    // LDLib2's VariableNodeModel reads KilaGraph's VariableStore while an ABP variable lives in the
    // AnimGraphInstance's float block — so such a node missed our values, fell back to the
    // declaration's default and read that same number for ever. Both sides read the same numbers
    // now (EventGraphVariables seeds and harvests around each run, doc 39 V5), so dragging a
    // variable out of the blackboard spawns a node that works, the same as dragging one out of the
    // ABP outliner always did.

    // canAssignTo is inherited unchanged. The wide-to-wide rule EntityStudio used to add here now
    // lives in KGGraphModel, because the vector types and the nodes that read them interchangeably
    // do too. Keeping a copy would also have kept its bug: the ES version asked
    // EsTypeHandles.varTypeOf, whose table is only populated as a side effect of typing a pin for a
    // variable of that width — so a blueprint with no Vector3 variable refused VEC4 -> VEC3 until
    // some unrelated graph in the same session happened to declare one.
}
