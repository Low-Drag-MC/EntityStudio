package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;

/** Written by hand for {@link TaskProblemsTest}: a delegate handing over a removal. */
public final class TaskProblemsTest_Loud_ScriptMembers implements ScriptMemberTable {
    @Override
    public Class<?> owner() {
        return TaskProblemsTest.Loud.class;
    }

    @Override
    public void declare(ScriptMemberSink sink) {
        sink.delegate("onA", EffectRemovalInfo.class)
                .doc("A.")
                .binder((self, listener) -> ((TaskProblemsTest.Loud) self).onA.add(listener));
    }
}
