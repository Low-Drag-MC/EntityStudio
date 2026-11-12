package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;

/** Written by hand for {@link TaskProblemsTest}: a well-formed task, offered once right and twice wrong. */
public final class TaskProblemsTest_Quiet_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Quiet.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.delegate("onQuiet", Void.class).doc("Quiet.").binder((self, listener) -> ((TaskProblemsTest.Quiet) self)
                .onQuiet.add(listener));
        sink.function("waitQuietly")
                .isStatic()
                .doc("Waits quietly.")
                .returns(TaskProblemsTest.Quiet.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Quiet()));
        sink.function("peekQuietly")
                .isStatic()
                .pure()
                .doc("Starts a task from a pure node.")
                .returns(TaskProblemsTest.Quiet.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Quiet()));
        sink.function("waitWithNumber")
                .isStatic()
                .doc("Hides a number nothing hands over.")
                .param("number", int.class)
                .paramHidden()
                .returns(TaskProblemsTest.Quiet.class)
                .invoker((self, call) -> call.returnValue(new TaskProblemsTest.Quiet()));
    }
}
