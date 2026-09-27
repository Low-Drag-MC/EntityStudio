package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>A client predicting effects</b> — Unreal's {@code ApplyGameplayEffectSpecToSelf} under a local key: what a
 * client may predict (inside a window; not a periodic effect), what a prediction looks like (an instant held until
 * answered), and how it is taken back (caught up once the server's answer is in, or rejected) — which is what
 * lets a cost and a cooldown land the moment the button is pressed.
 *
 * <p>⚠️ The server's answer is played through the fields a client reads — see {@link AbilityCopies}; the
 * acknowledgement is the owner-only ring, read last.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectPredictionGameTest {

    private static final String BATCH = "effect_prediction";
    private static final float EPS = 1e-4f;
    private static final GameplayTag COOLING = GameplayTag.of("rep.cooling");

    private EffectPredictionGameTest() {
    }

    private static EffectDef cost() {
        return GameplayEffects.define(EffectDef.instant("estest:pred_cost",
                EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -5f)));
    }

    private static EffectDef cooldown() {
        return GameplayEffects.define(EffectDef.builder("estest:pred_cooldown").lasting(2f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
                .build());
    }

    private static final AbilitySettings SPELL = AbilitySettings.of(null, null, null, null, null,
            "estest:pred_cost", "estest:pred_cooldown");

    /** What {@code body} does inside a client window, and the key it did it under. */
    private static PredictionKey predicting(AbilitySystemComponent body, Consumer<AbilitySystemComponent> action) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(body, true)) {
            PredictionKey key = body.scopedPredictionKey();
            action.accept(body);
            return key;
        }
    }

    /** The server's run under the client's key — which acknowledges it when the window closes. */
    private static void answering(AbilitySystemComponent server, PredictionKey key,
                                  Consumer<AbilitySystemComponent> action) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(server, key)) {
            action.accept(server);
        }
    }

    /**
     * ⭐ <b>The cost and the cooldown land on the client the moment it commits</b>, and the server's answer
     * replaces them without spending twice: until the key is caught up the two sit side by side (Unreal's
     * way), and the acknowledgement arrives with the answer.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theCostAndCooldownLandAtOnceAndTheAnswerReplacesThem(GameTestHelper helper) {
        cost();
        cooldown();
        var spell = GameplayAbilities.define("estest:pred_spell", SPELL, () -> run -> { });
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy owner = loaded(new Copy(true));
        try {
            int handle = server.grantAbility(spell, 1);
            tell(server, owner);
            assertTrue(helper, "the client can pay, and is not cooling down",
                    owner.canAfford(SPELL, 1) && !owner.isOnCooldown(SPELL));
            assertEq(helper, "so no cooldown time is left", 0f, owner.cooldownTimeRemaining(handle).remaining(), EPS);

            PredictionKey key = predicting(owner, body -> {
                assertTrue(helper, "a client predicts the cooldown", body.applyEffectToSelf(cooldown()));
                assertTrue(helper, "and the cost", body.applyEffectToSelf(cost()));
            });
            assertEq(helper, "the stamina went at once", 15f, owner.attribute(AttributeSets.STAMINA), EPS);
            assertTrue(helper, "and it is cooling down at once", owner.isOnCooldown(SPELL));
            assertEq(helper, "with the whole cooldown to run", 2f, owner.cooldownTimeRemaining(handle).remaining(), EPS);
            assertEq(helper, "out of two seconds", 2f, owner.cooldownTimeRemaining(handle).duration(), EPS);
            assertTrue(helper, "both are predictions", owner.active().stream().allMatch(ActiveEffect::isPredicted));
            assertEq(helper, "the cost is held, not spent: the base did not move", 20f,
                    owner.attributes().base(AttributeSets.STAMINA), EPS);

            answering(server, key, body -> {
                body.applyEffectToSelf(cooldown());
                body.applyEffectToSelf(cost());
            });
            tell(server, owner);
            assertEq(helper, "the answer arrived and the prediction let go: spent once, not twice", 15f,
                    owner.attribute(AttributeSets.STAMINA), EPS);
            assertTrue(helper, "still cooling down, now on the server's say-so", owner.isOnCooldown(SPELL));
            assertEq(helper, "and the time left is the server's copy's", 2f,
                    owner.cooldownTimeRemaining(handle).remaining(), EPS);
            assertTrue(helper, "and only the server's copy is left",
                    owner.active().size() == 1 && owner.active().getFirst().isMirror());
            assertTrue(helper, "a second press is refused right here", !owner.canAfford(SPELL, 1)
                    || owner.isOnCooldown(SPELL));
        } finally {
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }

    /** <b>A rejected prediction is taken back</b> — the server never agreed, so nothing of it stays. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRejectedPredictionIsTakenBack(GameTestHelper helper) {
        Copy owner = loaded(new Copy(true));
        try {
            PredictionKey key = predicting(owner, body -> {
                body.applyEffectToSelf(cooldown());
                body.applyEffectToSelf(cost());
            });
            assertTrue(helper, "predicted", owner.isOnCooldown(SPELL));
            PredictionKeyDelegates.reject(key.current());
            assertTrue(helper, "rejected, the cooldown is gone", !owner.isOnCooldown(SPELL));
            assertEq(helper, "and the stamina is back", 20f, owner.attribute(AttributeSets.STAMINA), EPS);
            assertTrue(helper, "nothing is left", owner.active().isEmpty());
        } finally {
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }

    /**
     * <b>What a client may not predict</b>: anything outside a window — Unreal's commit after a latent action
     * answers true and changes nothing — and a periodic effect even inside one ({@code AbilitySystemComponent.cpp:1021-1033}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void outsideAWindowOrPeriodicAClientPredictsNothing(GameTestHelper helper) {
        EffectDef bleed = GameplayEffects.define(EffectDef.builder("estest:pred_bleed").lasting(5f).every(1f, true)
                .modifier(EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -1f)).build());
        Copy owner = loaded(new Copy(true));
        try {
            assertTrue(helper, "outside a window nothing applies", !owner.applyEffectToSelf(cost()));
            predicting(owner, body -> assertTrue(helper, "a periodic effect is not predicted",
                    !body.applyEffectToSelf(bleed)));
            assertTrue(helper, "nothing was made", owner.active().isEmpty());
            assertEq(helper, "and nothing moved", 20f, owner.attribute(AttributeSets.STAMINA), EPS);
        } finally {
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }

    /**
     * <b>A prediction that stacks onto the server's copy</b> adds its stack at once, and resolving it puts the
     * copy back to the count the server last sent — which holds the stack if the server agreed
     * ({@code OnPredictiveGameplayEffectStackCaughtUp}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPredictedStackGoesBackToTheServersCount(GameTestHelper helper) {
        EffectDef might = GameplayEffects.define(EffectDef.builder("estest:pred_might").lasting(30f)
                .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 5f)).build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy owner = loaded(new Copy(true));
        try {
            server.applyEffectToSelf(might);
            tell(server, owner);
            PredictionKey rejected = predicting(owner, body -> body.applyEffectToSelf(might));
            ActiveEffect copy = owner.active().getFirst();
            assertTrue(helper, "the stack went onto the server's copy", copy.isMirror() && copy.stacks() == 2);
            assertEq(helper, "and counts at once", 30f, owner.attribute(AttributeSets.MAX_HEALTH), EPS);
            PredictionKeyDelegates.reject(rejected.current());
            assertEq(helper, "rejected, it goes back to the server's count", 1, copy.stacks());
            assertEq(helper, "and its number", 25f, owner.attribute(AttributeSets.MAX_HEALTH), EPS);

            PredictionKey agreed = predicting(owner, body -> body.applyEffectToSelf(might));
            answering(server, agreed, body -> body.applyEffectToSelf(might));
            tell(server, owner);
            assertEq(helper, "agreed, the server's count already holds it", 2, copy.stacks());
            assertEq(helper, "and nothing is taken off twice", 30f, owner.attribute(AttributeSets.MAX_HEALTH), EPS);
        } finally {
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }

    /**
     * <b>An effect on somebody else is predicted under the caster's key</b> — Unreal's
     * {@code PredictTargetGameplayEffects}, on by default; turned off, the target waits for the server. And what
     * only the authority does — removing other effects — is not done by a prediction.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEffectOnSomebodyElseIsPredictedUnderTheCastersKey(GameTestHelper helper) {
        EffectDef mark = GameplayEffects.define(EffectDef.builder("estest:pred_mark").lasting(10f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(COOLING)))
                .component(new EffectComponents.RemoveOtherEffects(GameplayTagQuery.parse("any(rep.anything)")))
                .build());
        Copy caster = loaded(new Copy(true));
        Copy victim = loaded(new Copy(false));
        try {
            PredictionKey key = predicting(caster, body ->
                    victim.applyEffect(EffectSpec.of(mark), 0, body.targetPredictionKey()));
            assertTrue(helper, "the victim's copy holds the prediction", victim.hasTag(COOLING)
                    && victim.active().size() == 1 && victim.active().getFirst().isPredicted());
            PredictionKeyDelegates.catchUpTo(key.current());
            assertTrue(helper, "and lets go of it when the caster's key is caught up", victim.active().isEmpty());

            AbilitySystemSettings.predictTargetGameplayEffects = false;
            predicting(caster, body -> victim.applyEffect(EffectSpec.of(mark), 0, body.targetPredictionKey()));
            assertTrue(helper, "turned off, the victim waits for the server", victim.active().isEmpty());
        } finally {
            AbilitySystemSettings.predictTargetGameplayEffects = true;
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }

    /** <b>A predicted lasting effect runs its own clock</b> until the answer comes, as Unreal's does. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPredictedLastingEffectRunsItsOwnClock(GameTestHelper helper) {
        Copy owner = loaded(new Copy(true));
        try {
            predicting(owner, body -> body.applyEffectToSelf(cooldown()));
            ActiveEffect held = owner.active().getFirst();
            owner.effects().tick(1f);
            assertEq(helper, "its clock runs here", 1f, owner.effects().timeRemaining(held), EPS);
            owner.effects().tick(1.1f);
            assertTrue(helper, "and runs out here", owner.active().isEmpty() && !owner.isOnCooldown(SPELL));
        } finally {
            PredictionKeyDelegates.clear();
        }
        helper.succeed();
    }
}
