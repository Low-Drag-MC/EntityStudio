package com.lowdragmc.entitystudio.runtime.script.member;

import java.util.List;

/**
 * <b>One thing a script can reach on a Java class</b> — a function, a property, or a struct to take apart, as the
 * build wrote it down ({@code ScriptMemberTable}) with the pin types chosen for it. What the {@code Call Function},
 * {@code Get}, {@code Set} and {@code Break} nodes are built from, and what the node menu lists.
 */
public sealed interface Member permits MemberFunction, MemberProperty, MemberStruct {

    /** The class it is declared on — a target pin's type, and half of what a saved node names. */
    Class<?> owner();

    /** The name scripts know it by. */
    String name();

    /** Its title in English — the display name it was given, or its name split into words; translated under its key. */
    String displayName();

    /** The node menu's folder, a lang key; {@code a/b} is a folder in a folder. */
    String category();

    List<String> keywords();

    /** Names a saved graph may still use for it. */
    List<String> formerNames();

    /** Its javadoc, as text: paragraphs separated by a blank line. */
    String doc();

    /** What a node saves to find it again: the owner's binary name, {@code #}, the member's name. */
    default String ref() {
        return ScriptMembers.ref(owner(), name());
    }
}
