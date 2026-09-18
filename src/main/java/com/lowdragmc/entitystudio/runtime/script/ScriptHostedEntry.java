package com.lowdragmc.entitystudio.runtime.script;

/**
 * <b>An entry node that only a {@code ScriptComponent} (or another component on the tree) can
 * run.</b>
 *
 * <p>A graph does not run itself: some host indexes the entries it understands — {@code On Begin
 * Play}, {@code On Tick}, an input action, a montage callback, a notify, an rpc — and enters the
 * graph at them. Every such entry implements this, and every graph type whose host is <b>not</b>
 * such a component keeps them out of its library ({@link EsAbilityGraph#getLibrarySupportNodes()}).
 *
 * <p>⚠️ The alternative — a hand-written list of classes to hide — is the shape this project has
 * been bitten by twice ("列节点类型 = 列作者想到了什么"): the eleventh node added afterwards is
 * silently offered, and the failure it produces is an entry that looks connected and never fires.
 * Implementing an interface is done by the person adding the node, in the file they are already in.
 *
 * <p>⚠️ Nothing reads this at runtime. It is a fact about <i>who can run me</i>, and the two things
 * that consume it are a library filter and a guard test ({@code ScriptEntryHostingGameTest}).
 */
public interface ScriptHostedEntry {
}
