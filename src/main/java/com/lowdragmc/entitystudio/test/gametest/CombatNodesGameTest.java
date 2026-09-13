package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.script.EsCombatNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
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

/**
 * <b>A hit answered by a graph</b> — design doc 32 §3.4 end to end, headless: the window finds a
 * body, the script's {@code On Hit} runs, {@code Apply Damage} takes the number off the window's own
 * payload and hurts it <b>with the attacker attached</b>.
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

    private CombatNodesGameTest() {
    }

    private static final String BATCH = "collider";
    private static final String SCRIPT_REF = "estest:combat_nodes";
    private static final String MONTAGE_REF = "estest:slash";
    private static final String WINDOW = "Slash";
    private static final String SMASH = "Smash";
    private static final float DAMAGE = 5f;
    /** The reach of the attacker's volume: it sits on the body, so it has to cover the gap itself. */
    private static final float BLADE_REACH = 2f;

    /**
     * The graph under test:
     *
     * <pre>
     *   On Hit("Slash") ─► Apply Damage(amount = payload "damage", bypassCooldown)  ─► Set damaged
     *                                                                                 Set part
     *   On Hit()        ─► Set window                       // every window, filtered by nothing
     *   Custom Event("smash") ─► Attack Overlap(window = "Smash") ─► Set smashHits
     * </pre>
     *
     * ⚠️ The damage is <b>not</b> a constant here: it is read back out of the notify's payload with
     * {@code Get Hit Payload}, which is the arrangement the sword example ships and the one that
     * would break silently if the payload did not survive the window.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel hit = GraphAuthoring.addNode(model, EsCombatNodes.OnHit.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "window", WINDOW);
        NodeModel payload = GraphAuthoring.addNode(model, EsCombatNodes.GetHitPayload.class, new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(payload, "key", "damage");
        GraphAuthoring.setInputConstant(payload, "fallback", 1f);
        NodeModel damage = GraphAuthoring.addNode(model, EsCombatNodes.ApplyDamage.class, new Vector2f(300, 0));
        GraphAuthoring.wire(model, hit, "next", damage, "trigger");
        GraphAuthoring.wire(model, payload, "number", damage, "amount");
        GraphAuthoring.setInputConstant(damage, "bypassCooldown", true);
        NodeModel damaged = set(model, "damaged", damage, "damaged", 600, 0);
        GraphAuthoring.wire(model, damage, "next", damaged, "trigger");
        NodeModel part = set(model, "part", hit, "part", 900, 0);
        GraphAuthoring.wire(model, damaged, "next", part, "trigger");

        NodeModel any = GraphAuthoring.addNode(model, EsCombatNodes.OnHit.class, new Vector2f(0, 400));
        NodeModel window = set(model, "window", any, "name", 300, 400);
        GraphAuthoring.wire(model, any, "next", window, "trigger");

        NodeModel event = GraphAuthoring.addNode(model, EsLatentNodes.CustomEvent.class, new Vector2f(0, 700));
        GraphAuthoring.setOption(event, "name", "smash");
        NodeModel smash = GraphAuthoring.addNode(model, EsCombatNodes.AttackOverlap.class, new Vector2f(300, 700));
        GraphAuthoring.setInputConstant(smash, "window", SMASH);
        GraphAuthoring.wire(model, event, "next", smash, "trigger");
        NodeModel hits = set(model, "smashHits", smash, "hits", 600, 700);
        GraphAuthoring.wire(model, smash, "next", hits, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel set(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                 float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(node, "varName", var);
        GraphAuthoring.wire(model, from, port, node, "value");
        return node;
    }

    /** A montage a second long carrying one Attack Window over its middle, worth {@link #DAMAGE}. */
    private static Montage slash(java.util.function.Consumer<AttackNotify> configure) {
        AttackNotify attack = new AttackNotify(WINDOW);
        attack.setPayload("damage", String.valueOf(DAMAGE));
        configure.accept(attack);
        return ESGameTestHelpers.montageOf("slash", "idle", 1f,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSection("A", 0f)),
                ESGameTestHelpers.noBlend(), false,
                NotifyEvent.state(1, 0.2f, 0.4f, 0, attack));
    }

    /** The attacker and its script, plus the ordinary pig it is about to hit. */
    private record Fight(Pig attacker, Pig victim, AnimationBlueprintComponent blueprint,
                         ScriptComponent script, Montage montage, float healthBefore) {
    }

    /**
     * An attacker carrying the graph, an {@code es:attack} volume <b>on its body</b> and a montage;
     * a plain pig two blocks away.
     *
     * <p>⚠️ The volume is on the root object and not on a joint, deliberately: a joint-mounted volume
     * needs the server to be posing the montage, which is {@code AttackWindowGameTest}'s subject.
     * What is under test here is what a graph does <i>with</i> a hit, so the volume is one that is
     * always in the world and the fixture cannot fail for that reason.
     */
    private static Fight fight(GameTestHelper helper) {
        return fight(helper, notify -> {
        });
    }

    private static Fight fight(GameTestHelper helper, java.util.function.Consumer<AttackNotify> configure) {
        CollisionChannels.bootstrap();
        buildFloor(helper);
        Pig victim = pig(helper, new BlockPos(4, 2, 4));
        Pig attacker = pig(helper, new BlockPos(2, 2, 4));
        Montage montage = slash(configure);
        CompoundTag script = script();
        var blueprint = giveBlueprint(attacker, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    ColliderComponent blade = new ColliderComponent();
                    blade.setChannel(CollisionChannels.ATTACK_ID);
                    blade.shape().kind = EsShape.Kind.SPHERE;
                    blade.shape().radius = BLADE_REACH;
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
        assertEq(helper, "and the pig it is about to hit carries nothing of ours", false,
                com.lowdragmc.entitystudio.runtime.combat.PlainBodies.declaresVolumes(victim,
                        CollisionChannels.HURT_ID));
        return new Fight(attacker, victim, blueprint, scripted, montage, victim.getHealth());
    }

    /** What hurt the victim last, as the server recorded it. */
    private static String blamed(Pig victim) {
        DamageSource source = victim.getLastDamageSource();
        return source == null || source.getEntity() == null ? "" : source.getEntity().getName().getString();
    }

    /**
     * ⭐⭐⭐ <b>The whole chain</b>: a montage's Attack Window meets an ordinary pig, the graph's
     * {@code On Hit} runs, and the pig loses exactly what the window's payload said — to a damage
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

        float lost = swing(helper, fight);

        assertEq(helper, "the graph saw the hit and Apply Damage took", true, runner.variable("damaged"));
        assertEq(helper, "the window it came from", WINDOW, runner.variable("window"));
        assertEq(helper, "a plain body has no part, and the pin says so", "", runner.variable("part"));
        assertEq(helper, "it lost what the notify's payload carried, not a number out of the graph",
                DAMAGE, lost, 0.01f);
        // ⚠️⚠️ The assertion Apply Damage exists for: KilaGraph's own damage node uses
        // damageSources().generic(), which has nobody on it — no death message, no aggro, no stats.
        assertEq(helper, "and the server blames the attacker", fight.attacker().getName().getString(),
                blamed(fight.victim()));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /** Plays the window through and answers what the victim lost. */
    private static float swing(GameTestHelper helper, Fight fight) {
        int id = fight.blueprint().montages().play(fight.montage(), MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        for (int i = 0; i < 12; i++) {
            frameThenTick(fight.attacker());
            tick(fight.victim());
        }
        return fight.healthBefore() - fight.victim().getHealth();
    }

    /**
     * <b>Hit Plain Entities off</b> means only bodies carrying our own volumes can be hit — the
     * setting exists for a game whose damage is meant to go through authored hurt boxes and nothing
     * else, and its default is on because almost nothing in Minecraft has any.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aWindowToldToIgnorePlainBodiesHitsNothingHere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        Fight fight = fight(helper, notify -> notify.rules().hitPlainBodies = false);

        float lost = swing(helper, fight);

        assertEq(helper, "the pig carries no volume of ours, so nothing was found", 0f, lost, 0.001f);
        assertTrue(helper, "and the graph was never entered",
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
            notify.setPayload("damage", "1");
        });

        float lost = swing(helper, fight);

        // ⚠️ "More than once", not a count: how many re-hits fit depends on how the window's time is
        // fed to it, and pinning a number here would be pinning the harness's tick pattern. One is
        // what vanilla's invulnerability window allows; anything above it is the rule working.
        assertTrue(helper, "it was hit more than once over the window: lost " + lost, lost > 1.5f);
        assertTrue(helper, "and it is still alive, so this measured hits and not a death", fight.victim().isAlive());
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
        assertTrue(helper, "Minecraft agrees they are allies now",
                fight.attacker().isAlliedTo(fight.victim()));

        float lost = swing(helper, fight);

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

        float lost = swing(helper, fight);

        assertEq(helper, "friendly fire, as asked for", DAMAGE, lost, 0.01f);
        scoreboard.removePlayerTeam(team);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The pipeline with no notify anywhere</b>: a {@code Custom Event} runs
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

        assertTrue(helper, "the custom event reached the script", fight.script().callEvent("smash"));
        for (int i = 0; i < 2; i++) {
            frameThenTick(fight.attacker());
            tick(fight.victim());
        }

        assertEq(helper, "the overlap produced one hit", 1, runner.variable("smashHits"));
        assertEq(helper, "which came through On Hit under the name the node was given", SMASH,
                runner.variable("window"));
        // ⚠️ The filtered entry did NOT run: its window is Slash, and nothing called Slash happened.
        // Without that, "the filter works" would be untested and every graph would hear every window.
        assertTrue(helper, "and the Slash-only handler stayed out of it", runner.variable("damaged") == null);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }
}
