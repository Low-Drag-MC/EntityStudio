package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>An ability written in Java is the same ability</b> — doc 33 §20.
 *
 * <h2>⚠️ What this file has to prove, and what it must not settle for</h2>
 *
 * <p>Not "Java code ran". That would pass for a second, parallel ability system bolted on beside the
 * real one. What matters is that a Java ability goes through <b>the same machinery in the same
 * order</b>: it is granted by reference like any other, its cost and cooldown and tag gates are
 * checked before it is entered, its instancing policy decides whether it may run again while it runs, its {@code On End} runs
 * however it ended, and cancelling it sweeps up what it was waiting on.
 *
 * <p>⇒ Every test below asserts a <i>gate</i>, not an effect. The one that asserts the ability ran
 * at all is the first one.
 */
@GameTestHolder(EntityStudio.MODID)
public class JavaAbilityGameTest {

    private static final float EPS = 1e-4f;
    private static final String PLAIN = "estest:java_swing";
    private static final String COSTLY = "estest:java_costly";
    private static final String GATED = "estest:java_gated";
    private static final String WAITING = "estest:java_waiting";
    private static final String LISTENING = "estest:java_listening";
    /** Two that hold the SAME owned tag — see {@link #endingOneAbilityDoesNotTakeAnothersOwnedTag}. */
    private static final String HOLDER_A = "estest:java_holder_a";

    private static final String HOLDER_B = "estest:java_holder_b";
    private static final String HELD_TAG = "state.busy";
    /** One that throws out of its body, holding a tag while it does — see the wedging test. */
    private static final String EXPLODING = "estest:java_exploding";

    private static final String COST_REF = "estest:java_cost";
    private static final String BLOCKING_TAG = "state.stunned";
    /** Two under one asset tag that choose between themselves by a chain tag, and one under another. */
    private static final String OPENER = "estest:java_opener";

    private static final String FOLLOW_UP = "estest:java_follow_up";
    private static final String UNRELATED = "estest:java_unrelated";
    private static final String CHAIN_TAG = "state.chained";
    /** Started by an event — see {@link #anEventsTagsAreCheckedAgainstTheSourceAndTargetTags} and the three after it. */
    private static final String SIDED = "estest:java_sided";

    private static final String PICKY = "estest:java_picky";
    private static final String PICKY_STAYING = "estest:java_picky_staying";
    /** {@link Picky}, behind a tag requirement — see {@link #anEventIsAskedAboutBeforeTheGates}. */
    private static final String PICKY_GATED = "estest:java_picky_gated";

    private static final String READY_TAG = "state.java.ready";
    private static final String TOUCHY = "estest:java_touchy";
    private static final String PING = "event.java.ping";
    /** {@link Waiting}, on one instance kept for the grant — one run at a time. */
    private static final String WAITING_ONE = "estest:java_waiting_one";
    /** {@link Hooked}, Per Actor and Per Execution — see the instancing tests. */
    private static final String HOOKED_ONE = "estest:java_hooked_one";

    private static final String HOOKED_EACH = "estest:java_hooked_each";

    /** What {@link Hooked} was told, in order, and every object it was told on. */
    private static final List<String> HOOKS = new java.util.ArrayList<>();

    private static final java.util.Set<Object> HOOKED_OBJECTS =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /** The object each of {@link #HOOKS} was told on, in the same order. */
    private static final List<Object> HOOKED_BY = new java.util.ArrayList<>();
    /** Ones that throw as they are given, start over from their own end, keep their runs, and leave a task behind. */
    private static final String GIVE_THROWS = "estest:java_give_throws";

    private static final String RESTARTS_FROM_END = "estest:java_restarts_from_end";
    private static final String COMMITTER = "estest:java_committer";
    private static final String ABANDONS = "estest:java_abandons";
    private static final String RETRIGGERS_ONE = "estest:java_retriggers_one";
    /** The runs {@link Committer} was started as, and those it heard commit, in order. */
    private static final List<AbilityActivation> STARTED = new java.util.ArrayList<>();

    private static final List<AbilityActivation> COMMITTED = new java.util.ArrayList<>();
    /** What {@link RestartsFromEnd}'s own On End was told when it asked to start again. */
    private static final List<Boolean> RESTARTED = new java.util.ArrayList<>();
    /** The task {@link Abandons} left behind, when it threw. */
    private static Recording abandoned;

    /** Ones for the second review round: a grant's effect handle, owned tags cut short, a counted factory, an event kept, an end that throws. */
    private static final String GIVE_RECORDER = "estest:java_give_recorder";

    private static final String OWNS_TWO = "estest:java_owns_two";
    private static final String THROWS_ON_A = "estest:java_throws_on_a";
    private static final String COUNTED = "estest:java_counted";
    private static final String EVENT_ONE = "estest:java_event_one";
    private static final String ENDS_BADLY = "estest:java_ends_badly";
    private static final String OWNED_A = "state.java.owned_a";
    private static final String OWNED_B = "state.java.owned_b";
    /** The effect handle each grant of {@link RecordsItsEffect} had when it was told it was given. */
    private static final List<Integer> GIVEN_BY_EFFECT = new java.util.ArrayList<>();
    /** How many {@link #COUNTED} objects its factory has made. */
    private static final AtomicInteger FACTORY_CALLS = new AtomicInteger();

    /**
     * Ones for the third round: a run its own setting up ends, a body that goes inside its own revoke, a task that breaks
     * as it is let go, and a start that throws after asking for its target data.
     */
    private static final String SET_OFF = "estest:java_set_off";

    private static final String CUTS_IN = "estest:java_cuts_in";
    private static final String GOES_WITH_BODY = "estest:java_goes_with_body";
    private static final String LEAVES_BROKEN_TASK = "estest:java_leaves_broken_task";
    private static final String THROWS_WAITING = "estest:java_throws_waiting";
    private static final String SET_OFF_TAG = "ability.java.set_off";
    private static final String OWNED_C = "state.java.owned_c";
    /** How many times {@link CutsIn} started. */
    private static final AtomicInteger CUT_INS = new AtomicInteger();
    /** The task {@link LeavesABrokenTask} started after the broken one. */
    private static Recording left;
    /** The key {@link ThrowsWaitingForData} asked for its target data under. */
    private static com.lowdragmc.entitystudio.core.ability.PredictionKey dataKey;

    /** Whether {@link #SET_OFF}'s grant read as running when {@link CutsIn} started, from inside its setting up. */
    private static Boolean setOffRunningWhenCutIn;

    /** Started by {@link #SET_OFF}'s owned tag, and cancels what carries {@link #SET_OFF_TAG}. */
    private static class CutsIn implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            CUT_INS.incrementAndGet();
            var setOff = run.system().abilityNamed(SET_OFF);
            setOffRunningWhenCutIn = setOff != null && setOff.isActive();
        }
    }

    /** Takes its own body down as it is taken away. */
    private static class GoesWithItsBody extends Hooked {
        @Override
        public void onRemoveAbility(AbilityActivation instance) {
            super.onRemoveAbility(instance);
            instance.system().owner().tree().destroy();
        }
    }

    /** Throws as it is let go. */
    private static final class BreaksOnCancel implements com.lowdragmc.entitystudio.runtime.ability.AbilityTask {
        @Override
        public void cancel() {
            throw new IllegalStateException("a task that breaks as it is let go");
        }
    }

    /** Starts a task that throws as it is let go, then one that says whether it was. */
    private static class LeavesABrokenTask extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.beginTask(new BreaksOnCancel());
            left = new Recording();
            run.beginTask(left);
        }
    }

    /** Listens for its run's target data, then throws. */
    private static class ThrowsWaitingForData implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            dataKey = run.activationKey();
            run.system().addTargetDataCancelledListener(run.spec().handle(), dataKey, () -> {});
            throw new IllegalStateException("thrown while waiting for target data");
        }
    }

    /**
     * Ones for the fourth round: runs being set up — something their own tags set off ends, revokes or takes the body
     * away — runs that what hears their cancel ends or starts again, and a wait that throws as it is let go.
     */
    private static final String SET_OFF_ONE = "estest:java_set_off_one";

    private static final String HOOKED_OWNING = "estest:java_hooked_owning";
    private static final String ENDS_ON_CANCEL = "estest:java_ends_on_cancel";
    private static final String RESTARTS_ON_CANCEL = "estest:java_restarts_on_cancel";
    private static final String LEAVES_BROKEN_WAIT = "estest:java_leaves_broken_wait";
    private static final String OWNED_D = "state.java.owned_d";
    private static final String OWNED_F = "state.java.owned_f";
    private static final String OWNED_G = "state.java.owned_g";

    /** Ends its run when it hears it cancelled — a montage task's On Interrupted reaching End Ability. */
    private static class EndsOnItsCancel extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.onGameplayAbilityCancelled.add(ignored -> run.end(false));
        }
    }

    /** Ends its run when it hears it cancelled, and starts again. */
    private static class RestartsOnItsCancel extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.onGameplayAbilityCancelled.add(ignored -> {
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
            });
        }
    }

    private static final String OWNS_H = "estest:java_owns_h";
    private static final String THROWS_SECOND_TIME = "estest:java_throws_second_time";
    private static final String LEAVES_BROKEN_BINDING = "estest:java_leaves_broken_binding";
    private static final String OWNED_H = "state.java.owned_h";
    /** How many times {@link ThrowsTheSecondTime} was started. */
    private static final AtomicInteger SECOND_TIME_STARTS = new AtomicInteger();
    /** Whether the binding {@link LeavesABrokenBinding} made after the broken one was let go of. */
    private static boolean secondUnbound;

    /**
     * Starts once; every time after, breaks as only an {@code Error} that is not a {@code LinkageError} does — an
     * exception or a missing class is said and kept where a tag started it, such an {@code Error} goes on out through
     * the run being set up that put the tag on.
     */
    private static class ThrowsTheSecondTime implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            if (SECOND_TIME_STARTS.incrementAndGet() > 1) {
                throw new StackOverflowError("broken the second time it was set off");
            }
        }
    }

    /** What {@link LeavesABrokenBinding}'s first binding breaks with — a class of this file's own. */
    private static final class UnbindBreaks extends IllegalStateException {
        UnbindBreaks() {
            super("an unbind that breaks");
        }
    }

    /** Binds twice: the first binding throws as it is let go, the second says it was. */
    private static class LeavesABrokenBinding extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.boundEvents().bind(AbilitySystemComponent.ON_TAG_CHANGED, run.system(), "broken", held -> () -> {
                throw new UnbindBreaks();
            });
            run.boundEvents()
                    .bind(
                            AbilitySystemComponent.ON_TAG_CHANGED,
                            run.system(),
                            "kept",
                            held -> () -> secondUnbound = true);
        }
    }

    /**
     * Ones for the fifth round: a revoke from inside On Activate, a revoke waiting on a setting up that throws, and a
     * start that ends its own run, starts it again and throws.
     */
    private static final String REVOKES_ITSELF = "estest:java_revokes_itself";

    private static final String HOOKED_OWNING_J = "estest:java_hooked_owning_j";
    private static final String THROWS_ON_J = "estest:java_throws_on_j";
    private static final String RESTARTS_THEN_THROWS = "estest:java_restarts_then_throws";
    private static final String OWNED_J = "state.java.owned_j";
    /** How many times {@link RestartsThenThrows} was started. */
    private static final AtomicInteger RESTART_THROWS_STARTS = new AtomicInteger();

    /** Ones for the sixth round: one the server starts, counting what is made of it, and one that ends as it starts. */
    private static final String SERVER_STARTED = "estest:java_server_started";

    private static final String ENDS_AS_IT_STARTS = "estest:java_ends_as_it_starts";
    /** How many {@link #SERVER_STARTED} objects its factory has made. */
    private static final AtomicInteger SERVER_STARTED_MADE = new AtomicInteger();

    /**
     * Ones for the eighth round, read off a client copy that writes down what it would tell the server
     * ({@code AbilityCopies.Telling}): one the server starts that throws on a client, one the server starts holding a
     * tag, and a predicted one that a client's cancel listener starts again.
     */
    private static final String BREAKS_ON_CLIENT = "estest:java_breaks_on_client";

    private static final String SERVER_OWNING_K = "estest:java_server_owning_k";
    private static final String RESTARTS_ON_CLIENT_CANCEL = "estest:java_restarts_on_client_cancel";
    private static final String OWNED_K = "state.java.owned_k";

    /** Runs until ended — but a client's copy throws as it starts. */
    private static class BreaksOnClient extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            if (!run.system().isAuthority()) {
                throw new IllegalStateException("thrown as a client's copy starts");
            }
        }
    }

    /** On a client, what hears its run cancelled ends it and starts it again; it stops listening as each run ends. */
    private static class RestartsOnClientCancel extends Waiting {
        @org.jetbrains.annotations.Nullable
        private com.lowdragmc.entitystudio.core.util.Subscription heard;

        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            heard = run.onGameplayAbilityCancelled.add(ignored -> {
                run.end(false);
                if (!run.system().isAuthority()) {
                    run.system().tryActivateAbility(run.spec().handle());
                }
            });
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            if (heard != null) {
                heard.close();
                heard = null;
            }
        }
    }

    /**
     * Ones for the ninth round: a run whose end ends another's, one a tag's child starts that waits on its parent, ones
     * started by events up a tag's chain, and one a tag starts that says so.
     */
    private static final String ENDS_ANOTHER = "estest:java_ends_another";

    private static final String SERVER_ENDS_ON_CANCEL = "estest:java_server_ends_on_cancel";
    private static final String WAITS_ON_PARENT = "estest:java_waits_on_parent";
    private static final String BY_PARENT = "estest:java_by_parent";
    private static final String BY_CHILD = "estest:java_by_child";
    private static final String BY_BOTH = "estest:java_by_both";
    private static final String ORDERED = "estest:java_ordered";
    private static final String CHAIN_PARENT = "state.java.chain";
    private static final String CHAIN_CHILD = "state.java.chain.child";
    private static final String ORDER_PARENT = "state.java.order";
    private static final String ORDER_TAG = "state.java.order.it";
    private static final String LEVEL_PARENT = "event.java.level";
    private static final String LEVEL_CHILD = "event.java.level.child";
    /** What the ninth round's abilities and listeners said, in the order they said it. */
    private static final List<String> TOLD = new java.util.ArrayList<>();
    /** The run {@link EndsAnotherAsItEnds} ends as it ends. */
    @org.jetbrains.annotations.Nullable
    private static AbilityActivation toEnd;

    /**
     * Runs until ended, and as it ends ends {@link #toEnd} — what an animation blueprint switched off with its object does
     * to a run waiting on its montage.
     */
    private static class EndsAnotherAsItEnds extends Waiting {
        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            if (toEnd != null) {
                toEnd.end(false);
            }
        }
    }

    /** Started by {@link #CHAIN_CHILD} coming on; waits, every time, for {@link #CHAIN_PARENT} to be on. */
    private static class WaitsOnTheParent extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask.waitGameplayTagAdd(
                    run, GameplayTag.of(CHAIN_PARENT), null, false);
            wait.added.add(ignored -> TOLD.add("parent on"));
            run.beginTask(wait);
        }
    }

    /** Says its name as it starts, and ends. */
    private static class SaysItsName extends Quick {
        private final String name;

        SaysItsName(String name) {
            this.name = name;
        }

        @Override
        public void onActivate(AbilityActivation run) {
            TOLD.add(name);
            super.onActivate(run);
        }
    }

    /**
     * Ones for the tenth round: a run whose end starts another's, ones a tag's child starts and ones an event starts —
     * one of each that throws, one that says so — one a tag both starts and keeps, and one that grants another as it
     * starts.
     */
    private static final String STARTS_ANOTHER = "estest:java_starts_another";

    private static final String BREAKS_ON_CHILD = "estest:java_breaks_on_child";
    private static final String SAYS_ON_CHILD = "estest:java_says_on_child";
    private static final String BREAKS_ON_PING = "estest:java_breaks_on_ping";
    private static final String SAYS_ON_PING = "estest:java_says_on_ping";
    private static final String STARTED_AND_KEPT = "estest:java_started_and_kept";
    private static final String GRANTS_BY_PARENT = "estest:java_grants_by_parent";
    private static final String SERVER_ON_PING = "estest:java_server_on_ping";
    private static final String KEPT_TAG = "state.java.kept";
    /** What {@link StartsAnotherAsItEnds} does as it ends. */
    @org.jetbrains.annotations.Nullable
    private static Runnable toStart;

    /**
     * Runs until ended, and as it ends does {@link #toStart} — what On Interrupted reaching End Ability and Try Activate
     * does as an animation blueprint switched off with its object stops the montage.
     */
    private static class StartsAnotherAsItEnds extends Waiting {
        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            if (toStart != null) {
                toStart.run();
            }
        }
    }

    /** Grants {@link #BY_PARENT} as it starts, says so, and ends. */
    private static class GrantsAnother extends Quick {
        @Override
        public void onActivate(AbilityActivation run) {
            TOLD.add("grants");
            run.system().grantAbility(GameplayAbilities.def(BY_PARENT), 1);
            super.onActivate(run);
        }
    }

    /**
     * Ones for the eleventh round: one that retriggers and lets its body go as it ends, one whose owned tag sets off
     * abilities that throw — the same throw twice among them — and two an event starts that throw the same throw.
     */
    private static final String RETRIGGER_LETS_GO = "estest:java_retrigger_lets_go";

    private static final String SERVER_RETRIGGER_LETS_GO = "estest:java_server_retrigger_lets_go";
    private static final String OWNS_FIRSTS = "estest:java_owns_firsts";
    private static final String FIRST_ON_TAG = "estest:java_first_on_tag";
    private static final String SECOND_ON_TAG = "estest:java_second_on_tag";
    private static final String FIRST_AGAIN_ON_TAG = "estest:java_first_again_on_tag";
    private static final String SAYS_ON_FIRSTS = "estest:java_says_on_firsts";
    private static final String FIRST_ON_PARENT = "estest:java_first_on_parent";
    private static final String SAME_ON_PING = "estest:java_same_on_ping";
    private static final String SAME_AGAIN_ON_PING = "estest:java_same_again_on_ping";
    /** Started by {@link #FIRSTS_TAG}, owning {@link #NESTED_TAG}, which starts {@link #THROWS_ON_NESTED}. */
    private static final String NESTED_ON_FIRSTS = "estest:java_nested_on_firsts";

    private static final String THROWS_ON_NESTED = "estest:java_throws_on_nested";
    private static final String BREAKS_ON_OTHER = "estest:java_breaks_on_other";
    /** Server-started, on one instance, holding {@link #LETGO_TAG}, letting its body go as it ends — see {@link #letGoOnEnd}. */
    private static final String SERVER_OWNING_LETS_GO = "estest:java_server_owning_lets_go";

    private static final String LETGO_TAG = "state.java.let_go";
    private static final String FIRSTS_PARENT = "state.java.firsts";
    private static final String FIRSTS_TAG = "state.java.firsts.it";
    private static final String NESTED_TAG = "state.java.nested";
    private static final String OTHER_TAG = "state.java.other";
    /** What the eleventh round's abilities throw — made again for each test, as a throw keeps what it suppressed. */
    private static RuntimeException first;

    private static RuntimeException second;
    private static RuntimeException same;
    /** Whether {@link LetsItsBodyGoAsItEnds} switches its body off as it ends. */
    private static boolean letGoOnEnd;

    /** Runs until ended; as it ends, switches its own body off if {@link #letGoOnEnd} says so. */
    private static class LetsItsBodyGoAsItEnds extends Waiting {
        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            if (letGoOnEnd) {
                run.system().owner().setEnabled(false);
            }
        }
    }

    /** Throws what it is handed as it starts. */
    private static class ThrowsThat implements GameplayAbility {
        private final java.util.function.Supplier<RuntimeException> thrown;

        ThrowsThat(java.util.function.Supplier<RuntimeException> thrown) {
            this.thrown = thrown;
        }

        @Override
        public void onActivate(AbilityActivation run) {
            throw thrown.get();
        }
    }

    /**
     * Ones for the thirteenth round: ones that break as a class that is not there does — started by a tag and by an
     * event, one as it is given, one whose every hook after that does, one the server starts that does so on a client —
     * each beside one that says it started; three under one asset tag, the first two throwing; and one whose trigger row
     * was left unset.
     */
    private static final String LINK_ON_TAG = "estest:java_link_on_tag";

    private static final String SAYS_ON_LINK_TAG = "estest:java_says_on_link_tag";
    private static final String LINK_ON_EVENT = "estest:java_link_on_event";
    private static final String SAYS_ON_LINK_EVENT = "estest:java_says_on_link_event";
    private static final String LINK_ON_GIVE = "estest:java_link_on_give";
    private static final String LINK_ON_INPUT = "estest:java_link_on_input";
    private static final String LINK_HOOKS = "estest:java_link_hooks";
    private static final String LINK_ON_CLIENT = "estest:java_link_on_client";
    private static final String MANY_FIRST = "estest:java_many_first";
    private static final String MANY_SECOND = "estest:java_many_second";
    private static final String MANY_KEPT = "estest:java_many_kept";
    private static final String UNSET_TRIGGER = "estest:java_unset_trigger";
    private static final String LINK_TAG = "state.java.link";
    private static final String LINK_EVENT = "event.java.link";
    private static final String MANY_TAG = "ability.java.many";

    /** What a Java ability or listener reaching a class that is not there throws — an optional mod missing. */
    private static NoClassDefFoundError missing(String where) {
        return new NoClassDefFoundError("com/example/missing/Class, reached from " + where);
    }

    /** Breaks as it starts, as a class that is not there does. */
    private static class MissingOnActivate implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            throw missing("onActivate");
        }
    }

    /** Breaks as it is given, as a class that is not there does. */
    private static class MissingOnGive extends Waiting {
        @Override
        public void onGiveAbility(AbilityActivation instance) {
            throw missing("onGiveAbility");
        }
    }

    /** Runs until ended, and breaks as it hears its input go down or up, as a class that is not there does. */
    private static class MissingOnInput extends Waiting {
        @Override
        public void onInputPressed(AbilityActivation run) {
            throw missing("onInputPressed");
        }

        @Override
        public void onInputReleased(AbilityActivation run) {
            throw missing("onInputReleased");
        }
    }

    /**
     * Ones for the fourteenth round: one that cannot be made — ever, or only the first time, started by a tag — one that
     * breaks as it is taken away, one whose start the other side asks for that throws, one triggered both by a tag and
     * an event of the same name and one by the event alone, and the many's third.
     */
    private static final String CANNOT_MAKE = "estest:java_cannot_make";

    private static final String MADE_SECOND_TIME = "estest:java_made_second_time";
    private static final String LINK_ON_REMOVE = "estest:java_link_on_remove";
    private static final String REMOTE_THROWS = "estest:java_remote_throws";
    private static final String BY_TWIN_BOTH = "estest:java_by_twin_both";
    private static final String BY_TWIN_EVENT = "estest:java_by_twin_event";
    private static final String MANY_FIRST_AGAIN = "estest:java_many_first_again";
    private static final String MADE_TAG = "state.java.made";
    private static final String TWIN = "state.java.twin";
    /** How many times {@link #MADE_SECOND_TIME}'s factory was asked for one. */
    private static final AtomicInteger MAKES = new AtomicInteger();
    /** What {@link #MANY_SECOND} breaks with — made again for each test, as a throw keeps what it suppressed. */
    private static NoClassDefFoundError missingSecond;

    /** Breaks as it starts with what it is handed — an {@code Error}. */
    private static class BreaksThat implements GameplayAbility {
        private final java.util.function.Supplier<? extends Error> thrown;

        BreaksThat(java.util.function.Supplier<? extends Error> thrown) {
            this.thrown = thrown;
        }

        @Override
        public void onActivate(AbilityActivation run) {
            throw thrown.get();
        }
    }

    /** Runs until ended, and breaks as it is taken away, as a class that is not there does. */
    private static class MissingOnRemove extends Waiting {
        @Override
        public void onRemoveAbility(AbilityActivation instance) {
            throw missing("onRemoveAbility");
        }
    }

    /**
     * Ones for the fifteenth round: one made only at its second making that says everything it is told, Per Execution
     * ones that cannot be made — asked by name and by an event — one asked for by its client that cannot be made, one the
     * server starts that can be made twice and never after, and one whose cost cannot be worked out.
     */
    private static final String MADE_LATE = "estest:java_made_late";
    /** {@link #MADE_LATE}, Per Execution. */
    private static final String MADE_LATE_EACH = "estest:java_made_late_each";

    private static final String CANNOT_MAKE_EACH = "estest:java_cannot_make_each";
    private static final String CANNOT_MAKE_ASKED = "estest:java_cannot_make_asked";
    private static final String MADE_TWICE_SENT = "estest:java_made_twice_sent";
    private static final String GATE_THROWS = "estest:java_gate_throws";
    private static final String THROWING_COST = "estest:java_throwing_cost";
    private static final String THROWING_MAGNITUDE = "estest:java_throwing_magnitude";
    /** How many times {@link #MADE_LATE}'s and {@link #MADE_TWICE_SENT}'s factories were asked for one. */
    private static final AtomicInteger LATE_MAKES = new AtomicInteger();

    private static final AtomicInteger SENT_MAKES = new AtomicInteger();

    /**
     * Ones for the sixteenth round: one the server starts that its client cannot make as it is given, one whose cost
     * cannot be worked out started on a client, and one whose hooks for a task waiting on the confirm break.
     */
    private static final String MIRROR_LATE = "estest:java_mirror_late";
    /** {@link #MIRROR_LATE}, Per Execution. */
    private static final String MIRROR_LATE_EACH = "estest:java_mirror_late_each";

    private static final AtomicInteger MIRROR_EACH_MAKES = new AtomicInteger();
    private static final String GATE_THROWS_SENT = "estest:java_gate_throws_sent";
    private static final String CONFIRM_WAIT_BREAKS = "estest:java_confirm_wait_breaks";
    /** How many times {@link #MIRROR_LATE}'s factory was asked for one. */
    private static final AtomicInteger MIRROR_MAKES = new AtomicInteger();

    /** {@link Hooked}, saying too when it is asked whether an event should start it. */
    private static class HookedAsked extends Hooked {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            HOOKS.add("asked");
            HOOKED_BY.add(this);
            return true;
        }
    }

    /** Runs until ended; its hooks for a task's waiting on the confirm break — the beginning throws, the end is missing a class. */
    private static class BreaksAroundTheConfirmWait extends Waiting {
        @Override
        public void onWaitingForConfirmInputBegin(AbilityActivation run) {
            throw new IllegalStateException("a hook that breaks as a wait on the confirm begins");
        }

        @Override
        public void onWaitingForConfirmInputEnd(AbilityActivation run) {
            throw missing("onWaitingForConfirmInputEnd");
        }
    }

    /** A task with a name, doing {@code onEnd} as it is ended. */
    private static com.lowdragmc.entitystudio.runtime.ability.AbilityTask named(String name, Runnable onEnd) {
        return named(name, () -> {}, () -> {}, onEnd);
    }

    /** The same, doing {@code onConfirm} as it is confirmed from outside and {@code onCancel} as it is cancelled so. */
    private static com.lowdragmc.entitystudio.runtime.ability.AbilityTask named(
            String name, Runnable onConfirm, Runnable onCancel, Runnable onEnd) {
        return new com.lowdragmc.entitystudio.runtime.ability.AbilityTask() {
            @Override
            public String instanceName() {
                return name;
            }

            @Override
            public void externalConfirm() {
                onConfirm.run();
            }

            @Override
            public void externalCancel() {
                onCancel.run();
            }

            @Override
            public void cancel() {
                onEnd.run();
            }
        };
    }

    /**
     * What a task breaks with in the tests of tasks by name — classes of this file's own, one for each place, so what is
     * said of one is said of it alone: as it is ended, confirmed, cancelled.
     */
    private static final class TaskEndBreaks extends IllegalStateException {
        TaskEndBreaks() {
            super("a task that breaks as it is ended");
        }
    }

    private static final class TaskConfirmBreaks extends IllegalStateException {
        TaskConfirmBreaks() {
            super("a confirm that breaks");
        }
    }

    private static final class TaskCancelBreaks extends IllegalStateException {
        TaskCancelBreaks() {
            super("a cancel that breaks");
        }
    }

    /**
     * Ones for the seventeenth round: one made late that takes its own grant away as it is told it was given — Per Actor
     * and Per Execution — one made as it is given whose runs cannot be made, one made late behind a gate, and one whose
     * own On Commit Execute breaks.
     */
    private static final String REVOKES_LATE = "estest:java_revokes_late";

    private static final String REVOKES_LATE_EACH = "estest:java_revokes_late_each";
    private static final String RUN_CANNOT_MAKE = "estest:java_run_cannot_make";
    private static final String MADE_LATE_GATED = "estest:java_made_late_gated";
    private static final String COMMIT_BREAKS = "estest:java_commit_breaks";
    private static final AtomicInteger REVOKE_MAKES = new AtomicInteger();
    private static final AtomicInteger RUN_MAKES = new AtomicInteger();

    /** {@link HookedAsked}, which takes its own grant away as it is told it was given. */
    private static class RevokesAsItIsGiven extends HookedAsked {
        @Override
        public void onGiveAbility(AbilityActivation instance) {
            super.onGiveAbility(instance);
            instance.system().revokeAbility(instance.spec().handle());
        }
    }

    /** Runs until ended; its own On Commit Execute breaks, once it has said it was called. */
    private static class BreaksAsItCommits extends Waiting {
        @Override
        public void onCommitExecute(AbilityActivation run) {
            TOLD.add("hook");
            throw new IllegalStateException("an On Commit Execute that breaks");
        }
    }

    /**
     * Ones for the eighteenth round: one made late whose giving switches its body off — asked about an event — and one
     * the server starts whose client copy, made late, does that, holding a tag as it runs; and one whose factory makes
     * nothing.
     */
    private static final String SWITCHES_OFF_LATE = "estest:java_switches_off_late";

    private static final String MIRROR_SWITCHES_OFF = "estest:java_mirror_switches_off";
    private static final String MAKES_NOTHING = "estest:java_makes_nothing";
    private static final String OWNED_M = "test.owned.m";
    private static final AtomicInteger SWITCH_MAKES = new AtomicInteger();
    private static final AtomicInteger MIRROR_SWITCH_MAKES = new AtomicInteger();

    /** {@link HookedAsked}, which switches its own body off as it is told it was given. */
    private static class SwitchesOffAsItIsGiven extends HookedAsked {
        @Override
        public void onGiveAbility(AbilityActivation instance) {
            super.onGiveAbility(instance);
            instance.system().setEnabled(false);
        }
    }

    /** What a confirm callback breaks with — a class of this file's own, so what is said of it is said of it alone. */
    private static final class ConfirmBreaks extends NoClassDefFoundError {
        ConfirmBreaks() {
            super("com/example/missing/Class, reached from a confirm callback");
        }
    }

    /** What a cancel callback throws — the same. */
    private static final class CancelBreaks extends IllegalStateException {
        CancelBreaks() {
            super("a cancel callback that breaks");
        }
    }

    /**
     * Runs until ended, starting a task and binding an event that break as they are let go; every other hook it has
     * breaks as a class that is not there does — asked about an event, ended.
     */
    private static class MissingEverywhereElse extends Waiting {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            throw missing("shouldRespondToEvent");
        }

        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.beginTask(new com.lowdragmc.entitystudio.runtime.ability.AbilityTask() {
                @Override
                public void cancel() {
                    throw missing("a task's cancel");
                }
            });
            run.boundEvents().bind(AbilitySystemComponent.ON_TAG_CHANGED, run.system(), "missing", held -> () -> {
                throw missing("an unbind");
            });
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            throw missing("onEnd");
        }
    }

    /** Runs until ended — but a client's copy breaks as it starts, as a class that is not there does. */
    private static class MissingOnClient extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            if (!run.system().isAuthority()) {
                throw missing("a client's onActivate");
            }
        }
    }

    /** Ends its run from inside its On Activate, and says it went on after. */
    private static class EndsAsItStarts extends Hooked {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.end(false);
            HOOKS.add("after end");
        }
    }

    /** Takes its own grant away from inside its On Activate, and says it went on after. */
    private static class RevokesItself extends Hooked {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.system().revokeAbility(run.spec().handle());
            HOOKS.add("after revoke");
        }
    }

    /** The first time it starts it ends its run, starts again and throws; after that it only counts. */
    private static class RestartsThenThrows extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            if (RESTART_THROWS_STARTS.incrementAndGet() == 1) {
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
                throw new IllegalStateException("thrown after starting again");
            }
        }
    }

    /** Waits on something that throws as it is let go, then starts a task that says whether it was. */
    private static class LeavesABrokenWait extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            run.putLatentAction(java.util.UUID.randomUUID(), () -> {
                throw new IllegalStateException("a wait that breaks as it is let go");
            });
            left = new Recording();
            run.beginTask(left);
        }
    }

    /** Says which effect granted it, as it is given. */
    private static class RecordsItsEffect extends Waiting {
        @Override
        public void onGiveAbility(AbilityActivation instance) {
            GIVEN_BY_EFFECT.add(instance.spec().gameplayEffectHandle());
        }
    }

    /** Throws as it starts. */
    private static class ThrowsOnActivate implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            throw new IllegalStateException("thrown by what an owned tag set off");
        }
    }

    /**
     * Breaks as it starts as only an {@code Error} that is not a {@code LinkageError} does (a stack overflow) — what still
     * goes on out through the run being set up whose owned tag started it; an exception or a missing class is said and
     * kept where it started.
     */
    private static class BreaksOnActivate implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            throw new StackOverflowError("broken as what an owned tag set off started");
        }
    }

    /** Throws as it ends. */
    private static class EndsBadly extends Waiting {
        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            throw new IllegalStateException("a broken teardown");
        }
    }

    /** A task that says whether it was let go. */
    private static final class Recording implements com.lowdragmc.entitystudio.runtime.ability.AbilityTask {
        boolean cancelled;

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    /** Throws as it is given — and is given all the same. */
    private static class GiveThrows extends Swing {
        @Override
        public void onGiveAbility(AbilityActivation instance) {
            throw new IllegalStateException("a broken hook");
        }
    }

    /** Asks to start again from inside its own On End, and says what it was told. */
    private static class RestartsFromEnd extends Waiting {
        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            super.onEnd(run, cancelled);
            RESTARTED.add(run.system().tryActivateAbility(run.spec().handle()));
        }
    }

    /** Stays running, and says which run it heard commit. */
    private static class Committer extends Waiting {
        @Override
        public void onActivate(AbilityActivation run) {
            super.onActivate(run);
            STARTED.add(run);
        }

        @Override
        public void onCommitExecute(AbilityActivation run) {
            COMMITTED.add(run);
        }
    }

    /** The first time it runs it starts a task and throws; after that it only counts. */
    private static class Abandons implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            if (abandoned == null) {
                abandoned = new Recording();
                run.beginTask(abandoned);
                throw new IllegalStateException("thrown after a task was started");
            }
        }
    }

    /**
     * Says everything it is told — given, its avatar set, each run with how many runs this object has had, each end,
     * taken away — so the order and the objects are readings.
     */
    private static class Hooked implements GameplayAbility {
        /** How many runs this object has had — kept from one to the next only if the object is. */
        private int runs;

        private void told(String what) {
            HOOKS.add(what);
            HOOKED_BY.add(this);
            HOOKED_OBJECTS.add(this);
        }

        @Override
        public void onGiveAbility(AbilityActivation instance) {
            told("give");
            GameplayAbility.super.onGiveAbility(instance);
        }

        @Override
        public void onAvatarSet(AbilityActivation instance) {
            told("avatar");
        }

        @Override
        public void onActivate(AbilityActivation run) {
            runs++;
            told("activate " + runs);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            told(cancelled ? "cancel" : "end");
        }

        @Override
        public void onRemoveAbility(AbilityActivation instance) {
            told("remove");
        }
    }

    /**
     * How many times each kind of callback has run, so "it ended" has a reading.
     *
     * <p>⚠️ Static, and shared by every test here, which is only safe because <b>each of these runs
     * to completion inside one tick</b>: the fixture is built, the ability is activated and the
     * assertions are read without ever returning to the game loop. A test in this file that waited
     * for anything would have to stop sharing them.
     */
    private static final AtomicInteger ACTIVATIONS = new AtomicInteger();

    private static final AtomicInteger ENDS = new AtomicInteger();
    private static final AtomicInteger CANCELLED_ENDS = new AtomicInteger();
    private static final AtomicInteger EVENTS = new AtomicInteger();
    /** How many times an ability was asked whether to respond to an event. */
    private static final AtomicInteger ASKED = new AtomicInteger();

    /**
     * <b>The ability, as a project would write one.</b> Commit, do the thing, end — the three lines
     * the graph's {@code Commit Ability} / {@code Apply Effect} / {@code End Ability} draw.
     */
    private static class Swing implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            if (!run.commitAbility()) {
                run.end(true);
                return;
            }
            run.system().attributes().addToBase(AttributeSets.HEALTH, -1f);
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }
    }

    /** One that does not end itself — for "reaching the end of onActivate does not end it". */
    private static class Waiting implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
            if (cancelled) {
                CANCELLED_ENDS.incrementAndGet();
            }
        }
    }

    /** One whose body throws — for "a broken ability does not wedge the body for ever". */
    private static class Exploding implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            throw new IllegalStateException("an unwired pin, as a graph would throw");
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }
    }

    /** One with an event, so that "an ended ability refuses its events" has a reading. */
    private static class Listening implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }

        @Override
        public boolean onCustomScriptEvent(AbilityActivation run, String name, java.util.Map<String, Object> args) {
            EVENTS.incrementAndGet();
            return true;
        }
    }

    /** One that ends itself, so every event that starts it is a reading. */
    private static class Quick implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            ACTIVATIONS.incrementAndGet();
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            ENDS.incrementAndGet();
        }
    }

    /** One that answers only to an event of magnitude one or more. */
    private static class Picky extends Quick {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            return payload.magnitude() >= 1f;
        }
    }

    /** The same answer, from one that stays running. */
    private static class PickyStaying extends Waiting {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            return payload.magnitude() >= 1f;
        }
    }

    /** One whose answer throws. */
    private static class Touchy extends Quick {
        @Override
        public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
            ASKED.incrementAndGet();
            throw new IllegalStateException("an unwired pin, as a graph would throw");
        }
    }

    private static void register() {
        GameplayAbilities.resetForTests();
        ACTIVATIONS.set(0);
        ENDS.set(0);
        CANCELLED_ENDS.set(0);
        EVENTS.set(0);
        ASKED.set(0);
        AbilitySettings onPing = AbilitySettings.triggeredBy(AbilityTrigger.onEvent(PING));
        GameplayAbilities.define(
                SIDED,
                onPing.withSourceRequirements(new GameplayTagRequirements(
                                GameplayTagContainer.parse("team.red"),
                                GameplayTagContainer.parse("state.disguised"),
                                null))
                        .withTargetRequirements(new GameplayTagRequirements(
                                GameplayTagContainer.parse("state.exposed"), GameplayTagContainer.EMPTY, null)),
                Quick::new);
        GameplayAbilities.define(PICKY, onPing, Picky::new);
        GameplayAbilities.define(
                PICKY_GATED,
                AbilitySettings.of(
                                null,
                                new GameplayTagRequirements(
                                        GameplayTagContainer.parse(READY_TAG), GameplayTagContainer.EMPTY, null),
                                null,
                                null,
                                null,
                                "",
                                "")
                        .withTriggers(List.of(AbilityTrigger.onEvent(PING))),
                Picky::new);
        GameplayAbilities.define(
                PICKY_STAYING,
                onPing.withNet(
                        new AbilityNetSettings(null, null, true, true, false, InstancingPolicy.INSTANCED_PER_ACTOR)),
                PickyStaying::new);
        GameplayAbilities.define(TOUCHY, onPing, Touchy::new);
        GameplayAbilities.define(PLAIN, Swing::new);
        GameplayAbilities.define(WAITING, Waiting::new);
        AbilitySettings perActor = AbilitySettings.NONE.withNet(
                AbilityNetSettings.DEFAULT.withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
        GameplayAbilities.define(WAITING_ONE, perActor, Waiting::new);
        HOOKS.clear();
        HOOKED_OBJECTS.clear();
        HOOKED_BY.clear();
        GameplayAbilities.define(HOOKED_ONE, perActor, Hooked::new);
        GameplayAbilities.define(HOOKED_EACH, Hooked::new);
        STARTED.clear();
        COMMITTED.clear();
        RESTARTED.clear();
        abandoned = null;
        AbilitySettings perActorRetriggering = perActor.withNet(perActor.net().withRetriggerInstancedAbility(true));
        GameplayAbilities.define(GIVE_THROWS, GiveThrows::new);
        GameplayAbilities.define(RESTARTS_FROM_END, perActorRetriggering, RestartsFromEnd::new);
        GameplayAbilities.define(COMMITTER, Committer::new);
        GameplayAbilities.define(ABANDONS, perActor, Abandons::new);
        GameplayAbilities.define(RETRIGGERS_ONE, perActorRetriggering, Waiting::new);
        GIVEN_BY_EFFECT.clear();
        FACTORY_CALLS.set(0);
        GameplayAbilities.define(GIVE_RECORDER, RecordsItsEffect::new);
        GameplayAbilities.define(
                OWNS_TWO,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_A + "," + OWNED_B), null, null, "", ""),
                Waiting::new);
        GameplayAbilities.define(
                THROWS_ON_A, AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(OWNED_A)), BreaksOnActivate::new);
        GameplayAbilities.define(
                COUNTED,
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse(READY_TAG), GameplayTagContainer.EMPTY, null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                () -> {
                    FACTORY_CALLS.incrementAndGet();
                    return new Waiting();
                });
        GameplayAbilities.define(EVENT_ONE, onPing.withNet(perActor.net()), Waiting::new);
        GameplayAbilities.define(
                ENDS_BADLY,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(HELD_TAG), null, null, "", "")
                        .withNet(perActor.net()),
                EndsBadly::new);
        GameplayAbilities.define(LISTENING, Listening::new);
        CUT_INS.set(0);
        left = null;
        dataKey = null;
        GameplayAbilities.define(
                SET_OFF,
                AbilitySettings.of(
                        GameplayTagContainer.parse(SET_OFF_TAG),
                        null,
                        GameplayTagContainer.parse(OWNED_C + "," + OWNED_D),
                        null,
                        null,
                        "",
                        ""),
                Waiting::new);
        GameplayAbilities.define(
                SET_OFF_ONE,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_F), null, null, "", "")
                        .withNet(perActor.net()),
                Waiting::new);
        GameplayAbilities.define(
                HOOKED_OWNING,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_G), null, null, "", "")
                        .withNet(perActor.net()),
                Hooked::new);
        GameplayAbilities.define(ENDS_ON_CANCEL, EndsOnItsCancel::new);
        GameplayAbilities.define(RESTARTS_ON_CANCEL, perActor, RestartsOnItsCancel::new);
        GameplayAbilities.define(LEAVES_BROKEN_WAIT, LeavesABrokenWait::new);
        setOffRunningWhenCutIn = null;
        SECOND_TIME_STARTS.set(0);
        secondUnbound = false;
        GameplayAbilities.define(
                OWNS_H,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_H), null, null, "", ""),
                Waiting::new);
        GameplayAbilities.define(
                THROWS_SECOND_TIME,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(OWNED_H)),
                ThrowsTheSecondTime::new);
        GameplayAbilities.define(LEAVES_BROKEN_BINDING, LeavesABrokenBinding::new);
        RESTART_THROWS_STARTS.set(0);
        GameplayAbilities.define(REVOKES_ITSELF, perActor, RevokesItself::new);
        GameplayAbilities.define(
                HOOKED_OWNING_J,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_J), null, null, "", "")
                        .withNet(perActor.net()),
                Hooked::new);
        GameplayAbilities.define(
                THROWS_ON_J, AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(OWNED_J)), BreaksOnActivate::new);
        GameplayAbilities.define(RESTARTS_THEN_THROWS, perActor, RestartsThenThrows::new);
        SERVER_STARTED_MADE.set(0);
        GameplayAbilities.define(
                SERVER_STARTED,
                AbilitySettings.NONE.withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(
                        com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED)),
                () -> {
                    SERVER_STARTED_MADE.incrementAndGet();
                    return new Waiting();
                });
        GameplayAbilities.define(ENDS_AS_IT_STARTS, EndsAsItStarts::new);
        AbilitySettings serverStarted = AbilitySettings.NONE.withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(
                com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED));
        GameplayAbilities.define(BREAKS_ON_CLIENT, serverStarted, BreaksOnClient::new);
        GameplayAbilities.define(
                SERVER_OWNING_K,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_K), null, null, "", "")
                        .withNet(serverStarted.net()),
                Waiting::new);
        GameplayAbilities.define(RESTARTS_ON_CLIENT_CANCEL, perActor, RestartsOnClientCancel::new);
        TOLD.clear();
        toEnd = null;
        GameplayAbilities.define(ENDS_ANOTHER, EndsAnotherAsItEnds::new);
        GameplayAbilities.define(SERVER_ENDS_ON_CANCEL, serverStarted, EndsOnItsCancel::new);
        GameplayAbilities.define(
                WAITS_ON_PARENT,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(CHAIN_CHILD)),
                WaitsOnTheParent::new);
        GameplayAbilities.define(
                BY_PARENT,
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(LEVEL_PARENT)),
                () -> new SaysItsName("by parent"));
        GameplayAbilities.define(
                BY_CHILD,
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(LEVEL_CHILD)),
                () -> new SaysItsName("by child"));
        GameplayAbilities.define(
                BY_BOTH,
                AbilitySettings.NONE.withTriggers(
                        List.of(AbilityTrigger.onEvent(LEVEL_PARENT), AbilityTrigger.onEvent(LEVEL_CHILD))),
                () -> new SaysItsName("by both"));
        GameplayAbilities.define(
                ORDERED,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(ORDER_TAG)),
                () -> new SaysItsName("ability"));
        toStart = null;
        GameplayAbilities.define(STARTS_ANOTHER, StartsAnotherAsItEnds::new);
        GameplayAbilities.define(
                BREAKS_ON_CHILD,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(CHAIN_CHILD)),
                ThrowsOnActivate::new);
        GameplayAbilities.define(
                SAYS_ON_CHILD,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(CHAIN_CHILD)),
                () -> new SaysItsName("started by the child"));
        GameplayAbilities.define(BREAKS_ON_PING, onPing, ThrowsOnActivate::new);
        GameplayAbilities.define(SAYS_ON_PING, onPing, () -> new SaysItsName("started by the event"));
        GameplayAbilities.define(
                STARTED_AND_KEPT,
                AbilitySettings.NONE
                        .withTriggers(
                                List.of(AbilityTrigger.onTagAdded(KEPT_TAG), AbilityTrigger.whileTagPresent(KEPT_TAG)))
                        .withNet(perActor.net()),
                Waiting::new);
        GameplayAbilities.define(
                GRANTS_BY_PARENT, AbilitySettings.triggeredBy(AbilityTrigger.onEvent(LEVEL_CHILD)), GrantsAnother::new);
        GameplayAbilities.define(SERVER_ON_PING, onPing.withNet(serverStarted.net()), PickyStaying::new);
        first = new IllegalStateException("the first one thrown");
        second = new IllegalStateException("the second one thrown");
        same = new IllegalStateException("one thrown twice");
        letGoOnEnd = false;
        GameplayAbilities.define(RETRIGGER_LETS_GO, perActorRetriggering, LetsItsBodyGoAsItEnds::new);
        GameplayAbilities.define(
                SERVER_RETRIGGER_LETS_GO,
                perActorRetriggering.withNet(perActorRetriggering
                        .net()
                        .withExecutionPolicy(
                                com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED)),
                LetsItsBodyGoAsItEnds::new);
        GameplayAbilities.define(
                OWNS_FIRSTS,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(FIRSTS_TAG), null, null, "", ""),
                Waiting::new);
        AbilitySettings onFirsts = AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(FIRSTS_TAG));
        GameplayAbilities.define(FIRST_ON_TAG, onFirsts, () -> new ThrowsThat(() -> first));
        GameplayAbilities.define(SECOND_ON_TAG, onFirsts, () -> new ThrowsThat(() -> second));
        GameplayAbilities.define(FIRST_AGAIN_ON_TAG, onFirsts, () -> new ThrowsThat(() -> first));
        GameplayAbilities.define(SAYS_ON_FIRSTS, onFirsts, () -> new SaysItsName("started by the owned tag"));
        GameplayAbilities.define(
                FIRST_ON_PARENT,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(FIRSTS_PARENT)),
                () -> new ThrowsThat(() -> first));
        GameplayAbilities.define(SAME_ON_PING, onPing, () -> new ThrowsThat(() -> same));
        GameplayAbilities.define(SAME_AGAIN_ON_PING, onPing, () -> new ThrowsThat(() -> same));
        GameplayAbilities.define(
                NESTED_ON_FIRSTS,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(NESTED_TAG), null, null, "", "")
                        .withTriggers(List.of(AbilityTrigger.onTagAdded(FIRSTS_TAG))),
                Waiting::new);
        GameplayAbilities.define(
                THROWS_ON_NESTED,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(NESTED_TAG)),
                () -> new ThrowsThat(() -> second));
        GameplayAbilities.define(
                BREAKS_ON_OTHER,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(OTHER_TAG)),
                ThrowsOnActivate::new);
        GameplayAbilities.define(
                SERVER_OWNING_LETS_GO,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(LETGO_TAG), null, null, "", "")
                        .withNet(AbilityNetSettings.DEFAULT
                                .withExecutionPolicy(
                                        com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED)
                                .withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)),
                LetsItsBodyGoAsItEnds::new);
        GameplayAbilities.define(
                LINK_ON_TAG, AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(LINK_TAG)), MissingOnActivate::new);
        GameplayAbilities.define(
                SAYS_ON_LINK_TAG,
                AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(LINK_TAG)),
                () -> new SaysItsName("started by the link tag"));
        AbilitySettings onLink = AbilitySettings.triggeredBy(AbilityTrigger.onEvent(LINK_EVENT));
        GameplayAbilities.define(LINK_ON_EVENT, onLink, MissingOnActivate::new);
        GameplayAbilities.define(SAYS_ON_LINK_EVENT, onLink, () -> new SaysItsName("started by the link event"));
        GameplayAbilities.define(LINK_ON_GIVE, MissingOnGive::new);
        GameplayAbilities.define(LINK_ON_INPUT, perActor, MissingOnInput::new);
        GameplayAbilities.define(LINK_HOOKS, onLink.withNet(perActor.net()), MissingEverywhereElse::new);
        GameplayAbilities.define(LINK_ON_CLIENT, serverStarted, MissingOnClient::new);
        AbilitySettings many = AbilitySettings.of(GameplayTagContainer.parse(MANY_TAG), null, null, null, null, "", "");
        missingSecond = new NoClassDefFoundError("com/example/missing/Class, the second one thrown");
        GameplayAbilities.define(MANY_FIRST, many, () -> new ThrowsThat(() -> first));
        GameplayAbilities.define(MANY_SECOND, many, () -> new BreaksThat(() -> missingSecond));
        GameplayAbilities.define(MANY_FIRST_AGAIN, many, () -> new ThrowsThat(() -> first));
        GameplayAbilities.define(MANY_KEPT, many, Waiting::new);
        MAKES.set(0);
        GameplayAbilities.define(CANNOT_MAKE, perActor, () -> {
            throw missing("its constructor");
        });
        GameplayAbilities.define(
                MADE_SECOND_TIME, AbilitySettings.triggeredBy(AbilityTrigger.onTagAdded(MADE_TAG)), () -> {
                    if (MAKES.getAndIncrement() == 0) {
                        throw missing("its first making");
                    }
                    return new Quick();
                });
        LATE_MAKES.set(0);
        SENT_MAKES.set(0);
        GameplayAbilities.define(MADE_LATE, perActor, () -> {
            if (LATE_MAKES.getAndIncrement() == 0) {
                throw missing("its first making");
            }
            return new Hooked();
        });
        GameplayAbilities.define(MADE_LATE_EACH, () -> {
            if (LATE_MAKES.getAndIncrement() == 0) {
                throw missing("its first making");
            }
            return new HookedAsked();
        });
        MIRROR_MAKES.set(0);
        GameplayAbilities.define(
                MIRROR_LATE,
                AbilitySettings.NONE.withNet(
                        serverStarted.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)),
                () -> {
                    if (MIRROR_MAKES.getAndIncrement() == 1) {
                        throw missing("its making as the client is given it");
                    }
                    return new Hooked();
                });
        MIRROR_EACH_MAKES.set(0);
        GameplayAbilities.define(MIRROR_LATE_EACH, serverStarted, () -> {
            if (MIRROR_EACH_MAKES.getAndIncrement() == 1) {
                throw missing("its making as the client is given it");
            }
            return new Hooked();
        });
        GameplayAbilities.define(
                GATE_THROWS_SENT,
                AbilitySettings.of(null, null, null, null, null, THROWING_COST, "")
                        .withNet(serverStarted.net()),
                Waiting::new);
        GameplayAbilities.define(CONFIRM_WAIT_BREAKS, BreaksAroundTheConfirmWait::new);
        REVOKE_MAKES.set(0);
        RUN_MAKES.set(0);
        GameplayAbilities.define(REVOKES_LATE, perActor, () -> {
            if (REVOKE_MAKES.getAndIncrement() == 0) {
                throw missing("its first making");
            }
            return new RevokesAsItIsGiven();
        });
        GameplayAbilities.define(REVOKES_LATE_EACH, () -> {
            if (REVOKE_MAKES.getAndIncrement() == 0) {
                throw missing("its first making");
            }
            return new RevokesAsItIsGiven();
        });
        GameplayAbilities.define(RUN_CANNOT_MAKE, () -> {
            if (RUN_MAKES.getAndIncrement() >= 1) {
                throw missing("a run's making");
            }
            return new Waiting();
        });
        GameplayAbilities.define(
                MADE_LATE_GATED,
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.parse(BLOCKING_TAG), null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                () -> {
                    if (LATE_MAKES.getAndIncrement() == 0) {
                        throw missing("its first making");
                    }
                    return new Hooked();
                });
        GameplayAbilities.define(
                COMMIT_BREAKS, AbilitySettings.of(null, null, null, null, null, COST_REF, ""), BreaksAsItCommits::new);
        SWITCH_MAKES.set(0);
        GameplayAbilities.define(SWITCHES_OFF_LATE, () -> {
            if (SWITCH_MAKES.getAndIncrement() == 0) {
                throw missing("its first making");
            }
            return new SwitchesOffAsItIsGiven();
        });
        MIRROR_SWITCH_MAKES.set(0);
        GameplayAbilities.define(
                MIRROR_SWITCHES_OFF,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(OWNED_M), null, null, "", "")
                        .withNet(serverStarted.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR)),
                () -> {
                    int made = MIRROR_SWITCH_MAKES.getAndIncrement();
                    if (made == 1) {
                        throw missing("its making as the client is given it");
                    }
                    return made == 0 ? new Hooked() : new SwitchesOffAsItIsGiven();
                });
        GameplayAbilities.define(MAKES_NOTHING, () -> null);
        GameplayAbilities.define(CANNOT_MAKE_EACH, () -> {
            throw missing("its constructor, each time");
        });
        GameplayAbilities.define(CANNOT_MAKE_ASKED, perActor, () -> {
            throw missing("its constructor, as its client asks");
        });
        GameplayAbilities.define(MADE_TWICE_SENT, serverStarted, () -> {
            if (SENT_MAKES.getAndIncrement() >= 2) {
                throw missing("its third making");
            }
            return new Waiting();
        });
        GameplayAbilities.define(
                GATE_THROWS, AbilitySettings.of(null, null, null, null, null, THROWING_COST, ""), Waiting::new);
        GameplayAbilities.define(LINK_ON_REMOVE, MissingOnRemove::new);
        GameplayAbilities.define(REMOTE_THROWS, ThrowsOnActivate::new);
        GameplayAbilities.define(
                BY_TWIN_BOTH,
                AbilitySettings.NONE.withTriggers(
                        List.of(AbilityTrigger.onTagAdded(TWIN), AbilityTrigger.onEvent(TWIN))),
                Quick::new);
        GameplayAbilities.define(BY_TWIN_EVENT, AbilitySettings.triggeredBy(AbilityTrigger.onEvent(TWIN)), Quick::new);
        GameplayAbilities.define(
                UNSET_TRIGGER,
                AbilitySettings.NONE.withTriggers(
                        List.of(new AbilityTrigger(GameplayTag.NONE, AbilityTrigger.Source.GAMEPLAY_EVENT))),
                Quick::new);
        GameplayAbilities.define(
                CUTS_IN,
                AbilitySettings.of(null, null, null, GameplayTagContainer.parse(SET_OFF_TAG), null, "", "")
                        .withTriggers(List.of(AbilityTrigger.onTagAdded(OWNED_C))),
                CutsIn::new);
        GameplayAbilities.define(GOES_WITH_BODY, GoesWithItsBody::new);
        GameplayAbilities.define(LEAVES_BROKEN_TASK, LeavesABrokenTask::new);
        GameplayAbilities.define(THROWS_WAITING, ThrowsWaitingForData::new);
        // ⚠️ Both hold the same tag, and neither ends itself — which is the only shape in which a
        // count of two is reachable, and therefore the only one in which a double removal shows.
        GameplayAbilities.define(
                EXPLODING,
                AbilitySettings.of(null, null, GameplayTagContainer.parse(HELD_TAG), null, null, "", ""),
                Exploding::new);
        for (String ref : List.of(HOLDER_A, HOLDER_B)) {
            GameplayAbilities.define(
                    ref,
                    AbilitySettings.of(null, null, GameplayTagContainer.parse(HELD_TAG), null, null, "", ""),
                    Waiting::new);
        }
        // ⚠️ The settings are registered WITH it — Unreal's class defaults are set in the C++
        // constructor, and an ability that needed a companion asset to say what it costs would not
        // really be written in Java.
        GameplayAbilities.define(COSTLY, AbilitySettings.of(null, null, null, null, null, COST_REF, ""), Swing::new);
        GameplayAbilities.define(
                GATED,
                AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.parse(BLOCKING_TAG), null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                Swing::new);
        GameplayAbilities.define(
                OPENER,
                AbilitySettings.of(
                        GameplayTagContainer.parse("ability.swing.opener"),
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.parse(CHAIN_TAG), null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                Waiting::new);
        GameplayAbilities.define(
                FOLLOW_UP,
                AbilitySettings.of(
                        GameplayTagContainer.parse("ability.swing.follow_up"),
                        new GameplayTagRequirements(
                                GameplayTagContainer.parse(CHAIN_TAG), GameplayTagContainer.EMPTY, null),
                        null,
                        null,
                        null,
                        "",
                        ""),
                Waiting::new);
        GameplayAbilities.define(
                UNRELATED,
                AbilitySettings.of(GameplayTagContainer.parse("ability.cast"), null, null, null, null, "", ""),
                Waiting::new);
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, AbilitySystemComponent system) {}

    private static Fixture body(GameTestHelper helper, String... granted) {
        register();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> null),
                ref -> COST_REF.equals(ref)
                        ? EffectDef.instant(COST_REF, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -4f))
                        : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(granted));
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);
        return new Fixture(pig, system);
    }

    private static int handle(Fixture f, String ref) {
        var spec = f.system.abilityNamed(ref);
        return spec == null ? -1 : spec.handle();
    }

    /**
     * ⭐ <b>The exit gate.</b> An ability nobody drew is granted by reference, activates, pays,
     * changes the world and ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWrittenInJavaIsGrantedAndRuns(GameTestHelper helper) {
        Fixture f = body(helper, PLAIN);
        int handle = handle(f, PLAIN);
        assertTrue(helper, "it was granted by reference, like any other", handle > 0);

        assertTrue(helper, "and it activated", f.system.tryActivateAbility(handle));

        assertEq(helper, "its body ran once", 1f, ACTIVATIONS.get(), EPS);
        assertEq(helper, "it took a health", 19f, f.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "and its On End ran", 1f, ENDS.get(), EPS);
        assertEq(helper, "as a completion, not a cancellation", 0f, CANCELLED_ENDS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Reaching the end of {@code onActivate} does not end it</b> — Unreal's contract, and the
     * reason is waiting. An ability that ended when its body returned could not wait for anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void returningFromOnActivateDoesNotEndIt(GameTestHelper helper) {
        Fixture f = body(helper, WAITING_ONE);
        int handle = handle(f, WAITING_ONE);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));

        assertEq(helper, "and nothing has ended", 0f, ENDS.get(), EPS);
        assertTrue(
                helper,
                "it is still running",
                f.system.abilityNamed(WAITING_ONE).isActive());
        // a Per Actor ability runs one at a time, so a run that is still going refuses the next
        assertTrue(helper, "so a second press is refused", !f.system.tryActivateAbility(handle));
        assertEq(helper, "and the body did not run twice", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /** And it can be cancelled from outside, which its {@code On End} is told about. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneStillRunningCanBeCancelledAndIsToldSo(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);
        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));

        assertTrue(helper, "and it was cancelled", f.system.endAbility(handle, true));

        assertEq(helper, "its On End ran", 1f, ENDS.get(), EPS);
        assertEq(helper, "and knew it was a cancellation", 1f, CANCELLED_ENDS.get(), EPS);
        assertTrue(helper, "and it can run again afterwards", f.system.tryActivateAbility(handle));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>The cost is checked before it is entered and paid when it commits</b> — the same
     * two-step the graph gets, from the same settings, declared in Java.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsCostIsCheckedAndPaidLikeAnyOthers(GameTestHelper helper) {
        Fixture f = body(helper, COSTLY);
        int handle = handle(f, COSTLY);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        assertEq(helper, "and paid", 16f, f.system.attribute(AttributeSets.STAMINA), EPS);

        // ⚠️ Four left and the cost is four: the fifth must be refused BEFORE the body runs.
        f.system.attributes().setBase(AttributeSets.STAMINA, 2f);
        int before = ACTIVATIONS.get();
        assertTrue(helper, "and is refused when it cannot pay", !f.system.tryActivateAbility(handle));
        assertEq(helper, "without its body running at all", before, ACTIVATIONS.get(), EPS);
        assertEq(helper, "and without charging", 2f, f.system.attribute(AttributeSets.STAMINA), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ And the tag gates, declared in Java, are checked in the same place — an ability blocked by
     * {@code state.stunned} does not get to run its first line.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsTagGatesAreCheckedBeforeItIsEntered(GameTestHelper helper) {
        Fixture f = body(helper, GATED);
        int handle = handle(f, GATED);
        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BLOCKING_TAG));

        assertTrue(helper, "it is refused while stunned", !f.system.tryActivateAbility(handle));
        assertEq(helper, "and its body never ran", 0f, ACTIVATIONS.get(), EPS);

        f.system.removeLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BLOCKING_TAG));
        assertTrue(helper, "and runs once it is not", f.system.tryActivateAbility(handle));
        assertEq(helper, "with its body running", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>By tag: what the abilities are, not which</b> — Unreal's {@code TryActivateAbilitiesByTag}. Two
     * abilities under {@code ability.swing} choose between themselves by a chain tag: only the one whose
     * requirements hold is tried, the one under another tag is never touched, and nothing is found by no tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abilitiesByTagStartOnlyThoseUnderItWhoseTagsHold(GameTestHelper helper) {
        Fixture f = body(helper, OPENER, FOLLOW_UP, UNRELATED);
        var swing = GameplayTagContainer.parse("ability.swing");

        assertTrue(
                helper,
                "nothing is found by no tags",
                !f.system.tryActivateAbilitiesByTag(GameplayTagContainer.EMPTY, true));
        assertTrue(helper, "a swing starts", f.system.tryActivateAbilitiesByTag(swing, true));
        assertTrue(
                helper,
                "and it is the opener, whose tags hold",
                f.system.abilityNamed(OPENER).isActive()
                        && !f.system.abilityNamed(FOLLOW_UP).isActive());
        assertTrue(
                helper,
                "and nothing under another tag",
                !f.system.abilityNamed(UNRELATED).isActive());

        f.system.endAbility(handle(f, OPENER), false);
        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CHAIN_TAG));
        assertTrue(helper, "chained, a swing starts again", f.system.tryActivateAbilitiesByTag(swing, true));
        assertTrue(
                helper,
                "and now it is the follow-up",
                f.system.abilityNamed(FOLLOW_UP).isActive()
                        && !f.system.abilityNamed(OPENER).isActive());
        assertTrue(
                helper,
                "a tag must be carried whole: ability.swing.opener finds only the opener",
                f
                        .system
                        .activatableAbilitiesWithAllTags(GameplayTagContainer.parse("ability.swing.opener"), false)
                        .stream()
                        .allMatch(spec -> OPENER.equals(spec.def().id())));
        f.system.removeLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CHAIN_TAG));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A registration is not shadowed by a file.</b> The library answers for the same
     * reference, and the registry must win.
     *
     * <h3>⚠️⚠️⚠️ What this test asserts, and what it used to assert by mistake</h3>
     *
     * <p>It used to name {@code PLAIN}, let the library offer a graph-less def under that name, and
     * assert "its body ran". <b>That passes either way</b>, and a mutation proved it: which
     * {@code AbilityDef} wins decides the <i>settings</i>, while which <i>body</i> runs is decided
     * separately by {@code AbilityActivation.of}, which asks the registry itself. So the reading was
     * of something the precedence does not control.
     *
     * <p>⇒ The reading is now the <b>cost</b>. {@code COSTLY} is registered with one; the library
     * offers a same-named def with none. If a file could shadow a registration, the swing would be
     * free — and "the ability worked" would still be true, which is exactly why that is not the
     * question to ask.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetCannotShadowARegisteredAbility(GameTestHelper helper) {
        register();
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withAbilities(
                withEffects(
                        clipLibrary(ref -> null, ref -> null),
                        ref -> COST_REF.equals(ref)
                                ? EffectDef.instant(
                                        COST_REF, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -4f))
                                : null),
                // the impostor: same name, no gates at all
                ref -> COSTLY.equals(ref) ? AbilityDef.of(COSTLY, null, AbilitySettings.NONE) : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAbilityRefs(List.of(COSTLY));
            root.addComponent(system);
        });
        var system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(pig);

        var spec = system.abilityNamed(COSTLY);
        assertTrue(helper, "it was granted", spec != null);
        float before = system.attribute(AttributeSets.STAMINA);
        assertTrue(helper, "and it runs", system.tryActivateAbility(spec.handle()));
        assertEq(helper, "its body ran", 1f, ACTIVATIONS.get(), EPS);
        assertEq(
                helper,
                "and it was charged what the REGISTRATION says, not what the file says",
                before - 4f,
                system.attribute(AttributeSets.STAMINA),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability whose body throws does not wedge the body for ever.</b>
     *
     * <p>{@code tryActivateAbility} adds the owned tags, applies the cancel/block sets and marks the
     * grant running, and only then calls {@code activation.start()} — with <b>no try/finally</b>.
     * A graph that threw (an unwired pin is enough) left every one of those in place: the tag stayed
     * on the body for the rest of its life, everything blocked by that tag stayed blocked, and
     * {@code spec.isActive()} stayed true so the ability could never be activated again.
     *
     * <p>⚠️ The asymmetry is what gave it away — {@code AbilityActivation.end} already guards
     * {@code onEnd} with a finally, so nobody decided that start should not be guarded.
     *
     * <p>⚠️⚠️ The exception still propagates. Swallowing it would turn "a node in your ability is
     * broken" into "your ability quietly does nothing", which is the failure mode this whole layer
     * keeps being bitten by. What is fixed is the wreckage it left behind, not the noise it makes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWhoseBodyThrowsLetsGoOfWhatItWasHolding(GameTestHelper helper) {
        Fixture f = body(helper, EXPLODING);
        GameplayTag held = GameplayTag.of(HELD_TAG);
        int handle = handle(f, EXPLODING);

        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            threw = true;
        }

        assertTrue(helper, "the body threw, as a broken graph would", threw);
        assertEq(helper, "and it did run", 1f, ACTIVATIONS.get(), EPS);
        assertTrue(helper, "⚠️ the tag it was holding is back", !f.system.hasTag(held));
        assertTrue(
                helper,
                "and the grant is ready again rather than stuck running",
                !f.system.ability(handle).isActive());

        // the proof that "ready again" is not just a flag: it can actually be activated
        boolean second = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            second = true;
        }
        assertTrue(helper, "so a second press reaches it at all", second);
        assertEq(helper, "and ran it again", 2f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Ending one ability does not take a tag another one is still holding.</b>
     *
     * <p>{@code finish(handle)} ran <b>twice</b> for every end: {@code endAbility} calls
     * {@code activation.end(…)}, which calls back into {@code onActivationEnded} → {@code finish},
     * and then calls {@code finish} itself. Its javadoc said "Safe to call twice" and it was not —
     * {@code activations.remove} and {@code setActive(false)} are idempotent, the
     * {@code removeLooseTag} loop is not.
     *
     * <p>⚠️ Invisible with one holder, because the count container clamps at zero. It only shows
     * when the count is two or more — i.e. exactly when the tag is doing something.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingOneAbilityDoesNotTakeAnothersOwnedTag(GameTestHelper helper) {
        Fixture f = body(helper, HOLDER_A, HOLDER_B);
        GameplayTag held = GameplayTag.of(HELD_TAG);

        assertTrue(helper, "the first runs", f.system.tryActivateAbility(handle(f, HOLDER_A)));
        assertTrue(helper, "and the second", f.system.tryActivateAbility(handle(f, HOLDER_B)));
        assertEq(helper, "two holders, two counts", 2f, f.system.tagCount(held), EPS);

        f.system.endAbility(handle(f, HOLDER_A), false);

        assertEq(helper, "ending one gives back exactly one", 1f, f.system.tagCount(held), EPS);
        assertTrue(helper, "so the one still running keeps its tag", f.system.hasTag(held));

        f.system.endAbility(handle(f, HOLDER_B), false);
        assertEq(helper, "and ending the other gives back the last", 0f, f.system.tagCount(held), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability that has ended does not answer its own events.</b>
     *
     * <p>Unreal's rule, and ours: {@code end()} is the point after which a cast cannot do anything
     * else, which is what makes cancelling one mean something. An event arriving afterwards — a
     * montage callback, a hit, another ability calling it — must find it closed.
     *
     * <p>⚠️ This test exists because <b>two mutations survived without it</b>: removing the gate on
     * either route changed nothing any test could see. The gate had been carefully written, moved
     * intact through a refactor, and never once read.
     *
     * <p>⚠️⚠️ The two routes answer differently <b>on purpose</b> and that is asserted here too: a
     * graph knows its events up front, so it can still say "yes I have one, but I did not run it";
     * a Java ability cannot — {@code onCustomScriptEvent} <i>is</i> the lookup — so it reports "not handled".
     * See {@code AbilityBody#onCustomScriptEvent}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndedAbilityRefusesItsOwnEvents(GameTestHelper helper) {
        Fixture f = body(helper, LISTENING);
        int handle = handle(f, LISTENING);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        var run = f.system.activation(handle);
        assertTrue(helper, "and it is still running", run != null && !run.hasEnded());
        assertTrue(helper, "an event reaches it while it runs", run.callCustomScriptEvent("ping", null));
        assertEq(helper, "and was delivered", 1f, EVENTS.get(), EPS);

        run.end(true);

        assertTrue(helper, "after it ends the event is refused", !run.callCustomScriptEvent("ping", null));
        assertEq(helper, "and nothing else was delivered", 1f, EVENTS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One instance per activation</b> for a Per Execution ability — Unreal's default — so an ability
     * may keep per-cast state in fields. A registry that handed out one shared object would make two
     * casts tread on each other, which is the kind of thing that only shows up under load.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachActivationGetsItsOwnInstance(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);

        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        Object first = f.system.activation(handle).written();
        assertTrue(helper, "it ended", f.system.endAbility(handle, false));
        assertTrue(helper, "and again", f.system.tryActivateAbility(handle));
        Object second = f.system.activation(handle).written();

        assertTrue(helper, "both casts had an ability object", first != null && second != null);
        assertTrue(helper, "and they are not the same one", first != second);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Per Actor Java ability is one object for the grant</b> — made as it is granted and told so
     * ({@code OnGiveAbility}, which tells {@code OnAvatarSet}: {@code GameplayAbility.cpp:2009-2018}), run again and
     * again with its fields kept, and told it was taken away only after its run has been ended — not cancelled —
     * ({@code AbilitySystemComponent_Abilities.cpp:645-650}, then {@code :675-680}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorJavaAbilityIsOneObjectForItsGrant(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_ONE);
        int handle = handle(f, HOOKED_ONE);
        assertTrue(helper, "it was given, and its avatar set", HOOKS.equals(List.of("give", "avatar")));

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and ends", f.system.endAbility(handle, false));
        assertTrue(helper, "and runs again", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "⭐ remembering its first run",
                HOOKS.get(HOOKS.size() - 1).equals("activate 2"));

        assertTrue(helper, "it is taken away while it runs", f.system.revokeAbility(handle));
        assertTrue(
                helper,
                "⚠️ its run ended first — not cancelled — and then it was told",
                HOOKS.equals(List.of("give", "avatar", "activate 1", "end", "activate 2", "end", "remove")));
        assertEq(helper, "all on one object", 1f, HOOKED_OBJECTS.size(), EPS);
        helper.succeed();
    }

    /**
     * And a Per Execution one is a new object for every run, while what is told before any run exists — given, taken
     * away — is told on one made for the grant, as Unreal tells its class default object
     * ({@code AbilitySystemComponent_Abilities.cpp:580-589}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionJavaAbilityIsANewObjectForEveryRun(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_EACH);
        int handle = handle(f, HOOKED_EACH);
        assertTrue(helper, "it was given, and its avatar set", HOOKS.equals(List.of("give", "avatar")));

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and ends", f.system.endAbility(handle, false));
        assertTrue(helper, "and runs again", f.system.tryActivateAbility(handle));
        assertTrue(helper, "⭐ from its defaults", HOOKS.get(HOOKS.size() - 1).equals("activate 1"));
        assertTrue(helper, "it is taken away while it runs", f.system.revokeAbility(handle));
        assertTrue(
                helper,
                "its run ended, and then it was told",
                HOOKS.equals(List.of("give", "avatar", "activate 1", "end", "activate 1", "end", "remove")));
        assertEq(helper, "the grant's object and one for each run", 3f, HOOKED_OBJECTS.size(), EPS);
        assertTrue(
                helper,
                "⚠️ taken away on the object it was given on, not a run's",
                HOOKED_BY.get(0) == HOOKED_BY.get(HOOKED_BY.size() - 1)
                        && HOOKED_BY.get(0) != HOOKED_BY.get(2)
                        && HOOKED_BY.get(0) != HOOKED_BY.get(4));
        helper.succeed();
    }

    /** <b>A body that is gone tells its abilities they were taken away</b> — Unreal's ClearAllAbilities as the component is destroyed. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyThatIsGoneTellsItsAbilitiesTheyWereTakenAway(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_ONE);
        assertTrue(helper, "it was given", HOOKS.equals(List.of("give", "avatar")));
        f.system.owner().tree().destroy();
        assertTrue(helper, "⭐ and is taken away as its body goes", HOOKS.equals(List.of("give", "avatar", "remove")));
        f.pig.discard();
        helper.succeed();
    }

    /** <b>A hook that throws is said once and the grant stands</b> — what the body does about being given is not what makes it given. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGiveThatThrowsLeavesTheGrantStanding(GameTestHelper helper) {
        Fixture f = body(helper, GIVE_THROWS);
        int handle = handle(f, GIVE_THROWS);
        assertTrue(helper, "it is granted", handle > 0);
        assertTrue(helper, "and runs", f.system.tryActivateAbility(handle) && ACTIVATIONS.get() == 1);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Actor ability that retriggers is not started again from inside its own On End</b> — the instance is
     * still unwinding the run it would be restarted over; once that run has gone it starts as ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetriggerFromItsOwnEndIsRefused(GameTestHelper helper) {
        Fixture f = body(helper, RESTARTS_FROM_END);
        int handle = handle(f, RESTARTS_FROM_END);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "it is ended", f.system.endAbility(handle, false));
        assertTrue(helper, "⭐ its On End asked to start again and was refused", RESTARTED.equals(List.of(false)));
        assertTrue(helper, "nothing runs", !f.system.ability(handle).isActive());
        assertTrue(helper, "and it starts as ever once its run has gone", f.system.tryActivateAbility(handle));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A retrigger does not start a grant its end took away</b> — Remove After Activation goes as its last run ends,
     * and the run the retrigger ended was that.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetriggerDoesNotStartAGrantItsEndTookAway(GameTestHelper helper) {
        Fixture f = body(helper, RETRIGGERS_ONE);
        int handle = handle(f, RETRIGGERS_ONE);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        f.system.setRemoveAbilityOnEnd(handle);
        // as an event or a tag trigger asks — past Try Activate Ability's own refusal of a grant marked to go
        assertTrue(
                helper,
                "asked again, it is refused",
                !f.system.internalTryActivateAbility(
                        handle, com.lowdragmc.entitystudio.core.ability.PredictionKey.NONE, null));
        assertTrue(
                helper,
                "⭐ its run ended, and the grant went with it",
                ENDS.get() == 1 && f.system.ability(handle) == null);
        assertEq(helper, "nothing started on it", 1f, ACTIVATIONS.get(), EPS);
        assertTrue(
                helper,
                "and nothing is left running",
                f.system.activations(handle).isEmpty());
        helper.succeed();
    }

    /** <b>A commit runs its own run's On Commit Execute</b> — a Per Execution grant may have several runs going. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCommitRunsItsOwnRunsCommitExecute(GameTestHelper helper) {
        Fixture f = body(helper, COMMITTER);
        int handle = handle(f, COMMITTER);
        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);
        assertEq(helper, "two runs", 2f, STARTED.size(), EPS);

        assertTrue(helper, "the first commits", STARTED.get(0).commitAbility());
        assertTrue(helper, "⭐ and the first heard it, not the newest", COMMITTED.equals(List.of(STARTED.get(0))));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A run whose start threw lets go of what it set going</b> — a Per Actor instance runs again, and a task
     * its first run started would otherwise fire into the next.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunWhoseStartThrewLetsGoOfItsTasks(GameTestHelper helper) {
        Fixture f = body(helper, ABANDONS);
        int handle = handle(f, ABANDONS);
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            threw = true;
        }
        assertTrue(helper, "its start threw", threw && abandoned != null);
        assertTrue(helper, "⭐ the task it started was let go", abandoned.cancelled);
        assertTrue(
                helper,
                "the instance holds no task of it",
                !f.system.primaryInstance(handle).hasTask(abandoned));
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        assertTrue(helper, "it runs again", f.system.tryActivateAbility(handle) && ACTIVATIONS.get() == 2);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A grant taken away while it runs is told so once</b>, even when its run going is what Remove After Activation
     * waited for — the end inside the revoke does not start a second one (Unreal's {@code PendingRemove}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRevokeInsideItsOwnEndIsToldOnce(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_EACH);
        int handle = handle(f, HOOKED_EACH);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        f.system.setRemoveAbilityOnEnd(handle);
        assertTrue(helper, "⭐ taken away, and the revoke says so", f.system.revokeAbility(handle));
        assertEq(
                helper, "told once", 1f, HOOKS.stream().filter("remove"::equals).count(), EPS);
        assertTrue(helper, "and gone", f.system.ability(handle) == null);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A run cut short while its owned tags go on takes off only those it put on</b> — the first one set off an
     * ability that broke as only an {@code Error} that is not a {@code LinkageError} does (an exception or a missing
     * class is said and kept where the tag started it), the second never went on, and the second's count belongs to
     * whoever else holds it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunCutShortTakesOffOnlyTheTagsItPutOn(GameTestHelper helper) {
        Fixture f = body(helper, OWNS_TWO, THROWS_ON_A);
        GameplayTag b = GameplayTag.of(OWNED_B);
        f.system.addLooseTag(b);
        int handle = handle(f, OWNS_TWO);
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (StackOverflowError expected) {
            threw = true;
        }
        assertTrue(helper, "what its first tag set off threw", threw);
        assertTrue(helper, "the run is over", !f.system.ability(handle).isActive());
        assertTrue(helper, "its first tag came off", !f.system.hasTag(GameplayTag.of(OWNED_A)));
        assertEq(helper, "⭐ and the second's other holder kept it", 1, f.system.tagCount(b));
        helper.succeed();
    }

    /**
     * <b>A refused press builds nothing</b> — Unreal asks the class default object and makes a Per Execution run's
     * instance only after {@code CanActivateAbility} ({@code AbilitySystemComponent_Abilities.cpp:1915-1919}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRefusedPressBuildsNothing(GameTestHelper helper) {
        Fixture f = body(helper, COUNTED);
        int handle = handle(f, COUNTED);
        int made = FACTORY_CALLS.get();
        assertTrue(helper, "refused: it lacks the tag", !f.system.tryActivateAbility(handle));
        assertEq(helper, "⭐ and nothing was made for it", made, FACTORY_CALLS.get());
        f.system.addLooseTag(GameplayTag.of(READY_TAG));
        assertTrue(helper, "with the tag it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "on one made for the run", made + 1, FACTORY_CALLS.get());
        helper.succeed();
    }

    /** <b>A run's event goes as it ends</b> — Unreal resets {@code CurrentEventData} in {@code EndAbility} ({@code :897-900}). */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsEventGoesAsItEnds(GameTestHelper helper) {
        Fixture f = body(helper, EVENT_ONE);
        int handle = handle(f, EVENT_ONE);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 3f));
        var kept = f.system.primaryInstance(handle);
        assertTrue(helper, "running, it has the event that started it", kept.getTriggeringEventData() != null);
        f.system.endAbility(handle);
        assertTrue(helper, "⭐ ended, the instance no longer has it", kept.getTriggeringEventData() == null);
        helper.succeed();
    }

    /**
     * <b>A grant an effect makes knows its effect by the time it is given</b> — Unreal links the handle inside
     * {@code OnGiveAbility} ({@code AbilitySystemComponent_Abilities.cpp:560-575}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantKnowsItsEffectAsItIsGiven(GameTestHelper helper) {
        Fixture f = body(helper);
        EffectDef granting = EffectDef.builder("estest:java_grants_recorder")
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantAbilities(
                        List.of(com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantAbilities.AbilityGrant.of(
                                GIVE_RECORDER))))
                .build();
        int effect = f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(granting), 0);
        assertTrue(helper, "the effect is on", effect > 0);
        assertTrue(helper, "⭐ the grant was given knowing it", GIVEN_BY_EFFECT.equals(List.of(effect)));
        helper.succeed();
    }

    /** <b>A teardown that throws still ends the run</b> — its tag comes off, and the grant can be taken away. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTeardownThatThrowsStillEndsTheRun(GameTestHelper helper) {
        Fixture f = body(helper, ENDS_BADLY);
        int handle = handle(f, ENDS_BADLY);
        assertTrue(
                helper,
                "it runs, holding its tag",
                f.system.tryActivateAbility(handle) && f.system.hasTag(GameplayTag.of(HELD_TAG)));
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(
                helper,
                "⭐ its On End threw, and the run is over all the same",
                ENDS.get() == 1 && !f.system.ability(handle).isActive() && !f.system.hasTag(GameplayTag.of(HELD_TAG)));
        assertTrue(helper, "it runs again", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and taken away while it runs, it goes",
                f.system.revokeAbility(handle) && f.system.ability(handle) == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>The owner's client gives itself the grant as the server's arrives</b> — Unreal's {@code PostReplicatedAdd}
     * calls {@code OnGiveAbility} there too, which makes a Per Actor grant's instance.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theOwnersClientGivesItselfTheGrant(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Copy owner = AbilityCopies.loaded(new AbilityCopies.Copy(true));
        int handle = server.grantAbility(GameplayAbilities.def(HOOKED_ONE), 1);
        assertTrue(helper, "the server's grant was given", HOOKS.equals(List.of("give", "avatar")));
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner has the grant", owner.ability(handle) != null);
        assertTrue(
                helper,
                "⭐ with its own instance",
                owner.primaryInstance(handle) != null
                        && owner.primaryInstance(handle) != server.primaryInstance(handle));
        assertTrue(helper, "and gave itself the grant", HOOKS.equals(List.of("give", "avatar", "give", "avatar")));

        server.revokeAbility(handle);
        AbilityCopies.tell(server, owner);
        assertTrue(
                helper,
                "taken away on both",
                owner.ability(handle) == null
                        && HOOKS.equals(List.of("give", "avatar", "give", "avatar", "remove", "remove")));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A run is not cancelled by what its own setting up set off</b> — its owned tag starts an ability whose cancel
     * set names it, and it begins all the same, as in Unreal: counted active only once its owned tags and its cancel and
     * block sets are on ({@code ActiveCount++}, {@code GameplayAbility.cpp:1012}), "otherwise the ability runs the risk
     * of cancelling itself inadvertently before it completely activates" ({@code :1001}) — a cancel finds the grant not
     * running ({@code AbilitySystemComponent_Abilities.cpp:1334}). It used to be counted first, and was cancelled before
     * its body was reached.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunIsNotCancelledByWhatItsOwnSettingUpSetOff(GameTestHelper helper) {
        Fixture f = body(helper, SET_OFF, CUTS_IN);
        int handle = handle(f, SET_OFF);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "its owned tag started the other one", 1, CUT_INS.get());
        assertEq(helper, "⭐ while it was not counted running yet", Boolean.FALSE, setOffRunningWhenCutIn);
        assertTrue(
                helper,
                "⭐ so that one's cancel set did not reach it: it began",
                ACTIVATIONS.get() == 1 && ENDS.get() == 0);
        assertTrue(
                helper,
                "and runs, holding both its tags",
                f.system.ability(handle).isActive()
                        && f.system.hasTag(GameplayTag.of(OWNED_C))
                        && f.system.hasTag(GameplayTag.of(OWNED_D)));
        assertTrue(
                helper, "beside the other", f.system.ability(handle(f, CUTS_IN)).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>An end asked of a run while it is being set up is refused</b> — Unreal's {@code IsEndAbilityValid} refuses an
     * ability whose spec is not counted active yet ({@code GameplayAbility.cpp:791-797}). It begins, and can be ended once
     * it runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndAskedOfARunBeingSetUpIsRefused(GameTestHelper helper) {
        Fixture f = body(helper, SET_OFF_ONE);
        int handle = handle(f, SET_OFF_ONE);
        boolean[] ended = {true};
        f.system.addTagListener(
                GameplayTag.of(OWNED_F),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        ended[0] = f.system.primaryInstance(handle).end(false);
                    }
                });
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertTrue(helper, "⭐ the end asked as its tag went on was refused", !ended[0]);
        assertTrue(
                helper,
                "and it began",
                ACTIVATIONS.get() == 1
                        && ENDS.get() == 0
                        && f.system.ability(handle).isActive());
        assertTrue(
                helper, "it ends once it runs", f.system.primaryInstance(handle).end(false) && ENDS.get() == 1);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A revoke made while a run is being set up waits for it to begin</b> — Unreal locks the ability list over the
     * whole activation ({@code AbilitySystemComponent_Abilities.cpp:1723-1724}) and a {@code ClearAbility} inside waits for
     * the lock ({@code :516-524}): the run begins, is ended as the grant goes, and the ability is told it was taken away —
     * in that order.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRevokeMadeWhileARunIsSetUpWaitsForItToBegin(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_OWNING);
        int handle = handle(f, HOOKED_OWNING);
        boolean[] revoked = {false};
        f.system.addTagListener(
                GameplayTag.of(OWNED_G),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        revoked[0] = f.system.revokeAbility(handle);
                    }
                });
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertTrue(helper, "the revoke made as its tag went on was taken", revoked[0]);
        assertEq(
                helper,
                "⭐ it began, was ended, and was told it was taken away",
                List.of("give", "avatar", "activate 1", "end", "remove"),
                HOOKS);
        assertTrue(
                helper,
                "and the grant is gone, with its tag",
                f.system.ability(handle) == null && !f.system.hasTag(GameplayTag.of(OWNED_G)));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A body that goes while a run is being set up does not begin it</b> — the grant went with it, and the run is
     * given up on: no body ran, nothing of it is held. (Unreal puts off clearing the abilities until the activation is
     * through, {@code bAbilityPendingClearAll}; a body here is gone at once, and nothing runs on it.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyGoneWhileARunIsSetUpDoesNotBeginIt(GameTestHelper helper) {
        Fixture f = body(helper, SET_OFF_ONE);
        int handle = handle(f, SET_OFF_ONE);
        GameplayTag owned = GameplayTag.of(OWNED_F);
        f.system.addTagListener(
                owned,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        f.system.owner().tree().destroy();
                    }
                });
        f.system.tryActivateAbility(handle);
        assertTrue(helper, "⭐ its body never ran", ACTIVATIONS.get() == 0 && ENDS.get() == 0);
        assertTrue(helper, "and its tag came off", !f.system.hasTag(owned));
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A run that what heard its cancel ended runs its On End once</b>, told what that end said — Unreal's
     * {@code CancelAbility} broadcasts before its own {@code EndAbility}, which {@code IsEndAbilityValid} then refuses
     * ({@code GameplayAbility.cpp:759-767}, {@code :775}). The examples' montage tasks do exactly this: On Interrupted
     * reaches End Ability. It used to run On End a second time, cancelled.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunEndedByWhatHeardItsCancelEndsOnce(GameTestHelper helper) {
        Fixture f = body(helper, ENDS_ON_CANCEL);
        int handle = handle(f, ENDS_ON_CANCEL);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "it is cancelled", f.system.endAbility(handle, true));
        assertEq(helper, "⭐ its On End ran once", 1, ENDS.get());
        assertEq(helper, "told it was ended, as the end that came first said", 0, CANCELLED_ENDS.get());
        assertTrue(helper, "and it is over", !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A Per Actor run that what heard its cancel started again is cancelled too</b> — Unreal's
     * {@code EndAbility} after the broadcast finds the run now going active and ends it, cancelled
     * ({@code GameplayAbility.cpp:767}, {@code IsEndAbilityValid} passing for it): the cancel lands on whatever the
     * ability is running. Told to the other side as well, which Unreal leaves out — not seen here, there is no client.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunStartedAgainByWhatHeardItsCancelIsCancelledToo(GameTestHelper helper) {
        Fixture f = body(helper, RESTARTS_ON_CANCEL);
        int handle = handle(f, RESTARTS_ON_CANCEL);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "it is cancelled", f.system.endAbility(handle, true));
        assertEq(helper, "what heard it ended it and started it again", 2, ACTIVATIONS.get());
        assertTrue(
                helper,
                "⭐ and the run it started was cancelled as well",
                ENDS.get() == 2
                        && CANCELLED_ENDS.get() == 1
                        && !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>An ability system that is switched off starts nothing</b>, and says why — what it ran ended as it was
     * switched off, and a run begun on it would have nothing left to end it. Ours, not Unreal's, whose component switch
     * does not touch abilities.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemSwitchedOffStartsNothing(GameTestHelper helper) {
        Fixture f = body(helper, SET_OFF_ONE);
        int handle = handle(f, SET_OFF_ONE);
        f.system.setEnabled(false);
        assertEq(helper, "it says why", "its ability system is switched off", f.system.whyNotActivate(handle));
        assertTrue(helper, "⭐ refused", !f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "nothing ran, nothing went on",
                ACTIVATIONS.get() == 0 && !f.system.hasTag(GameplayTag.of(OWNED_F)));
        f.system.setEnabled(true);
        assertTrue(
                helper, "switched on again, it starts", f.system.tryActivateAbility(handle) && ACTIVATIONS.get() == 1);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A switched-off ability system asks nothing of an event</b> — refused before the question and before an
     * instance is made to ask it on, as Unreal refuses a body that is gone first thing in {@code InternalTryActivateAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:1729-1732}), before {@code ShouldAbilityRespondToEvent}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffAbilitySystemAsksNothingOfAnEvent(GameTestHelper helper) {
        Fixture f = body(helper, PICKY);
        f.system.setEnabled(false);
        assertEq(
                helper,
                "nothing started",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 2f)),
                EPS);
        assertEq(helper, "⭐ and nothing was asked", 0, ASKED.get());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A listener taken out by one told before it is not told after it</b>, and one added meanwhile is not told
     * this change — one listening to the tag, one to every tag, each list told the last added first as Unreal's native
     * broadcast goes ({@code MulticastDelegateBase.h:299}): a task a chain let go of would otherwise act on the next run
     * of its ability (a press sent under the new run's key). Unreal skips an ended task, which is garbage
     * ({@code GameplayTask.cpp:220}); we skip whatever was taken out — stricter than Unreal for a listener that is not a
     * task, whose tag dispatch runs copies it gathered first ({@code GameplayEffectTypes.cpp:847-899}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagListenerTakenOutByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag tag = GameplayTag.of("state.java.told");
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        List<String> told = new java.util.ArrayList<>();
        AbilitySystemComponent.TagRegistration second =
                f.system.addTagListener(tag, type, (t, now, was) -> told.add("second"));
        f.system.addTagListener(tag, type, (t, now, was) -> {
            told.add("first");
            f.system.removeTagListener(second);
            // added meanwhile, to the other list: gathered with it before anybody was told, so not told this change
            f.system.addTagListener(type, (t2, now2, was2) -> {
                if (t2.equals(tag)) {
                    told.add("added meanwhile");
                }
            });
        });
        AbilitySystemComponent.TagRegistration anySecond = f.system.addTagListener(type, (t, now, was) -> {
            if (t.equals(tag)) {
                told.add("any second");
            }
        });
        f.system.addTagListener(type, (t, now, was) -> {
            if (t.equals(tag)) {
                told.add("any first");
                f.system.removeTagListener(anySecond);
            }
        });
        f.system.addLooseTag(tag);
        assertEq(
                helper,
                "⭐ every tag's first, the last added of each first, and neither taken out told after, nor "
                        + "the one added meanwhile",
                List.of("any first", "first"),
                told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The same for a gameplay event's listeners</b> — what Wait Gameplay Event listens with — in Unreal's order
     * ({@code AbilitySystemComponent_Abilities.cpp:2587-2601}): those hearing the event's own tag alone first; then each
     * tag it is under, in the order those were first listened on — here the tag above, though the event's own came after
     * — taken once the first are told, so one those add is told, and one they add is not; each list the last added
     * first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventListenerTakenOutByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag ping = GameplayTag.of(PING);
        GameplayTag above = GameplayTag.of("event.java");
        List<String> told = new java.util.ArrayList<>();
        f.system.addEventListener(above, event -> {
            told.add("above");
            f.system.addEventListener(ping, later -> told.add("added by one under"));
        });
        f.system.addEventListener(ping, event -> told.add("under"));
        AbilitySystemComponent.EventRegistration second =
                f.system.addEventListener(ping, true, event -> told.add("second alone"));
        f.system.addEventListener(ping, true, event -> {
            told.add("first alone");
            f.system.removeEventListener(second);
            f.system.addEventListener(ping, later -> told.add("added by one alone"));
        });
        f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));
        assertEq(
                helper,
                "⭐ its own tag alone, then the tag first listened on, each the last added first",
                List.of("first alone", "above", "added by one alone", "under"),
                told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The same for what a run's replicated signals and target data are waited on with</b> — what Wait Input Press,
     * Wait Confirm Cancel and Wait Target Data listen with: one let go of by a chain told before it does not send a press
     * under the next run's key.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsSignalListenerTakenOutByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        Fixture f = body(helper);
        var key = new com.lowdragmc.entitystudio.core.ability.PredictionKey(9, 0, false);
        var pressed = com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent.INPUT_PRESSED;
        List<String> told = new java.util.ArrayList<>();
        // the last added is told first, as Unreal's native broadcast goes (MulticastDelegateBase.h:299)
        Runnable second = f.system.addReplicatedEventListener(pressed, 1, key, () -> told.add("second press"));
        f.system.addReplicatedEventListener(pressed, 1, key, () -> {
            told.add("first press");
            second.run();
        });
        f.system.invokeReplicatedEvent(pressed, 1, key, key);
        Runnable secondCancel = f.system.addTargetDataCancelledListener(1, key, () -> told.add("second cancel"));
        f.system.addTargetDataCancelledListener(1, key, () -> {
            told.add("first cancel");
            secondCancel.run();
        });
        f.system.cancelAbilityTargetData(1, key);
        assertEq(helper, "⭐ neither listener taken out was told after", List.of("first press", "first cancel"), told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The same for the player's confirm and cancel</b> — cleared before anybody is told, as Unreal's are; one taken
     * back by a callback told before it is not told after (Unreal's dynamic delegate calls only what is still bound,
     * and a task is garbage by then — stricter here for what is not a task).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aConfirmWaiterTakenBackByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        Fixture f = body(helper);
        List<String> told = new java.util.ArrayList<>();
        Runnable[] second = new Runnable[1];
        f.system.addGenericLocalConfirmCallback(() -> {
            told.add("first confirm");
            second[0].run();
        });
        second[0] = f.system.addGenericLocalConfirmCallback(() -> told.add("second confirm"));
        f.system.localInputConfirm();
        Runnable[] secondCancel = new Runnable[1];
        f.system.addGenericLocalCancelCallback(() -> {
            told.add("first cancel");
            secondCancel[0].run();
        });
        secondCancel[0] = f.system.addGenericLocalCancelCallback(() -> told.add("second cancel"));
        f.system.localInputCancel();
        assertEq(helper, "⭐ neither waiter taken back was told after", List.of("first confirm", "first cancel"), told);
        helper.succeed();
    }

    /** ⚠️ <b>The same for what hears an ability commit</b>. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCommitListenerTakenOutByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        Fixture f = body(helper, COMMITTER);
        int handle = handle(f, COMMITTER);
        List<String> told = new java.util.ArrayList<>();
        Runnable second = f.system.onAbilityCommitted(spec -> told.add("second"));
        f.system.onAbilityCommitted(spec -> {
            told.add("first");
            second.run();
        });
        assertTrue(
                helper,
                "it runs and commits",
                f.system.tryActivateAbility(handle) && STARTED.get(0).commitAbility());
        assertEq(helper, "⭐ the listener taken out was not told after", List.of("first"), told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A client copy switched off runs nothing the server starts for it, and says nothing back</b> — nothing is
     * made for it, nothing runs, and the server's run is the server's: Unreal's client returns as quietly when its owner
     * is gone ({@code AbilitySystemComponent_Abilities.cpp:2389-2394}). It used to make the run, give it up at once and
     * tell the server to end its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffCopyRunsNothingTheServerStarts(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Copy owner = AbilityCopies.loaded(new AbilityCopies.Copy(true));
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_STARTED), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner has the grant", owner.ability(handle) != null);
        int made = SERVER_STARTED_MADE.get();
        owner.setEnabled(false);
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(7, 0, true), null);
        assertEq(helper, "⭐ nothing was made for it", made, SERVER_STARTED_MADE.get());
        assertTrue(helper, "and nothing runs", !owner.ability(handle).isActive() && ACTIVATIONS.get() == 0);
        owner.setEnabled(true);
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(8, 0, true), null);
        assertTrue(
                helper,
                "switched on, the server's next start runs here",
                owner.ability(handle).isActive() && ACTIVATIONS.get() == 1);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A client copy whose run of a server-started ability throws as it starts tells the server it ended</b> — as
     * Unreal's ended instance replicates its end ({@code GameplayAbility.cpp:864-867}): the server's run, which may be
     * waiting on this player's data, hears its other half went. Read off the copy's own record of what it sent. The throw
     * itself is said on the client and gone past: the server's word is not a start anybody here asked for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCopyWhoseRunThrowsAsItStartsTellsTheServer(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(BREAKS_ON_CLIENT), 1);
        AbilityCopies.tell(server, owner);
        boolean threw = false;
        try {
            owner.clientActivateAbilitySucceed(
                    handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(11, 0, true), null);
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "its copy's throw was said there and gone past",
                !threw && !owner.ability(handle).isActive());
        assertEq(helper, "⭐ and told the server its run ended", List.of("end 11"), owner.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A client copy switched off while it sets a run up tells the server nothing</b> — that is where a body is let
     * go of, and a client that stopped keeping the body does not end the server's run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCopySwitchedOffWhileSettingUpARunTellsTheServerNothing(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_OWNING_K), 1);
        AbilityCopies.tell(server, owner);
        owner.addTagListener(
                GameplayTag.of(OWNED_K),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        owner.setEnabled(false);
                    }
                });
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(12, 0, true), null);
        assertTrue(
                helper,
                "its run never began",
                ACTIVATIONS.get() == 0 && !owner.ability(handle).isActive());
        assertEq(helper, "⭐ and the server was told nothing", List.of(), owner.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A client copy switched off tells the server nothing of what its runs do as they go</b> — its run is
     * cancelled as it is switched off, and what hears that ends it (a montage's On Interrupted reaching End Ability):
     * that end is not told either. Stricter than Unreal, whose Blueprint End Ability there replicates.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCopySwitchedOffTellsNothingOfWhatItsRunsDoAsTheyGo(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(ENDS_ON_CANCEL), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        int key = owner.activation(handle).activationKey().current();
        owner.setEnabled(false);
        assertTrue(
                helper,
                "switched off, its run was cancelled and what heard that ended it",
                ENDS.get() == 1 && !owner.ability(handle).isActive());
        assertEq(helper, "⭐ and the server was told only of its start", List.of("try " + key), owner.told);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A run started again inside a cancel the server sent is cancelled too, and the server is told</b> — the
     * server heard of the new run as it started, and nothing else would tell it the run is over: its copy would run on
     * with nobody to end it (doc 33 §35.9 D1).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunStartedAgainInsideTheServersCancelIsCancelledAndTheServerTold(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(RESTARTS_ON_CLIENT_CANCEL), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        var first = owner.primaryInstance(handle).activationKey();
        owner.remoteEndOrCancelAbility(handle, first, true);
        var second = owner.primaryInstance(handle).activationKey();
        assertTrue(
                helper,
                "what heard the cancel started it again, under a new key",
                second.current() != first.current() && ACTIVATIONS.get() == 2);
        assertEq(
                helper,
                "⭐ the server heard the first start and end, and the second start and cancel",
                List.of(
                        "try " + first.current(),
                        "end " + first.current(),
                        "try " + second.current(),
                        "cancel " + second.current()),
                owner.told);
        assertTrue(helper, "and nothing of it runs", !owner.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A run's confirm listener taken back by one told before it is not told after</b> — the confirm clears its list
     * before it tells anybody, the last added first, as Unreal's broadcasts in place and skips what was unbound
     * ({@code GameplayAbility.cpp:1035-1036}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsConfirmListenerTakenBackByAnotherIsNotToldAfterIt(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(WAITING), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(handle));
        AbilityActivation run = owner.activation(handle);
        List<String> told = new java.util.ArrayList<>();
        Runnable second = run.onConfirm(() -> told.add("second"));
        run.onConfirm(() -> {
            told.add("first");
            second.run();
        });
        owner.clientActivateAbilitySucceed(handle, run.activationKey(), null);
        assertEq(helper, "⭐ the listener taken back was not told after", List.of("first"), told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A run's data listener taken out by one told before it is not told after, on every path that tells them</b> —
     * the data arriving and its cancel, each told again on asking ({@code call…IfSet}), and a signal told again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunsDataListenerTakenOutIsNotToldAfterOnEveryPath(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        var key = f.system.activation(handle).activationKey();
        var data = com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.EMPTY;
        var aimed = GameplayTag.of("event.java.aimed");
        var pressed = com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent.INPUT_PRESSED;
        List<String> told = new java.util.ArrayList<>();
        List<Runnable> taken = new java.util.ArrayList<>();

        // the data arriving, then told again on asking, alone and with everything else
        // each time the last added is told first, as Unreal's native broadcast goes, and takes the other out
        for (String path : List.of("set", "set again", "set with all")) {
            Runnable second = f.system.addTargetDataSetListener(handle, key, (d, t) -> told.add(path + " second"));
            taken.add(second);
            taken.add(f.system.addTargetDataSetListener(handle, key, (d, t) -> {
                told.add(path + " first");
                second.run();
            }));
            switch (path) {
                case "set" -> f.system.serverSetReplicatedTargetData(handle, key, data, aimed, key);
                case "set again" -> f.system.callReplicatedTargetDataDelegatesIfSet(handle, key);
                default -> f.system.callAllReplicatedDelegatesIfSet(handle, key);
            }
            taken.forEach(Runnable::run);
            taken.clear();
        }
        // its cancel, then told again on asking, alone and with everything else
        for (String path : List.of("cancel", "cancel again", "cancel with all")) {
            Runnable second = f.system.addTargetDataCancelledListener(handle, key, () -> told.add(path + " second"));
            taken.add(second);
            taken.add(f.system.addTargetDataCancelledListener(handle, key, () -> {
                told.add(path + " first");
                second.run();
            }));
            switch (path) {
                case "cancel" -> f.system.serverSetReplicatedTargetDataCancelled(handle, key, key);
                case "cancel again" -> f.system.callReplicatedTargetDataDelegatesIfSet(handle, key);
                default -> f.system.callAllReplicatedDelegatesIfSet(handle, key);
            }
            taken.forEach(Runnable::run);
            taken.clear();
        }
        // a signal, told again on asking — and once more with everything else
        f.system.invokeReplicatedEvent(pressed, handle, key, key);
        for (String path : List.of("signal again", "signal with all")) {
            Runnable second =
                    f.system.addReplicatedEventListener(pressed, handle, key, () -> told.add(path + " second"));
            taken.add(second);
            taken.add(f.system.addReplicatedEventListener(pressed, handle, key, () -> {
                told.add(path + " first");
                second.run();
            }));
            if (path.equals("signal again")) {
                f.system.callReplicatedEventDelegateIfSet(pressed, handle, key);
            } else {
                f.system.callAllReplicatedDelegatesIfSet(handle, key);
            }
            taken.forEach(Runnable::run);
            taken.clear();
        }
        assertEq(
                helper,
                "⭐ on every path, the listener taken out was not told after",
                List.of(
                        "set first",
                        "set again first",
                        "set with all first",
                        "cancel first",
                        "cancel again first",
                        "cancel with all first",
                        "signal again first",
                        "signal with all first"),
                told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Given to run once, an instant ability goes once its start has returned</b> — it ends inside its On Activate,
     * Remove After Activation asks for the grant to go, and that waits for the activation, as Unreal's ClearAbility from
     * {@code NotifyAbilityEnded} waits for its ability list lock ({@code AbilitySystemComponent_Abilities.cpp:1285-1291},
     * {@code :516-524}): On End, the rest of On Activate, then On Remove.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInstantAbilityGivenToRunOnceGoesOnceItsStartHasReturned(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbilityAndActivateOnce(
                GameplayAbilities.def(ENDS_AS_IT_STARTS),
                1,
                com.lowdragmc.entitystudio.core.ability.AbilitySpec.NO_INPUT,
                null);
        assertTrue(helper, "it was given and run", handle > 0);
        assertEq(
                helper,
                "⭐ it ended inside its start, the start went on, and then it was taken away",
                List.of("give", "avatar", "activate 1", "end", "after end", "remove"),
                HOOKS);
        assertTrue(helper, "and the grant is gone", f.system.ability(handle) == null);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An ability system switched off while a run is being set up does not begin it</b> — the run would hold its
     * tags on a body nothing ends anything on any more.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemSwitchedOffWhileARunIsSetUpDoesNotBeginIt(GameTestHelper helper) {
        Fixture f = body(helper, SET_OFF_ONE);
        int handle = handle(f, SET_OFF_ONE);
        GameplayTag owned = GameplayTag.of(OWNED_F);
        f.system.addTagListener(
                owned,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        f.system.setEnabled(false);
                    }
                });
        f.system.tryActivateAbility(handle);
        assertEq(helper, "⭐ its body never ran", 0, ACTIVATIONS.get());
        assertTrue(
                helper,
                "and nothing of it is held or running",
                !f.system.hasTag(owned) && !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A revoke made inside On Activate waits for it to return</b> — Unreal's ability list lock covers
     * {@code ActivateAbility} as well ({@code AbilitySystemComponent_Abilities.cpp:1723-1724}): what On Activate does
     * after the revoke goes on, and the run is ended as the grant goes once it has returned — as Remove After Activation
     * takes an instant ability away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRevokeMadeInsideOnActivateWaitsForItToReturn(GameTestHelper helper) {
        Fixture f = body(helper, REVOKES_ITSELF);
        int handle = handle(f, REVOKES_ITSELF);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertEq(
                helper,
                "⭐ its On Activate went on past the revoke, and then it was ended and taken away",
                List.of("give", "avatar", "activate 1", "after revoke", "end", "remove"),
                HOOKS);
        assertTrue(helper, "and the grant is gone", f.system.ability(handle) == null);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A revoke waiting on a run whose setting up throws still takes the grant away</b> — its owned tag starts an
     * ability that breaks as only an {@code Error} that is not a {@code LinkageError} does: the run never begins, the
     * throw goes on out, and the grant goes as its activation is given up on, told once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRevokeWaitingOnASetUpThatThrowsStillGoes(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_OWNING_J, THROWS_ON_J);
        int handle = handle(f, HOOKED_OWNING_J);
        GameplayTag owned = GameplayTag.of(OWNED_J);
        boolean[] revoked = {false};
        f.system.addTagListener(
                owned,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        revoked[0] = f.system.revokeAbility(handle);
                    }
                });
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (StackOverflowError expected) {
            threw = true;
        }
        assertTrue(helper, "what its tag set off threw, after the revoke was asked", threw && revoked[0]);
        assertEq(
                helper,
                "⭐ it never began, and was told once it was taken away",
                List.of("give", "avatar", "remove"),
                HOOKS);
        assertTrue(
                helper,
                "and the grant is gone, with its tag",
                f.system.ability(handle) == null && !f.system.hasTag(owned));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A revoke waiting on a setting up during which the body goes tells the grant once</b> — the body's going
     * leaves the grant to the revoke, and the revoke tells it as the activation is given up on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRevokeWaitingOnASetUpAndThenTheBodyGoneTellsOnce(GameTestHelper helper) {
        Fixture f = body(helper, HOOKED_OWNING);
        int handle = handle(f, HOOKED_OWNING);
        f.system.addTagListener(
                GameplayTag.of(OWNED_G),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        f.system.revokeAbility(handle);
                        f.system.owner().tree().destroy();
                    }
                });
        f.system.tryActivateAbility(handle);
        assertEq(
                helper,
                "⭐ it never began, and was told once it was taken away",
                List.of("give", "avatar", "remove"),
                HOOKS);
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Actor start that ends its run, starts it again and then throws leaves the run it started going</b> —
     * what is given up on is the run whose start threw, and the instance is in its next one by then.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartThatRestartsAndThenThrowsLeavesTheRestartRunning(GameTestHelper helper) {
        Fixture f = body(helper, RESTARTS_THEN_THROWS);
        int handle = handle(f, RESTARTS_THEN_THROWS);
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            threw = true;
        }
        assertTrue(
                helper,
                "its first start ended it, started it again and threw",
                threw && RESTART_THROWS_STARTS.get() == 2 && ENDS.get() == 1);
        assertTrue(
                helper,
                "⭐ the run it started is still going",
                f.system.ability(handle).isActive()
                        && !f.system.primaryInstance(handle).hasEnded());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A run given up on while it was being set up takes no other run's count</b> — it was never counted. The first
     * run's owned tag is taken off by hand, so the second run's putting it on sets off an ability that breaks as only an
     * {@code Error} that is not a {@code LinkageError} does: the second is given up on, and the first is still counted,
     * running.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunGivenUpOnWhileSetUpLeavesTheOthersCounted(GameTestHelper helper) {
        Fixture f = body(helper, OWNS_H, THROWS_SECOND_TIME);
        int handle = handle(f, OWNS_H);
        assertTrue(
                helper,
                "the first run starts, setting the other off",
                f.system.tryActivateAbility(handle) && SECOND_TIME_STARTS.get() == 1);
        // off by hand, from the layer owned tags are held in — so the next run's putting it on sets that off again
        f.system.removeLooseTag(
                GameplayTag.of(OWNED_H),
                1,
                com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings.replicateActivationOwnedTags
                        ? com.lowdragmc.entitystudio.core.ability.TagReplicationState.COUNT_TO_OWNER
                        : com.lowdragmc.entitystudio.core.ability.TagReplicationState.NONE);
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (StackOverflowError expected) {
            threw = true;
        }
        assertTrue(helper, "the second run's tag set off the one that throws", threw && SECOND_TIME_STARTS.get() == 2);
        assertEq(
                helper,
                "⭐ the first run is still counted",
                1,
                f.system.ability(handle).activeCount());
        helper.succeed();
    }

    /**
     * ⚠️ <b>An unbind that throws does not keep the rest bound</b>, nor the run from being let go — the binding after it
     * is let go of, the grant is ready again, and the throw is said once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnbindThatThrowsDoesNotKeepTheRest(GameTestHelper helper) {
        Fixture f = body(helper, LEAVES_BROKEN_BINDING);
        int handle = handle(f, LEAVES_BROKEN_BINDING);
        assertTrue(
                helper,
                "it runs, bound twice",
                f.system.tryActivateAbility(handle)
                        && f.system.activation(handle).boundEvents().size() == 2);
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "⭐ the binding after the broken one was let go", secondUnbound);
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        assertTrue(
                helper,
                "the throw was said by the side and the event",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("bound-event-close-threw-server-"
                        + AbilitySystemComponent.ON_TAG_CHANGED.id() + "#" + UnbindBreaks.class.getName()));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A wait that throws as it is let go does not keep the rest</b> — the run's task is let go and the grant is
     * ready again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitThatThrowsAsItGoesDoesNotKeepTheRest(GameTestHelper helper) {
        Fixture f = body(helper, LEAVES_BROKEN_WAIT);
        int handle = handle(f, LEAVES_BROKEN_WAIT);
        assertTrue(helper, "it runs, waiting", f.system.tryActivateAbility(handle) && left != null);
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "⭐ its task was let go after the broken wait", left.cancelled);
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A body that goes inside its own revoke tells the grant once</b> — the ability takes its body down as it is
     * taken away, and the ability system going with it leaves the grant already on its way out to that revoke. Unreal
     * gets there by putting off a {@code ClearAllAbilities} made inside an ability scope lock until the lock ends
     * ({@code bAbilityPendingClearAll}, {@code AbilitySystemComponent_Abilities.cpp:437-445}, {@code :882}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyGoneInsideItsRevokeTellsTheGrantOnce(GameTestHelper helper) {
        Fixture f = body(helper, GOES_WITH_BODY);
        int handle = handle(f, GOES_WITH_BODY);
        assertTrue(helper, "it is taken away", f.system.revokeAbility(handle));
        assertEq(
                helper,
                "⭐ told once, though its body went inside the revoke",
                1L,
                HOOKS.stream().filter("remove"::equals).count());
        assertTrue(helper, "and gone", f.system.ability(handle) == null);
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>A listener that throws as a run's tag goes does not stop the run being let go</b> — one listening to that
     * tag, one listening to every tag: every tag it held comes off and its grant is ready again; each throw is said
     * once. It used to come out of the end there: the second tag held for good, the grant counted active, the key dead.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerThatThrowsDoesNotStopARunsEnd(GameTestHelper helper) {
        Fixture f = body(helper, OWNS_TWO);
        int handle = handle(f, OWNS_TWO);
        GameplayTag a = GameplayTag.of(OWNED_A);
        GameplayTag b = GameplayTag.of(OWNED_B);
        f.system.addTagListener(
                a,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now == 0) {
                        throw new IllegalStateException("a listener that breaks as the tag goes");
                    }
                });
        f.system.addTagListener(
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (tag.equals(b) && now == 0) {
                        throw new IllegalStateException("a listener to every tag that breaks as one goes");
                    }
                });
        assertTrue(
                helper,
                "it runs, holding both",
                f.system.tryActivateAbility(handle) && f.system.hasTag(a) && f.system.hasTag(b));
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "⭐ both its tags came off", !f.system.hasTag(a) && !f.system.hasTag(b));
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        assertTrue(
                helper,
                "each throw was said",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("asc-tag-listener-threw-server-" + OWNED_A + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "asc-tag-listener-threw-server-" + OWNED_B + "#"));
        assertTrue(helper, "it runs again", f.system.tryActivateAbility(handle));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A task that throws as it is let go does not keep the rest</b> — the run's other task is let go and the grant
     * is ready again. It used to come out of the end there: the task after it left to fire into the next run, and the
     * run never let go of.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskThatThrowsAsItGoesDoesNotKeepTheRest(GameTestHelper helper) {
        Fixture f = body(helper, LEAVES_BROKEN_TASK);
        int handle = handle(f, LEAVES_BROKEN_TASK);
        assertTrue(helper, "it runs with its two tasks", f.system.tryActivateAbility(handle) && left != null);
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "⭐ the task after the broken one was let go", left.cancelled);
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * <b>A run whose start threw lets go of what was kept for its target data</b>, as an end does (Unreal's
     * {@code ClearAbilityReplicatedDataCache}) — and tells the other side it ended, which a GameTest has no client to
     * see.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunWhoseStartThrewLetsGoOfItsTargetData(GameTestHelper helper) {
        Fixture f = body(helper, THROWS_WAITING);
        int handle = handle(f, THROWS_WAITING);
        boolean threw = false;
        try {
            f.system.tryActivateAbility(handle);
        } catch (RuntimeException expected) {
            threw = true;
        }
        assertTrue(helper, "its start threw, having asked for its target data", threw && dataKey != null);
        assertTrue(
                helper, "⭐ what was kept for it went with the run", f.system.replicatedData(handle, dataKey) == null);
        assertTrue(
                helper,
                "and the grant is ready again",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    // ---- the ninth round (doc 33 §35.12) ----

    /**
     * ⚠️⚠️ <b>The authority switched off tells its owner each run is over</b> — the switch is not sent, and the owner's
     * copy, told the run started, would hold its tags, play on and refuse every press of a Per Actor ability with nothing
     * to end it. Read off a server copy that writes down what it would tell its owner.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoritySwitchedOffTellsItsOwnerItsRunWasCancelled(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_STARTED), 1);
        assertTrue(helper, "it starts it for its player", server.tryActivateAbility(handle));
        int key = server.activation(handle).activationKey().current();
        server.setEnabled(false);
        assertTrue(
                helper,
                "switched off, its run was cancelled",
                CANCELLED_ENDS.get() == 1 && !server.ability(handle).isActive());
        assertEq(
                helper,
                "⭐ and its owner was told it started and was cancelled",
                List.of("succeed " + key, "cancel " + key),
                server.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The same with what its run does as it goes</b> — a cancel's listener ending the run (a montage's On
     * Interrupted reaching End Ability): the cancel is told, and the end, as Unreal's cancel and Blueprint end are.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoritySwitchedOffTellsItsOwnerWhatItsRunDoesAsItGoes(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_ENDS_ON_CANCEL), 1);
        assertTrue(helper, "it starts it for its player", server.tryActivateAbility(handle));
        int key = server.activation(handle).activationKey().current();
        server.setEnabled(false);
        assertTrue(
                helper,
                "switched off, what heard its cancel ended it",
                ENDS.get() == 1 && !server.ability(handle).isActive());
        assertEq(
                helper,
                "⭐ and its owner was told the cancel and the end",
                List.of("succeed " + key, "cancel " + key, "end " + key),
                server.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The authority switched off while it sets a run up tells its owner the run ended</b> — it told the owner the
     * run started before entering it, as Unreal's {@code ClientActivateAbilitySucceed} comes first, and the owner's mirror
     * would run on with nothing to end it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoritySwitchedOffWhileSettingUpARunTellsItsOwnerItEnded(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_OWNING_K), 1);
        server.addTagListener(
                GameplayTag.of(OWNED_K),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now > 0) {
                        server.setEnabled(false);
                    }
                });
        server.tryActivateAbility(handle);
        int key = server.firstStarted();
        assertTrue(
                helper,
                "its run never began",
                key != -1 && ACTIVATIONS.get() == 0 && !server.ability(handle).isActive());
        assertEq(
                helper,
                "⭐ and its owner, told it started, was told it ended",
                List.of("succeed " + key, "end " + key),
                server.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The authority's tree thrown away tells its owner nothing</b> — the owner's copy goes with its entity or mount,
     * as both of Unreal's go through {@code DestroyActiveState}, cancelling without a word
     * ({@code AbilitySystemComponent_Abilities.cpp:1362}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthorityThrownAwayTellsItsOwnerNothing(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_ENDS_ON_CANCEL), 1);
        assertTrue(helper, "it starts it for its player", server.tryActivateAbility(handle));
        int key = server.activation(handle).activationKey().current();
        server.owner().tree().destroy();
        assertEq(helper, "thrown away, its run was cancelled and what heard that ended it", 1, ENDS.get());
        assertEq(helper, "⭐ and its owner was told only that it started", List.of("succeed " + key), server.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The authority's object switched off tells its owner what goes before its ability system</b> — a component
     * told first (here another ability system, on the object above, whose run's end ends this one's) acts while this one
     * still reads running; on the authority that is told all the same, as the owner's copy is only ended by being told.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoritysObjectSwitchedOffTellsItsOwnerWhatGoesBeforeIt(GameTestHelper helper) {
        register();
        var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
        AbilitySystemComponent before = new AbilitySystemComponent();
        root.addComponent(before);
        var below = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
        root.addChild(below);
        AbilityCopies.Answering server = new AbilityCopies.Answering();
        below.addComponent(server);
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(ESGameTestHelpers.clipLibrary())
                .editor(true)
                .adopt(root);
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_STARTED), 1);
        assertTrue(helper, "it starts it for its player", server.tryActivateAbility(handle));
        int key = server.activation(handle).activationKey().current();
        toEnd = server.activation(handle);
        assertTrue(
                helper,
                "what is told first runs",
                before.tryActivateAbility(before.grantAbility(GameplayAbilities.def(ENDS_ANOTHER), 1)));
        root.setEnabled(false);
        assertTrue(
                helper,
                "switched off, what went first ended its run",
                !server.ability(handle).isActive());
        assertEq(
                helper,
                "⭐ and its owner was told it started and ended",
                List.of("succeed " + key, "end " + key),
                server.told);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A client copy let go of with its object or its tree tells the server nothing of what goes before it</b> — an
     * object above it switched off, its tree thrown away, its branch taken out: each tells its components one at a time,
     * and what one told before the ability system does (an animation blueprint stopping a montage a run waits on, here
     * another ability system's run ending it) comes while the ability system still reads running. Read off the tree.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCopyLetGoOfWithItsObjectTellsTheServerNothing(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        int handle = server.grantAbility(GameplayAbilities.def(WAITING), 1);
        for (String how : List.of("an object above it switched off", "its tree thrown away", "its branch taken out")) {
            // root → branch (told first: another ability system) → leaf (the owner's copy)
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
            var branch = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
            root.addChild(branch);
            AbilitySystemComponent before = new AbilitySystemComponent();
            branch.addComponent(before);
            var leaf = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
            branch.addChild(leaf);
            AbilityCopies.Telling owner = new AbilityCopies.Telling();
            leaf.addComponent(owner);
            var tree = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(ESGameTestHelpers.clipLibrary())
                    .editor(true)
                    .adopt(root);
            AbilityCopies.tell(server, owner);
            assertTrue(helper, how + ": the owner predicts it", owner.tryActivateAbility(handle));
            int key = owner.activation(handle).activationKey().current();
            toEnd = owner.activation(handle);
            assertTrue(
                    helper,
                    how + ": what is told first runs",
                    before.tryActivateAbility(before.grantAbility(GameplayAbilities.def(ENDS_ANOTHER), 1)));
            switch (how) {
                case "an object above it switched off" -> root.setEnabled(false);
                case "its tree thrown away" -> tree.destroy();
                default -> branch.setParent(null, false);
            }
            assertTrue(
                    helper,
                    how + ": what went first ended its run",
                    !owner.ability(handle).isActive());
            assertEq(
                    helper,
                    "⭐ " + how + ": the server was told only that it started",
                    List.of("try " + key),
                    owner.told);
        }
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A tag's change tells its parent's listeners as they were when it came, on every path that changes it</b> —
     * the tag's and every parent's are gathered before any is told, as Unreal gathers them
     * ({@code GameplayEffectTypes.cpp:847-899}): one a listener of the tag adds on its parent is not told of the change
     * that added it. A loose tag on and off, a replicated one on, off and set, and on a client, a count it is told.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagsChangeTellsItsParentsListenersAsTheyWereOnEveryPath(GameTestHelper helper) {
        Fixture f = body(helper);
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Copy client = AbilityCopies.loaded(new AbilityCopies.Copy(false));
        GameplayTag child = GameplayTag.of(CHAIN_CHILD);
        GameplayTag parent = GameplayTag.of(CHAIN_PARENT);
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        List<String> expected = new java.util.ArrayList<>();
        for (String path : List.of(
                "loose on",
                "loose off",
                "replicated on",
                "replicated off",
                "replicated set on",
                "replicated set off",
                "told on",
                "told off")) {
            AbilitySystemComponent system = path.startsWith("told") ? client : f.system;
            List<AbilitySystemComponent.TagRegistration> mine = new java.util.ArrayList<>();
            mine.add(system.addTagListener(child, type, (t, now, was) -> {
                TOLD.add(path + ": child");
                mine.add(system.addTagListener(
                        parent, type, (t2, now2, was2) -> TOLD.add(path + ": added on the parent")));
            }));
            mine.add(system.addTagListener(parent, type, (t, now, was) -> TOLD.add(path + ": parent")));
            switch (path) {
                case "loose on" -> f.system.addLooseTag(child);
                case "loose off" -> f.system.removeLooseTag(child);
                case "replicated on" -> f.system.addReplicatedTag(child);
                case "replicated off" -> f.system.removeReplicatedTag(child);
                case "replicated set on" -> f.system.setReplicatedTagCount(child, 1);
                case "replicated set off" -> f.system.setReplicatedTagCount(child, 0);
                case "told on" -> {
                    server.addReplicatedTag(child);
                    AbilityCopies.tell(server, client);
                }
                default -> {
                    server.removeReplicatedTag(child);
                    AbilityCopies.tell(server, client);
                }
            }
            mine.forEach(system::removeTagListener);
            expected.add(path + ": child");
            expected.add(path + ": parent");
        }
        assertEq(
                helper,
                "⭐ each time the tag, then its parent — not the one added on the parent as the tag was told",
                expected,
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A run a tag starts, waiting on that tag's parent, answers once</b> — the parent already counts the tag, so the
     * wait answers as it begins, and it is not told the same change again as Unreal's is not: what the parent's change
     * tells was gathered before the run started.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunATagStartsWaitingOnItsParentAnswersOnce(GameTestHelper helper) {
        Fixture f = body(helper, WAITS_ON_PARENT);
        f.system.addLooseTag(GameplayTag.of(CHAIN_CHILD));
        assertEq(helper, "the tag started it", 1, ACTIVATIONS.get());
        assertEq(helper, "⭐ and its wait on the parent answered once", List.of("parent on"), TOLD);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Tags taken off together are all off before anybody hears</b> — a run's owned tags as it ends, an effect's
     * granted tags and a cue's as it comes off, Remove Loose Gameplay Tags, an effect's granted tags as it goes dormant,
     * an application's own granted tags as it comes off: Unreal takes a container off and then calls what that gathered
     * ({@code AbilitySystemComponent.cpp:830-872}, {@code GameplayEffect.cpp:4971-4972}, {@code :5040}), so a listener
     * of one finds the other gone already.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tagsTakenOffTogetherAreAllOffBeforeAnybodyHears(GameTestHelper helper) {
        Fixture f = body(helper, OWNS_TWO);
        GameplayTag a = GameplayTag.of(OWNED_A);
        GameplayTag b = GameplayTag.of(OWNED_B);
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        // on both, as which of the two comes off first is the container's to say
        f.system.addTagListener(a, type, (t, now, was) -> {
            if (now == 0) {
                TOLD.add("a off, b " + (f.system.hasTag(b) ? "on" : "off"));
            }
        });
        f.system.addTagListener(b, type, (t, now, was) -> {
            if (now == 0) {
                TOLD.add("b off, a " + (f.system.hasTag(a) ? "on" : "off"));
            }
        });
        GameplayTagContainer both = GameplayTagContainer.parse(OWNED_A + "," + OWNED_B);
        int handle = handle(f, OWNS_TWO);
        assertTrue(
                helper,
                "it runs, holding both",
                f.system.tryActivateAbility(handle) && f.system.hasTag(a) && f.system.hasTag(b));
        f.system.activation(handle).end(false);
        EffectDef granting = EffectDef.builder("estest:java_grants_two")
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(both))
                .build();
        f.system.removeEffect(f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(granting), 0));
        EffectDef cueing = EffectDef.builder("estest:java_cues_two")
                .lasting(30f)
                .cue(com.lowdragmc.entitystudio.core.effects.EffectCue.of(both))
                .build();
        f.system.removeEffect(f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(cueing), 0));
        f.system.addLooseTag(a);
        f.system.addLooseTag(b);
        f.system.removeLooseGameplayTags(null, both, false);
        // and an effect going dormant, whose granted tags come off as they do when it comes off
        // (GameplayEffect.cpp:4971)
        EffectDef dormant = EffectDef.builder("estest:java_dormant_two")
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.TargetTagRequirements(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.parse(BLOCKING_TAG),
                                com.lowdragmc.entitystudio.core.tags.GameplayTagQuery.EMPTY),
                        null))
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(both))
                .build();
        f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(dormant), 0);
        f.system.addLooseTag(GameplayTag.of(BLOCKING_TAG));
        frameThenTick(f.pig);
        // and an application's own tags on top of its effect's, as it comes off (GameplayEffect.cpp:4972)
        EffectDef plain =
                EffectDef.builder("estest:java_plain_lasting").lasting(30f).build();
        f.system.removeEffect(f.system.applyEffect(
                com.lowdragmc.entitystudio.core.effects.EffectSpec.of(plain).addDynamicGrantedTags(both), 0));
        assertEq(helper, "each of the six took both off", 12, TOLD.size());
        assertTrue(
                helper,
                "⭐ and each listener found the other off already: " + TOLD,
                TOLD.stream().allMatch(said -> said.endsWith(" off")));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Who a tag's change tells, in Unreal's order</b> ({@code GameplayEffectTypes.cpp:870-897}): for the tag and
     * then each parent, those hearing every tag, the tag's own hearing every count, its own hearing it come and go, and the
     * abilities it starts last; each list the last added first ({@code MulticastDelegateBase.h:299}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagsChangeTellsInUnrealsOrder(GameTestHelper helper) {
        Fixture f = body(helper, ORDERED);
        GameplayTag tag = GameplayTag.of(ORDER_TAG);
        GameplayTag parent = GameplayTag.of(ORDER_PARENT);
        var coming = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        var counting = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE;
        f.system.addTagListener(tag, coming, (t, now, was) -> TOLD.add("its own, coming 1"));
        f.system.addTagListener(tag, counting, (t, now, was) -> TOLD.add("its own, counting 1"));
        f.system.addTagListener(tag, coming, (t, now, was) -> TOLD.add("its own, coming 2"));
        f.system.addTagListener(tag, counting, (t, now, was) -> TOLD.add("its own, counting 2"));
        for (String every : List.of("every tag 1", "every tag 2")) {
            f.system.addTagListener(coming, (t, now, was) -> {
                if (t.equals(tag) || t.equals(parent)) {
                    TOLD.add(every + (t.equals(tag) ? " of it" : " of its parent"));
                }
            });
        }
        f.system.addTagListener(parent, coming, (t, now, was) -> TOLD.add("its parent's"));
        f.system.addLooseTag(tag);
        assertEq(
                helper,
                "⭐ every tag's, its own counting, its own coming, the ability — then its parent's, each the last "
                        + "added first",
                List.of(
                        "every tag 2 of it",
                        "every tag 1 of it",
                        "its own, counting 2",
                        "its own, counting 1",
                        "its own, coming 2",
                        "its own, coming 1",
                        "ability",
                        "every tag 2 of its parent",
                        "every tag 1 of its parent",
                        "its parent's"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An event starts what its own tag triggers first, then what each tag above it does</b>, in grant order on
     * each — Unreal's walk up the tag ({@code AbilitySystemComponent_Abilities.cpp:2569-2585}); one triggered on two of
     * those tags is tried on each, as Unreal lists it under both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventStartsWhatItsOwnTagTriggersFirst(GameTestHelper helper) {
        Fixture f = body(helper, BY_PARENT, BY_CHILD, BY_BOTH);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(LEVEL_CHILD), null, null, 1f));
        assertEq(
                helper,
                "⭐ its own tag's in grant order, then the tag above's",
                List.of("by child", "by both", "by parent", "by both"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One listener registered twice loses only the registration taken out</b> — taken out by itself, not as the
     * first one equal to it, so the other is still told: Unreal's handles each name one binding. On a tag, on every tag,
     * on an event's own tag and on a tag above it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aListenerRegisteredTwiceLosesOnlyTheRegistrationTakenOut(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag tag = GameplayTag.of("state.java.twice");
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        int listening = f.system.tagListenerCount();
        AbilitySystemComponent.TagRegistration[] second = new AbilitySystemComponent.TagRegistration[1];
        com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.Listener same = (t, now, was) -> {
            TOLD.add("tag");
            f.system.removeTagListener(second[0]); // the second, told first as the last added
        };
        AbilitySystemComponent.TagRegistration first = f.system.addTagListener(tag, type, same);
        second[0] = f.system.addTagListener(tag, type, same);
        f.system.addLooseTag(tag);
        assertEq(helper, "only the second registration went", listening + 1, f.system.tagListenerCount());
        f.system.removeTagListener(first);
        assertEq(helper, "and the first goes when it is taken out", listening, f.system.tagListenerCount());

        GameplayTag ping = GameplayTag.of(PING);
        AbilitySystemComponent.EventRegistration[] secondEvent = new AbilitySystemComponent.EventRegistration[1];
        AbilitySystemComponent.EventListener heard = event -> {
            TOLD.add("event");
            f.system.removeEventListener(secondEvent[0]);
        };
        f.system.addEventListener(ping, true, heard);
        secondEvent[0] = f.system.addEventListener(ping, true, heard);
        f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));

        GameplayTag everyTag = GameplayTag.of("state.java.twice_every");
        AbilitySystemComponent.TagRegistration[] secondEvery = new AbilitySystemComponent.TagRegistration[1];
        com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.Listener every = (t, now, was) -> {
            if (t.equals(everyTag)) {
                TOLD.add("every tag");
                f.system.removeTagListener(secondEvery[0]);
            }
        };
        f.system.addTagListener(type, every);
        secondEvery[0] = f.system.addTagListener(type, every);
        f.system.addLooseTag(everyTag);

        AbilitySystemComponent.EventRegistration[] secondAbove = new AbilitySystemComponent.EventRegistration[1];
        AbilitySystemComponent.EventListener above = event -> {
            TOLD.add("above");
            f.system.removeEventListener(secondAbove[0]);
        };
        f.system.addEventListener(GameplayTag.of("event.java"), above);
        secondAbove[0] = f.system.addEventListener(GameplayTag.of("event.java"), above);
        f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));
        assertEq(
                helper,
                "⭐ each told through the registration left as well",
                List.of("tag", "tag", "event", "event", "every tag", "every tag", "event", "above", "above"),
                TOLD);
        helper.succeed();
    }

    // ---- the tenth round (doc 33 §35.13) ----

    /**
     * ⚠️⚠️ <b>A body being let go of starts nothing</b> — an object above its ability system switched off, its tree thrown
     * away, its branch taken out: what a component told before it sets off (an animation blueprint stopping a montage,
     * On Interrupted reaching End Ability and Try Activate) comes while it still reads running, and a run started then
     * would be ended without a word as it is let go of — the server running a client's run nobody ends, the owner's mirror
     * of a server's. Neither copy starts one, nor asks the other side to: by name, one that runs on the other side (a
     * client asking for a server-started one, the server for a predicted one), and by an event, one that runs here —
     * which is not even asked whether to answer it, as Unreal refuses a body that is gone first thing
     * ({@code AbilitySystemComponent_Abilities.cpp:1729-1732}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyBeingLetGoOfStartsNothing(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        int serverStarted = server.grantAbility(GameplayAbilities.def(SERVER_STARTED), 1);
        server.grantAbility(GameplayAbilities.def(PICKY_STAYING), 1);
        for (boolean authority : new boolean[] {false, true}) {
            for (String how :
                    List.of("an object above it switched off", "its tree thrown away", "its branch taken out")) {
                String said = (authority ? "the authority, " : "a client copy, ") + how;
                // root → branch (told first: another ability system) → leaf (the copy)
                var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
                var branch = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
                root.addChild(branch);
                AbilitySystemComponent before = new AbilitySystemComponent();
                branch.addComponent(before);
                var leaf = new com.lowdragmc.entitystudio.runtime.prefab.ESObject();
                branch.addChild(leaf);
                AbilityCopies.Telling owner = authority ? null : new AbilityCopies.Telling();
                AbilityCopies.Answering answering = authority ? new AbilityCopies.Answering() : null;
                AbilitySystemComponent system = authority ? answering : owner;
                leaf.addComponent(system);
                var tree = com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(ESGameTestHelpers.clipLibrary())
                        .editor(true)
                        .adopt(root);
                int remote;
                if (authority) {
                    remote = answering.grantAbility(GameplayAbilities.def(WAITING), 1);
                    answering.grantAbility(GameplayAbilities.def(SERVER_ON_PING), 1);
                } else {
                    AbilityCopies.tell(server, owner);
                    remote = serverStarted;
                }
                List<String> reasons = new java.util.ArrayList<>();
                toStart = () -> {
                    reasons.add(system.whyNotActivate(remote));
                    system.tryActivateAbility(remote);
                    system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
                };
                assertTrue(
                        helper,
                        said + ": what is told first runs",
                        before.tryActivateAbility(before.grantAbility(GameplayAbilities.def(STARTS_ANOTHER), 1)));
                int ran = ACTIVATIONS.get();
                int asked = ASKED.get();
                switch (how) {
                    case "an object above it switched off" -> root.setEnabled(false);
                    case "its tree thrown away" -> tree.destroy();
                    default -> branch.setParent(null, false);
                }
                assertEq(helper, said + ": nothing of it ran", ran, ACTIVATIONS.get());
                assertEq(helper, said + ": nor was the event's one asked whether to answer", asked, ASKED.get());
                assertEq(helper, said + ": and it says why", List.of("its ability system is switched off"), reasons);
                assertEq(
                        helper,
                        "⭐ " + said + ": nothing started, nor the other side asked",
                        List.of(),
                        authority ? answering.told : owner.told);
            }
        }
        helper.succeed();
    }

    /**
     * ⚠️ <b>What a tag's coming gathered is told even after a listener of the tag took it back off</b> — Unreal takes the
     * counts by value as it gathers ({@code GameplayEffectTypes.cpp:875}, {@code :885}, {@code :893}), so the parent's
     * listener hears the taking off, told where it was made, and then the coming on it was gathered for. Pinned so that
     * leaving Unreal here is a decision (doc 33 §35.13).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatATagsComingGatheredIsToldAfterAListenerUndidIt(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag child = GameplayTag.of(CHAIN_CHILD);
        GameplayTag parent = GameplayTag.of(CHAIN_PARENT);
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        f.system.addTagListener(child, type, (t, now, was) -> {
            if (now > 0) {
                f.system.removeLooseTag(child);
            }
        });
        f.system.addTagListener(parent, type, (t, now, was) -> TOLD.add(now > 0 ? "parent on" : "parent off"));
        f.system.addLooseTag(child);
        assertTrue(helper, "the tag and its parent are off again", !f.system.hasTag(child) && !f.system.hasTag(parent));
        assertEq(
                helper,
                "⭐ the parent's listener heard it go, and then come, as Unreal's would",
                List.of("parent off", "parent on"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One that throws as a tag starts it costs nobody else anything</b> — the other abilities the tag starts start,
     * the parent's listeners are told, as Unreal's loop over what it gathered calls every one; and whoever put the tag on
     * goes on, as a Blueprint error stays in its ability (said once). The same for an event: what it starts and every
     * listener — one of them broken, and told first — and whoever sent it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneThatThrowsCostsNobodyElseTheirTelling(GameTestHelper helper) {
        Fixture f = body(helper, BREAKS_ON_CHILD, SAYS_ON_CHILD, BREAKS_ON_PING, SAYS_ON_PING);
        var type = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        f.system.addTagListener(GameplayTag.of(CHAIN_PARENT), type, (t, now, was) -> TOLD.add("the parent's listener"));
        boolean threw = false;
        try {
            f.system.addLooseTag(GameplayTag.of(CHAIN_CHILD));
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "the tag went on, and nothing came back to who put it on",
                !threw && f.system.hasTag(GameplayTag.of(CHAIN_CHILD)));
        assertEq(
                helper,
                "⭐ the other one started, and the parent's listener heard",
                List.of("started by the child", "the parent's listener"),
                TOLD);
        TOLD.clear();
        GameplayTag ping = GameplayTag.of(PING);
        f.system.addEventListener(ping, true, event -> TOLD.add("the event's listener"));
        // the last added, so told first
        f.system.addEventListener(ping, true, event -> {
            throw new IllegalStateException("a listener that breaks");
        });
        threw = false;
        try {
            f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(helper, "nothing came back to who sent it", !threw);
        assertEq(
                helper,
                "⭐ the other one started, and the listener that did not break heard",
                List.of("started by the event", "the event's listener"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An event's filters are told in the order they were first listened on</b> — Unreal's array of filters
     * ({@code AbilitySystemComponent_Abilities.cpp:2607-2643}): the event's own tag before the one above it when it was
     * listened on first, and one emptied and listened on again goes last.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventsFiltersAreToldInTheOrderTheyWereFirstListenedOn(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag ping = GameplayTag.of(PING);
        AbilitySystemComponent.EventRegistration own = f.system.addEventListener(ping, event -> TOLD.add("its own"));
        f.system.addEventListener(GameplayTag.of("event.java"), event -> TOLD.add("above"));
        f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));
        f.system.removeEventListener(own);
        f.system.addEventListener(ping, event -> TOLD.add("its own again"));
        f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 1f));
        assertEq(
                helper,
                "⭐ its own tag first, listened on first; listened on again, after",
                List.of("its own", "above", "above", "its own again"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The authority switched off tells its owner its predicted run was cancelled</b> — the run it started under the
     * owner's key, cancelled under that key, as a server-started one is under its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoritySwitchedOffTellsItsOwnerItsPredictedRunWasCancelled(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int handle = server.grantAbility(GameplayAbilities.def(WAITING), 1);
        server.serverTryActivateAbility(
                handle, false, new com.lowdragmc.entitystudio.core.ability.PredictionKey(21, 0, false), null);
        assertTrue(
                helper,
                "it runs under the owner's key",
                server.ability(handle).isActive()
                        && server.activation(handle).activationKey().current() == 21);
        server.setEnabled(false);
        assertEq(
                helper,
                "⭐ and its owner was told it was confirmed and then cancelled",
                List.of("succeed 21", "cancel 21"),
                server.told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Every trigger of an ability that names the tag answers</b> — Unreal's loop goes through them all
     * ({@code AbilitySystemComponent_Abilities.cpp:2668-2692}): one the tag starts as it comes and keeps while it is
     * there is cancelled as it goes, though its trigger for the coming is listed first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTriggerOfAnAbilityThatNamesTheTagAnswers(GameTestHelper helper) {
        Fixture f = body(helper, STARTED_AND_KEPT);
        int handle = handle(f, STARTED_AND_KEPT);
        f.system.addLooseTag(GameplayTag.of(KEPT_TAG));
        assertTrue(helper, "the tag started it, once", f.system.ability(handle).isActive() && ACTIVATIONS.get() == 1);
        f.system.removeLooseTag(GameplayTag.of(KEPT_TAG));
        assertTrue(
                helper,
                "⭐ and its going cancelled it",
                !f.system.ability(handle).isActive() && CANCELLED_ENDS.get() == 1);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A grant given while an event is handled is not started by it</b> — Unreal's ability list lock holds it back
     * until the event is done ({@code AbilitySystemComponent_Abilities.cpp:2568}, {@code :308-314}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantGivenWhileAnEventIsHandledIsNotStartedByIt(GameTestHelper helper) {
        Fixture f = body(helper, GRANTS_BY_PARENT);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(LEVEL_CHILD), null, null, 1f));
        assertTrue(helper, "it granted the one the tag above triggers", f.system.abilityNamed(BY_PARENT) != null);
        assertEq(helper, "⭐ which this event did not start", List.of("grants"), TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A count moved across layers is told where it ends</b> — a removal taking from two layers is one step, as in
     * Unreal's one container, and a tag filed again as the replication mode changes is no step at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCountMovedAcrossLayersIsToldWhereItEnds(GameTestHelper helper) {
        Fixture f = body(helper);
        GameplayTag tag = GameplayTag.of("state.java.layered");
        f.system.addTagListener(
                tag,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (t, now, was) -> TOLD.add(was + " to " + now));
        f.system.addLooseTag(tag, 1, com.lowdragmc.entitystudio.core.ability.TagReplicationState.NONE);
        f.system.addLooseTag(tag, 1, com.lowdragmc.entitystudio.core.ability.TagReplicationState.TAG_ONLY);
        f.system.removeLooseTag(tag, 2, com.lowdragmc.entitystudio.core.ability.TagReplicationState.NONE);
        assertEq(helper, "⭐ one step down from two layers", List.of("0 to 1", "1 to 2", "2 to 0"), TOLD);
        // two tags filed again in turn: the second is moved after the first's taking off, which must not wake the
        // layers
        GameplayTag too = GameplayTag.of("state.java.layered_too");
        EffectDef granting = EffectDef.builder("estest:java_grants_layered")
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse("state.java.layered,state.java.layered_too")))
                .build();
        f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(granting), 0);
        TOLD.clear();
        f.system.addTagListener(
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (t, now, was) -> {
                    if (t.equals(tag) || t.equals(too)) {
                        TOLD.add(t.name() + " " + was + " to " + now);
                    }
                });
        f.system.setReplicationMode(com.lowdragmc.entitystudio.core.ability.EffectReplicationMode.MIXED);
        f.system.setReplicationMode(com.lowdragmc.entitystudio.core.ability.EffectReplicationMode.FULL);
        assertTrue(helper, "each held once, by the effect", f.system.tagCount(tag) == 1 && f.system.tagCount(too) == 1);
        assertEq(helper, "⭐ and none as they were filed again", List.of(), TOLD);
        helper.succeed();
    }

    // ---- the eleventh round (doc 33 §35.14) ----

    /**
     * ⚠️ <b>A retrigger whose end lets the body go asks for nothing</b> — the run it ends lets go of its body as it ends
     * (On End switching its object off), and the start it was making way for would be sent and then given up on without a
     * word: the server running a run nobody ends, the owner's mirror flashing on and off. Neither copy asks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetriggerWhoseEndLetsTheBodyGoAsksForNothing(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        int predicted = server.grantAbility(GameplayAbilities.def(RETRIGGER_LETS_GO), 1);
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(predicted));
        int k1 = owner.primaryInstance(predicted).activationKey().current();
        letGoOnEnd = true;
        assertTrue(helper, "pressed again, it is not started", !owner.tryActivateAbility(predicted));
        assertEq(helper, "⭐ a client copy asked only for the first", List.of("try " + k1), owner.told);

        letGoOnEnd = false;
        AbilityCopies.Answering authority = AbilityCopies.loaded(new AbilityCopies.Answering());
        int started = authority.grantAbility(GameplayAbilities.def(SERVER_RETRIGGER_LETS_GO), 1);
        assertTrue(helper, "the authority starts it for its player", authority.tryActivateAbility(started));
        int s1 = authority.primaryInstance(started).activationKey().current();
        letGoOnEnd = true;
        assertTrue(helper, "started again, it is not", !authority.tryActivateAbility(started));
        assertEq(
                helper,
                "⭐ the authority told its owner the first started and ended, and nothing more",
                List.of("succeed " + s1, "end " + s1),
                authority.told);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>What a run's owned tag starts that throws costs the run nothing</b> — as Unreal's {@code PreActivate} never
     * hears what {@code MonitoredTagChanged} started ({@code AbilitySystemComponent_Abilities.cpp:2683} drops the result,
     * {@code GameplayAbility.cpp:1022-1023} goes on to {@code ActivateAbility}): the run begins holding its tag, every
     * other ability the tag starts is tried — one of them a run of its own whose owned tag starts one that throws, which
     * begins too — every one listening above is told, and each that threw is said by its own name. The same for an event:
     * two that throw one throw, and the third still started.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatARunsOwnedTagStartsThatThrowsCostsTheRunNothing(GameTestHelper helper) {
        Fixture f = body(
                helper,
                OWNS_FIRSTS,
                FIRST_ON_TAG,
                SECOND_ON_TAG,
                FIRST_AGAIN_ON_TAG,
                SAYS_ON_FIRSTS,
                NESTED_ON_FIRSTS,
                THROWS_ON_NESTED,
                FIRST_ON_PARENT,
                SAME_ON_PING,
                SAME_AGAIN_ON_PING,
                SAYS_ON_PING);
        f.system.addTagListener(
                GameplayTag.of("state.java"),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (t, now, was) -> {
                    if (now > 0) {
                        TOLD.add("the one above heard");
                    }
                });
        boolean threw = false;
        try {
            threw = !f.system.tryActivateAbility(handle(f, OWNS_FIRSTS));
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ the run began, holding its tag",
                !threw
                        && f.system.ability(handle(f, OWNS_FIRSTS)).isActive()
                        && f.system.hasTag(GameplayTag.of(FIRSTS_TAG)));
        assertTrue(
                helper,
                "⭐ and so did the one its tag started whose own tag started one that threw",
                f.system.ability(handle(f, NESTED_ON_FIRSTS)).isActive()
                        && f.system.hasTag(GameplayTag.of(NESTED_TAG)));
        assertEq(
                helper,
                "⭐ every other one was tried and every one above told",
                List.of("started by the owned tag", "the one above heard"),
                TOLD);
        for (String broke :
                List.of(FIRST_ON_TAG, SECOND_ON_TAG, FIRST_AGAIN_ON_TAG, FIRST_ON_PARENT, THROWS_ON_NESTED)) {
            assertTrue(
                    helper,
                    "⭐ said by its own name: " + broke,
                    com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                            "ability-triggered-threw-server-" + broke + "#"));
        }
        TOLD.clear();
        threw = false;
        try {
            f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ an event's two throws of one throw stopped nothing",
                !threw && TOLD.equals(List.of("started by the event")));
        assertTrue(
                helper,
                "and each was said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-server-" + SAME_ON_PING + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-server-" + SAME_AGAIN_ON_PING + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A change whose ability throws still goes on and out</b> — an effect's tags all go on, each starting one that
     * throws (so whichever goes first, the other goes on past it), and a replicated tag's change is still declared to the
     * watchers.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChangeWhoseAbilityThrowsStillGoesOnAndOut(GameTestHelper helper) {
        Fixture f = body(helper, BREAKS_ON_CHILD, BREAKS_ON_OTHER);
        EffectDef granting = EffectDef.builder("estest:java_grants_past_a_throw")
                .lasting(30f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(CHAIN_CHILD + "," + OTHER_TAG)))
                .build();
        int effect = f.system.applyEffect(com.lowdragmc.entitystudio.core.effects.EffectSpec.of(granting), 0);
        assertTrue(
                helper,
                "⭐ every tag of the effect went on",
                f.system.hasTag(GameplayTag.of(CHAIN_CHILD)) && f.system.hasTag(GameplayTag.of(OTHER_TAG)));
        f.system.removeEffect(effect);
        f.system.clearStateDirty();
        f.system.addReplicatedTag(GameplayTag.of(CHAIN_CHILD));
        assertTrue(
                helper,
                "⭐ and a replicated one is declared to the watchers",
                f.system.hasTag(GameplayTag.of(CHAIN_CHILD)) && f.system.isStateDirty());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A start that waited for its grant and throws does not stop the read that brought the grant</b> — the server
     * started three before this client heard of their grants; when the grants arrive in the state the server sends, the
     * starts run there: the first throws as its body starts, the second breaks as a class that is not there does, each
     * said on this side by its own name — and the third still starts, and the rest of the message is still read.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartThatWaitedForItsGrantAndThrowsDoesNotStopTheRead(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int throwing = server.grantAbility(GameplayAbilities.def(BREAKS_ON_CLIENT), 1);
        int missing = server.grantAbility(GameplayAbilities.def(LINK_ON_CLIENT), 1);
        int kept = server.grantAbility(GameplayAbilities.def(SERVER_STARTED), 1);
        // the starts arrive before the grants do
        int key = 31;
        for (int handle : new int[] {throwing, missing, kept}) {
            owner.clientActivateAbilitySucceed(
                    handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(key++, 0, true), null);
        }
        assertTrue(helper, "they wait for their grants", owner.abilities().isEmpty());
        boolean threw = false;
        try {
            AbilityCopies.tell(server, owner);
        } catch (RuntimeException | LinkageError unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ the read went on", !threw && owner.abilities().size() == 3);
        assertTrue(
                helper,
                "⭐ the start after the two that threw still ran",
                owner.ability(kept).isActive());
        assertTrue(
                helper,
                "⭐ and each that threw was said on this side by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-pending-threw-client-" + BREAKS_ON_CLIENT + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-pending-threw-client-" + LINK_ON_CLIENT + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A start the server sends for a run still going here, whose end lets the body go, starts nothing after it</b> —
     * the stale run is let go, its On End switches the body off, and nothing of the new one is put on to be taken off
     * again: its owned tag does not flash on and off for those listening.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServersStartOverAStaleRunWhoseEndLetsTheBodyGoStartsNothing(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(SERVER_OWNING_LETS_GO), 1);
        AbilityCopies.tell(server, owner);
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(41, 0, true), null);
        assertTrue(
                helper,
                "the server's first start runs here",
                owner.ability(handle).isActive() && owner.hasTag(GameplayTag.of(LETGO_TAG)));
        owner.addTagListener(
                GameplayTag.of(LETGO_TAG),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (t, now, was) -> TOLD.add(now > 0 ? "on" : "off"));
        letGoOnEnd = true;
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(42, 0, true), null);
        assertTrue(helper, "the stale run was let go", !owner.ability(handle).isActive());
        assertEq(helper, "⭐ and its tag only came off", List.of("off"), TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Wait Gameplay Event with no tag hears every event</b> — Unreal's makes a filter of no tag, which is an empty
     * one ({@code AbilityTask_WaitGameplayEvent.cpp:39}, {@code AbilitySystemComponent_Abilities.cpp:2598}); and it says it
     * was given none.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitForAnEventWithNoTagHearsEveryEvent(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, WAITING)));
        AbilityActivation run = f.system.activation(handle(f, WAITING));
        var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.waitGameplayEvent(
                run, GameplayTag.NONE, null, false, false);
        wait.eventReceived.add(received -> TOLD.add("heard"));
        run.beginTask(wait);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(LEVEL_CHILD), null, null, 1f));
        assertEq(helper, "⭐ both", List.of("heard", "heard"), TOLD);
        assertTrue(
                helper,
                "and it said it was given no tag",
                com.lowdragmc.entitystudio.core.util.WarnOnce.said("ability-task-no-event-tag-" + WAITING));
        helper.succeed();
    }

    /** ⚠️ <b>An event sent with no tag reaches those listening with none</b> — Unreal's has no early return. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventSentWithNoTagReachesThoseListeningWithNone(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.addEventListener(GameplayTag.NONE, event -> TOLD.add("every event"));
        f.system.addEventListener(GameplayTag.NONE, true, event -> TOLD.add("no tag alone"));
        f.system.addEventListener(GameplayTag.of(PING), event -> TOLD.add("a tag"));
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.NONE, null, null, 1f));
        assertEq(
                helper,
                "⭐ the one on no tag alone, then the one on every event",
                List.of("no tag alone", "every event"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A client reading the tags it is told goes on past one whose ability throws</b> — the state a server sends is
     * read whole: both tags start an ability there that throws as it starts (so whichever is read first, the other is
     * read past it), each said by its own name on the client's side — the server's copy, which steers itself here,
     * throws too as it puts them on, and must not be what is read — and both are taken.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientReadingTheTagsItIsToldGoesOnPastOneThatThrows(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        server.grantAbility(GameplayAbilities.def(BREAKS_ON_CHILD), 1);
        server.grantAbility(GameplayAbilities.def(BREAKS_ON_OTHER), 1);
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        AbilityCopies.tell(server, owner);
        server.addReplicatedTag(GameplayTag.of(CHAIN_CHILD));
        server.addReplicatedTag(GameplayTag.of(OTHER_TAG));
        boolean threw = false;
        try {
            AbilityCopies.tell(server, owner);
        } catch (RuntimeException unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ reading went on", !threw);
        assertTrue(
                helper,
                "⭐ and took both tags",
                owner.hasTag(GameplayTag.of(CHAIN_CHILD)) && owner.hasTag(GameplayTag.of(OTHER_TAG)));
        assertTrue(
                helper,
                "each throw said on the client by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-client-" + BREAKS_ON_CHILD + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-client-" + BREAKS_ON_OTHER + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One listening with no tag hears every event</b> — Unreal's empty filter
     * ({@code AbilitySystemComponent_Abilities.cpp:2598}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneListeningWithNoTagHearsEveryEvent(GameTestHelper helper) {
        Fixture f = body(helper);
        f.system.addEventListener(
                GameplayTag.NONE, event -> TOLD.add(event.tag().name()));
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(LEVEL_CHILD), null, null, 1f));
        assertEq(helper, "⭐ both", List.of(PING, LEVEL_CHILD), TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An exact Wait Gameplay Event with no tag hears only an event sent with none</b> — Unreal's exact wait listens
     * on the tag itself ({@code AbilityTask_WaitGameplayEvent.cpp:35}, {@code AbilitySystemComponent_Abilities.cpp:2587});
     * and it says which of the two it does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExactWaitForAnEventWithNoTagHearsOnlyOneSentWithNone(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, WAITING)));
        AbilityActivation run = f.system.activation(handle(f, WAITING));
        var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask.waitGameplayEvent(
                run, GameplayTag.NONE, null, false, true);
        wait.eventReceived.add(received -> TOLD.add(received.payload().tag().isNone() ? "none" : "a tag"));
        run.beginTask(wait);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.NONE, null, null, 1f));
        assertEq(helper, "⭐ only the one sent with none", List.of("none"), TOLD);
        assertTrue(
                helper,
                "and it said it hears only that",
                com.lowdragmc.entitystudio.core.util.WarnOnce.said("ability-task-no-event-tag-exact-" + WAITING));
        helper.succeed();
    }

    /**
     * ⚠️ <b>An event sent with no tag starts nothing, and what it returns counts only what it started</b> — Unreal's
     * {@code HandleGameplayEvent} walks no tag for it ({@code AbilitySystemComponent_Abilities.cpp:2569}), an ability whose
     * trigger row was left unset answers to nothing, and the count is {@code TriggeredCount} ({@code :2566-2604}): those it
     * reaches are not in it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventSentWithNoTagStartsNothingAndCountsOnlyWhatItStarted(GameTestHelper helper) {
        Fixture f = body(helper, UNSET_TRIGGER, SAYS_ON_PING);
        assertTrue(
                helper,
                "the trigger row left unset was dropped as the ability was defined",
                !GameplayAbilities.def(UNSET_TRIGGER).settings().hasTriggers());
        f.system.addEventListener(GameplayTag.NONE, event -> TOLD.add("every event"));
        assertEq(
                helper,
                "⭐ sent with no tag, it started nothing",
                0,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.NONE, null, null, 1f)));
        assertEq(helper, "though it reached the one listening with none", List.of("every event"), TOLD);
        assertTrue(helper, "and the one whose trigger was left unset did not start", ACTIVATIONS.get() == 0);
        TOLD.clear();
        assertEq(
                helper,
                "⭐ one that starts one ability and reaches a listener counts the ability alone",
                1,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 1f)));
        assertEq(helper, "the ability, then the listener", List.of("started by the event", "every event"), TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>What a script sends with no tag goes with the payload's, or with none</b> — the payload's own tag stands in
     * for the call's left empty (ours, from when this was a node, waiting on the user's word, doc 33 §35.16), and neither
     * having one, it is sent with none, as Unreal's {@code HandleGameplayEvent} takes it: it reaches those listening with
     * no tag — from Send Gameplay Event To Actor and from an ability's own Send Gameplay Event.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptsEventWithNoTagGoesWithThePayloadsOrWithNone(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        f.system.addEventListener(GameplayTag.NONE, true, event -> TOLD.add("none"));
        f.system.addEventListener(GameplayTag.of(PING), true, event -> TOLD.add("the payload's"));
        var context = com.lowdragmc.entitystudio.runtime.script.ScriptContext.of(f.system.owner(), null, 0f, null);
        com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary.sendGameplayEventToActor(
                context, f.pig, GameplayTag.NONE, null);
        com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary.sendGameplayEventToActor(
                context, f.pig, GameplayTag.NONE, GameplayEventData.of(GameplayTag.of(PING)));
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, WAITING)));
        f.system.activation(handle(f, WAITING)).sendGameplayEvent(context, GameplayTag.NONE, null);
        assertEq(
                helper,
                "⭐ with none, with the payload's, and an ability's own with none",
                List.of("none", "the payload's", "none"),
                TOLD);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One given that breaks as a class that is not there does is given all the same</b> — an optional mod missing
     * is that ability broken and nothing else, kept where an exception is and said on this side by its own name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneGivenThatBreaksAsAMissingClassDoesIsGivenAllTheSame(GameTestHelper helper) {
        Fixture f = body(helper);
        int given = -1;
        boolean threw = false;
        try {
            given = f.system.grantAbility(GameplayAbilities.def(LINK_ON_GIVE), 1);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ given all the same", !threw && f.system.ability(given) != null);
        assertTrue(
                helper,
                "and said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-give-threw-server-" + LINK_ON_GIVE + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A tag goes on past what breaks as a class that is not there does</b> — a listener told first and an ability it
     * starts, each kept where an exception is and said on this side by its own name: the other listener is told, the
     * other ability starts, and whoever put the tag on goes on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagGoesOnPastWhatBreaksAsAMissingClassDoes(GameTestHelper helper) {
        Fixture f = body(helper, LINK_ON_TAG, SAYS_ON_LINK_TAG);
        GameplayTag link = GameplayTag.of(LINK_TAG);
        var comes = com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED;
        f.system.addTagListener(link, comes, (tag, now, was) -> TOLD.add("the tag heard"));
        // the last added is told first: the one that breaks goes before the other
        f.system.addTagListener(link, comes, (tag, now, was) -> {
            throw missing("a tag listener");
        });
        boolean threw = false;
        try {
            f.system.addLooseTag(link);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ the tag went on", !threw && f.system.hasTag(link));
        assertEq(
                helper,
                "⭐ past the listener and the ability that broke",
                List.of("the tag heard", "started by the link tag"),
                TOLD);
        assertTrue(
                helper,
                "each said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("asc-tag-listener-threw-server-" + LINK_TAG + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-server-" + LINK_ON_TAG + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>An event goes on past what breaks as a class that is not there does</b> — a listener told first, an ability
     * it starts and one asked whether it should start, each kept where an exception is and said on this side by its own
     * name: the other ability starts — the only one counted — the other listener is told, the one asked does not start,
     * and whoever sent it goes on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventGoesOnPastWhatBreaksAsAMissingClassDoes(GameTestHelper helper) {
        Fixture f = body(helper, LINK_ON_EVENT, SAYS_ON_LINK_EVENT, LINK_HOOKS);
        int hooks = handle(f, LINK_HOOKS);
        GameplayTag event = GameplayTag.of(LINK_EVENT);
        f.system.addEventListener(event, true, heard -> TOLD.add("the event heard"));
        f.system.addEventListener(event, true, heard -> {
            throw missing("an event listener");
        });
        int started = -1;
        boolean threw = false;
        try {
            started = f.system.handleGameplayEvent(GameplayEventData.of(event, null, null, 1f));
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ the event went on", !threw);
        assertEq(helper, "⭐ starting the one that did not break", 1, started);
        assertEq(
                helper,
                "and reaching the listener past the one that broke",
                List.of("started by the link event", "the event heard"),
                TOLD);
        assertTrue(
                helper,
                "the one asked about it did not start",
                !f.system.ability(hooks).isActive());
        assertTrue(
                helper,
                "each said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "asc-event-listener-threw-server-" + LINK_EVENT + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-triggered-threw-server-" + LINK_ON_EVENT + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-respond-threw-server-" + LINK_HOOKS + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A run hears its input past its own hearing breaking as a class that is not there does</b> — kept where an
     * exception is and said on this side by its own name: whoever pressed goes on, and the press still reaches the run's
     * wait for it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunHearsItsInputPastItsOwnBreakingAsAMissingClassDoes(GameTestHelper helper) {
        Fixture f = body(helper);
        int pressed = f.system.grantAbility(GameplayAbilities.def(LINK_ON_INPUT), 1, 9);
        f.system.abilityLocalInputPressed(9);
        assertTrue(helper, "pressed, it runs", f.system.ability(pressed).isActive());
        f.system.addReplicatedEventListener(
                com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent.INPUT_PRESSED,
                pressed,
                f.system.activation(pressed).activationKey(),
                () -> TOLD.add("the press reached its wait"));
        boolean threw = false;
        try {
            f.system.abilityLocalInputPressed(9);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ pressed again, the press went on past its hearing",
                !threw && TOLD.equals(List.of("the press reached its wait")));
        assertTrue(
                helper,
                "and it was said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-input-threw-server-" + LINK_ON_INPUT + "#"));
        f.system.addReplicatedEventListener(
                com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent.INPUT_RELEASED,
                pressed,
                f.system.activation(pressed).activationKey(),
                () -> TOLD.add("the release reached its wait"));
        threw = false;
        try {
            f.system.abilityLocalInputReleased(9);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ and the release went on past its hearing too",
                !threw && TOLD.equals(List.of("the press reached its wait", "the release reached its wait")));
        helper.succeed();
    }

    /**
     * Ends a run of {@link #LINK_HOOKS} inside the test — whose end breaks as a class that is not there does — rather than
     * leaving it to the body's going after the test, where what that end throws would reach the server's tick.
     */
    private static void endHere(GameTestHelper helper, Fixture f, int handle) {
        boolean threw = false;
        try {
            f.system.endAbility(handle);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "it ended past its own end",
                !threw && !f.system.ability(handle).isActive());
    }

    /**
     * ⚠️ <b>A run ends past its own end, a task and a binding breaking as a class that is not there does</b> — each kept
     * where an exception is, two said on this side by the ability's name: the run is over and its grant ready again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunEndsPastItsOwnBreakingAsAMissingClassDoes(GameTestHelper helper) {
        Fixture f = body(helper, LINK_HOOKS);
        int hooks = handle(f, LINK_HOOKS);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(hooks));
        boolean threw = false;
        try {
            f.system.endAbility(hooks);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ it ended past its own end, its task and its binding",
                !threw && !f.system.ability(hooks).isActive());
        assertTrue(
                helper,
                "each said by the ability's name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("ability-end-threw-server-" + LINK_HOOKS + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-let-go-threw-server-" + LINK_HOOKS + "#"));
        assertTrue(helper, "and it runs again", f.system.tryActivateAbility(hooks));
        endHere(helper, f, hooks);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One of a list that throws costs the others nothing, on every list here</b> — what hears a commit (one breaking
     * as a class that is not there does), a run's signal and its targeting cancelled, the player's confirm and cancel, and
     * what waits on a predicted run's confirmation: the others are told, the one that threw is said, and whatever told
     * them goes on — as a Blueprint's broken handler costs Unreal's broadcast nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneOfAListThatThrowsCostsTheOthersNothingOnEveryList(GameTestHelper helper) {
        Fixture f = body(helper, COMMITTER);
        int handle = handle(f, COMMITTER);
        List<String> told = new java.util.ArrayList<>();
        // the last added is told first, so the one that throws is added last on these
        f.system.onAbilityCommitted(spec -> told.add("commit"));
        f.system.onAbilityCommitted(spec -> {
            throw missing("a commit listener");
        });
        assertTrue(
                helper,
                "it runs and commits",
                f.system.tryActivateAbility(handle) && STARTED.get(0).commitAbility());
        var key = new com.lowdragmc.entitystudio.core.ability.PredictionKey(9, 0, false);
        var pressed = com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent.INPUT_PRESSED;
        f.system.addReplicatedEventListener(pressed, handle, key, () -> told.add("signal"));
        f.system.addReplicatedEventListener(pressed, handle, key, () -> {
            throw new IllegalStateException("a signal listener that breaks");
        });
        f.system.invokeReplicatedEvent(pressed, handle, key, key);
        f.system.addTargetDataCancelledListener(handle, key, () -> told.add("targeting cancelled"));
        f.system.addTargetDataCancelledListener(handle, key, () -> {
            throw new IllegalStateException("a targeting listener that breaks");
        });
        f.system.cancelAbilityTargetData(handle, key);
        var runKey = f.system.activation(handle).activationKey();
        f.system.addTargetDataSetListener(handle, runKey, (data, tag) -> told.add("target data"));
        f.system.addTargetDataSetListener(handle, runKey, (data, tag) -> {
            throw new IllegalStateException("a target data listener that breaks");
        });
        f.system.serverSetReplicatedTargetData(
                handle,
                runKey,
                com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.EMPTY,
                GameplayTag.NONE,
                runKey);
        // the player's confirm and cancel go first to last, so the one that throws is added first on these — each with
        // a
        // class of its own, as these two lists name no ability
        f.system.addGenericLocalConfirmCallback(() -> {
            throw new ConfirmBreaks();
        });
        f.system.addGenericLocalConfirmCallback(() -> told.add("confirm"));
        f.system.localInputConfirm();
        f.system.addGenericLocalCancelCallback(() -> {
            throw new CancelBreaks();
        });
        f.system.addGenericLocalCancelCallback(() -> told.add("cancel"));
        f.system.localInputCancel();
        assertEq(
                helper,
                "⭐ every other one was told",
                List.of("commit", "signal", "targeting cancelled", "target data", "confirm", "cancel"),
                told);
        for (String what : List.of(
                "the commit of '" + COMMITTER + "'",
                "the INPUT_PRESSED of '" + COMMITTER + "'",
                "the targeting of '" + COMMITTER + "' cancelled",
                "the target data of '" + COMMITTER + "'",
                "the confirm input#" + ConfirmBreaks.class.getName(),
                "the cancel input#" + CancelBreaks.class.getName())) {
            assertTrue(
                    helper,
                    "and the one that threw was said: " + what,
                    com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("asc-listener-threw-server-" + what));
        }

        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int predicted = server.grantAbility(GameplayAbilities.def(WAITING), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the owner predicts it", owner.tryActivateAbility(predicted));
        AbilityActivation run = owner.activation(predicted);
        run.onConfirm(() -> told.add("run confirmed"));
        run.onConfirm(() -> {
            throw missing("a confirm listener");
        });
        owner.clientActivateAbilitySucceed(predicted, run.activationKey(), null);
        assertTrue(
                helper,
                "⭐ and a predicted run's confirmation reached the other past it",
                told.contains("run confirmed")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "asc-listener-threw-client-'" + WAITING + "' confirmed#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Abilities started by tag are each tried whatever one throws</b> — as Unreal's loop calls each
     * ({@code AbilitySystemComponent_Abilities.cpp:1562-1584}): the second breaks as a class that is not there does, the
     * third throws the first's throw again, the last starts, and the caller is handed the first throw, the second under it
     * — and not the first under itself.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void abilitiesStartedByTagAreEachTriedWhateverOneThrows(GameTestHelper helper) {
        Fixture f = body(helper, MANY_FIRST, MANY_SECOND, MANY_FIRST_AGAIN, MANY_KEPT);
        Throwable caught = null;
        try {
            f.system.tryActivateAbilitiesByTag(GameplayTagContainer.parse(MANY_TAG), true);
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ the last of them started all the same",
                f.system.ability(handle(f, MANY_KEPT)).isActive());
        assertTrue(
                helper,
                "⭐ and the caller was handed the first throw, the second under it, and nothing more",
                caught == first && List.of(first.getSuppressed()).equals(List.of(missingSecond)));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A press starts every grant on its input whatever one throws</b> — as Unreal's
     * {@code AbilityLocalInputPressed} goes through them all ({@code AbilitySystemComponent_Abilities.cpp:2793-2844}): the
     * first breaks as a class that is not there does, the second throws, the last starts, and the caller is handed the
     * first — an {@code Error}, as it was — the second under it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressStartsEveryGrantOnItsInputWhateverOneThrows(GameTestHelper helper) {
        register();
        AbilitySystemComponent body = AbilityCopies.loaded(new AbilitySystemComponent());
        body.grantAbility(GameplayAbilities.def(MANY_SECOND), 1, 5);
        body.grantAbility(GameplayAbilities.def(MANY_FIRST), 1, 5);
        int kept = body.grantAbility(GameplayAbilities.def(MANY_KEPT), 1, 5);
        Throwable caught = null;
        try {
            body.abilityLocalInputPressed(5);
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ the last grant on it started all the same",
                body.ability(kept).isActive());
        assertTrue(
                helper,
                "⭐ and the caller was handed the first throw, the second under it",
                caught == missingSecond
                        && List.of(missingSecond.getSuppressed()).equals(List.of(first)));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One that cannot be made is given all the same, and a start of it is refused</b> — an optional mod missing as
     * its constructor runs: the grants after it go on, the grant is declared, each start of it is refused rather than
     * thrown, and it is said once by its own name. Unreal's instance is an object it always gets.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneThatCannotBeMadeIsGivenAllTheSameAndItsStartsRefused(GameTestHelper helper) {
        Fixture f = body(helper, WAITING, CANNOT_MAKE, WAITING_ONE);
        assertTrue(
                helper,
                "⭐ all three were given",
                f.system.abilities().size() == 3
                        && f.system.abilityNamed(CANNOT_MAKE) != null
                        && f.system.abilityNamed(WAITING_ONE) != null);
        assertTrue(
                helper,
                "and it was said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-make-threw-server-" + CANNOT_MAKE + "#"));
        f.system.clearStateDirty();
        int again = -1;
        boolean threw = false;
        try {
            again = f.system.grantAbility(GameplayAbilities.def(CANNOT_MAKE), 1);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ given again, it is a grant, declared to the watchers",
                !threw && again > 0 && f.system.isStateDirty());
        threw = false;
        boolean started = true;
        try {
            started = f.system.tryActivateAbility(again);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ and a start of it is refused, not thrown",
                !threw && !started && !f.system.ability(again).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>One that could not be made as it was given still answers its tag</b> — the tag's hook goes in before it is
     * made: the first making breaks, the tag comes on, and the start it makes then runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneThatCouldNotBeMadeAsItWasGivenStillAnswersItsTag(GameTestHelper helper) {
        Fixture f = body(helper, MADE_SECOND_TIME);
        assertTrue(helper, "its first making broke", MAKES.get() >= 1 && ACTIVATIONS.get() == 0);
        f.system.addLooseTag(GameplayTag.of(MADE_TAG));
        assertEq(helper, "⭐ the tag started it", 1, ACTIVATIONS.get());
        helper.succeed();
    }

    /**
     * ⚠️ <b>One taken away that breaks as a class that is not there does is taken away all the same</b> — its grant gone,
     * whoever took it away gone on, and said by its own name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneTakenAwayThatBreaksAsAMissingClassDoesIsTakenAwayAllTheSame(GameTestHelper helper) {
        Fixture f = body(helper, LINK_ON_REMOVE);
        int handle = handle(f, LINK_ON_REMOVE);
        boolean threw = false;
        boolean revoked = false;
        try {
            revoked = f.system.revokeAbility(handle);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ taken away", !threw && revoked && f.system.ability(handle) == null);
        assertTrue(
                helper,
                "and said by its own name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-remove-threw-server-" + LINK_ON_REMOVE + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A start its client asked for that throws is said on the server and gone past</b> — the client was told the
     * run started and then that it ended, and nothing comes out of the request's reading. And one that cannot be made is
     * refused there, the client told so — not left waiting on an answer.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartItsClientAskedForThatThrowsIsSaidAndGonePast(GameTestHelper helper) {
        register();
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering());
        int throwing = server.grantAbility(GameplayAbilities.def(REMOTE_THROWS), 1);
        int unmade = server.grantAbility(GameplayAbilities.def(CANNOT_MAKE_ASKED), 1);
        boolean threw = false;
        try {
            server.serverTryActivateAbility(
                    throwing, true, new com.lowdragmc.entitystudio.core.ability.PredictionKey(61, 0, false), null);
            server.serverTryActivateAbility(
                    unmade, true, new com.lowdragmc.entitystudio.core.ability.PredictionKey(62, 0, false), null);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ nothing came out of reading the requests", !threw);
        assertEq(
                helper,
                "⭐ its client told the first started and ended, the second refused",
                List.of("succeed 61", "end 61", "failed 62"),
                server.told);
        assertTrue(
                helper,
                "and the throw said on the server by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-remote-threw-server-" + REMOTE_THROWS + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A start the server sent that throws on the client is said there and gone past</b> — one it hands the client to
     * start, one it says it started: nothing comes out of reading what it sent, and each is said on the client by its name.
     * One it says it started that could be made as it was given on both sides, and not as it starts here, is refused as
     * one that cannot be made, not said as a throw — and, as Unreal's client missing its instance
     * ({@code AbilitySystemComponent_Abilities.cpp:2459-2463}), tells the server nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartTheServerSentThatThrowsOnTheClientIsSaidAndGonePast(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handed = server.grantAbility(GameplayAbilities.def(REMOTE_THROWS), 1);
        int started = server.grantAbility(GameplayAbilities.def(BREAKS_ON_CLIENT), 1);
        int unmade = server.grantAbility(GameplayAbilities.def(MADE_TWICE_SENT), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "made as it was given, on the server and here", SENT_MAKES.get() == 2);
        boolean threw = false;
        try {
            owner.clientTryActivateAbility(handed);
            owner.clientActivateAbilitySucceed(
                    started, new com.lowdragmc.entitystudio.core.ability.PredictionKey(71, 0, true), null);
            owner.told.clear();
            owner.clientActivateAbilitySucceed(
                    unmade, new com.lowdragmc.entitystudio.core.ability.PredictionKey(72, 0, true), null);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ nothing came out of reading what the server sent", !threw);
        assertTrue(
                helper,
                "none runs",
                !owner.ability(handed).isActive()
                        && !owner.ability(started).isActive()
                        && !owner.ability(unmade).isActive());
        assertTrue(
                helper,
                "⭐ each throw said on the client by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-remote-threw-client-" + REMOTE_THROWS + "#")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-remote-threw-client-" + BREAKS_ON_CLIENT + "#"));
        assertTrue(
                helper,
                "⭐ and the one that cannot be made as it starts said as that",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-make-threw-client-" + MADE_TWICE_SENT + "#")
                        && !com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "ability-remote-threw-client-" + MADE_TWICE_SENT + "#"));
        assertTrue(helper, "telling the server nothing, as Unreal's client missing its instance", owner.told.isEmpty());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A grant a tag trigger and an event trigger of one name both name is tried twice as the tag comes</b> — Unreal
     * looks at the grants a tag trigger names the tag on, and asks every trigger of theirs naming it, an event trigger
     * included ({@code AbilitySystemComponent_Abilities.cpp:2651-2683}); one triggered by the event alone is not tried by
     * the tag. The event then starts both once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantATagAndAnEventOfOneNameBothTriggerIsTriedTwiceAsTheTagComes(GameTestHelper helper) {
        Fixture f = body(helper, BY_TWIN_BOTH, BY_TWIN_EVENT);
        f.system.addLooseTag(GameplayTag.of(TWIN));
        assertEq(helper, "⭐ the tag tried the one both name twice, the event's own not at all", 2, ACTIVATIONS.get());
        assertEq(
                helper,
                "the event starts each once",
                2,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(TWIN), null, null, 1f)));
        helper.succeed();
    }

    /** ⚠️ <b>A script graph whose load breaks as a class that is not there does is no graph</b>, not a throw. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphWhoseLoadBreaksAsAMissingClassDoesIsNoGraph(GameTestHelper helper) {
        net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
        saved.putString("anything", "so that it is read at all");
        com.lowdragmc.entitystudio.runtime.script.EsScriptRunner runner = null;
        boolean threw = false;
        try {
            runner = com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(saved, () -> {
                throw new NoClassDefFoundError("com/example/missing/Node");
            });
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ no graph, and nothing thrown", !threw && runner == null);
        assertTrue(
                helper,
                "said once for this saved graph",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "script-load-threw-" + Integer.toHexString(System.identityHashCode(saved)) + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Execution one that could not be made as it was given is told it was given as it is first asked about
     * an event</b> — the one the question is asked on is the one kept for the grant (Unreal's class default object,
     * which hears {@code OnGiveAbility} at the grant, {@code AbilitySystemComponent_Abilities.cpp:586-589}), and it is
     * the one told it is taken away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateIsToldItWasGivenAsItIsFirstAskedAboutAnEvent(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(MADE_LATE_EACH), 1);
        assertTrue(
                helper,
                "it could not be made as it was given, and nothing was told",
                LATE_MAKES.get() == 1 && HOOKS.isEmpty());
        assertTrue(
                helper,
                "an event starts it",
                f.system.internalTryActivateAbility(
                        handle,
                        com.lowdragmc.entitystudio.core.ability.PredictionKey.NONE,
                        GameplayEventData.of(GameplayTag.of(PING), null, null, 1f)));
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "and taken away", f.system.revokeAbility(handle));
        assertEq(
                helper,
                "⭐ the one asked was told it was given before it was asked, the run ran and ended, the one asked "
                        + "was told it went",
                List.of("give", "avatar", "asked", "activate 1", "end", "remove"),
                HOOKS);
        assertTrue(
                helper,
                "the given, the asked and the taken away on the one asked, not on the run",
                HOOKED_BY.get(0) == HOOKED_BY.get(2)
                        && HOOKED_BY.get(0) == HOOKED_BY.get(5)
                        && HOOKED_BY.get(3) != HOOKED_BY.get(0));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Execution one that could not be made as it was given is told it was given as it is first started by
     * name</b> — no event, so nothing asks its question; the one kept for the grant (Unreal's class default object) is
     * made first all the same, told it was given, and told it went.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateIsToldItWasGivenAsItIsFirstStartedByName(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(MADE_LATE_EACH), 1);
        assertTrue(
                helper,
                "it could not be made as it was given, and nothing was told",
                LATE_MAKES.get() == 1 && HOOKS.isEmpty());
        assertTrue(helper, "it starts by name", f.system.tryActivateAbility(handle));
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "and taken away", f.system.revokeAbility(handle));
        assertEq(
                helper,
                "⭐ told it was given before the run, and taken away after",
                List.of("give", "avatar", "activate 1", "end", "remove"),
                HOOKS);
        assertTrue(
                helper,
                "the given and the taken away on the one kept, not on the run",
                HOOKED_BY.get(0) == HOOKED_BY.get(4) && HOOKED_BY.get(2) != HOOKED_BY.get(0));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One the server starts that its client could not make as it was given is told it was given there as the start
     * arrives</b> — made then, on the client, and told before it runs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneTheServerStartsThatItsClientCouldNotMakeIsToldItWasGivenAsItStarts(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(MIRROR_LATE), 1);
        HOOKS.clear();
        HOOKED_BY.clear();
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the client could not make it as it was given", MIRROR_MAKES.get() == 2 && HOOKS.isEmpty());
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(81, 0, true), null);
        assertEq(
                helper,
                "⭐ made as the start arrived, told it was given, and then run",
                List.of("give", "avatar", "activate 1"),
                HOOKS);
        assertTrue(
                helper,
                "all on the client's one",
                HOOKED_BY.get(0) == HOOKED_BY.get(2)
                        && owner.primaryInstance(handle) != null
                        && owner.ability(handle).isActive());

        // and Per Execution: the one kept for the grant made and told first, the run on one of its own
        int each = server.grantAbility(GameplayAbilities.def(MIRROR_LATE_EACH), 1);
        AbilityCopies.tell(server, owner);
        HOOKS.clear();
        HOOKED_BY.clear();
        assertTrue(helper, "the client could not make the second as it was given", MIRROR_EACH_MAKES.get() == 2);
        owner.clientActivateAbilitySucceed(
                each, new com.lowdragmc.entitystudio.core.ability.PredictionKey(82, 0, true), null);
        assertEq(
                helper,
                "⭐ the one kept for the grant told it was given before the run",
                List.of("give", "avatar", "activate 1"),
                HOOKS);
        assertTrue(helper, "the given on the one kept, the run on its own", HOOKED_BY.get(0) != HOOKED_BY.get(2));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A press on a client whose gate throws is refused there</b> — a server-started ability is asked on the client
     * first, as Unreal's is ({@code AbilitySystemComponent_Abilities.cpp:1660-1670}); its cost cannot be worked out: refused
     * and said, as on the server, and nothing sent — not handed to the press's caller.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressOnAClientWhoseGateThrowsIsRefusedThere(GameTestHelper helper) {
        register();
        com.lowdragmc.entitystudio.core.effects.CustomMagnitudes.define(
                THROWING_MAGNITUDE, (level, source, target, caller) -> {
                    throw new IllegalStateException("a cost that cannot be worked out");
                });
        var library = withEffects(
                clipLibrary(),
                ref -> THROWING_COST.equals(ref)
                        ? EffectDef.instant(
                                THROWING_COST,
                                EffectModifier.of(
                                        AttributeSets.STAMINA,
                                        ModOp.ADD_BASE,
                                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.custom(
                                                THROWING_MAGNITUDE)))
                        : null);
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent(), library);
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling(), library);
        int handle = server.grantAbility(GameplayAbilities.def(GATE_THROWS_SENT), 1);
        AbilityCopies.tell(server, owner);
        boolean threw = false;
        boolean started = true;
        try {
            started = owner.tryActivateAbility(handle);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ refused, not thrown, and nothing sent", !threw && !started && owner.told.isEmpty());
        assertTrue(
                helper,
                "and said on the client by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-gate-threw-client-" + GATE_THROWS_SENT + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Tasks ended by name are each ended whatever one throws, and a name added as one ends is ended in the same
     * pass</b> — as Unreal's {@code EndOrCancelTasksByInstanceName} walks its lists as they stand and empties them
     * ({@code GameplayAbility.cpp:1613-1672}): the one that throws is let go of and said, the rest are ended, the name
     * the second asks for is ended too, and nothing is left on the lists for a later pass to end a newer task by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tasksEndedByNameAreEachEndedWhateverOneThrows(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, WAITING)));
        AbilityActivation run = f.system.activation(handle(f, WAITING));
        List<String> ended = new java.util.ArrayList<>();
        run.beginTask(named("late", () -> ended.add("late")));
        run.beginTask(named("x", () -> {
            ended.add("x");
            run.endTaskByInstanceName("late");
        }));
        // the last begun is ended first, as Unreal walks them: the one that throws goes before the other
        run.beginTask(named("x", () -> {
            throw new TaskEndBreaks();
        }));
        run.beginTask(named("y", () -> ended.add("y begun first")));
        run.beginTask(named("y", () -> ended.add("y begun second")));
        run.endTaskByInstanceName("x");
        run.endTaskByInstanceName("y");
        boolean threw = false;
        try {
            run.timers().tick(0.05f);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "nothing came out of the pass", !threw);
        assertEq(
                helper,
                "⭐ the other x ended, the name it asked for in the same pass, and the y's the last begun first",
                List.of("x", "y begun second", "y begun first", "late"),
                ended);
        run.beginTask(named("x", () -> ended.add("a newer x")));
        run.endTaskByInstanceName("something else");
        run.timers().tick(0.05f);
        assertEq(
                helper,
                "⭐ and a newer x is not ended by a name left over",
                List.of("x", "y begun second", "y begun first", "late"),
                ended);
        assertTrue(
                helper,
                "the throw was said by the ability's name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-let-go-threw-server-" + WAITING + "#" + TaskEndBreaks.class.getName()));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Tasks confirmed by name are each confirmed whatever one throws, and each ended when asked</b> — as Unreal's
     * {@code ExternalConfirm(bEndTask)} always ends it ({@code GameplayTask.cpp:185-195}): the caller is handed the throw
     * once the rest are through. And one cancelled by name whose own cancel throws is still ended
     * ({@code ExternalCancel} always ends it, {@code :197-204}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void tasksConfirmedOrCancelledByNameAreEachEndedWhateverOneThrows(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, WAITING)));
        AbilityActivation run = f.system.activation(handle(f, WAITING));
        List<String> told = new java.util.ArrayList<>();
        run.beginTask(named("c", () -> told.add("first confirmed"), () -> {}, () -> told.add("first ended")));
        run.beginTask(named(
                "c",
                () -> {
                    throw new TaskConfirmBreaks();
                },
                () -> {},
                () -> told.add("second ended")));
        Throwable caught = null;
        try {
            run.confirmTaskByInstanceName("c", true);
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(helper, "⭐ the caller was handed the throw", caught instanceof TaskConfirmBreaks);
        assertEq(
                helper,
                "⭐ the one that threw ended all the same, and the other confirmed and ended",
                List.of("second ended", "first confirmed", "first ended"),
                told);
        told.clear();
        run.beginTask(named(
                "k",
                () -> {},
                () -> {
                    throw new TaskCancelBreaks();
                },
                () -> told.add("cancelled one ended")));
        run.cancelTaskByInstanceName("k");
        boolean threw = false;
        try {
            run.timers().tick(0.05f);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ and one whose own cancel throws is ended all the same",
                !threw && told.equals(List.of("cancelled one ended")));
        assertTrue(
                helper,
                "its cancel's throw said by the ability's name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-let-go-threw-server-" + WAITING + "#" + TaskCancelBreaks.class.getName()));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A task whose name cannot be told answers to none</b> — a mod's that throws as it is asked: a confirm by name
     * goes on past it to the task it names, and the next tick's end by name does too and empties its lists; said once.
     * It used to stop the confirm before anything was confirmed, and the pass with both lists left full.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskWhoseNameCannotBeToldAnswersToNone(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        AbilityActivation run = f.system.activation(handle);
        List<String> told = new java.util.ArrayList<>();
        run.beginTask(named("c", () -> told.add("c confirmed"), () -> {}, () -> told.add("c ended")));
        // begun last, so asked first
        run.beginTask(new com.lowdragmc.entitystudio.runtime.ability.AbilityTask() {
            @Override
            public String instanceName() {
                throw new NameBreaks();
            }

            @Override
            public void cancel() {}
        });
        boolean threw = false;
        try {
            run.confirmTaskByInstanceName("c", true);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ the one named was confirmed and ended past it, and nothing came out",
                !threw && told.equals(List.of("c confirmed", "c ended")));
        run.beginTask(named("d", () -> told.add("d ended")));
        run.endTaskByInstanceName("d");
        run.timers().tick(0.05f);
        assertTrue(helper, "⭐ an end by name the next tick went past it too", told.contains("d ended"));
        run.beginTask(named("d", () -> told.add("a newer d ended")));
        run.endTaskByInstanceName("something else");
        run.timers().tick(0.05f);
        assertTrue(
                helper,
                "and emptied its lists: a newer d is not ended by the old name",
                !told.contains("a newer d ended"));
        assertTrue(
                helper,
                "said by its ability",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-task-name-threw-server-" + WAITING + "#" + NameBreaks.class.getName()));
        helper.succeed();
    }

    private static final class NameBreaks extends IllegalStateException {
        NameBreaks() {
            super("a task's name that breaks as it is asked");
        }
    }

    /**
     * ⚠️ <b>A task asked to end twice is ended once</b> — as Unreal's {@code EndTask} does nothing to one already finished
     * ({@code GameplayTask.cpp:171}): one that ends itself as it is confirmed by name, and is asked to end by that
     * confirm too, is let go of once; one the run's end let go of is not let go of again when it ends itself after.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskAskedToEndTwiceIsEndedOnce(GameTestHelper helper) {
        Fixture f = body(helper, WAITING);
        int handle = handle(f, WAITING);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        AbilityActivation run = f.system.activation(handle);
        List<String> told = new java.util.ArrayList<>();
        com.lowdragmc.entitystudio.runtime.ability.AbilityTask[] self =
                new com.lowdragmc.entitystudio.runtime.ability.AbilityTask[1];
        self[0] = named("c", () -> run.endTask(self[0]), () -> {}, () -> told.add("ended as it confirmed"));
        run.beginTask(self[0]);
        run.confirmTaskByInstanceName("c", true);
        assertEq(helper, "⭐ ended once, not again as the confirm ends it", List.of("ended as it confirmed"), told);
        com.lowdragmc.entitystudio.runtime.ability.AbilityTask late =
                named("late", () -> told.add("let go of by the end"));
        run.beginTask(late);
        assertTrue(helper, "the run ends", f.system.endAbility(handle));
        run.endTask(late);
        assertEq(
                helper,
                "⭐ and one the run's end let go of is not let go of again",
                List.of("ended as it confirmed", "let go of by the end"),
                told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>One made late that takes its own grant away as it is told it was given is not made again</b> — the start that
     * made it asks again after its giving, finds the grant gone, and stops: given once, taken away once, nothing left over.
     * Unreal's lock keeps a ClearAbility inside a start from landing ({@code AbilitySystemComponent_Abilities.cpp:1723-1724},
     * {@code :495-524}). Per Actor started by name, Per Execution by an event.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateThatTakesItsGrantAwayAsItIsGivenIsNotMadeAgain(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(REVOKES_LATE), 1);
        boolean started = f.system.tryActivateAbility(handle);
        assertTrue(
                helper,
                "⭐ the start stopped, and the grant is gone",
                !started && f.system.ability(handle) == null && f.system.primaryInstance(handle) == null);
        assertEq(helper, "⭐ given once and taken away once, nothing else", List.of("give", "avatar", "remove"), HOOKS);

        HOOKS.clear();
        HOOKED_BY.clear();
        REVOKE_MAKES.set(0);
        int each = f.system.grantAbility(GameplayAbilities.def(REVOKES_LATE_EACH), 1);
        boolean byEvent = f.system.internalTryActivateAbility(
                each,
                com.lowdragmc.entitystudio.core.ability.PredictionKey.NONE,
                GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        assertTrue(helper, "⭐ by an event too: stopped, the grant gone", !byEvent && f.system.ability(each) == null);
        assertEq(helper, "⭐ given once, taken away once, and never asked", List.of("give", "avatar", "remove"), HOOKS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Execution one whose runs cannot be made is refused</b> — made as it was given, so the start goes past its
     * giving; the run's own instance breaks as it is made: refused, not thrown, said by its name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionOneWhoseRunsCannotBeMadeIsRefused(GameTestHelper helper) {
        Fixture f = body(helper, RUN_CANNOT_MAKE);
        int handle = handle(f, RUN_CANNOT_MAKE);
        assertTrue(helper, "made as it was given", RUN_MAKES.get() == 1);
        boolean threw = false;
        boolean started = true;
        try {
            started = f.system.tryActivateAbility(handle);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ refused, not thrown",
                !threw && !started && !f.system.ability(handle).isActive());
        assertTrue(
                helper,
                "and said by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-make-threw-server-" + RUN_CANNOT_MAKE + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One made late is told it was given before a start's gates are asked</b> — so a start the gates refuse still
     * makes and tells it: the giving is the grant's, not the start's, as Unreal's comes at the grant.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateIsToldItWasGivenEvenByAStartItsGatesRefuse(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(MADE_LATE_GATED), 1);
        f.system.addLooseTag(GameplayTag.of(BLOCKING_TAG));
        assertTrue(helper, "the gates refuse it", !f.system.tryActivateAbility(handle));
        assertEq(helper, "⭐ but it was made and told it was given first", List.of("give", "avatar"), HOOKS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Java ability's On Commit Execute that breaks costs the commit nothing</b> — the cost is paid before it, and
     * who listens for commits is told after it, as Unreal's {@code NotifyAbilityCommit} always follows
     * {@code K2_CommitExecute} ({@code GameplayAbility.cpp:600}, {@code :603}, {@code :606}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOnCommitExecuteThatBreaksCostsTheCommitNothing(GameTestHelper helper) {
        Fixture f = body(helper, COMMIT_BREAKS);
        int handle = handle(f, COMMIT_BREAKS);
        f.system.onAbilityCommitted(spec -> TOLD.add("commit heard"));
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        boolean threw = false;
        boolean committed = false;
        try {
            committed = f.system.activation(handle).commitAbility();
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ committed, and paid", !threw && committed);
        assertEq(helper, "the cost", 16f, f.system.attribute(AttributeSets.STAMINA), EPS);
        assertEq(helper, "⭐ who listens told, after the hook", List.of("hook", "commit heard"), TOLD);
        assertTrue(
                helper,
                "and the throw said by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-commit-threw-server-" + COMMIT_BREAKS + "#"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One made late whose giving switches its body off is asked nothing after</b> — the start that made it asks,
     * once it is given, whether the body is still there to run on, and stops: not asked about the event on a body
     * switched off, where nothing is asked anything ({@code internalTryActivateAbility}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateWhoseGivingSwitchesItsBodyOffIsAskedNothingAfter(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(SWITCHES_OFF_LATE), 1);
        HOOKS.clear();
        HOOKED_BY.clear();
        boolean started = f.system.internalTryActivateAbility(
                handle,
                com.lowdragmc.entitystudio.core.ability.PredictionKey.NONE,
                GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        assertTrue(helper, "⭐ the start stopped, the body switched off", !started && !f.system.isActive());
        assertEq(helper, "⭐ given, and not asked about the event", List.of("give", "avatar"), HOOKS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A client copy made late that switches its body off as it is given is not run there</b> — the client asks, once
     * it is given, whether it is still on, and stops: its owned tag never goes on a body switched off, where the run
     * used to be set up — the tag on, heard — and only then given up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCopyMadeLateThatSwitchesItsBodyOffAsItIsGivenIsNotRunThere(GameTestHelper helper) {
        register();
        AbilitySystemComponent server = AbilityCopies.loaded(new AbilitySystemComponent());
        AbilityCopies.Telling owner = AbilityCopies.loaded(new AbilityCopies.Telling());
        int handle = server.grantAbility(GameplayAbilities.def(MIRROR_SWITCHES_OFF), 1);
        AbilityCopies.tell(server, owner);
        assertTrue(helper, "the client could not make it as it was given", MIRROR_SWITCH_MAKES.get() == 2);
        List<String> heard = new java.util.ArrayList<>();
        owner.addTagListener(
                GameplayTag.of(OWNED_M),
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> heard.add(now > 0 ? "on" : "off"));
        HOOKS.clear();
        HOOKED_BY.clear();
        owner.clientActivateAbilitySucceed(
                handle, new com.lowdragmc.entitystudio.core.ability.PredictionKey(83, 0, true), null);
        assertEq(helper, "made as the start arrived, and told it was given", List.of("give", "avatar"), HOOKS);
        assertTrue(
                helper,
                "⭐ not run on the body it switched off, and its tag never went on",
                !owner.isActive() && !owner.ability(handle).isActive() && heard.isEmpty());
        helper.succeed();
    }

    /**
     * ⚠️ <b>One whose factory makes nothing could not be made</b> — given all the same, its start refused and not thrown,
     * and said as one that could not be made, as one whose factory throws: not as one with nothing to run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneWhoseFactoryMakesNothingCouldNotBeMade(GameTestHelper helper) {
        Fixture f = body(helper, MAKES_NOTHING);
        int handle = handle(f, MAKES_NOTHING);
        boolean threw = false;
        boolean started = true;
        try {
            started = f.system.tryActivateAbility(handle);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ given, and its start refused, not thrown", handle > 0 && !threw && !started);
        assertTrue(
                helper,
                "⭐ said as one that could not be made",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-make-threw-server-" + MAKES_NOTHING + "#" + IllegalStateException.class.getName()));
        assertTrue(
                helper,
                "not as one with nothing to run",
                !com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("ability-no-entry-" + MAKES_NOTHING));
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Java ability's hooks for a task waiting on the confirm that break cost the wait nothing</b> — the wait starts
     * past the beginning's throw and answers the confirm past the end's missing class, each said by the ability's name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aConfirmWaitGoesOnPastItsAbilitysHooksBreaking(GameTestHelper helper) {
        Fixture f = body(helper, CONFIRM_WAIT_BREAKS);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle(f, CONFIRM_WAIT_BREAKS)));
        AbilityActivation run = f.system.activation(handle(f, CONFIRM_WAIT_BREAKS));
        var wait = com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask.waitConfirmCancel(run);
        wait.onConfirm.add(ignored -> TOLD.add("confirmed"));
        boolean threw = false;
        try {
            run.beginTask(wait);
            f.system.inputConfirm();
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ the wait started and answered the confirm", !threw && TOLD.equals(List.of("confirmed")));
        assertTrue(
                helper,
                "each hook's throw said by the ability's name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("ability-confirm-wait-threw-server-"
                                + CONFIRM_WAIT_BREAKS + "#java.lang.IllegalStateException")
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("ability-confirm-wait-threw-server-"
                                + CONFIRM_WAIT_BREAKS + "#java.lang.NoClassDefFoundError"));
        helper.succeed();
    }

    /**
     * ⚠️ <b>One made after it could not be made as it was given is told it was given then, before it runs — and so is
     * told it is taken away</b> — Unreal tells its {@code OnGiveAbility} at the grant
     * ({@code AbilitySystemComponent_Abilities.cpp:580-589}); here, where it is first made: its give-time setting up (a
     * passive starting itself) is not skipped, and it is not told it was taken away without having been told it was
     * given.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneMadeLateIsToldItWasGivenBeforeItRuns(GameTestHelper helper) {
        Fixture f = body(helper);
        int handle = f.system.grantAbility(GameplayAbilities.def(MADE_LATE), 1);
        assertTrue(
                helper,
                "it could not be made as it was given, and nothing was told",
                LATE_MAKES.get() == 1 && HOOKS.isEmpty());
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "it is ended", f.system.endAbility(handle));
        assertTrue(helper, "and taken away", f.system.revokeAbility(handle));
        assertEq(
                helper,
                "⭐ told it was given before it ran, and taken away after",
                List.of("give", "avatar", "activate 1", "end", "remove"),
                HOOKS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Execution one that cannot be made is refused, by name and by an event</b> — the one kept for the grant,
     * which each start makes first ({@code madeAsGiven}), breaks: each start refused, not thrown. (One made as it was given
     * whose runs cannot be made is {@link #aPerExecutionOneWhoseRunsCannotBeMadeIsRefused}.) Unreal's Per Execution
     * instance is always made; its nearest is the Per Actor one it refuses when its instance is missing
     * ({@code AbilitySystemComponent_Abilities.cpp:1854-1859}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionOneThatCannotBeMadeIsRefusedByNameAndByAnEvent(GameTestHelper helper) {
        Fixture f = body(helper, CANNOT_MAKE_EACH);
        int handle = handle(f, CANNOT_MAKE_EACH);
        boolean threw = false;
        boolean byName = true;
        boolean byEvent = true;
        try {
            byName = f.system.tryActivateAbility(handle);
            byEvent = f.system.internalTryActivateAbility(
                    handle,
                    com.lowdragmc.entitystudio.core.ability.PredictionKey.NONE,
                    GameplayEventData.of(GameplayTag.of(PING), null, null, 1f));
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ both refused, nothing thrown",
                !threw && !byName && !byEvent && !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A start whose gate throws is refused, and the client that asked for it answered</b> — its cost's own
     * calculation throws (a Java magnitude): refused and said once, the client told no and its input let go, where the
     * throw used to leave its prediction waiting on an answer that never came.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartWhoseGateThrowsIsRefusedAndItsClientAnswered(GameTestHelper helper) {
        register();
        com.lowdragmc.entitystudio.core.effects.CustomMagnitudes.define(
                THROWING_MAGNITUDE, (level, source, target, caller) -> {
                    throw new IllegalStateException("a cost that cannot be worked out");
                });
        var library = withEffects(
                clipLibrary(),
                ref -> THROWING_COST.equals(ref)
                        ? EffectDef.instant(
                                THROWING_COST,
                                EffectModifier.of(
                                        AttributeSets.STAMINA,
                                        ModOp.ADD_BASE,
                                        com.lowdragmc.entitystudio.core.effects.EffectMagnitude.custom(
                                                THROWING_MAGNITUDE)))
                        : null);
        AbilityCopies.Answering server = AbilityCopies.loaded(new AbilityCopies.Answering(), library);
        int handle = server.grantAbility(GameplayAbilities.def(GATE_THROWS), 1);
        boolean threw = false;
        try {
            server.serverTryActivateAbility(
                    handle, true, new com.lowdragmc.entitystudio.core.ability.PredictionKey(91, 0, false), null);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "nothing came out of reading the request", !threw);
        assertEq(helper, "⭐ its client was told no", List.of("failed 91"), server.told);
        assertTrue(
                helper,
                "and the input it pressed let go",
                !server.ability(handle).isInputPressed());
        assertTrue(
                helper,
                "and it was said by its name",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "ability-gate-threw-server-" + GATE_THROWS + "#"));
        helper.succeed();
    }

    private static GameplayEventData ping(String instigatorTags, String targetTags) {
        return new GameplayEventData(
                GameplayTag.of(PING),
                null,
                null,
                0f,
                GameplayTagContainer.parse(instigatorTags),
                GameplayTagContainer.parse(targetTags),
                null,
                null,
                null,
                null);
    }

    /**
     * ⭐⭐ <b>An event's two tag containers are checked against the ability's source and target tags</b> — Unreal's
     * Source/Target Required/Blocked Tags, read off {@code InstigatorTags} and {@code TargetTags}
     * ({@code GameplayAbility.cpp:409-427}): required means every one, blocked means any one.
     *
     * <p>⚠️ Only when an event starts it. Activated by name there is no source or target to check, and Unreal passes
     * none — so the same ability that refused the bare event starts.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void anEventsTagsAreCheckedAgainstTheSourceAndTargetTags(GameTestHelper helper) {
        Fixture f = body(helper, SIDED);
        int handle = handle(f, SIDED);

        assertEq(
                helper,
                "⚠️ an event carrying no tags lacks what both sides require",
                0f,
                f.system.handleGameplayEvent(ping("", "")),
                EPS);
        assertTrue(
                helper,
                "and says which side",
                "the event's instigator does not meet its source tags"
                        .equals(f.system.whyNotActivate(handle, ping("", "state.exposed"))));
        assertTrue(
                helper,
                "or the other",
                "the event's target does not meet its target tags"
                        .equals(f.system.whyNotActivate(handle, ping("team.red", ""))));
        assertEq(helper, "nothing ran", 0f, ACTIVATIONS.get(), EPS);

        assertEq(
                helper,
                "⭐ both sides met, it starts",
                1f,
                f.system.handleGameplayEvent(ping("team.red", "state.exposed")),
                EPS);
        assertEq(
                helper,
                "a blocked tag on the instigator refuses it",
                0f,
                f.system.handleGameplayEvent(ping("team.red state.disguised", "state.exposed")),
                EPS);
        assertEq(helper, "so one cast so far", 1f, ACTIVATIONS.get(), EPS);

        assertTrue(helper, "⚠️ by name there is no event to check, and it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "two casts", 2f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Java ability answers whether an event starts it</b> — Unreal's {@code ShouldAbilityRespondToEvent}
     * ({@code GameplayAbility.cpp:578}): asked with the event, refusing means not starting, and an activation by name
     * is never asked.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aJavaAbilityAnswersWhetherAnEventStartsIt(GameTestHelper helper) {
        Fixture f = body(helper, PICKY);
        int handle = handle(f, PICKY);
        GameplayTag ping = GameplayTag.of(PING);

        assertEq(
                helper,
                "too small: refused",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 0.5f)),
                EPS);
        assertEq(helper, "it was asked", 1f, ASKED.get(), EPS);
        assertEq(helper, "and did not run", 0f, ACTIVATIONS.get(), EPS);

        assertEq(
                helper,
                "⭐ big enough: it starts",
                1f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)),
                EPS);
        assertEq(helper, "asked again", 2f, ASKED.get(), EPS);
        assertEq(helper, "and ran", 1f, ACTIVATIONS.get(), EPS);

        assertTrue(helper, "by name it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "⚠️ without being asked", 2f, ASKED.get(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>An event refused does not end the run it would have retriggered.</b> Unreal asks before it ends the
     * running instance to start again ({@code AbilitySystemComponent_Abilities.cpp:1800} before {@code :1838}), so a
     * refusal leaves the cast that is running alone — and an event it does answer ends it and starts the next.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aRefusedEventLeavesTheRunItWouldHaveRetriggered(GameTestHelper helper) {
        Fixture f = body(helper, PICKY_STAYING);
        int handle = handle(f, PICKY_STAYING);
        GameplayTag ping = GameplayTag.of(PING);

        assertEq(
                helper, "it starts", 1f, f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)), EPS);
        var first = f.system.activation(handle);
        assertEq(
                helper,
                "refused while running",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 0f)),
                EPS);
        assertTrue(
                helper,
                "⚠️ and the running one was left alone",
                f.system.activation(handle) == first && !first.hasEnded());
        assertEq(helper, "nothing ended", 0f, ENDS.get(), EPS);

        assertEq(
                helper,
                "answered while running: retriggered",
                1f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)),
                EPS);
        assertTrue(helper, "the first run ended", ENDS.get() == 1);
        // a Per Actor ability, as only one retriggers: the second run is its one instance again
        assertTrue(
                helper,
                "and a second runs, on the same instance",
                f.system.activation(handle) == first && !first.hasEnded() && ACTIVATIONS.get() == 2);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An event is asked about before the gates are</b> — Unreal's order: {@code ShouldAbilityRespondToEvent}
     * and then {@code CanActivateAbility} ({@code AbilitySystemComponent_Abilities.cpp:1799-1829}). It used to be
     * asked last, because the cast it was asked of had to be built first; it is asked now of the instance kept for the
     * grant, Unreal's {@code AbilitySource}.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void anEventIsAskedAboutBeforeTheGates(GameTestHelper helper) {
        Fixture f = body(helper, PICKY_GATED);
        GameplayTag ping = GameplayTag.of(PING);

        assertEq(
                helper,
                "refused by its tag requirement",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)),
                EPS);
        assertEq(helper, "⭐ having been asked first", 1f, ASKED.get(), EPS);
        assertEq(helper, "and not run", 0f, ACTIVATIONS.get(), EPS);

        f.system.addLooseTag(GameplayTag.of(READY_TAG));
        assertEq(
                helper,
                "with the tag it starts",
                1f,
                f.system.handleGameplayEvent(GameplayEventData.of(ping, null, null, 2f)),
                EPS);
        assertEq(helper, "asked again", 2f, ASKED.get(), EPS);
        assertEq(helper, "and ran", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }

    /** ⚠️ <b>An answer that throws is a no</b> — and the body is not left wedged: by name it still starts. */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void anAnswerThatThrowsRefusesTheEvent(GameTestHelper helper) {
        Fixture f = body(helper, TOUCHY);
        int handle = handle(f, TOUCHY);

        assertEq(
                helper,
                "refused",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING), null, null, 2f)),
                EPS);
        assertTrue(helper, "after asking, without running", ASKED.get() == 1 && ACTIVATIONS.get() == 0);
        assertTrue(helper, "by name it still starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "and ran", 1f, ACTIVATIONS.get(), EPS);
        helper.succeed();
    }
}
