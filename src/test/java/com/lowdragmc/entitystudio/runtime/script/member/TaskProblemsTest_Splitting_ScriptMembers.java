package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;

/** Written by hand for {@link TaskProblemsTest}: results split the ways no node can draw. */
public final class TaskProblemsTest_Splitting_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Splitting.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.function("splitANumber")
                .isStatic()
                .doc("Hands over a number taken apart.")
                .returns(int.class)
                .returnSplit()
                .invoker((self, call) -> call.returnInt(1));
        sink.function("splitOverAnInput")
                .isStatic()
                .doc("Hands over a removal whose count is also an input.")
                .param("stackCount", int.class)
                .returns(EffectRemovalInfo.class)
                .returnSplit()
                .invoker((self, call) -> call.returnValue(null));
        sink.function("splitFine")
                .isStatic()
                .doc("Hands over a removal taken apart.")
                .param("howMany", int.class)
                .returns(EffectRemovalInfo.class)
                .returnSplit()
                .invoker((self, call) -> call.returnValue(null));
    }
}
