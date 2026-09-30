package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptDelegateBinder;

/**
 * A {@code @ScriptDelegate} field — one output of the node that calls a function returning its class, fired each time
 * the delegate is broadcast. Unreal's {@code BlueprintAssignable} property of an async proxy, as
 * {@code UK2Node_BaseAsyncTask} finds it.
 *
 * @param payload what one firing hands over — a {@code @ScriptStruct}, or {@code Void} for nothing
 * @param binder  how a listener is added to it
 */
public record MemberDelegate(Class<?> owner, String name, String doc, Class<?> payload, ScriptDelegateBinder binder) {

    /** Whether a firing hands anything over. */
    public boolean handsOver() {
        return payload != Void.class;
    }
}
