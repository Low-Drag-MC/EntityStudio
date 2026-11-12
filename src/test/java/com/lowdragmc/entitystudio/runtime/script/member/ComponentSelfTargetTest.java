package com.lowdragmc.entitystudio.runtime.script.member;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Unwired, a component target of the very kind running the graph is that component</b> — Unreal's self: an
 * Animation Blueprint's graph acts on its own montages, a script on itself — not on the first of its kind found on the
 * object.
 */
class ComponentSelfTargetTest {

    static final class Twin extends ESComponent {
        @Override
        public String type() {
            return "es_test_self_twin";
        }
    }

    static final class Other extends ESComponent {
        @Override
        public String type() {
            return "es_test_self_other";
        }
    }

    @BeforeAll
    static void register() {
        ESComponents.register(ESComponentType.of("es_test_self_twin", Twin::new));
        ESComponents.register(ESComponentType.of("es_test_self_other", Other::new));
    }

    @Test
    void anUnwiredTargetOfTheKindRunningTheGraphIsThatOne() {
        ESObject object = new ESObject("o");
        Twin first = object.addComponent(new Twin());
        Twin second = object.addComponent(new Twin());
        Other other = object.addComponent(new Other());
        MemberTargets.Rule rule = MemberTargets.ruleFor(Twin.class);
        MemberTargets.TargetCache cache = new MemberTargets.TargetCache();

        assertSame(
                second,
                rule.target(null, ScriptContext.of(object, second, 0f, null), Twin.class, cache),
                "run by the second: the second, not the first on the object");
        assertSame(
                first,
                rule.target(null, ScriptContext.of(object, other, 0f, null), Twin.class, cache),
                "run by another kind: the first of this kind found, as before");
        assertSame(
                first,
                rule.target(first, ScriptContext.of(object, second, 0f, null), Twin.class, cache),
                "wired: what is wired");
        assertNull(
                MemberTargets.ruleFor(ESComponent.class)
                        .target(null, ScriptContext.of(object, second, 0f, null), ESComponent.class, cache),
                "a member of every component, unwired, is still nothing");
    }
}
