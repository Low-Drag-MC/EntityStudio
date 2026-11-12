package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;

/** Written by hand for {@link TaskProblemsTest}: a subclass's delegate handing over something else. */
public final class TaskProblemsTest_Louder_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Louder.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.delegate("onB", GameplayTagRequirements.class)
                .doc("B.")
                .binder((self, listener) -> ((TaskProblemsTest.Louder) self).onB.add(listener));
        sink.function("waitLouder")
                .isStatic()
                .doc("Waits for A or B.")
                .returns(TaskProblemsTest.Louder.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Louder()));
    }
}
