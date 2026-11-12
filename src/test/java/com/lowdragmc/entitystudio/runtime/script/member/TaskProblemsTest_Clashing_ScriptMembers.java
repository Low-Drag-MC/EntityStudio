package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;

/** Written by hand for {@link TaskProblemsTest}: a delegate named like a property of what it hands over. */
public final class TaskProblemsTest_Clashing_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Clashing.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.delegate("stackCount", EffectRemovalInfo.class)
                .doc("Clashes.")
                .binder((self, listener) -> ((TaskProblemsTest.Clashing) self).stackCount.add(listener));
        sink.function("waitClashing")
                .isStatic()
                .doc("Waits for a clash.")
                .returns(TaskProblemsTest.Clashing.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Clashing()));
    }
}
