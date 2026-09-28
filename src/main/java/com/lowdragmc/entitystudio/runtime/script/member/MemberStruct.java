package com.lowdragmc.entitystudio.runtime.script.member;

import java.util.List;

/**
 * A {@code @ScriptStruct} — what one {@code Break} node takes apart: every property of the class, an output each,
 * read off the value wired in. Unreal's {@code K2Node_BreakStruct}, which shows a struct's
 * {@code BlueprintVisible} properties ({@code K2Node_BreakStruct.cpp:180}). Its Make, when it has one, is an ordinary
 * static function of the class ({@code make<Name>}).
 *
 * @param pin    the struct's own pin, the Break node's input
 * @param fields its properties, in declaration order
 */
public record MemberStruct(Class<?> owner, String category, String doc, PinType pin, List<MemberProperty> fields)
        implements Member {

    /** What a Break node names: the struct, as a member of itself. */
    public static final String BREAK = "break";

    @Override
    public String name() {
        return BREAK;
    }

    @Override
    public List<String> keywords() {
        return List.of();
    }

    @Override
    public List<String> formerNames() {
        return List.of();
    }

    /** The function that makes one, or null for a struct a script cannot make. */
    @org.jetbrains.annotations.Nullable
    public MemberFunction make() {
        return ScriptMembers.of(owner).function("make" + owner.getSimpleName());
    }
}
