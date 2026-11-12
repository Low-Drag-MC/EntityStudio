package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;

/** Written by hand for {@link TaskProblemsTest}: a function returning a task with no delegate. */
public final class TaskProblemsTest_Silent_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Silent.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.function("waitSilently")
                .isStatic()
                .doc("Waits for nothing.")
                .returns(TaskProblemsTest.Silent.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Silent()));
    }
}
