package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A hit answered by a graph</b> — design doc 32 §3.4 end to end, headless: the window finds a
 * body, the script's {@code On Hit} runs, {@code Apply Damage} takes the number off the window's own
 * Set By Caller row and hurts it <b>with the attacker attached</b>.
 *
 * <p>And the other way in: {@link #aScriptRunsTheWholePipelineWithNoNotifyAnywhere} proves the
 * pipeline is callable from a graph — {@code Attack Overlap} produces the same hits through the same
 * event with no notify, no montage and no animation involved, which is what "I want to trigger it
 * myself" needs.
 *
 * <h2>What the target is</h2>
 *
 * <p><b>An ordinary pig</b>, with no prefab and no volume of ours anywhere on it. That is the case
 * that matters in Minecraft and the one the window could not answer at all until doc 32's plain-body
 * pass: almost everything a character fights is a vanilla entity.
 *
 * <p>⚠️ Skips when the natives are absent, like every query test.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CombatNodesGameTest {

    private CombatNodesGameTest() {}

    private static final String BATCH = "collider";
    private static final String SCRIPT_REF = "estest:combat_nodes";
    private static final String MONTAGE_REF = "estest:slash";
    private static final String WINDOW = "Slash";
    private static final String SMASH = "Smash";
    private static final String LUNGE = "Lunge";
    /** How far the far pig stands from the attacker: well past the volume's reach. */
    private static final int FAR = 6;

    private static final float DAMAGE = 5f;
    /** The Set By Caller tag the window carries its damage under. */
    private static final GameplayTag DAMAGE_TAG = GameplayTag.of("damage");
    /**
     * The reach of the attacker's volume: it sits on the body, so it has to cover the gap itself — with room to spare.
     * ⚠️ Not 2: the near pig's box starts 1.55 blocks out. 2 missed now and then at 8.4 million blocks
     * (x = 8404112.5), and 2.5 still did at 14 million (x = -14045768.5), both 2026-10-01 — but a volume is placed
     * from its collision world's origin ({@code ColliderComponent.placeInWorld}), so a float a block apart out there
     * is not why. The overlap test prints what each stage saw when it misses.
     */
    private static final float BLADE_REACH = 2.5f;

    /**
     * The graph under test:
     *
     * <pre>
     *   On Hit("Slash") ─► Apply Damage(base = Set By Caller "damage", bypassCooldown) ─► Set damaged (> 0)
     *                                                                                    Set part
     *   On Hit()        ─► Set window                       // every window, filtered by nothing
     *   Custom Script Event("smash") ─► Attack Overlap(window = "Smash") ─► Set smashHits (its size)
     * </pre>
     *
     * ⚠️ The damage is <b>not</b> a constant here: it is read back out of the notify's Set By Caller
     * row with {@code Get Hit Set By Caller Magnitude}, which is the arrangement the sword example ships for its
     * launch height and the one that would break silently if the row did not survive the window.
     */
    private static CompoundTag script(org.joml.Vector3f lungeFrom, org.joml.Vector3f lungeTo) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel hit = GraphAuthoring.addEvent(model, Body.ON_HIT, new Vector2f(0, 0));
        GraphAuthoring.setFilter(hit, "window", WINDOW);
        NodeModel carried = GraphAuthoring.addFunction(
                model, CombatLibrary.class, "getHitSetByCallerMagnitude", new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(carried, "dataTag", DAMAGE_TAG.name());
        GraphAuthoring.setInputConstant(carried, "defaultIfNotFound", 1f);
        NodeModel damage = GraphAuthoring.addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(300, 0));
        GraphAuthoring.wire(model, hit, "next", damage, "trigger");
        GraphAuthoring.wire(model, carried, MemberNodes.RESULT, damage, "baseDamage");
        GraphAuthoring.setInputConstant(damage, "bypassCooldown", true);
        // ⚠️⚠️ Deliberately FIVE TIMES vanilla's own melee push, and that is what makes the pin
        // assertable at all: Minecraft knocks a body back by 0.4 for <b>any</b> damage from an
        // entity ({@code LivingEntity.hurt}), so "it moved" says nothing about our pin. Only a
        // magnitude vanilla's own could not produce does.
        GraphAuthoring.setInputConstant(damage, "knockback", 2f);
        NodeModel through = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode.class, new Vector2f(450, 200));
        GraphAuthoring.wire(model, damage, MemberNodes.RESULT, through, "a");
        GraphAuthoring.setInputConstant(through, "b", 0f);
        NodeModel damaged = set(model, "damaged", through, "out", 600, 0);
        GraphAuthoring.wire(model, damage, "next", damaged, "trigger");
        NodeModel part = set(model, "part", hit, "part", 900, 0);
        GraphAuthoring.wire(model, damaged, "next", part, "trigger");

        NodeModel any = GraphAuthoring.addEvent(model, Body.ON_HIT, new Vector2f(0, 400));
        NodeModel window = set(model, "window", any, "name", 300, 400);
        GraphAuthoring.wire(model, any, "next", window, "trigger");

        // ⚠️ A window of the script's own, disarmed half way: Borrow Collision lights the attacker's
        // OWN attack volume — the target pin unwired means the script's owner, and ScriptTargets looks
        // below it, which is where the es:attack collider is — then Set Collision Enabled turns it off
        // while the borrow is open, which is what a disarm, a broken weapon or a parried swing is. The
        // attack in between must find nobody, and Return Collision hands the borrow back.
        NodeModel disarmEvent =
                GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1300));
        GraphAuthoring.setOption(disarmEvent, "name", "disarmedSmash");
        NodeModel borrow =
                GraphAuthoring.addFunction(model, ColliderComponent.class, "borrowCollision", new Vector2f(300, 1300));
        GraphAuthoring.wire(model, disarmEvent, "next", borrow, "trigger");
        // one Is Collision Enabled, read before the disarm and after it: worked out for each reader, it answers
        // both ways — and "true" is the answer a dropped call could never give
        NodeModel isOn = GraphAuthoring.addFunction(
                model, ColliderComponent.class, "isCollisionEnabled", new Vector2f(900, 1500));
        NodeModel lit = set(model, "borrowedOn", isOn, MemberNodes.RESULT, 450, 1150);
        GraphAuthoring.wire(model, borrow, "next", lit, "trigger");
        NodeModel disarm = GraphAuthoring.addFunction(
                model, ColliderComponent.class, "setCollisionEnabled", new Vector2f(600, 1300));
        GraphAuthoring.setInputConstant(
                disarm, "enabled", com.lowdragmc.entitystudio.core.collision.CollisionEnabled.NO_COLLISION);
        GraphAuthoring.wire(model, lit, "next", disarm, "trigger");
        NodeModel disarmed = set(model, "disarmOn", isOn, MemberNodes.RESULT, 900, 1300);
        GraphAuthoring.wire(model, disarm, "next", disarmed, "trigger");
        NodeModel blunt =
                GraphAuthoring.addFunction(model, CombatLibrary.class, "attackOverlap", new Vector2f(1200, 1300));
        GraphAuthoring.setInputConstant(blunt, "window", SMASH);
        GraphAuthoring.wire(model, disarmed, "next", blunt, "trigger");
        NodeModel bluntHits = set(model, "disarmedHits", count(model, blunt, 1350, 1500), "size", 1500, 1300);
        GraphAuthoring.wire(model, blunt, "next", bluntHits, "trigger");
        NodeModel giveBack = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.collision.CollisionLease.class,
                "returnCollision",
                new Vector2f(1800, 1300));
        GraphAuthoring.wire(model, bluntHits, "next", giveBack, "trigger");
        GraphAuthoring.wire(model, borrow, MemberNodes.RESULT, giveBack, ScriptTargets.PORT);

        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 700));
        GraphAuthoring.setOption(event, "name", "smash");
        NodeModel smash =
                GraphAuthoring.addFunction(model, CombatLibrary.class, "attackOverlap", new Vector2f(300, 700));
        GraphAuthoring.setInputConstant(smash, "window", SMASH);
        GraphAuthoring.wire(model, event, "next", smash, "trigger");
        NodeModel hits = set(model, "smashHits", count(model, smash, 450, 850), "size", 600, 700);
        GraphAuthoring.wire(model, smash, "next", hits, "trigger");
        NodeModel smashWho = set(model, "smashEntities", who(model, smash, 750, 850), MemberNodes.RESULT, 900, 700);
        GraphAuthoring.wire(model, hits, "next", smashWho, "trigger");

        // ⚠️ The other script-driven shape: a sweep between two points the AUTHOR chose, which is
        // what a thrust or a dash is. The ends are baked as absolute world coordinates because a
        // constant pin cannot ask where the scene ended up — the same reason CollisionNodesGameTest
        // builds its graph per test.
        NodeModel lungeEvent =
                GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1000));
        GraphAuthoring.setOption(lungeEvent, "name", "lunge");
        NodeModel lunge =
                GraphAuthoring.addFunction(model, CombatLibrary.class, "attackSweep", new Vector2f(300, 1000));
        GraphAuthoring.setInputConstant(lunge, "from", new org.joml.Vector3f(lungeFrom));
        GraphAuthoring.setInputConstant(lunge, "to", new org.joml.Vector3f(lungeTo));
        GraphAuthoring.setInputConstant(lunge, "window", LUNGE);
        GraphAuthoring.wire(model, lungeEvent, "next", lunge, "trigger");
        NodeModel lungeHits = set(model, "lungeHits", count(model, lunge, 450, 1150), "size", 600, 1000);
        GraphAuthoring.wire(model, lunge, "next", lungeHits, "trigger");
        NodeModel lungeWho = set(model, "lungeEntities", who(model, lunge, 750, 1150), MemberNodes.RESULT, 900, 1000);
        GraphAuthoring.wire(model, lungeHits, "next", lungeWho, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** How many hits an attack call answered — its list's size, as an author counts them. */
    private static NodeModel count(CustomGraphModelImpl model, NodeModel attack, float x, float y) {
        NodeModel size = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.list.ListSizeNode.class, new Vector2f(x, y));
        GraphAuthoring.wire(model, attack, MemberNodes.RESULT, size, "list");
        return size;
    }

    /** Who an attack call hit — Get Actors From Hits on its hits. */
    private static NodeModel who(CustomGraphModelImpl model, NodeModel attack, float x, float y) {
        NodeModel actors = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.collision.HitResult.class,
                "getActorsFromHits",
                new Vector2f(x, y));
        GraphAuthoring.wire(model, attack, MemberNodes.RESULT, actors, "hits");
        return actors;
    }

    private static NodeModel set(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(node, "varName", var);
        GraphAuthoring.wire(model, from, port, node, "value");
        return node;
    }

    /** A montage a second long carrying one Attack Window over its middle, worth {@link #DAMAGE}. */
    private static Montage slash(java.util.function.Consumer<AttackNotify> configure) {
        AttackNotify attack = new AttackNotify(WINDOW);
        attack.actions().setByCaller(DAMAGE_TAG, DAMAGE);
        configure.accept(attack);
        return ESGameTestHelpers.montageOf(
                "slash",
                "idle",
                1f,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSection("A", 0f)),
                ESGameTestHelpers.noBlend(),
                false,
                NotifyEvent.state(1, 0.2f, 0.4f, 0, attack));
    }

    /**
     * The attacker and its script, the ordinary pig it is about to hit, and one standing
     * {@value #FAR} blocks away — far outside the volume's reach, which is what makes "the reach is
     * the volume's" and "a sweep goes where it was told" assertable at all.
     */
    private record Fight(
            Pig attacker,
            Pig victim,
            Pig far,
            AnimationBlueprintComponent blueprint,
            ScriptComponent script,
            Montage montage,
            float healthBefore,
            float farHealthBefore) {}

    /**
     * An attacker carrying the graph, an {@code es:attack} volume <b>on its body</b> and a montage;
     * a plain pig two blocks away.
     *
     * <p>⚠️ The volume is on the root object and not on a joint, deliberately: a joint-mounted volume
     * needs the server to be posing the montage, which is {@code AttackWindowGameTest}'s subject.
     * What is under test here is what a graph does <i>with</i> a hit, so the volume is one that has
     * somewhere to be whenever a window borrows it, and the fixture cannot fail for that reason. It is
     * an ordinary blade otherwise — off until a window or an attack node lights it (doc 41 §4.3).
     */
    private static Fight fight(GameTestHelper helper) {
        return fight(helper, notify -> {}, null);
    }

    private static Fight fight(GameTestHelper helper, java.util.function.Consumer<AttackNotify> configure) {
        return fight(helper, configure, null);
    }

    /**
     * @param victimVolume when given, the near pig is dressed with a prefab carrying one hurt volume
     *                     configured by it — a body that <b>declares</b> volumes, which is a
     *                     different case from a plain one
     */
    private static Fight fight(
            GameTestHelper helper,
            java.util.function.Consumer<AttackNotify> configure,
            java.util.function.Consumer<ColliderComponent> victimVolume) {
        CollisionChannels.bootstrap();
        buildFloor(helper);
        Pig victim = pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent dressed = null;
        if (victimVolume != null) {
            dressed = ColliderGameTest.mounted(helper, victim, victimVolume);
            tick(victim);
            tick(victim);
        }
        Pig far = pig(helper, new BlockPos(2 + FAR, 2, 4));
        Pig attacker = pig(helper, new BlockPos(2, 2, 4));
        Montage montage = slash(configure);
        // the lunge's ends: from over the attacker to over the far pig, in absolute coordinates
        org.joml.Vector3f lungeFrom =
                new org.joml.Vector3f((float) attacker.getX(), (float) attacker.getY() + 1f, (float) attacker.getZ());
        org.joml.Vector3f lungeTo =
                new org.joml.Vector3f((float) far.getX(), (float) far.getY() + 1f, (float) far.getZ());
        CompoundTag script = script(lungeFrom, lungeTo);
        var blueprint = giveBlueprint(
                attacker,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(BLADE_REACH));
                    blade.offset().set(0f, 1f, 0f);
                    root.addComponent(blade);
                });
        blueprint.setUpdateRateOptimization(false);
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(attacker);
        }
        assertTrue(helper, "the script resolved", scripted.runner() != null);
        assertEq(
                helper,
                "the near pig is met by its volumes, not its box, exactly when it wears a live one",
                dressed != null && dressed.isInWorld(),
                com.lowdragmc.entitystudio.runtime.collision.Body.answersByVolumes(
                        victim, CollisionChannels.ATTACK_ID, ~0L));
        return new Fight(attacker, victim, far, blueprint, scripted, montage, victim.getHealth(), far.getHealth());
    }

    // ---- the defender's side of a Block (doc 33 §35) ------------------------------------------

    private static final String GUARD_SCRIPT_REF = "estest:guard_script";
    private static final String GUARD_VOLUME = "Shield";

    /**
     * {@code On Take Hit → blockedBy / blockedPart / blockedWindow / wasBlocked / blockedCauser /
     * blockedVanilla}, and nothing else.
     */
    private static CompoundTag guardScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel taken = GraphAuthoring.addEvent(model, Body.ON_TAKE_HIT, new Vector2f(0, 0));
        NodeModel part = set(model, "blockedPart", taken, "part", 300, 0);
        GraphAuthoring.wire(model, taken, "next", part, "trigger");
        NodeModel who = set(model, "blockedBy", taken, "attacker", 600, 0);
        GraphAuthoring.wire(model, part, "next", who, "trigger");
        NodeModel window = set(model, "blockedWindow", taken, "name", 900, 0);
        GraphAuthoring.wire(model, who, "next", window, "trigger");
        NodeModel blocked = set(model, "wasBlocked", taken, "blocked", 1200, 0);
        GraphAuthoring.wire(model, window, "next", blocked, "trigger");
        NodeModel causer = set(model, "blockedCauser", taken, "causer", 1500, 0);
        GraphAuthoring.wire(model, blocked, "next", causer, "trigger");
        NodeModel vanilla = set(model, "blockedVanilla", taken, "vanilla", 1800, 0);
        GraphAuthoring.wire(model, causer, "next", vanilla, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Dresses {@code victim} with a volume that <b>blocks</b> the attack channel, and a script that
     * listens for the block.
     *
     * <p>⚠️ The script has to be on the <b>victim's</b> tree. That is the whole point of the event:
     * before it existed the only body told about a block was the one whose swing was stopped.
     */
    private static ScriptComponent guarded(GameTestHelper helper, Pig victim) {
        // ⚠️⚠️ Built ONCE and captured. A resolver that returns a fresh tag per call is a resolver
        // saying "the author just saved" on every tick — the component re-resolves, and the runner
        // (with every variable in it) is replaced underneath whatever just wrote one. The entry ran
        // correctly all along; the reading was of a runner that had been thrown away.
        return guarded(helper, victim, guardScript());
    }

    /** The same shield, with {@code guard} as the defender's script. */
    private static ScriptComponent guarded(GameTestHelper helper, Pig victim, CompoundTag guard) {
        var blueprint = giveBlueprint(
                victim,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> GUARD_SCRIPT_REF.equals(ref) ? guard : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(GUARD_SCRIPT_REF);
                    root.addComponent(scripted);
                    ESObject carrier = new ESObject(GUARD_VOLUME);
                    ColliderComponent shield = ColliderComponent.shield(EsShape.sphere(0.6f));
                    shield.offset().set(0f, 1f, 0f);
                    carrier.addComponent(shield);
                    root.addChild(carrier);
                });
        blueprint.setUpdateRateOptimization(false);
        ScriptComponent scripted = blueprint.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the guard carries its script", scripted != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(victim);
        }
        assertTrue(helper, "which resolved", scripted.runner() != null);
        return scripted;
    }

    /**
     * ⭐⭐⭐ <b>The body that blocked is told it blocked</b> — the defender's half of a {@code Block}
     * response, which produced no event at all.
     *
     * <p>⚠️⚠️ Until this existed a shield could stop an arrow and the body holding it had no way to
     * know — no spark, no sound, no durability, no stagger — while the archer's graph was told in
     * full through {@code Hit.blocked}. The reading is on the <b>victim's</b> script, not the
     * attacker's, and that is the entire assertion.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBodyThatBlockedIsToldItBlocked(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        ScriptComponent guard = guarded(helper, fight.victim());

        // ⚠️⚠️ A SWEEP, not an overlap, and that is not incidental: BLOCK is defined as "a ray or a
        // sweep stops at me" ({@code ChannelResponse}), and {@code overlapContacts} reports every
        // contact as non-blocking because an overlap is neither. A shield is hit by a moving blade,
        // which is a sweep; this test asked with Attack Overlap first and got a hit that was not
        // blocked, correctly.
        // ⚠️ A spy on the global hit stream, so the weaker reading below can tell "the guard heard
        // nothing" apart from "the sweep never met the shield" — those are different bugs with the
        // same symptom, and this test spent a long afternoon on the second one.
        java.util.List<String> seen = new java.util.ArrayList<>();
        // ⚠️ On the bus and on the defending body both: an addon that could see every hit and not
        // which were blocked — while a script on the defending body could — would be exactly the
        // one-way street this layer exists to remove. The bus listener is filtered to this fight,
        // because the tests of a batch share one level.
        var blockedOnTheBody = new java.util.ArrayList<String>();
        java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.combat.AttackHitEvent> spy = event -> {
            var h = event.hit();
            if (h.attacker() == fight.attacker()) {
                seen.add(h.targetPartName() + (h.blocked() ? ":blocked" : ":open"));
            }
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(spy);
        var onBody = com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.victim())
                .onTakeHit(h -> {
                    if (h.blocked()) {
                        blockedOnTheBody.add(h.targetPartName());
                    }
                });
        // and at the volume itself: the shield is told it was struck, by name — not the blade that swung
        ColliderComponent shield =
                com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.victim()).volumes().stream()
                        .filter(volume -> volume.owner() != null
                                && GUARD_VOLUME.equals(volume.owner().name()))
                        .findFirst()
                        .orElse(null);
        assertTrue(helper, "the guard wears its shield", shield != null);
        var struckVolume = new java.util.ArrayList<String>();
        var onShield =
                shield.onTakeHit(h -> struckVolume.add(h.targetPartName() + (h.blocked() ? ":blocked" : ":open")));
        try {
            assertTrue(helper, "the sweep runs", fight.script().callCustomScriptEvent("lunge"));
            for (int i = 0; i < 3; i++) {
                frameThenTick(fight.attacker());
                frameThenTick(fight.victim());
            }
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(spy);
            onBody.close();
            onShield.close();
        }
        assertEq(
                helper,
                "the shield itself heard it was struck, and that it stopped it",
                java.util.List.of(GUARD_VOLUME + ":blocked"),
                struckVolume);

        // ⚠️ The weaker reading first: "the guard heard nothing" is also what a sweep that never
        // reached the shield looks like, and those are different bugs.
        assertTrue(
                helper,
                "the sweep met the shield and was blocked by it, saw " + seen,
                seen.contains(GUARD_VOLUME + ":blocked"));
        assertEq(
                helper,
                "a Java listener on the defending body heard it too, saw " + blockedOnTheBody,
                java.util.List.of(GUARD_VOLUME),
                blockedOnTheBody);
        assertEq(
                helper,
                "the guard heard the hit on its shield",
                GUARD_VOLUME,
                guard.runner().variable("blockedPart"));
        assertEq(
                helper,
                "and that the shield stopped it",
                Boolean.TRUE,
                guard.runner().variable("wasBlocked"));
        assertEq(helper, "and which window it was", LUNGE, guard.runner().variable("blockedWindow"));
        assertEq(helper, "and whose swing", fight.attacker(), guard.runner().variable("blockedBy"));
        assertEq(
                helper,
                "struck by the swinging body itself, having no projectile",
                fight.attacker(),
                guard.runner().variable("blockedCauser"));
        assertEq(helper, "and not vanilla's", Boolean.FALSE, guard.runner().variable("blockedVanilla"));
        // ⚠️ The other half, and the reason this is not just "an event fired": a block stops the
        // attack, so the body must not also have taken damage from it.
        assertEq(
                helper,
                "and it took no damage — the block stopped it",
                fight.healthBefore(),
                fight.victim().getHealth(),
                0.001f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Each side is told body first, then the volume — the attacker's side before the
     * defender's, and the bus after both</b>: Unreal's {@code InternalDispatchBlockingHit} calls the
     * actor and then the component ({@code Actor.cpp:3525–3548}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void eachSideOfAHitIsToldBodyFirstThenVolume(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        guarded(helper, fight.victim());
        ColliderComponent blade =
                com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.attacker()).volumes().stream()
                        .filter(volume -> CollisionChannels.ATTACK_ID.equals(volume.objectType()))
                        .findFirst()
                        .orElse(null);
        ColliderComponent shield =
                com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.victim()).volumes().stream()
                        .filter(volume -> volume.owner() != null
                                && GUARD_VOLUME.equals(volume.owner().name()))
                        .findFirst()
                        .orElse(null);
        assertTrue(helper, "the attacker has its blade and the guard its shield", blade != null && shield != null);
        java.util.List<String> order = new java.util.ArrayList<>();
        java.util.function.Consumer<com.lowdragmc.entitystudio.runtime.combat.AttackHitEvent> bus = event -> {
            if (event.hit().attacker() == fight.attacker()) {
                order.add("bus");
            }
        };
        var subscriptions = java.util.List.of(
                com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.attacker())
                        .onHit(h -> order.add("attacker body")),
                blade.onHit(h -> order.add("attacker volume")),
                com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.victim())
                        .onTakeHit(h -> order.add("defender body")),
                shield.onTakeHit(h -> order.add("defender volume")));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(bus);
        try {
            assertTrue(helper, "the sweep runs", fight.script().callCustomScriptEvent("lunge"));
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(bus);
            subscriptions.forEach(com.lowdragmc.entitystudio.core.util.Subscription::close);
        }
        assertEq(
                helper,
                "actor before component on each side, the attacker's side first, then the bus",
                java.util.List.of("attacker body", "attacker volume", "defender body", "defender volume", "bus"),
                order);
        helper.succeed();
    }

    /** {@code On Take Hit → Apply Damage(amount 2, bypass cooldown)}, every other pin unwired. */
    private static CompoundTag thornsScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel taken = GraphAuthoring.addEvent(model, Body.ON_TAKE_HIT, new Vector2f(0, 0));
        NodeModel thorns = GraphAuthoring.addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(thorns, "baseDamage", 2f);
        GraphAuthoring.setInputConstant(thorns, "bypassCooldown", true);
        GraphAuthoring.wire(model, taken, "next", thorns, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A defender answering with Apply Damage hurts whoever hit it</b> — thorns, a riposte — with
     * nothing wired: unwired, the node is about the other side of the hit seen from this body, and
     * the blame is this body's.
     *
     * <p>⚠️⚠️ And it is a <b>new</b> blow, not the swing it answers: the attacker must not be told it
     * was struck in the defender's shield by its own window. Carried in, the incoming hit said exactly
     * that, and the damage events of the attacker read the defender's part and the attacker's window.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDefenderAnsweringWithApplyDamageHurtsWhoeverHitIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        CompoundTag thorns = thornsScript();
        guarded(helper, fight.victim(), thorns);
        float attackerBefore = fight.attacker().getHealth();
        java.util.List<com.lowdragmc.entitystudio.runtime.combat.DamageEvents.Info> taken = new java.util.ArrayList<>();
        var told = com.lowdragmc.entitystudio.runtime.collision.Body.of(fight.attacker())
                .onAnyDamage(taken::add);
        try {
            assertTrue(helper, "the sweep runs", fight.script().callCustomScriptEvent("lunge"));
        } finally {
            told.close();
        }
        assertEq(
                helper,
                "the shield stopped the swing, so the defender took nothing",
                fight.healthBefore(),
                fight.victim().getHealth(),
                0.001f);
        assertEq(
                helper,
                "and the thorns went back to the attacker",
                attackerBefore - 2f,
                fight.attacker().getHealth(),
                0.001f);
        assertEq(helper, "the attacker heard one blow", 1, taken.size());
        // ⚠️ By identity: both bodies are pigs, and "Pig" blamed on "Pig" reads the same either way round
        assertTrue(helper, "blamed on the defender, not on itself", taken.get(0).attacker() == fight.victim());
        assertTrue(
                helper,
                "a new one — not its own swing into the defender's shield",
                taken.get(0).hit() == null);
        assertEq(
                helper,
                "and from a script",
                com.lowdragmc.entitystudio.runtime.combat.EsDamageSource.Origin.SCRIPT,
                taken.get(0).origin());
        helper.succeed();
    }

    /** What hurt the victim last, as the server recorded it. */
    private static String blamed(Pig victim) {
        DamageSource source = victim.getLastDamageSource();
        return source == null || source.getEntity() == null
                ? ""
                : source.getEntity().getName().getString();
    }

    /**
     * ⭐⭐⭐ <b>The whole chain</b>: a montage's Attack Window meets an ordinary pig, the graph's
     * {@code On Hit} runs, and the pig loses exactly what the window's Set By Caller said — to a damage
     * source that names the attacker.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptTurnsAWindowsHitIntoRealDamageWithAnAttacker(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        EsScriptRunner runner = fight.script().runner();

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        assertEq(helper, "the graph saw the hit and Apply Damage took", true, runner.variable("damaged"));
        assertEq(helper, "the window it came from", WINDOW, runner.variable("window"));
        assertEq(helper, "a plain body has no part, and the pin says so", "", runner.variable("part"));
        assertEq(
                helper,
                "it lost what the notify's Set By Caller carried, not a number out of the graph",
                DAMAGE,
                lost,
                0.01f);
        // ⚠️⚠️ The assertion Apply Damage exists for: KilaGraph's own damage node uses
        // damageSources().generic(), which has nobody on it — no death message, no aggro, no stats.
        assertEq(
                helper,
                "and the server blames the attacker",
                fight.attacker().getName().getString(),
                blamed(fight.victim()));
        // ⚠️ A bar above what vanilla alone could have done: it pushes a body by 0.4 for any entity's
        // damage, so "it moved" says nothing about our pin — only a magnitude does. See the script.
        assertTrue(
                helper,
                "the node's own knockback pushed it harder than vanilla's would: " + swung.peakPush(),
                swung.peakPush() > 1.0);
        // ⚠️ The reach is the volume's, not the level's: a pig three times the volume's radius away is
        // untouched. Without this the fixture would pass just as well with a volume the size of the
        // scene, which is the shape of every "it hits everything" bug.
        assertEq(
                helper,
                "and the pig " + FAR + " blocks away was not touched",
                fight.farHealthBefore(),
                fight.far().getHealth(),
                0.001f);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A sweep goes where the graph told it</b>, not where the volume happens to be:
     * {@code Attack Sweep} between two points reaches a body {@value #FAR} blocks away that
     * {@code Attack Overlap} cannot touch at all.
     *
     * <p>The two nodes differ in exactly this, and a fixture where the volume already overlaps its
     * target cannot tell them apart — which is how a build where both did the same thing would look
     * perfectly fine.
     */
    /**
     * ⭐⭐ <b>A graph can disarm its own blade in the middle of a window</b> — Unreal's
     * {@code SetCollisionEnabled}, reached from a script, against a volume something is borrowing
     * (doc 41 §4.3): the write wins at once and for as long as the borrow lasts, even over the
     * attack's own borrow; the next window lights the blade again, as {@code NotifyBegin} would.
     *
     * <p>⚠️⚠️ <b>The same swing, three times, is the assertion.</b> The first one has to land or the
     * second proves nothing: "found nobody" is also what a broken fixture, a missing volume and a
     * pig that wandered off all look like. And the third says the disarm lasted exactly as long as
     * the borrow it was written under — a switch that stuck for ever would be a different rule.
     *
     * <p>⚠️ And it is the nodes under test, not the component: Is Collision Enabled answering <b>true</b> right after
     * the borrow says the pin resolved to the collider at all — a call dropped for want of a target answers false,
     * the same as the disarm — and the lease count says Return Collision gave the borrow back.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBladeDisarmedDuringABorrowStaysDarkUntilTheNextWindow(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        EsScriptRunner runner = fight.script().runner();
        ColliderComponent blade = fight.blueprint().owner().getComponent(ColliderComponent.class);
        assertTrue(helper, "the blade is on the attacker's root", blade != null);

        assertTrue(helper, "the overlap runs", fight.script().callCustomScriptEvent("smash"));
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
        }
        assertEq(
                helper,
                "and lands, which is what makes the reading below mean something",
                1,
                runner.variable("smashHits"));

        assertTrue(helper, "the disarmed swing runs", fight.script().callCustomScriptEvent("disarmedSmash"));
        frameThenTick(fight.attacker());
        assertEq(
                helper,
                "Borrow Collision lit the blade, and Is Collision Enabled found it",
                true,
                runner.variable("borrowedOn"));
        assertEq(helper, "Set Collision Enabled switched the borrowed volume off", false, runner.variable("disarmOn"));
        assertEq(helper, "⚠️ and the swing inside the borrow reached nobody", 0, runner.variable("disarmedHits"));
        assertEq(helper, "Return Collision gave the borrow back", 0, blade.leaseCount());
        assertTrue(helper, "and the blade is dark", !blade.isCollisionEnabled());

        assertTrue(helper, "a fresh window runs", fight.script().callCustomScriptEvent("smash"));
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
        }
        assertEq(helper, "and lights the blade again, so it lands", 1, runner.variable("smashHits"));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptCanSweepTheAttackBetweenTwoPointsItChose(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        sweepBetweenTwoPoints(helper);
    }

    private static void sweepBetweenTwoPoints(GameTestHelper helper) {
        Fight fight = fight(helper);
        EsScriptRunner runner = fight.script().runner();

        assertTrue(helper, "the overlap runs", fight.script().callCustomScriptEvent("smash"));
        // ⚠️ What each stage saw, read at once, while the blade is where the attack asked it: this missed now and then
        // far
        // from spawn (see BLADE_REACH), and a next failure should say which stage dropped the pig
        String stages =
                runner.variable("smashEntities") instanceof java.util.List<?> found && found.contains(fight.victim())
                        ? ""
                        : stages(fight);
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
        }
        // ⚠️ By membership, as the lunge below: the blade's sphere reaches the next scene's bodies
        // whenever the batch's layout puts one that near (2026-09-25, after tests joined other batches)
        var world = CollisionWorld.of(fight.attacker().level());
        String where = " (" + world.volumeCount() + " volumes; attacker at "
                + fight.attacker().position() + ", near pig at "
                + fight.victim().position() + stages + ")";
        assertTrue(
                helper,
                "and reaches the near pig, not the far one or itself: " + runner.variable("smashEntities") + where,
                runner.variable("smashEntities") instanceof java.util.List<?> met
                        && met.contains(fight.victim())
                        && !met.contains(fight.far())
                        && !met.contains(fight.attacker()));
        assertEq(
                helper,
                "the far pig is beyond the volume, so it is untouched",
                fight.farHealthBefore(),
                fight.far().getHealth(),
                0.001f);

        assertTrue(helper, "the sweep runs", fight.script().callCustomScriptEvent("lunge"));
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
        }

        // ⚠️ Both, which is the whole difference from the overlap: the near pig ON the way and the far
        // pig at the end. An overlap from the volume's own place can only ever reach the first.
        // ⚠️ By membership, not by count. The segment's ends are float pins, and a scene placed eleven to
        // thirteen million blocks out gets them a block apart; twice (2026-09-25) the count came back
        // three there and two everywhere nearer. What the sweep is for is that it met these two.
        assertTrue(
                helper,
                "the sweep crossed the whole segment and met both: " + runner.variable("lungeEntities"),
                runner.variable("lungeEntities") instanceof java.util.List<?> met
                        && met.contains(fight.victim())
                        && met.contains(fight.far()));
        assertEq(
                helper,
                "and the hits came through On Hit under the sweep's own name",
                LUNGE,
                runner.variable("window"));
        // ⚠️ And no damage, deliberately: this graph's Apply Damage sits behind On Hit("Slash"), so a
        // window called Lunge produces hits that nothing in it answers. That is the filter working,
        // and it is why the damage half is asserted on the Slash window instead.
        assertEq(
                helper,
                "the Slash-only handler did not answer a Lunge",
                0f,
                fight.farHealthBefore() - fight.far().getHealth(),
                0.001f);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * Where the blade was and what stood around it, for a swing that missed the near pig: the blade's last place, whether
     * it is in the world and on, what a bare sphere of its reach there finds, and whether a block stands between the
     * attacker's eyes and the pig — each stage of the attack, so a miss says which one dropped it.
     */
    private static String stages(Fight fight) {
        ColliderComponent blade = fight.blueprint().owner().getComponent(ColliderComponent.class);
        if (blade == null) {
            return "; no blade";
        }
        var level = fight.attacker().level();
        var at = blade.worldPositionAbsolute();
        var bare = com.lowdragmc.entitystudio.runtime.collision.OverlapResult.entities(
                com.lowdragmc.entitystudio.runtime.collision.Collision.overlap(
                                level,
                                EsShape.sphere(BLADE_REACH),
                                com.lowdragmc.entitystudio.runtime.collision.Collision.NO_TURN,
                                at)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .multi());
        var eyes = fight.attacker().getEyePosition();
        var wall = level.clip(new net.minecraft.world.level.ClipContext(
                eyes,
                fight.victim().getBoundingBox().getCenter(),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,
                fight.attacker()));
        // and the near pig's own side of the body scan: is it in the scan, what does it answer as, is it in reach
        Pig pig = fight.victim();
        var bounds = com.lowdragmc.entitystudio.runtime.collision.Narrowphase.bounds(
                EsShape.sphere(BLADE_REACH), at.x, at.y, at.z);
        var profile = Body.profileOf(pig);
        return "; blade at " + at + ", in the world " + blade.isInWorld() + ", on " + blade.isCollisionEnabled()
                + ", tree at " + fight.blueprint().owner().tree().levelOrigin(1f) + "; a bare sphere there finds "
                + bare + "; eyes to the pig: " + wall.getType() + " at " + wall.getLocation()
                + "; the pig: box " + pig.getBoundingBox() + ", scanned "
                + level.getEntities(
                                (net.minecraft.world.entity.Entity) null,
                                bounds,
                                net.minecraft.world.entity.Entity::isAlive)
                        .contains(pig)
                + ", in reach "
                + com.lowdragmc.entitystudio.runtime.collision.Narrowphase.overlaps(
                        EsShape.sphere(BLADE_REACH),
                        com.lowdragmc.entitystudio.runtime.collision.Collision.NO_TURN,
                        at.x,
                        at.y,
                        at.z,
                        pig.getBoundingBox())
                + ", body on " + Body.enabled(pig) + ", profile " + profile.id() + " as " + profile.objectType()
                + " on " + profile.enabled() + " answering attack "
                + profile.responses().get(CollisionChannels.ATTACK_ID)
                + ", live volumes " + Body.liveVolumes(pig).size() + ", channels v" + CollisionChannels.version()
                + ", attack bit " + CollisionChannels.bit(CollisionChannels.ATTACK_ID)
                // ⚠️ "scanned false" with all of the above right (2026-10-01, twice): is the pig still alive and in
                // the world — a neighbouring scene's blast or clean-up — or alive in a chunk the level does not count?
                + "; alive " + pig.isAlive() + " (health " + pig.getHealth() + ", removed " + pig.getRemovalReason()
                + "), counted by the level "
                + (((net.minecraft.server.level.ServerLevel) level).getEntity(pig.getUUID()) == pig)
                + ", its chunk entity-ticking "
                + ((net.minecraft.server.level.ServerLevel) level).isPositionEntityTicking(pig.blockPosition());
    }

    /**
     * ⚠️⚠️ <b>A body that declares hurt volumes is hit through them or not at all</b> — never through
     * its bounding box instead (doc 32 §7.5).
     *
     * <p>Here the near pig carries one hurt volume six blocks over its head, far outside the blade's
     * reach, while its own box is well inside it. Two ways into one body would mean a hit whose
     * {@code targetPart} is a part on one swing and nothing on the next, depending only on where the
     * blade happened to be; and a body that says "hit me precisely" has said something an
     * approximation must not overrule.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatDeclaresVolumesIsNotHitThroughItsBoxInstead(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper, notify -> {}, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 0.5f;
            volume.offset().set(0f, 6f, 0f); // out of the blade's reach, unlike the body's box
        });

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        assertEq(helper, "its volume is out of reach and its box does not stand in for it", 0f, lost, 0.001f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A body whose hurt boxes are out of the world is cut on its box</b> — doc 41's C1 gate:
     * a server that is not posing a rig has no live hurt boxes, and before precise first that rig
     * could not be hit at all (it "declared" volumes, so its box was refused, and the volumes were
     * nowhere). Out of the world here by the switch, which is the same fact to the query layer as an
     * unposed joint: the entity has no volume the attack would meet.
     *
     * <p>The other half of {@link #aBodyThatDeclaresVolumesIsNotHitThroughItsBoxInstead}: the same
     * volume, six blocks up, switched off — and the box stands in.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyWhoseHurtBoxesAreOutOfTheWorldIsCutOnItsBox(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper, notify -> {}, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 0.5f;
            volume.offset().set(0f, 6f, 0f);
            volume.setCollisionEnabled(false);
        });

        Swung swung = swing(helper, fight);

        assertEq(
                helper,
                "the swing landed on the pig's box, for the damage the window carries",
                DAMAGE,
                swung.lost(),
                0.01f);
        assertEq(
                helper,
                "and the hit names no part — it was the body",
                "",
                fight.script().runner().variable("part"));
        helper.succeed();
    }

    /**
     * What one swing did: the health taken off the near pig, and the hardest the pig was pushed at
     * any point during it.
     *
     * <p>⚠️ The <b>peak</b> push, not the one left at the end. A knockback decays over the ticks that
     * follow it, and the window runs for several — read afterwards, a hard push and a light one are
     * a few hundredths apart, which is no basis for an assertion about either.
     */
    private record Swung(float lost, double peakPush) {}

    private static Swung swing(GameTestHelper helper, Fight fight) {
        int id = fight.blueprint().montages().play(fight.montage(), MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        double peak = 0;
        for (int i = 0; i < 12; i++) {
            frameThenTick(fight.attacker());
            tick(fight.victim());
            peak = Math.max(peak, fight.victim().getDeltaMovement().horizontalDistance());
        }
        return new Swung(fight.healthBefore() - fight.victim().getHealth(), peak);
    }

    /**
     * <b>Only Object Types = hurt</b> means only authored hurt volumes can be hit — the setting exists
     * for a game whose damage is meant to go through hurt boxes and nothing else (doc 41 §7.3), and
     * its default is empty because almost nothing in Minecraft has any: a pig is met as its body.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWindowLimitedToHurtVolumesPassesAPlainPigBy(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper, notify -> notify.setOnlyObjectTypes(CollisionChannels.HURT_ID));

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        assertEq(helper, "the pig carries no volume of ours, so nothing was found", 0f, lost, 0.001f);
        assertTrue(
                helper,
                "and the graph was never entered",
                fight.script().runner().variable("window") == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A re-hit window keeps landing</b>, which in Minecraft it only does because
     * {@code Apply Damage} was told to ignore the invulnerability window.
     *
     * <p>Vanilla gives a body twenty ticks of invulnerability and ignores any later hit of the same
     * size or smaller for the first ten of them — longer than the gap between two stages of a combo.
     * So without {@code bypassCooldown} a flurry lands <b>once</b> however many times the blade goes
     * through, and the second and third swings of every chain in the game are cosmetic. The window
     * here re-hits every tenth of a second for four tenths, and what is asserted is that more than
     * one of those took.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReHitWindowKeepsLandingBecauseTheCooldownIsBypassed(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        // ⚠️ One point of damage per hit, not five: a window that re-hits eight times for five would
        // kill the pig, and a dead body stops being hit — the test would then be measuring its health
        // bar hitting the floor rather than the rule.
        Fight fight = fight(helper, notify -> {
            notify.rules().reHitSeconds = 0.1f;
            notify.actions().setByCaller(DAMAGE_TAG, 1f);
        });
        // ⚠️⚠️ And it must not be knocked back, which the graph's own Apply Damage does: half a block
        // of push takes a body out of a two-block volume's reach, and the second hit then misses for
        // a reason that has nothing to do with the cooldown this test is about. No AI is what stops
        // vanilla applying the velocity at all (LivingEntity.aiStep skips travel).
        fight.victim().setNoAi(true);

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        // ⚠️ "More than once", not a count: how many re-hits fit depends on how the window's time is
        // fed to it, and pinning a number here would be pinning the harness's tick pattern. One is
        // what vanilla's invulnerability window allows; anything above it is the rule working.
        assertTrue(helper, "it was hit more than once over the window: lost " + lost, lost > 1.5f);
        assertTrue(
                helper,
                "and it is still alive, so this measured hits and not a death",
                fight.victim().isAlive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A teammate is not hit</b> unless the window says so — Minecraft's own notion of a side
     * (a scoreboard team, an owner), which is the answer to "I do not want to cut my own party down".
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTeammateIsLeftOutUnlessTheWindowSaysOtherwise(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        var scoreboard = helper.getLevel().getScoreboard();
        // ⚠️ A name of this test's own: the scoreboard belongs to the level, which every scene in the
        // batch shares, so a team called "allies" would be whoever got there first.
        String teamName = "es_combat_" + fight.attacker().getId();
        var team = scoreboard.addPlayerTeam(teamName);
        scoreboard.addPlayerToTeam(fight.attacker().getScoreboardName(), team);
        scoreboard.addPlayerToTeam(fight.victim().getScoreboardName(), team);
        assertTrue(
                helper, "Minecraft agrees they are allies now", fight.attacker().isAlliedTo(fight.victim()));

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        assertEq(helper, "an ally is not hit", 0f, lost, 0.001f);
        assertTrue(helper, "so the graph never ran", fight.script().runner().variable("window") == null);
        scoreboard.removePlayerTeam(team);
        helper.succeed();
    }

    /** And with the rule off, the same swing does hit them — the flag is what decides, not the team. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTeammateIsHitWhenTheWindowAllowsIt(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper, notify -> notify.rules().hitAllies = true);
        var scoreboard = helper.getLevel().getScoreboard();
        String teamName = "es_combat_open_" + fight.attacker().getId();
        var team = scoreboard.addPlayerTeam(teamName);
        scoreboard.addPlayerToTeam(fight.attacker().getScoreboardName(), team);
        scoreboard.addPlayerToTeam(fight.victim().getScoreboardName(), team);

        Swung swung = swing(helper, fight);
        float lost = swung.lost();

        assertEq(helper, "friendly fire, as asked for", DAMAGE, lost, 0.01f);
        scoreboard.removePlayerTeam(team);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The pipeline with no notify anywhere</b>: a {@code Custom Script Event} runs
     * {@code Attack Overlap}, which produces real hits through the same {@code On Hit} — what "I do
     * not want to author a notify for this" means. No montage is played in this test at all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptRunsTheWholePipelineWithNoNotifyAnywhere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper);
        EsScriptRunner runner = fight.script().runner();
        assertTrue(helper, "nothing has been hit yet", runner.variable("window") == null);

        assertTrue(helper, "the custom event reached the script", fight.script().callCustomScriptEvent("smash"));
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
            tick(fight.victim());
        }

        assertEq(helper, "the overlap produced one hit", 1, runner.variable("smashHits"));
        assertEq(
                helper,
                "which came through On Hit under the name the node was given",
                SMASH,
                runner.variable("window"));
        // ⚠️ The filtered entry did NOT run: its window is Slash, and nothing called Slash happened.
        // Without that, "the filter works" would be untested and every graph would hear every window.
        assertTrue(helper, "and the Slash-only handler stayed out of it", runner.variable("damaged") == null);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }
}
