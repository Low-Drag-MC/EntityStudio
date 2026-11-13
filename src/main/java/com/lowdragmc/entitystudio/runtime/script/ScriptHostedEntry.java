package com.lowdragmc.entitystudio.runtime.script;

/**
 * An entry node that only a {@code ScriptComponent} (or another component on the tree) can run.
 *
 * <p>A graph does not run itself: some host indexes the entries it understands ({@code On Begin Play},
 * {@code On Tick}, an input action, a montage callback, a notify, an rpc) and enters the graph at them. Every such
 * entry implements this, and every graph type whose host is not such a component keeps them out of its library
 * ({@link EsAbilityGraph#getLibrarySupportNodes()}).
 *
 * <p>Rejected: a hand-written list of classes to hide. This project has been bitten by that shape twice: the node
 * added afterwards is silently offered, and the failure it produces is an entry that looks connected and never fires.
 * Implementing an interface is done by the person adding the node, in the file they are already in.
 *
 * <p>Nothing reads this at runtime. It is a fact about who can run the node, read by the libraries of the graphs that
 * cannot host the entry.
 */
public interface ScriptHostedEntry {}
