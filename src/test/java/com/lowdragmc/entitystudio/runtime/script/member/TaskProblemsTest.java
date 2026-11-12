package com.lowdragmc.entitystudio.runtime.script.member;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import org.junit.jupiter.api.Test;

/**
 * <b>A task no node can place is said, not placed</b> (doc 33 §26.10) — what the build cannot refuse, because it spans
 * classes or turns on the target rules: {@link ScriptMembers#problemOf}.
 *
 * <p>⚠️ The fixtures' tables are written by hand, beside them, and carry no annotation: a table the build wrote is
 * listed in every menu of a running game, and these are wrong on purpose.
 */
class TaskProblemsTest {

    /** A task with nothing to wait on. */
    public static final class Silent implements ScriptTask {
        @Override
        public void cancel() {}
    }

    /** A task whose delegate hands over a removal… */
    public static class Loud implements ScriptTask {
        public final MulticastDelegate<EffectRemovalInfo> onA = new MulticastDelegate<>();

        @Override
        public void cancel() {}
    }

    /** …and whose subclass's hands over something else. */
    public static final class Louder extends Loud {
        public final MulticastDelegate<GameplayTagRequirements> onB = new MulticastDelegate<>();
    }

    /** A delegate named like a property of what it hands over. */
    public static final class Clashing implements ScriptTask {
        public final MulticastDelegate<EffectRemovalInfo> stackCount = new MulticastDelegate<>();

        @Override
        public void cancel() {}
    }

    /** Results split into their properties' pins, once right and twice wrong. */
    public static final class Splitting {}

    /** A well-formed task, and two ways of offering it wrong. */
    public static final class Quiet implements ScriptTask {
        public final MulticastDelegate<Void> onQuiet = new MulticastDelegate<>();

        @Override
        public void cancel() {}
    }

    private static MemberFunction function(Class<?> owner, String name) {
        MemberFunction function = ScriptMembers.of(owner).function(name);
        assertNotNull(function, owner.getSimpleName() + " has " + name + " — its hand-written table was read");
        return function;
    }

    private static void refused(Class<?> owner, String name, String because) {
        String problem = ScriptMembers.problemOf(function(owner, name));
        assertNotNull(problem, name + " is refused");
        assertTrue(problem.contains(because), name + ": " + problem);
        assertTrue(
                ScriptMembers.rejected().stream().anyMatch(line -> line.endsWith("#" + name + ": " + problem)),
                "and listed with the rest: " + ScriptMembers.rejected());
    }

    @Test
    void aWellFormedTaskIsPlaceable() {
        MemberFunction wait = function(Quiet.class, "waitQuietly");
        assertTrue(ScriptMembers.isTask(wait));
        assertNull(ScriptMembers.problemOf(wait));
    }

    @Test
    void aTaskWithNoDelegateIsRefused() {
        refused(Silent.class, "waitSilently", "no @ScriptDelegate");
    }

    @Test
    void aSubclassHandingOverSomethingElseIsRefused() {
        // the class's own delegates first, then the ones it inherits
        refused(Louder.class, "waitLouder", "hand over GameplayTagRequirements and EffectRemovalInfo");
    }

    @Test
    void aDelegateNamedLikeWhatItHandsOverIsRefused() {
        refused(Clashing.class, "waitClashing", "would be called 'stackCount'");
    }

    @Test
    void aPureTaskIsRefused() {
        refused(Quiet.class, "peekQuietly", "a pure function cannot");
    }

    @Test
    void aHiddenParameterNoRunHandsOverIsRefused() {
        refused(Quiet.class, "waitWithNumber", "which no run hands over");
    }

    @Test
    void aSplitResultThatIsNoStructIsRefused() {
        refused(Splitting.class, "splitANumber", "is no @ScriptStruct to have any");
    }

    @Test
    void aSplitPropertyNamedLikeAnInputIsRefused() {
        refused(
                Splitting.class,
                "splitOverAnInput",
                "a property called 'stackCount', which is one of its node's inputs");
        assertNull(ScriptMembers.problemOf(function(Splitting.class, "splitFine")), "named apart, the same is fine");
    }
}
