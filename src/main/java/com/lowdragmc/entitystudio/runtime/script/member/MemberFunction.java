package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptInvoker;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A {@code @ScriptCallable} method — what one {@code Call Function} node calls.
 *
 * @param result     null for a method that returns nothing
 * @param threadSafe callable off the game thread — {@code ScriptCallable.threadSafe}
 */
public record MemberFunction(Class<?> owner, String name, String category, List<String> keywords,
                             List<String> formerNames, String doc,
                             boolean isStatic, boolean pure, boolean each, ScriptSide side,
                             List<MemberParam> params, @Nullable MemberResult result,
                             ScriptInvoker invoker, boolean threadSafe) implements Member {

    /**
     * One parameter, in order.
     *
     * @param generic its type as written when that says more than the class — {@code List<Entity>} — for the
     *                description, since a list pin's own type does not say what is in it; else empty
     */
    public record MemberParam(String name, Class<?> type, String generic, String doc, String label, PinType pin,
                              String defaultValue, boolean defaultToSelf) {

        /**
         * A {@code ScriptContext} parameter: the run itself, handed over and never drawn — Unreal's
         * {@code WorldContext} pin, hidden and filled with self ({@code K2Node_CallFunction.cpp:1247-1250},
         * {@code :2452-2484}). A pull with no run behind it gets {@code ScriptContext.STANDALONE}.
         */
        public boolean runContext() {
            return type == ScriptContext.class;
        }
    }

    /** What it returns; {@code generic} as a parameter's. */
    public record MemberResult(Class<?> type, String generic, String doc, String label, PinType pin) {
    }
}
