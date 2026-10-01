package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredGasExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredSet;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One target, a crowd, and a crowd that keeps bleeding</b> — the ability layer on a real
 * character, in a real world (doc 33 §29).
 *
 * <p>Three keys on the withered prefab, each a different shape of attack, and the scenario's job is
 * to show that they are <b>different in the ways they claim to be</b>:
 *
 * <pre>
 *   F  Strike   the one in front loses health; the ones beside it do not
 *   G  Cleave   ALL of them lose health, in one press
 *   H  Plague   all of them lose health, and go on losing it after the press is over
 * </pre>
 *
 * <p>⚠️⚠️ <b>Why a scenario and not a GameTest.</b> Everything below can be asserted in a GameTest
 * and most of it is. What cannot is the half this file exists for: a key reaching a real client,
 * crossing to the server as an RPC, activating an ability, whose montage plays on a character whose
 * notify window fires the sweep. Every one of those links has broken at least once in this project,
 * and every one of them fails the same way — nothing happens, silently.
 */
@LDLRegisterClient(name = "es_withered_gas", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WitheredGasScenario implements UIScenario {

    private static final String NAME = "WitheredGasDemo";
    private static final String SOURCE = "withered";
    private static final String PREFAB = "es.wgas.prefab";
    /** The three pigs: one in front, two beside, so "one" and "all" are different readings. */
    private static final String CROWD = "es.wgas.crowd";
    private static final String BEFORE = "es.wgas.before";

    /** How far in front the strike's victim stands — inside the strike's 1.5 reach. */
    private static final float AHEAD = 1.1f;
    /**
     * How far to the side the other two stand — outside the strike, inside the cleave's 3.5.
     *
     * <p>⚠️ Outside the strike <b>after the lunge</b>, which is where it lands: the strike fires on
     * the light chain's blow (doc 41 C3), and stage 1 carries the body 1.2 blocks sideways and 0.75
     * forward before the blow (measured off the file's root). At 2.5 a side pig was a strike away by
     * then. Every key is pressed from {@link #START}, so the cleave and the plague measure from the
     * same spot this was laid out round.
     */
    private static final float ASIDE = 3.3f;
    /** Where the player stood when the crowd was laid out, and faced. */
    private static final String START = "es.wgas.start";
    /** Where each of the crowd was put, in {@link #CROWD}'s order. */
    private static final String SPOTS = "es.wgas.spots";
    /** Where the blast's aim meets the ground, and where its circle then stands. */
    private static final String AIMED = "es.wgas.aimed";
    private static final String CENTRE = "es.wgas.centre";
    /** How far ahead the blast is aimed — well past twice its footprint, so it can go there. */
    private static final double BLAST_AIM = 6.0;
    /** How far to either side of the circle's middle the two inside stand. */
    private static final double BLAST_ASIDE = 1.8;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2).scenarioTimeoutMs(420_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("stop recording draws", ctx -> MeshDrawing.recordTextures(false));
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(800).step("build the withered character with an ability layer on it", ctx -> {
            var built = WitheredGasExample.install(SOURCE, WitheredSet.WITHERED, NAME);
            ctx.put(PREFAB, built.prefabRef().toString());
            ctx.log("prefab " + built.prefabRef() + "; abilities " + built.strikeAbilityRef()
                    + ", " + built.cleaveAbilityRef() + ", " + built.plagueAbilityRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand the player on open ground, facing north", sc -> {
            var player = sc.player();
            int bx = (int) Math.floor(player.getX()), bz = (int) Math.floor(player.getZ());
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.faceBodyAlongTheView(s);
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);
        s.server("wear it", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es mount @s body " + sc.get(PREFAB) + " replace"));
        s.timeoutMs(30_000).waitUntil("the server's copy has the ability system", ctx ->
                serverSystem(ctx) != null && !serverSystem(ctx).abilities().isEmpty());
        // the pigs go where the player LOOKS, and the strike goes where the body faces
        s.checkServer("and it faces where the player looks", sc -> {
            var mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(sc.player());
            float off = mover == null ? 180f
                    : net.minecraft.util.Mth.wrapDegrees(mover.state().yaw - sc.player().getYRot());
            sc.log("body " + off + " degrees off the view");
            return Math.abs(off) < 1f;
        });

        // ⚠️ The body's own healing dial, not a gamerule: a fed player heals faster than this
        // scenario presses, and the second reading would land on a body that had healed back. It is
        // also the thing the layer is for, so the scenario uses it rather than working around it.
        s.server("turn this body's healing off", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player());
            if (system != null) {
                system.attributes().setBase(
                        com.lowdragmc.entitystudio.core.ability.VanillaRule.HEALING.attribute(), 0f);
            }
        });
        s.settleMs(400).screenshot("10_wearing_it");

        // ---- the crowd -------------------------------------------------------------------
        s.server("put one pig in front and two beside it", sc -> {
            var player = sc.player();
            double yaw = Math.toRadians(player.getYRot());
            Vec3 ahead = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
            Vec3 side = new Vec3(ahead.z, 0, -ahead.x);
            List<Integer> ids = new ArrayList<>(3);
            // index 0 is the one the strike should reach; 1 and 2 stand off to either side
            List<Vec3> spots = List.of(player.position().add(ahead.scale(AHEAD)),
                    player.position().add(side.scale(ASIDE)), player.position().add(side.scale(-ASIDE)));
            for (Vec3 spot : spots) {
                ids.add(spawn(sc, spot));
            }
            sc.put(CROWD, ids);
            sc.put(SPOTS, spots);
            sc.put(START, new Vec3(player.getX(), player.getY(), player.getZ()));
        });
        s.timeoutMs(20_000).waitUntil("all three reach this client", ctx -> crowd(ctx).size() == 3);
        s.server("note what they start with", sc -> sc.put(BEFORE, healths(sc)));
        s.screenshot("11_the_crowd");

        // ---- F: one target ----------------------------------------------------------------
        s.group("F strikes the one in front, and only it", g -> {
            g.step("press F", ctx -> HeldKeys.raw(WitheredGasExample.STRIKE_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            // ⚠️ The weaker reading first, on purpose: key → binding → RPC → activation → montage →
            // overlap → effect all fail the same way, as nothing happening, and a run that stops at
            // "no health was lost" says nothing about which of the seven it was.
            g.timeoutMs(15_000).waitUntil("the SERVER started the ability", ctx -> anyAbilityRunning(ctx));
            g.timeoutMs(20_000).waitUntil("the one in front loses health", ctx -> {
                List<Float> now = clientHealths(ctx);
                List<Float> was = ctx.get(BEFORE);
                ctx.log("healths " + now + " from " + was);
                return now.size() == 3 && was != null && now.get(0) < was.get(0) - 0.01f;
            });
            // ⚠️⚠️ THE assertion of this group, and the one a single-target attack can fail
            // silently: the two beside it must be untouched. Without it "F did something" is all
            // that is being checked, and a cleave wired to F would pass.
            g.check("and the two beside it are untouched", ctx -> {
                List<Float> now = clientHealths(ctx);
                List<Float> was = ctx.get(BEFORE);
                ctx.log("beside: " + now.get(1) + "/" + was.get(1) + " and "
                        + now.get(2) + "/" + was.get(2));
                return Math.abs(now.get(1) - was.get(1)) < 0.01f
                        && Math.abs(now.get(2) - was.get(2)) < 0.01f;
            });
            g.screenshot("20_after_strike");
        });

        // ---- G: the crowd ------------------------------------------------------------------
        s.timeoutMs(20_000).waitUntil("the swing is over", ctx -> !anyAbilityRunning(ctx));
        backToTheStart(s);
        s.server("note what they have now", sc -> sc.put(BEFORE, healths(sc)));
        s.group("G cleaves all three at once", g -> {
            g.step("press G", ctx -> HeldKeys.raw(WitheredGasExample.CLEAVE_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(20_000).waitUntil("every one of them loses health", ctx -> {
                List<Float> now = clientHealths(ctx);
                List<Float> was = ctx.get(BEFORE);
                if (now.size() != 3 || was == null) {
                    return false;
                }
                ctx.log("healths " + now + " from " + was);
                for (int i = 0; i < 3; i++) {
                    if (now.get(i) >= was.get(i) - 0.01f) {
                        return false;
                    }
                }
                return true;
            });
            g.screenshot("21_after_cleave");
        });

        // ---- H: the plague -----------------------------------------------------------------
        s.timeoutMs(20_000).waitUntil("the cleave is over", ctx -> !anyAbilityRunning(ctx));
        backToTheStart(s);
        s.server("note what they have now", sc -> sc.put(BEFORE, healths(sc)));
        s.group("H plagues them, and it keeps biting after the press", g -> {
            g.step("press H", ctx -> HeldKeys.raw(WitheredGasExample.PLAGUE_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            // ⚠️⚠️ On the SERVER, because a pig has no ability system: the plague is parked in
            // PlainBodyEffects, which is server truth and replicates nothing — there is nothing for
            // a client to draw that Minecraft's own health bar is not already drawing.
            g.timeoutMs(20_000).waitUntilServer("the plague lands and holds its tag", sc -> {
                GameplayTag plagued = GameplayTag.of(WitheredGasExample.PLAGUED_TAG);
                List<Integer> ids = sc.get(CROWD);
                for (int id : ids) {
                    if (!PlainBodyEffects.hasTag(sc.level().getEntity(id), plagued)) {
                        return false;
                    }
                }
                return true;
            });
            // ⚠️⚠️⚠️ THE assertion that separates a lasting effect from a bigger instant one: the
            // health goes on falling with nothing being pressed. Without the second reading, a
            // plague that took six health at once would look identical.
            g.step("note what the first bite left", ctx -> ctx.put(BEFORE, clientHealths(ctx)));
            g.settleMs(3000).step("wait three seconds, pressing nothing", ctx -> { });
            g.check("they are still losing health with nothing pressed", ctx -> {
                List<Float> now = clientHealths(ctx);
                List<Float> was = ctx.get(BEFORE);
                ctx.log("after three quiet seconds " + now + " from " + was);
                for (int i = 0; i < 3; i++) {
                    if (now.get(i) >= was.get(i) - 0.01f) {
                        return false;
                    }
                }
                return true;
            });
            g.screenshot("22_plagued");
        });

        // ---- R: a circle on the ground (doc 41 §17.10) -----------------------------------------
        s.timeoutMs(20_000).waitUntil("the plague's cast is over", ctx -> !anyAbilityRunning(ctx));
        backToTheStart(s);
        s.server("two of them round where the circle will stand, one well past it", sc -> {
            Vec3 start = sc.get(START);
            double yaw = Math.toRadians(sc.player().getYRot());
            Vec3 ahead = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)).normalize();
            Vec3 side = new Vec3(ahead.z, 0, -ahead.x);
            // ⚠️ The circle stands a footprint short of where the aim meets the ground: the ground trace's
            // first try is that far back towards the caster (Unreal's AdjustCollisionResultForShape)
            Vec3 aimed = start.add(ahead.scale(BLAST_AIM));
            Vec3 centre = start.add(ahead.scale(BLAST_AIM - WitheredGasExample.BLAST_FOOTPRINT));
            // inside the blast, and far enough off its middle that the ground trace's shape does not land on them
            List<Vec3> spots = List.of(centre.add(side.scale(BLAST_ASIDE)), centre.add(side.scale(-BLAST_ASIDE)),
                    centre.add(ahead.scale(WitheredGasExample.BLAST_RADIUS + 2.0)));
            List<Integer> ids = sc.get(CROWD);
            for (int i = 0; i < ids.size(); i++) {
                Entity pig = sc.level().getEntity(ids.get(i));
                if (pig != null) {
                    pig.teleportTo(spots.get(i).x, spots.get(i).y, spots.get(i).z);
                    pig.setDeltaMovement(0, 0, 0);
                }
            }
            sc.put(SPOTS, spots);
            sc.put(AIMED, aimed);
            sc.put(CENTRE, centre);
        });
        s.serverTicks(2);
        s.server("note what they have now", sc -> sc.put(BEFORE, healths(sc)));
        s.group("R puts a circle where the player looks: green where it can go, red where it cannot", g -> {
            g.step("record what is drawn", ctx -> MeshDrawing.recordTextures(true));
            g.step("look where the circle should go", ctx -> lookAt(ctx, ctx.get(AIMED)));
            g.step("press R", ctx -> HeldKeys.raw(WitheredGasExample.BLAST_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(15_000).waitUntil("a circle is up, on this client", ctx -> reticle(ctx) != null);
            g.check("and nothing stands in the world for it but two prefabs, no entity — the aim and its circle", ctx -> {
                int live = com.lowdragmc.entitystudio.client.runtime.ClientLocalPrefabs.live();
                ctx.log("prefabs standing with no entity under them: " + live);
                return live == 2;
            });
            g.timeoutMs(5_000).waitUntil("green, standing where the aim meets the ground", ctx -> {
                var reticle = reticle(ctx);
                Vec3 centre = ctx.get(CENTRE);
                ctx.log("reticle " + (reticle == null ? null : reticle.location() + " valid "
                        + reticle.isTargetValid()) + " expected near " + centre);
                return reticle != null && reticle.isTargetValid() && horizontal(reticle.location(), centre) < 0.6;
            });
            g.timeoutMs(3_000).waitUntil("its script coloured it green, as drawn",
                    ctx -> tinted(ctx, WitheredGasExample.VALID_TINT));
            g.check("and sized it to the blast, from the parameters it was handed", ctx -> {
                var reticle = reticle(ctx);
                org.joml.Vector3f scale = reticle == null || reticle.owner() == null ? new org.joml.Vector3f()
                        : new org.joml.Vector3f(reticle.owner().root().transform().localScale());
                ctx.log("reticle scale " + scale);
                return Math.abs(scale.x - WitheredGasExample.BLAST_RADIUS) < 1e-3f;
            });
            g.screenshot("30_circle_green");

            g.step("look down at the feet", ctx -> lookDown(ctx, 80f));
            g.timeoutMs(5_000).waitUntil("red: nearer than the circle is wide", ctx -> {
                var reticle = reticle(ctx);
                return reticle != null && !reticle.isTargetValid();
            });
            g.timeoutMs(3_000).waitUntil("its script coloured it red, as drawn",
                    ctx -> tinted(ctx, WitheredGasExample.INVALID_TINT));
            g.screenshot("31_circle_red");
            // ⚠️⚠️ Unreal's circle would be deaf from here on (§17.10.4 #3): its one-shot confirm is gone
            g.step("left click where it cannot go", ctx -> HeldKeys.raw(WitheredGasExample.CONFIRM_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.settleMs(400).check("nothing happens, and the circle stays up", ctx -> reticle(ctx) != null
                    && anyAbilityRunning(ctx) && unchanged(ctx, 0) && unchanged(ctx, 1) && unchanged(ctx, 2));

            g.step("look where it can go again", ctx -> lookAt(ctx, ctx.get(AIMED)));
            g.timeoutMs(5_000).waitUntil("green again", ctx -> {
                var reticle = reticle(ctx);
                return reticle != null && reticle.isTargetValid();
            });
            g.step("left click", ctx -> HeldKeys.raw(WitheredGasExample.CONFIRM_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(5_000).waitUntil("the circle is taken down", ctx -> reticle(ctx) == null
                    && com.lowdragmc.entitystudio.client.runtime.ClientLocalPrefabs.live() == 0);
            g.timeoutMs(20_000).waitUntil("⭐ the two inside it lose health", ctx -> {
                List<Float> now = clientHealths(ctx);
                List<Float> was = ctx.get(BEFORE);
                ctx.log("healths " + now + " from " + was);
                return now.size() == 3 && was != null && now.get(0) < was.get(0) - 0.01f
                        && now.get(1) < was.get(1) - 0.01f;
            });
            g.check("⭐ and the one past it does not", ctx -> unchanged(ctx, 2));
            g.screenshot("32_after_blast");
        });

        s.timeoutMs(20_000).waitUntil("the blast is over", ctx -> !anyAbilityRunning(ctx));
        s.server("note what they have now", sc -> sc.put(BEFORE, healths(sc)));
        s.group("right click takes the circle away, and nothing happens", g -> {
            g.step("look where the circle should go", ctx -> lookAt(ctx, ctx.get(AIMED)));
            g.step("press R", ctx -> HeldKeys.raw(WitheredGasExample.BLAST_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(15_000).waitUntil("a circle is up", ctx -> reticle(ctx) != null);
            g.timeoutMs(5_000).waitUntil("the server is running it too", ctx -> anyAbilityRunning(ctx));
            g.step("right click", ctx -> HeldKeys.raw(WitheredGasExample.CANCEL_KEY));
            g.settleMs(150).step("let go", ctx -> HeldKeys.release(ctx.mc().player));
            g.timeoutMs(5_000).waitUntil("the circle is gone, and the server's run with it", ctx ->
                    reticle(ctx) == null && !anyAbilityRunning(ctx));
            g.settleMs(600).check("nobody lost anything", ctx -> unchanged(ctx, 0) && unchanged(ctx, 1)
                    && unchanged(ctx, 2));
            g.step("look ahead again", ctx -> lookDown(ctx, 0f));
        });

        s.group("and the character it is hung on still works", g -> {
            // ⚠️ The point of adding the layer instead of replacing the prefab: the withered's own
            // combo is still on the same body. If the second input context had displaced the first,
            // this is the reading that says so.
            g.check("the body still has its own script and context beside the ability layer", ctx -> {
                AbilitySystemComponent system = serverSystem(ctx);
                var root = system == null ? null : system.owner();
                int scripts = root == null ? 0 : root.getComponentsInChildren(
                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent.class,
                        new ArrayList<>()).size();
                int contexts = root == null ? 0 : root.getComponentsInChildren(
                        com.lowdragmc.entitystudio.runtime.input.InputContextComponent.class,
                        new ArrayList<>()).size();
                ctx.log("scripts " + scripts + ", contexts " + contexts);
                return scripts >= 2 && contexts >= 2;
            });
        });
        s.server("take it off", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es unmount @s body"));
    }

    // ---- readings -----------------------------------------------------------------------

    /**
     * The player back where the crowd was laid out round, facing it, and the crowd back where it was
     * put — the attacks lunge, and the character's own blows knock a body back (doc 41 C3), so
     * without this each key would be pressed at a different layout from the one the checks assume.
     */
    private static void backToTheStart(ScenarioBuilder s) {
        s.server("step back to where the crowd was laid out, and put the crowd back", sc -> {
            Vec3 start = sc.get(START);
            sc.player().connection.teleport(start.x, start.y, start.z, 180f, 0f);
            sc.player().setDeltaMovement(0, 0, 0);
            List<Integer> ids = sc.get(CROWD);
            List<Vec3> spots = sc.get(SPOTS);
            for (int i = 0; i < ids.size(); i++) {
                Entity pig = sc.level().getEntity(ids.get(i));
                if (pig != null) {
                    Vec3 spot = spots.get(i);
                    pig.teleportTo(spot.x, spot.y, spot.z);
                    pig.setDeltaMovement(0, 0, 0);
                }
            }
        });
        s.serverTicks(2);
    }

    private static int spawn(com.lowdragmc.lowdraglib2.uitest.ServerContext sc, Vec3 at) {
        var pig = EntityType.PIG.create(sc.level());
        if (pig == null) {
            throw new IllegalStateException("no pig");
        }
        // ⚠️ Goals removed rather than setNoAi: a no-AI body skips travel() and could not be
        // knocked back, so half of what an attack does would be untestable.
        pig.goalSelector.removeAllGoals(goal -> true);
        // ⚠️ Four times a pig's health: the character's own blows land as well as the abilities'
        // (doc 41 C3 gave every swing an Attack Window), and a vanilla pig in front of both dies
        // before the third key — after which there is no health to read at all
        pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(40.0);
        pig.setHealth(40f);
        pig.moveTo(at.x, at.y, at.z, 0f, 0f);
        sc.level().addFreshEntity(pig);
        return pig.getId();
    }

    private static List<Float> healths(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        List<Integer> ids = sc.get(CROWD);
        List<Float> out = new ArrayList<>(3);
        for (int id : ids) {
            Entity entity = sc.level().getEntity(id);
            out.add(entity instanceof LivingEntity living ? living.getHealth() : -1f);
        }
        return out;
    }

    /** The same, on this client — health is replicated, which is the half a player sees. */
    private static List<Float> clientHealths(TestContext ctx) {
        List<Float> out = new ArrayList<>(3);
        for (Entity pig : crowd(ctx)) {
            out.add(pig instanceof LivingEntity living ? living.getHealth() : -1f);
        }
        return out;
    }

    private static List<Entity> crowd(TestContext ctx) {
        List<Integer> ids = ctx.get(CROWD);
        List<Entity> out = new ArrayList<>(3);
        if (ids == null || ctx.level() == null) {
            return out;
        }
        for (int id : ids) {
            Entity entity = ctx.level().getEntity(id);
            if (entity != null) {
                out.add(entity);
            }
        }
        return out;
    }

    /** The view turned to look at {@code target} — the camera and the aim both follow it. */
    private static void lookAt(TestContext ctx, Vec3 target) {
        var player = ctx.mc().player;
        Vec3 d = target.subtract(player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.setXRot(pitch);
        player.xRotO = pitch;
    }

    private static void lookDown(TestContext ctx, float pitch) {
        var player = ctx.mc().player;
        player.setXRot(pitch);
        player.xRotO = pitch;
    }

    /** The circle this client has up, or null — read off the body's own ability system, where its actor is listed. */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent reticle(TestContext ctx) {
        AbilitySystemComponent system = ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
        if (system == null) {
            return null;
        }
        for (var actor : system.spawnedTargetActors()) {
            if (actor instanceof com.lowdragmc.entitystudio.runtime.ability.target.TraceTargetActor trace
                    && trace.reticle() != null && !trace.reticle().isDestroyed()) {
                return trace.reticle();
            }
        }
        return null;
    }

    /**
     * Whether the ring was last drawn in {@code expected} — the Tint its script set, as it reached the draw
     * ({@code MeshDrawing}'s recording), not as the renderer would answer if asked.
     */
    private static boolean tinted(TestContext ctx, org.joml.Vector4f expected) {
        var reticle = reticle(ctx);
        var ring = reticle == null || reticle.owner() == null ? null : reticle.owner().root()
                .getComponentInChildren(com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase.class);
        var material = ring == null ? null : ring.materialForSlot(0);
        float[] tint = material == null ? null : MeshDrawing.recordedTintForMaterial(material.name());
        ctx.log("drawn tint " + (tint == null ? null : java.util.Arrays.toString(tint)));
        return tint != null && Math.abs(tint[0] - expected.x) < 1e-3f && Math.abs(tint[1] - expected.y) < 1e-3f
                && Math.abs(tint[2] - expected.z) < 1e-3f && Math.abs(tint[3] - expected.w) < 1e-3f;
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Whether body {@code i} of the crowd has what it had when last noted. */
    private static boolean unchanged(TestContext ctx, int i) {
        List<Float> now = clientHealths(ctx);
        List<Float> was = ctx.get(BEFORE);
        return now.size() == 3 && was != null && Math.abs(now.get(i) - was.get(i)) < 0.01f;
    }

    private static boolean anyAbilityRunning(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        if (system == null) {
            return false;
        }
        for (var spec : system.abilities()) {
            if (spec.isActive()) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static AbilitySystemComponent serverSystem(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        if (server == null || player == null) {
            return null;
        }
        var mirror = server.getPlayerList().getPlayer(player.getUUID());
        return mirror == null ? null : AbilitySystems.of(mirror);
    }
}
