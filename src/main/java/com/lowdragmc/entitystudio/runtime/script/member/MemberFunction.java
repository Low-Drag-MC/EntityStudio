package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptInvoker;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A {@code @ScriptCallable} method — what one {@code Call Function} node calls.
 *
 * @param result null for a method that returns nothing
 */
public record MemberFunction(Class<?> owner, String name, String category, List<String> keywords,
                             List<String> formerNames, String doc,
                             boolean isStatic, boolean pure, boolean each, boolean threadSafe, ScriptSide side,
                             List<MemberParam> params, @Nullable MemberResult result,
                             ScriptInvoker invoker) implements Member {

    /** One parameter, in order. */
    public record MemberParam(String name, Class<?> type, String generic, String doc, String label, PinType pin,
                              String defaultValue, boolean advanced, boolean defaultToSelf) {
    }

    /** What it returns. */
    public record MemberResult(Class<?> type, String generic, String doc, String label, PinType pin) {
    }
}
