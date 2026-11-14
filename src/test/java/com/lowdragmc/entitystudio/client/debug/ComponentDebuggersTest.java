package com.lowdragmc.entitystudio.client.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.debug.DebugClassChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Which debuggers a component shows — {@link ComponentDebuggers} over {@link DebugClassChain}: every
 * debugger on the class chain, base class first, interfaces where they come in, several per class in the
 * order they were registered.
 *
 * <p>Each test registers on classes of its own: the registry is global and append-only, as it is in the
 * game.
 */
class ComponentDebuggersTest {

    interface Marked {}

    interface MarkedMore extends Marked {}

    static class Base extends ESComponent {
        @Override
        public String type() {
            return "estest_debug_base";
        }
    }

    static class Child extends Base implements MarkedMore {
        @Override
        public String type() {
            return "estest_debug_child";
        }
    }

    static class GrandChild extends Child {
        @Override
        public String type() {
            return "estest_debug_grandchild";
        }
    }

    static class OtherBase extends ESComponent {
        @Override
        public String type() {
            return "estest_debug_other";
        }
    }

    static class OtherChild extends OtherBase {
        @Override
        public String type() {
            return "estest_debug_other_child";
        }
    }

    static class Lonely extends ESComponent {
        @Override
        public String type() {
            return "estest_debug_lonely";
        }
    }

    /** A debugger that is only its name, so a chain reads back as a list of names. */
    record Named(String titleKey) implements ComponentDebugger<Object> {
        @Override
        public void describe(DebugContext<Object> context, List<DebugLine> into) {
            into.add(new DebugLine(titleKey, DebugLine.WHITE));
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void register(Class<?> target, String name) {
        ComponentDebuggers.register((Class) target, (ComponentDebugger) new Named(name));
    }

    private static List<String> titles(Class<?> type) {
        List<String> titles = new ArrayList<>();
        for (ComponentDebuggers.Entry entry : ComponentDebuggers.chain(type)) {
            titles.add(entry.debugger().titleKey());
        }
        return titles;
    }

    @Test
    void theChainIsBaseFirstWithInterfacesWhereTheyComeIn() {
        List<Class<?>> chain = DebugClassChain.of(GrandChild.class);
        int esComponent = chain.indexOf(ESComponent.class);
        int base = chain.indexOf(Base.class);
        int marked = chain.indexOf(Marked.class);
        int markedMore = chain.indexOf(MarkedMore.class);
        int child = chain.indexOf(Child.class);
        assertTrue(esComponent >= 0 && esComponent < base, "ESComponent before the class under it: " + chain);
        assertTrue(
                base < marked && marked < markedMore && markedMore < child,
                "the interfaces a level adds come in with that level, a parent interface first: " + chain);
        assertEquals(GrandChild.class, chain.getLast(), "and the class itself last: " + chain);
        assertEquals(chain.size(), chain.stream().distinct().count(), "nothing twice: " + chain);
        assertTrue(!chain.contains(Object.class), "and not Object");
    }

    /**
     * A subclass shows its parent's section too — the whole of the user's requirement "子类 component 也有自己的 debugger
     * ui，就可以显示自身和父亲的". Registered in a muddled order on purpose: the chain is the class's, not
     * the registration's.
     */
    @Test
    void aComponentShowsEveryDebuggerOnItsChainBaseFirst() {
        register(GrandChild.class, "grandchild");
        register(Child.class, "child");
        register(Marked.class, "marked");
        register(Base.class, "base");

        assertEquals(List.of("base"), titles(Base.class), "the base shows only its own");
        assertEquals(
                List.of("base", "marked", "child"),
                titles(Child.class),
                "a subclass its parent's, then the interface it brings, then its own");
        assertEquals(
                List.of("base", "marked", "child", "grandchild"),
                titles(GrandChild.class),
                "and two levels down, all of them");
    }

    /** Another mod can add a section to a class it does not own — beside, not instead of, the first. */
    @Test
    void severalOnOneClassShowInTheOrderTheyWereRegistered() {
        register(OtherBase.class, "first");
        register(OtherBase.class, "second");
        assertEquals(List.of("first", "second"), titles(OtherChild.class));
    }

    /**
     * The chain is kept per class, so a registration after a class was first asked about must still
     * reach it — a debugger a mod registers late is not silently missing until restart.
     */
    @Test
    void aLateRegistrationReachesAClassAlreadyAskedAbout() {
        assertEquals(List.of(), titles(Lonely.class), "nothing yet");
        register(Lonely.class, "late");
        assertEquals(List.of("late"), titles(Lonely.class));
    }

    /** Registering the same debugger twice is once. */
    @Test
    void theSameDebuggerTwiceIsOnce() {
        Named once = new Named("once");
        ComponentDebuggers.register(Lonely2.class, (ComponentDebugger) once);
        ComponentDebuggers.register(Lonely2.class, (ComponentDebugger) once);
        assertEquals(List.of("once"), titles(Lonely2.class));
    }

    static class Lonely2 extends ESComponent {
        @Override
        public String type() {
            return "estest_debug_lonely2";
        }
    }
}
