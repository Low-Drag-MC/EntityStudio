package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.HitPayload;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.Map;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>A swing that applies a gameplay effect</b> — doc 33 §21.
 *
 * <p>The window names an effect; the hit <i>is</i> that effect. No graph, no {@code Apply Damage}
 * node, no number typed twice.
 *
 * <h2>⚠️ What is being tested, and where the seam is</h2>
 *
 * <p>The hits are <b>delivered through {@code HitEvents.sinkFor}</b> rather than produced by a real
 * sweep. That is deliberate and it is not a shortcut: the sink is exactly what an attack window
 * calls, and going through it proves the thing a hand-written call could not — that the ability
 * system is <b>found as a {@code HitReceiver} on the attacker's tree</b>. Whether a sweep finds the
 * right bodies is {@code AttackWindowGameTest}'s question and is answered there against a real
 * blade; re-deriving that scene here would test the sweep twice and this once.
 */
@GameTestHolder(EntityStudio.MODID)
public class HitEffectGameTest {

    private static final float EPS = 1e-4f;
    private static final String STRIKE = "estest:hit_strike";
    private static final String IGNITE = "estest:hit_ignite";
    private static final String BURNING = "state.burning";

    /** The whole content of a melee effect: run the shipped formula. */
    private static EffectDef strike() {
        return EffectDef.builder(STRIKE).execution(DamageExecution.ID).build();
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE).lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING)))
                .build();
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, AbilitySystemComponent system,
                           com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance tree) {
    }

    private static Fixture attacker(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(clipLibrary(ref -> null, ref -> null), ref -> switch (ref) {
            case STRIKE -> strike();
            case IGNITE -> ignite();
            default -> null;
        });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets,
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** A body to be hit, with an ability system and no library of its own. */
    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    /** A hit as an attack window produces one, carrying {@code payload}. */
    private static Hit hit(Fixture from, Fixture on, HitPayload payload) {
        return new Hit(from.pig, from.tree, null, "", on.pig, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                payload, payload.tag(), 1, 0, true, true);
    }

    /** Delivers it the way an attack window does — through the attacker's tree. */
    private static void land(Fixture from, Hit hit) {
        HitEvents.sinkFor(from.tree).onHit(hit);
    }

    /**
     * ⭐ <b>The exit gate.</b> A window that names an effect applies it, and the payload's numbers
     * are what the formula reads.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowThatNamesAnEffectAppliesIt(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        float before = ((LivingEntity) victim.pig).getHealth();

        // ⚠️ damage=7 comes off the WINDOW's payload, which is how one effect asset serves a light
        // swing and a heavy one — the shipped formula reads the caller's number before it falls back
        // to the attacker's attack power.
        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7"))));

        assertEq(helper, "seven minus the victim's armour reached the health bar", 5f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ The pair: a window with <b>no</b> effect named still delivers its hit and applies nothing.
     * Both shapes are ordinary — a hit that opens a parry window does not want an effect.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowWithNoEffectAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", "", Map.of(DamageExecution.DAMAGE_CALLER, "7"))));

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Resolved in the attacker's library, which it is by construction.</b> The victim here
     * has no library at all — a mob from another mod — and the attack still exists. This is the M2 /
     * M3a / M3c bug ("who you hit decides whether your attack exists") in the one place it cannot be
     * written, because {@code sinkFor} finds the receivers on the <i>attacking</i> tree.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEffectComesOutOfTheAttackersLibrary(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        assertTrue(helper, "the victim's library has no idea what this effect is",
                victim.tree.assets().effect(STRIKE) == null);
        float before = ((LivingEntity) victim.pig).getHealth();

        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "4"))));

        assertEq(helper, "and the attack happened anyway", 4f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /** And everything else an effect does comes with it — here, a tag the effect grants. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHitBringsTheWholeEffectNotJustItsNumber(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);

        land(attacker, hit(attacker, victim, new HitPayload("Slash", IGNITE, Map.of())));

        assertTrue(helper, "the effect's tag is on the victim",
                victim.system.ownedTags().hasTag(GameplayTag.of(BURNING)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A hit that is not the authority's applies nothing.</b> Both sides run the sweep —
     * that is how a client can draw its own swing without waiting for a round trip — so the hit
     * arrives twice and only one of them is allowed to change anything. Without the gate a
     * single-player swing applies its effect <b>twice</b>, and in multiplayer a client applies
     * effects at all.
     *
     * <p>⚠️ The flag on the hit is the half a test can reach: {@code isAuthority()} is always true on
     * a GameTest server, so the other half needs a body that declares itself a client — which is
     * {@code AbilityGameTest}'s trick and is not worth a second fixture here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitThatIsNotTheAuthoritysAppliesNothing(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        float before = ((LivingEntity) victim.pig).getHealth();

        Hit fromAClient = new Hit(attacker.pig, attacker.tree, null, "", victim.pig, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "7")),
                "Slash", 1, 0, true, false);
        land(attacker, fromAClient);

        assertEq(helper, "nothing landed", before, ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ A hit on a body with no ability system is ordinary — most things in Minecraft have none —
     * and must not throw or warn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitOnAPlainBodyIsQuiet(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        var plain = pig(helper, new BlockPos(5, 2, 5));
        Hit onPlain = new Hit(attacker.pig, attacker.tree, null, "", plain, null,
                Vec3.ZERO, new Vector3f(0, 0, 1), 0f, false,
                new HitPayload("Slash", STRIKE, Map.of()), "Slash", 1, 0, true, true);

        land(attacker, onPlain);

        assertTrue(helper, "it is still alive and nothing threw", plain.isAlive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The author's choice reaches the hit.</b> The one link between "picked an effect in the
     * Details pane" and "the hit applies one" — a window that dropped it would land hits that did
     * nothing, and nothing else in this file would notice.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatTheWindowWasGivenIsWhatItsHitsCarry(GameTestHelper helper) {
        AttackNotify notify = new AttackNotify("Slash");
        notify.setEffect(STRIKE);
        notify.setPayload("damage", "3");

        HitPayload payload = notify.payloadFor();

        assertTrue(helper, "the payload names the effect", STRIKE.equals(payload.effect()));
        assertTrue(helper, "and says it has one", payload.hasEffect());
        assertEq(helper, "and carries the author's rows", 3f, payload.number("damage", -1f), EPS);
        assertTrue(helper, "and keeps the window's name", "Slash".equals(payload.tag()));
        helper.succeed();
    }

    /** ⚠️ Only numbers become set-by-caller values; a word is a word and must not become zero. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWordInThePayloadDoesNotBecomeANumber(GameTestHelper helper) {
        Fixture attacker = attacker(helper);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        float before = ((LivingEntity) victim.pig).getHealth();

        // ⚠️ "damage" is not a number here. If it became 0 the formula would read 0 and the hit
        // would vanish; it must fall back to the attacker's attack power instead.
        land(attacker, hit(attacker, victim,
                new HitPayload("Slash", STRIKE, Map.of(DamageExecution.DAMAGE_CALLER, "heavy"))));

        assertEq(helper, "it fell back to attack power", 6f,
                before - ((LivingEntity) victim.pig).getHealth(), EPS);
        helper.succeed();
    }
}
