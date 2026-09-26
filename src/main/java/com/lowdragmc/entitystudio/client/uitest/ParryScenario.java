package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.gui.editor.example.GuardExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredInputExample;
import com.lowdragmc.entitystudio.gui.editor.example.WitheredSet;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>A blow, a shield, a parry</b> — doc 41 C3's gate, played: the withered swings at an hf_man guard
 * whose shield is up, the shield stops the blow, the withered is thrown back and the guard counters; then
 * the same character's three-stage chain lands on a target in front, a blow from every stage.
 *
 * <p>⚠️⚠️ <b>Why a scenario and not a GameTest.</b> Each link has a GameTest of its own — a window
 * lights a shield, a blocked hit is told to both sides, a blocked hit runs no actions, a shape is in the
 * world, a wall stops a blade. What only a running client can show is that the example is wired: a key
 * reaching the server, the chain's own windows sweeping the socket the animation moves, the guard's
 * montage lighting its shield for as long as it plays, and each side's script doing its half.
 *
 * <p>⚠️ Survival, not creative: the counter has to be able to hurt the player wearing the withered,
 * and a creative player takes no damage at all.
 */
@LDLRegisterClient(name = "es_parry", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ParryScenario implements UIScenario {

    private static final String HF_MAN = "hf_man";
    private static final String WITHERED = "withered";
    private static final String BUILT = "es.parry.built";
    private static final String GUARD = "es.parry.guard";
    private static final String TARGET = "es.parry.target";
    private static final String HEARD = "es.parry.heard";
    private static final String LISTENING = "es.parry.listening";
    private static final String HEALTH = "es.parry.health";
    private static final String DIFFICULTY = "es.parry.difficulty";
    private static final String SEEN = "es.parry.seen";

    /** How far in front of the player the guard stands: out of reach at rest, in reach once stage 1 lunges. */
    private static final double GUARD_AHEAD = 2.4;
    /** How far the chain's target stands: its box covers where all four blows land. */
    private static final double TARGET_AHEAD = 2.0;
    /** How far into a stage the chain is clicked on — well inside its combo window (es_withered's number). */
    private static final float CLICK_INTO_STAGE = 0.15f;

    /** What the three installs produced. */
    private record Built(SwordCharacterExample.Installed sword, GuardExample.Installed guard,
                         WitheredExample.Installed withered) {
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "combat")
                .guiScale(2).scenarioTimeoutMs(600_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the guard on the sword character, and the withered", ctx -> {
            var sword = SwordCharacterExample.install(HF_MAN, SwordSet.HF_MAN, "ParryHfMan", true);
            var guard = GuardExample.install(HF_MAN, SwordSet.HF_MAN, "ParryGuard", sword);
            var withered = WitheredExample.install(WITHERED, WitheredSet.WITHERED, "ParryWithered", false);
            ctx.put(BUILT, new Built(sword, guard, withered));
            ctx.log("guard " + guard.prefabRef() + ", withered " + withered.prefabRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.restorePlayerOnTeardown(s);
        s.server("stand the player on open ground, facing north", sc -> {
            var player = sc.player();
            double x = player.getX() + 150, z = player.getZ() - 150;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.faceBodyAlongTheView(s);
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL);
        s.server("wear the withered, fed and at full health", sc -> {
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es mount @s body " + built(sc).withered().prefabRef() + " replace");
            sc.player().setHealth(sc.player().getMaxHealth());
            sc.player().getFoodData().setFoodLevel(20);
        });
        s.timeoutMs(30_000).waitUntilServer("the server's withered is up", sc -> serverAnimation(sc.player()) != null);
        // the guard goes where the player LOOKS, and the blow goes where the body faces
        s.checkServer("and it faces where the player looks", sc -> {
            var mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(sc.player());
            float off = mover == null ? 180f
                    : net.minecraft.util.Mth.wrapDegrees(mover.state().yaw - sc.player().getYRot());
            sc.log("body " + off + " degrees off the view");
            return Math.abs(off) < 1f;
        });
        // ⚠️ Behind the shoulder: the withered's controls are third-person only (WitheredInputExample
        // .controls), so a click in first person is vanilla's punch and the chain never starts
        s.step("look from behind the shoulder", ctx ->
                ctx.mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
        // ⚠️⚠️ Normal difficulty for the length of this scenario: the test world is peaceful, and on
        // peaceful Minecraft zeroes every difficulty-scaled blow a mob lands on a player
        // (Player.hurt) — the guard's counter would hit the withered and take nothing, which reads
        // exactly like the counter's effect never applying
        s.server("make the world able to hurt the player", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
        });
        s.teardownServer("take the withered off, the guard and the target away, and the difficulty back", sc -> {
            closeListening(sc);
            discard(sc, GUARD);
            discard(sc, TARGET);
            sc.server().getCommands().performPrefixedCommand(
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "es unmount @s body");
            Difficulty was = sc.get(DIFFICULTY);
            if (was != null) {
                sc.server().setDifficulty(was, true);
            }
        });

        // ---- the parry ---------------------------------------------------------------------
        s.server("stand the guard in front, facing the player", sc -> {
            var player = sc.player();
            Vec3 ahead = forward(player.getYRot());
            StudioBodied guard = ESEntities.STUDIO_LIVING.get().create(sc.level());
            if (guard == null) {
                throw new IllegalStateException("no studio_living");
            }
            Entity self = guard.esSelf();
            Vec3 at = player.position().add(ahead.scale(GUARD_AHEAD));
            self.moveTo(at.x, at.y, at.z, player.getYRot() + 180f, 0f);
            sc.level().addFreshEntity(self);
            guard.setPrefabRef(built(sc).guard().prefabRef());
            sc.put(GUARD, self.getId());
        });
        s.timeoutMs(30_000).waitUntilServer("the guard is on guard: its stance playing and its shield lit", sc -> {
            Entity guard = entity(sc, GUARD);
            ColliderComponent shield = shield(guard);
            boolean standing = playing(guard, built(sc).guard().guardMontageRef());
            sc.log("guard " + (guard == null ? "missing" : guard.position()) + ", stance " + standing
                    + ", shield " + (shield == null ? "missing" : shield.isCollisionEnabled()
                    + " at " + shield.worldPositionAbsolute()));
            return standing && shield != null && shield.isCollisionEnabled();
        });
        // ⚠️ Where the board is, against where the guard faces: a shield on the wrong side of the body
        // would pass every reading above and block nothing — the blow would go round it to nobody,
        // because a body with a lit volume is met only through its volumes
        s.checkServer("and the shield is on the side the guard faces", sc -> {
            Entity guard = entity(sc, GUARD);
            ColliderComponent shield = shield(guard);
            if (guard == null || shield == null) {
                return false;
            }
            Vec3 offset = shield.worldPositionAbsolute().subtract(guard.position());
            double along = offset.x * forward(guard.getYRot()).x + offset.z * forward(guard.getYRot()).z;
            sc.log("shield " + offset + " from the guard, " + along + " along its facing");
            return along > 0.2;
        });
        s.server("listen to both sides of every hit, and note the player's health", sc -> {
            List<String> heard = new CopyOnWriteArrayList<>();
            List<Subscription> listening = new ArrayList<>();
            Entity guard = entity(sc, GUARD);
            listening.add(Body.of(guard).onTakeHit(hit -> heard.add("guard took " + describe(hit))));
            listening.add(Body.of(sc.player()).onHit(hit -> heard.add("withered hit " + describe(hit))));
            listening.add(Body.of(sc.player()).onTakeHit(hit -> heard.add("withered took " + describe(hit))));
            sc.put(HEARD, heard);
            sc.put(LISTENING, listening);
            sc.put(HEALTH, sc.player().getHealth());
        });
        s.settleMs(300).screenshot("10_facing_the_guard");

        s.group("the shield stops the blow: the withered is thrown back and the guard answers", g -> {
            click(g, "swing at the guard");
            g.timeoutMs(15_000).waitUntilServer("the blow landed on the shield, and says it was blocked", sc -> {
                List<String> heard = sc.get(HEARD);
                sc.log("heard " + heard);
                return heard.contains("guard took " + WitheredExample.BLOW + " on " + GuardExample.SHIELD + " blocked");
            });
            g.checkServer("the attacker was told the same blow was blocked", sc -> {
                List<String> heard = sc.get(HEARD);
                return heard.contains("withered hit " + WitheredExample.BLOW + " on " + GuardExample.SHIELD + " blocked");
            });
            g.checkServer("and the blocked blow took nothing off the guard", sc -> {
                Entity guard = entity(sc, GUARD);
                float health = guard instanceof LivingEntity living ? living.getHealth() : -1f;
                sc.log("guard health " + health);
                return guard instanceof LivingEntity living && living.getHealth() >= living.getMaxHealth() - 0.01f;
            });
            g.timeoutMs(10_000).waitUntilServer("the withered is thrown back", sc ->
                    playing(sc.player(), built(sc).withered().recoilMontageRef()));
            g.timeoutMs(10_000).waitUntilServer("the guard counters", sc ->
                    playing(entity(sc, GUARD), built(sc).guard().counterMontageRef()));
            g.timeoutMs(10_000).waitUntilServer("its shield went down with the stance", sc -> {
                ColliderComponent shield = shield(entity(sc, GUARD));
                return shield != null && !shield.isCollisionEnabled();
            });
            g.timeoutMs(15_000).waitUntilServer("and the counter lands on the withered", sc -> {
                List<String> heard = sc.get(HEARD);
                float before = sc.get(HEALTH);
                Entity guard = entity(sc, GUARD);
                var guardMover = guard == null ? null
                        : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(guard);
                var playerMover = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(sc.player());
                sc.log("heard " + heard + "; health " + sc.player().getHealth() + " from " + before
                        + "; guard " + (guard == null ? "?" : String.format("%.2f away, y %.2f, mode %s",
                        guard.distanceTo(sc.player()), guard.getY(), guardMover == null ? "none" : guardMover.modeId()))
                        + "; withered y " + String.format("%.2f", sc.player().getY()) + " mode "
                        + (playerMover == null ? "none" : playerMover.modeId()));
                return heard.stream().anyMatch(line -> line.startsWith("withered took " + GuardExample.COUNTER))
                        && sc.player().getHealth() < before - 0.01f;
            });
            g.screenshot("20_countered");
            g.timeoutMs(15_000).waitUntilServer("and the guard is back on guard, shield up", sc -> {
                Entity guard = entity(sc, GUARD);
                ColliderComponent shield = shield(guard);
                return playing(guard, built(sc).guard().guardMontageRef())
                        && shield != null && shield.isCollisionEnabled();
            });
        });

        // ---- the chain ---------------------------------------------------------------------
        s.timeoutMs(15_000).waitUntilServer("the recoil is over", sc -> !anyPlaying(sc.player()));
        s.server("the guard steps out, and something big steps in", sc -> {
            closeListening(sc);
            discard(sc, GUARD);
            var player = sc.player();
            player.setHealth(player.getMaxHealth());
            // ⚠️⚠️ Big, and not a pig: the chain's lunges carry the body where the animator drew them
            // — stage 1 a block and more to the side, stage 3 three blocks on — so its four blows land
            // in four different places, and a pig standing still is in reach of two of them. A golem's
            // box is where all of them fall. No AI, so it stays where it was put.
            var golem = EntityType.IRON_GOLEM.create(sc.level());
            if (golem == null) {
                throw new IllegalStateException("no iron golem");
            }
            golem.setNoAi(true);
            Vec3 at = player.position().add(forward(player.getYRot()).scale(TARGET_AHEAD));
            golem.moveTo(at.x, at.y, at.z, player.getYRot() + 180f, 0f);
            sc.level().addFreshEntity(golem);
            sc.put(TARGET, golem.getId());
            sc.put(HEALTH, golem.getHealth());
            List<String> heard = new CopyOnWriteArrayList<>();
            sc.put(HEARD, heard);
            String lightRef = built(sc).withered().lightMontageRef();
            // each hit, with the stage of the chain that was playing when it landed
            sc.put(LISTENING, new ArrayList<>(List.of(Body.of(golem).onTakeHit(hit -> {
                MontageInstance light = instance(hit.attacker(), lightRef);
                heard.add("stage " + (light == null ? "?" : light.currentSection()));
            }))));
        });

        s.group("three clicks, three stages, and every stage's blow lands", g -> {
            click(g, "attack from standing");
            int stages = WitheredSet.WITHERED.lightStages().size();
            for (int stage = 1; stage < stages; stage++) {
                float clickAt = stageStart(stage - 1) + CLICK_INTO_STAGE;
                // ⚠️ The CLIENT's playhead, which is the one the press is judged against: it leads
                // the server's by a round trip, so a press timed off the server's lands that much
                // later in the client's combo window than intended — and stage 2's is under 0.4 s.
                // Timed that way, one run in two heard nothing from stage 3
                g.timeoutMs(10_000).waitUntil("stage " + stage + " is under way", ctx -> {
                    MontageInstance light = clientLight(ctx);
                    return light != null && light.position() > clickAt;
                });
                click(g, "chain into stage " + (stage + 1));
            }
            // which stages actually played, and how close the body was to the target in each — so a
            // stage without a hit says whether it was never played or played out of reach
            g.timeoutMs(20_000).waitUntilServer("the chain is over", sc -> {
                MontageInstance light = instance(sc.player(), built(sc).withered().lightMontageRef());
                Entity target = entity(sc, TARGET);
                if (light != null && target != null) {
                    java.util.Map<String, String> seen = sc.get(SEEN);
                    if (seen == null) {
                        seen = new java.util.TreeMap<>();
                        sc.put(SEEN, seen);
                    }
                    seen.merge(light.currentSection(), String.format("%.2f", sc.player().distanceTo(target)),
                            (was, now) -> Double.parseDouble(was) <= Double.parseDouble(now) ? was : now);
                }
                boolean over = !anyPlaying(sc.player());
                if (over) {
                    sc.log("stages seen, each with the closest the body came to the target: " + sc.get(SEEN));
                }
                return over;
            });
            g.checkServer("a hit from every stage", sc -> {
                List<String> heard = sc.get(HEARD);
                Entity target = entity(sc, TARGET);
                sc.log("the target heard " + heard + ", health "
                        + (target instanceof LivingEntity living ? living.getHealth() : -1));
                Set<String> expected = new java.util.HashSet<>();
                for (int stage = 1; stage <= stages; stage++) {
                    expected.add("stage " + stage);
                }
                return Set.copyOf(heard).containsAll(expected);
            });
            g.checkServer("and it lost what they were worth", sc -> {
                Entity target = entity(sc, TARGET);
                float before = sc.get(HEALTH);
                List<String> heard = sc.get(HEARD);
                return target instanceof LivingEntity living
                        && living.getHealth() <= before - heard.size() * WitheredExample.LIGHT_DAMAGE + 0.01f;
            });
            g.screenshot("30_the_chain");
        });
    }

    // ---- readings -------------------------------------------------------------------------

    private static Built built(ServerContext sc) {
        return sc.get(BUILT);
    }

    private static void click(ScenarioBuilder g, String label) {
        g.step(label, ctx -> HeldKeys.raw(WitheredInputExample.ATTACK_KEY));
        g.settleMs(120).step(label + " :let go", ctx -> HeldKeys.release(ctx.mc().player));
    }

    /** Minecraft's facing for a yaw, level. */
    private static Vec3 forward(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vec3(-Math.sin(radians), 0, Math.cos(radians));
    }

    /** Where stage {@code index} of the light chain starts, in montage seconds. */
    private static float stageStart(int index) {
        float at = 0f;
        for (int i = 0; i < index; i++) {
            at += WitheredSet.WITHERED.lightStages().get(i).length();
        }
        return at;
    }

    private static String describe(Hit hit) {
        return hit.window() + " on " + hit.targetPartName() + (hit.blocked() ? " blocked" : "");
    }

    @Nullable
    private static Entity entity(ServerContext sc, String key) {
        Integer id = sc.get(key);
        return id == null ? null : sc.level().getEntity(id);
    }

    private static void discard(ServerContext sc, String key) {
        Entity entity = entity(sc, key);
        if (entity != null) {
            entity.discard();
        }
    }

    private static void closeListening(ServerContext sc) {
        List<Subscription> listening = sc.get(LISTENING);
        if (listening != null) {
            for (Subscription subscription : listening) {
                subscription.close();
            }
            listening.clear();
        }
    }

    @Nullable
    private static AnimationBlueprintComponent serverAnimation(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        return runtime == null ? null : runtime.find(AnimationBlueprintComponent.class);
    }

    @Nullable
    private static MontageInstance instance(@Nullable Entity entity, String montageRef) {
        AnimationBlueprintComponent animation = serverAnimation(entity);
        if (animation == null) {
            return null;
        }
        for (MontageInstance instance : animation.montages().instances()) {
            if (instance.isValid() && !instance.isStopped() && montageRef.equals(instance.assetRef())) {
                return instance;
            }
        }
        return null;
    }

    /** The light chain as this client plays it. */
    @Nullable
    private static MontageInstance clientLight(TestContext ctx) {
        Built built = ctx.get(BUILT);
        var blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        if (built == null || blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isValid() && built.withered().lightMontageRef().equals(instance.assetRef())) {
                return instance;
            }
        }
        return null;
    }

    private static boolean playing(@Nullable Entity entity, String montageRef) {
        return instance(entity, montageRef) != null;
    }

    private static boolean anyPlaying(Entity entity) {
        AnimationBlueprintComponent animation = serverAnimation(entity);
        return animation != null && !animation.montages().instances().isEmpty();
    }

    /** The guard's shield volume, on the object the example names. */
    @Nullable
    private static ColliderComponent shield(@Nullable Entity guard) {
        AnimationBlueprintComponent animation = serverAnimation(guard);
        ESObject root = animation == null ? null : animation.owner();
        ESObject carrier = root == null ? null : root.findByName(GuardExample.SHIELD);
        return carrier == null ? null : carrier.getComponent(ColliderComponent.class);
    }
}
