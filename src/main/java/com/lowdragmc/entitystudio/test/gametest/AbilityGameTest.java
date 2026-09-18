package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityNodes;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>The sixty-minute loop, end to end</b> — doc 33 §6.1b, M1: a body granted an ability, an
 * activation that runs the ability's body, a body that applies an effect, and an attribute that
 * moved because of it.
 *
 * <p>Every link in that chain is a separate way for the whole thing to do nothing, and all of them
 * look identical from outside: an ability that was never granted, one that was refused, a body whose
 * event named nothing, an effect reference that resolved to null. Each assertion here is about one
 * link, so that a failure says which.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:ability_script";
    private static final String DAMAGE_REF = "estest:ability_damage";
    private static final String SWING_REF = "estest:swing";
    private static final String SWING_EVENT = "Swing";

    private static EffectDef damageOne() {
        return EffectDef.instant(DAMAGE_REF,
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    private static AbilityDef swing() {
        return AbilityDef.of(SWING_REF, SWING_EVENT);
    }

    /**
     * The graph an author would write: a custom event called {@code Swing} that applies the damage
     * and, when asked to, ends the ability.
     *
     * <p>⚠️ How many times the body ran is read off the <b>health</b> rather than a counter in the
     * graph: each run takes one, so 20 / 19 / 18 says none / once / twice. The {@code applied}
     * variable says the body reached its last node at least once — the two together separate "never
     * ran" from "ran and did nothing" from "ran twice", which is what these tests are about.
     */
    private static CompoundTag script(boolean endItself) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel event = addNode(model, EsLatentNodes.CustomEvent.class, new Vector2f(0, 0));
        setOption(event, "name", SWING_EVENT);

        NodeModel hurt = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(300, 0));
        setInputConstant(hurt, "effect", DAMAGE_REF);
        wire(model, event, "next", hurt, "trigger");
        NodeModel applied = setFrom(model, "applied", hurt, "applied", 600, 0);
        wire(model, hurt, "next", applied, "trigger");

        if (endItself) {
            NodeModel end = addNode(model, EsAbilityNodes.EndAbility.class, new Vector2f(900, 0));
            setInputConstant(end, "ability", SWING_REF);
            wire(model, applied, "next", end, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, ScriptComponent script,
                           AbilitySystemComponent system) {
    }

    private static Fixture fixture(GameTestHelper helper, boolean endItself) {
        CompoundTag scriptTag = script(endItself);
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var assets = withAbilities(withEffects(
                        clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? scriptTag : null),
                        ref -> DAMAGE_REF.equals(ref) ? damageOne() : null),
                ref -> SWING_REF.equals(ref) ? swing() : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(pig, root.getComponent(ScriptComponent.class),
                root.getComponent(AbilitySystemComponent.class));
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    /** Whether the ability's body has reached its last node at least once. */
    private static boolean bodyRan(Fixture f) {
        return f.script.runner() != null && Boolean.TRUE.equals(f.script.runner().variable("applied"));
    }

    /**
     * <b>Granted, activated, the body ran, and something changed because of it.</b> Four separate
     * claims: without the third, an effect applied by something else would pass; without the fourth,
     * an ability that ran a body that did nothing would.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityRunsItsBodyAndItsBodyChangesTheWorld(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(swing(), 1);

        assertTrue(helper, "nothing has swung yet", !bodyRan(f));
        assertEq(helper, "and nothing is hurt", 20f, f.system.attribute(AttributeSets.HEALTH), EPS);
        assertTrue(helper, "the activation is accepted", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);

        assertTrue(helper, "the ability's body ran", bodyRan(f));
        assertEq(helper, "and took exactly one health", 19f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An ability that is already running is refused</b> — Unreal's default, and the reason a
     * mashed key does not restart a swing. This is the assertion a re-entrancy bug fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatIsStillRunningRefusesToStartAgain(GameTestHelper helper) {
        Fixture f = fixture(helper, false);   // ⚠️ its body does NOT end it
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(swing(), 1);

        assertTrue(helper, "the first activation starts it", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(helper, "and it is still running, because its body never ended it",
                f.system.ability(handle).isActive());

        assertTrue(helper, "so the second is refused", !f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        // ⚠️ 19 and not 18: the body ran once. A re-entrancy bug lands the damage twice, and this
        // is the reading that says so.
        assertEq(helper, "and the body did not run a second time", 19f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /** And once the body ends it, it may run again — the other half of the assertion above. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingAnAbilityLetsItRunAgain(GameTestHelper helper) {
        Fixture f = fixture(helper, true);    // its body ends it
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(swing(), 1);

        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);
        assertTrue(helper, "its own body ended it", !f.system.ability(handle).isActive());

        assertEq(helper, "having taken one health", 19f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        assertTrue(helper, "so it runs again", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "and takes a second", 18f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Two grants of the same ability are two things.</b> A weapon and a trinket may both grant
     * it; revoking one must not take the other away. Same rule as removing a modifier by source.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoGrantsOfOneAbilityAreIndependent(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int fromWeapon = f.system.grantAbility(swing(), 1);
        int fromTrinket = f.system.grantAbility(swing(), 1);
        assertTrue(helper, "the handles differ", fromWeapon != fromTrinket);
        assertEq(helper, "and the body has two grants", 2, f.system.abilities().size());

        assertTrue(helper, "dropping the weapon's takes one", f.system.revokeAbility(fromWeapon));
        assertEq(helper, "leaving the other", 1, f.system.abilities().size());
        assertTrue(helper, "which still runs", f.system.tryActivateAbility(fromTrinket));
        ticks(f.pig, 2);
        assertTrue(helper, "and its body ran", bodyRan(f));
        assertEq(helper, "once", 19f, f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Revoking a running ability ends it first</b>, so that nothing it had claimed is left
     * held by a grant nothing can reach any more.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void revokingARunningAbilityEndsIt(GameTestHelper helper) {
        Fixture f = fixture(helper, false);   // never ends itself
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(swing(), 1);
        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);

        AbilitySpec spec = f.system.ability(handle);
        assertTrue(helper, "it is running", spec.isActive());
        assertTrue(helper, "and revoking it succeeds", f.system.revokeAbility(handle));
        assertTrue(helper, "having ended it on the way out", !spec.isActive());
        assertTrue(helper, "and it is gone", f.system.ability(handle) == null);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Activating an ability the body has not got does nothing and says so.</b> "Exists" and
     * "granted" are different questions, and the failure looks exactly like an activation that was
     * never reached.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatWasNeverGrantedCannotRun(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);

        assertTrue(helper, "there is no such grant", f.system.abilityNamed(SWING_REF) == null);
        assertTrue(helper, "and a handle nobody was given is refused", !f.system.tryActivateAbility(7));
        ticks(f.pig, 2);
        assertTrue(helper, "nothing ran", !bodyRan(f));
        assertEq(helper, "and nothing was hurt", 20f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }
}
