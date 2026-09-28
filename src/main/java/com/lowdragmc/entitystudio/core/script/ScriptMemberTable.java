package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>One class's script members, as the build wrote them down</b> — the generated half of doc 47, and what
 * Unreal's UHT writes into a {@code .gen.cpp}: every {@link ScriptCallable} and {@link ScriptProperty} of
 * the class, each with a call that reaches it directly. Nothing about a member is looked up by reflection
 * when a script runs.
 *
 * <p>Generated, never written by hand, by the {@code script-processor} project, as a class next to its
 * owner named {@link #nameFor}. The runtime finds one table by that name when it meets the class, and all
 * of them — for the node menu — by the {@link Of} marker in every mod's scan data.
 */
public interface ScriptMemberTable {

    /** What the generated class is called: the owner's binary name, {@code $} as {@code _}, then {@code _ScriptMembers}. */
    String SUFFIX = "_ScriptMembers";

    /** The class these are the members of. */
    Class<?> owner();

    /** {@link ScriptClass#category}; empty when the class names none. */
    default String category() {
        return "";
    }

    /** {@link ScriptClass#formerNames}. */
    default String[] formerNames() {
        return new String[0];
    }

    /** Whether the class is a {@link ScriptStruct}: its properties are read through one Break node. */
    default boolean struct() {
        return false;
    }

    /** The class's javadoc, as text — written for a {@link ScriptStruct}, whose Break node it describes. */
    default String doc() {
        return "";
    }

    /** Hands every member to {@code sink}, in declaration order. */
    void declare(ScriptMemberSink sink);

    /**
     * The name of the table generated for {@code owner}'s binary name. ⚠️ The processor writes the same rule down
     * again ({@code ScriptMemberProcessor}'s {@code SUFFIX} and {@code tableName}) — it runs before this class can be
     * loaded — so the two change together.
     */
    static String nameFor(String ownerBinaryName) {
        return ownerBinaryName.replace('$', '_') + SUFFIX;
    }

    /** On every generated table: which class it is for. The runtime lists the tables by it. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Of {
        Class<?> value();
    }
}
