package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptInvoker;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.LatentInfo;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A {@code @ScriptCallable} method — what one {@code Call Function} node calls.
 *
 * @param result     null for a method that returns nothing
 * @param threadSafe callable off the game thread — {@code ScriptCallable.threadSafe}
 */
public record MemberFunction(
        Class<?> owner,
        String name,
        String displayName,
        String category,
        List<String> keywords,
        List<String> formerNames,
        String doc,
        boolean isStatic,
        boolean pure,
        boolean each,
        ScriptSide side,
        List<MemberParam> params,
        @Nullable MemberResult result,
        ScriptInvoker invoker,
        boolean threadSafe)
        implements Member {

    /**
     * One parameter, in order.
     *
     * @param generic      its type as written when that says more than the class — {@code List<Entity>} — for the
     *                     description, since a list pin's own type does not say what is in it; else empty
     * @param typeArgument its type's one type argument when it is not a collection — what a
     *                     {@code PrefabClass<T>} may be ({@link PinExpansion}); else null
     */
    public record MemberParam(
            String name,
            Class<?> type,
            String generic,
            String doc,
            String label,
            PinType pin,
            String defaultValue,
            boolean defaultToSelf,
            boolean hidden,
            @Nullable Class<?> typeArgument) {

        /**
         * A parameter the run hands over and no pin is drawn for: a {@code ScriptContext} — the run itself, Unreal's
         * {@code WorldContext} pin, hidden and filled with self ({@code K2Node_CallFunction.cpp:1247-1250},
         * {@code :2452-2484}); a pull with no run behind it gets {@code ScriptContext.STANDALONE} — a
         * {@code LatentInfo}, the node the call is made from, Unreal's {@code FLatentActionInfo}; or one marked
         * {@code @ScriptPin(hidden = true)}, Unreal's {@code HidePin} + {@code DefaultToSelf}, which its type's target
         * rule gives from the run ({@link MemberTargets}): the ability activation a graph runs as.
         */
        public boolean runContext() {
            return hidden || type == ScriptContext.class || type == LatentInfo.class;
        }
    }

    /**
     * What it returns; {@code generic} as a parameter's.
     *
     * @param split a struct drawn as its properties' pins rather than one {@code Return Value} — {@code ScriptPin.split}
     */
    public record MemberResult(Class<?> type, String generic, String doc, String label, PinType pin, boolean split) {}

    /**
     * Whether it is latent — it takes a {@link LatentInfo}, Unreal's {@code meta=(Latent, LatentInfo)}: its node goes on
     * by {@code Completed} when the action it started finishes, not when the call returns.
     */
    public boolean latent() {
        for (MemberParam param : params) {
            if (param.type() == LatentInfo.class) {
                return true;
            }
        }
        return false;
    }

    /** The parameter named {@code name}, or null. */
    @Nullable
    public MemberParam param(String name) {
        for (MemberParam param : params) {
            if (param.name().equals(name)) {
                return param;
            }
        }
        return null;
    }
}
