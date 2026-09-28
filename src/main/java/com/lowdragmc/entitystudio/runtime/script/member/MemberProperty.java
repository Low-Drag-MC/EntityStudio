package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptGetter;
import com.lowdragmc.entitystudio.core.script.ScriptSetter;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A {@code @ScriptProperty} field — what the {@code Get} and {@code Set} nodes read and write.
 *
 * @param setter null for a read-only property
 * @param directWrite the setter writes the field itself rather than calling a setter method — after it,
 *                    a component's state is marked dirty, which a setter method is responsible for itself
 */
public record MemberProperty(Class<?> owner, String name, String category, List<String> keywords,
                             List<String> formerNames, String doc,
                             Class<?> type, String generic, PinType pin, ScriptGetter getter,
                             @Nullable ScriptSetter setter, boolean directWrite) implements Member {

    public boolean readOnly() {
        return setter == null;
    }
}
