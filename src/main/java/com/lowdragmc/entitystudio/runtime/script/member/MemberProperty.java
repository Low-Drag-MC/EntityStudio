package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptGetter;
import com.lowdragmc.entitystudio.core.script.ScriptSetter;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A {@code @ScriptProperty} field — what the {@code Get} and {@code Set} nodes read and write.
 *
 * @param setter null for a read-only property
 * @param directWrite the setter writes the field itself rather than calling a setter method — after it,
 *                    a component's state is marked dirty, which a setter method is responsible for itself
 * @param argument the Set node's Value pin, as the setter's one argument — made once, so a write binds it
 *                 rather than building it
 * @param threadSafe its Get can run off the game thread — {@code ScriptProperty.threadSafe}
 */
public record MemberProperty(
        Class<?> owner,
        String name,
        String displayName,
        String category,
        List<String> keywords,
        List<String> formerNames,
        String doc,
        Class<?> type,
        String generic,
        PinType pin,
        ScriptGetter getter,
        @Nullable ScriptSetter setter,
        boolean directWrite,
        List<MemberParam> argument,
        boolean threadSafe)
        implements Member {

    public boolean readOnly() {
        return setter == null;
    }
}
