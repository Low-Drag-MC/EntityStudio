package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.runtime.script.member.PinTypes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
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
public class EsEventGraphModel extends KGGraphModel
        implements com.lowdragmc.entitystudio.runtime.script.member.MemberGraphModel {

    public EsEventGraphModel(Graph graph) {
        super(graph);
    }

    /** An Animation Blueprint's: its members aim at what the blueprint animates. */
    @Override
    public Class<?> memberGraphType() {
        return EsEventGraph.class;
    }

    /**
     * Before the graph is written out, each member node writes down the pins its member gives it, so a node whose
     * member a later build does not have loads with its wires and values intact ({@code MemberNodes.mirror}) — as a
     * script's graph does.
     */
    @Override
    public net.minecraft.nbt.CompoundTag serializeNBT(net.minecraft.core.HolderLookup.Provider provider) {
        com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.mirror(this);
        return super.serializeNBT(provider);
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
        var types = new java.util.ArrayList<>(super.getVariableSupportTypes());
        for (var asset : com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.all()) {
            if (!types.contains(asset)) {
                types.add(asset);
            }
        }
        return types;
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

    // The wide-to-wide rule EntityStudio used to add here now lives in KGGraphModel, because the
    // vector types and the nodes that read them interchangeably do too. Keeping a copy would also
    // have kept its bug: the ES version asked EsTypeHandles.varTypeOf, whose table is only populated
    // as a side effect of typing a pin for a variable of that width — so a blueprint with no Vector3
    // variable refused VEC4 -> VEC3 until some unrelated graph in the same session happened to
    // declare one.

    /** KilaGraph's rules, and a colour wired with a vector or a number (doc 49) — {@link PinTypes#colorWire}. */
    @Override
    public boolean canAssignTo(PortModel destination, PortModel source) {
        return PinTypes.colorWire(destination.getDataTypeHandle(), source.getDataTypeHandle())
                || super.canAssignTo(destination, source);
    }
}
