package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.gui.editor.example.GuardExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A blow, a shield, a parry</b> — doc 41 C3's gate, played: the wither queen swings at an hf_man guard whose
 * shield is up, the shield stops the blow, the guard counters and the counter lands on her.
 *
 * <p>⚠️⚠️ <b>Why a scenario and not a GameTest.</b> Each link has a GameTest of its own — a window lights a shield,
 * a blocked hit is told to both sides, a blocked hit runs no actions, a shape is in the world, a wall stops a blade.
 * What only a running client can show is that the example is wired: a key reaching the server, the swing's own
 * window sweeping the socket the animation moves, the guard's montage lighting its shield for as long as it plays,
 * and each side's script doing its half. The queen's own chains, landing on a target, are {@code es_ares_wither_queen}'s.
 *
 * <p>⚠️ Survival, not creative: the counter has to be able to hurt the player wearing the queen, and a creative
 * player takes no damage at all.
 */
@LDLRegisterClient(
        name = "es_parry",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ParryScenario implements UIScenario {

    private static final String HF_MAN = "hf_man";
    private static final String BUILT = "es.parry.built";
    private static final String GUARD = "es.parry.guard";
    private static final String HEARD = "es.parry.heard";
    private static final String LISTENING = "es.parry.listening";
    private static final String HEALTH = "es.parry.health";
    private static final String DIFFICULTY = "es.parry.difficulty";

    /** How far in front of the player the guard stands: out of reach at rest, in reach once her first swing lunges. */
    private static final double GUARD_AHEAD = 2.4;

    /** What the three installs produced. */
    private record Built(
            SwordCharacterExample.Installed sword,
            GuardExample.Installed guard,
            AresWitherQueenExample.Installed queen) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime", "gameplay", "combat")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the guard on the sword character, and the queen", ctx -> {
            var sword = SwordCharacterExample.install(HF_MAN, SwordSet.HF_MAN, "ParryHfMan", true);
            var guard = GuardExample.install(HF_MAN, SwordSet.HF_MAN, "ParryGuard", sword);
            var queen = AresWitherQueenExample.install();
            ctx.put(BUILT, new Built(sword, guard, queen));
            ctx.log("guard " + guard.prefabRef() + ", queen " + queen.prefabRef());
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
        s.server("wear the queen, fed and at full health", sc -> {
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s body " + built(sc).queen().prefabRef() + " replace");
            sc.player().setHealth(sc.player().getMaxHealth());
            sc.player().getFoodData().setFoodLevel(20);
        });
        s.timeoutMs(30_000).waitUntilServer("the server's queen is up", sc -> serverAnimation(sc.player()) != null);
        // the guard goes where the player LOOKS, and the blow goes where the body faces
        s.checkServer("and she faces where the player looks", sc -> {
            var mover = ESEntityRuntime.drivingMover(sc.player());
            float off = mover == null
                    ? 180f
                    : Mth.wrapDegrees(mover.state().yaw - sc.player().getYRot());
            sc.log("body " + off + " degrees off the view");
            return Math.abs(off) < 1f;
        });
        // ⚠️ Behind the shoulder: her controls are third-person only, so a click in first person is vanilla's punch
        // and the swing never starts
        s.step("look from behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        // ⚠️⚠️ Normal difficulty for the length of this scenario: the test world is peaceful, and on
        // peaceful Minecraft zeroes every difficulty-scaled blow a mob lands on a player
        // (Player.hurt) — the guard's counter would hit her and take nothing, which reads
        // exactly like the counter's effect never applying
        s.server("make the world able to hurt the player", sc -> {
            sc.put(DIFFICULTY, sc.level().getDifficulty());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
        });
        s.teardownServer("take the queen off, the guard away, and the difficulty back", sc -> {
            closeListening(sc);
            discard(sc, GUARD);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s body");
            Difficulty was = sc.get(DIFFICULTY);
            if (was != null) {
                sc.server().setDifficulty(was, true);
            }
        });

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
                    + ", shield "
                    + (shield == null
                            ? "missing"
                            : shield.isCollisionEnabled() + " at " + shield.worldPositionAbsolute()));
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
            listening.add(Body.of(sc.player()).onHit(hit -> heard.add("queen hit " + describe(hit))));
            listening.add(Body.of(sc.player()).onTakeHit(hit -> heard.add("queen took " + describe(hit))));
            sc.put(HEARD, heard);
            sc.put(LISTENING, listening);
            sc.put(HEALTH, sc.player().getHealth());
        });
        s.settleMs(300).screenshot("10_facing_the_guard");

        s.group("the shield stops the blow, and the guard answers", g -> {
            click(g, "swing at the guard");
            g.timeoutMs(15_000).waitUntilServer("the blow landed on the shield, and says it was blocked", sc -> {
                List<String> heard = sc.get(HEARD);
                sc.log("heard " + heard);
                return heard.contains("guard took " + AresMoves.BLOW + " on " + GuardExample.SHIELD + " blocked");
            });
            g.checkServer("the attacker was told the same blow was blocked", sc -> {
                List<String> heard = sc.get(HEARD);
                return heard.contains("queen hit " + AresMoves.BLOW + " on " + GuardExample.SHIELD + " blocked");
            });
            g.checkServer("and the blocked blow took nothing off the guard", sc -> {
                Entity guard = entity(sc, GUARD);
                float health = guard instanceof LivingEntity living ? living.getHealth() : -1f;
                sc.log("guard health " + health);
                return guard instanceof LivingEntity living && living.getHealth() >= living.getMaxHealth() - 0.01f;
            });
            g.timeoutMs(10_000)
                    .waitUntilServer(
                            "the guard counters",
                            sc -> playing(entity(sc, GUARD), built(sc).guard().counterMontageRef()));
            g.timeoutMs(10_000).waitUntilServer("its shield went down with the stance", sc -> {
                ColliderComponent shield = shield(entity(sc, GUARD));
                return shield != null && !shield.isCollisionEnabled();
            });
            g.timeoutMs(15_000).waitUntilServer("and the counter lands on the queen", sc -> {
                List<String> heard = sc.get(HEARD);
                float before = sc.get(HEALTH);
                sc.log("heard " + heard + "; health " + sc.player().getHealth() + " from " + before);
                return heard.stream().anyMatch(line -> line.startsWith("queen took " + GuardExample.COUNTER))
                        && sc.player().getHealth() < before - 0.01f;
            });
            g.timeoutMs(10_000)
                    .waitUntilServer(
                            "which staggers her",
                            sc -> playing(
                                    sc.player(), built(sc).queen().montages().get(AresWitherQueenExample.HIT_REACT)));
            g.screenshot("20_countered");
            g.timeoutMs(15_000).waitUntilServer("and the guard is back on guard, shield up", sc -> {
                Entity guard = entity(sc, GUARD);
                ColliderComponent shield = shield(guard);
                return playing(guard, built(sc).guard().guardMontageRef())
                        && shield != null
                        && shield.isCollisionEnabled();
            });
        });
    }

    // ---- readings -------------------------------------------------------------------------

    private static Built built(ServerContext sc) {
        return sc.get(BUILT);
    }

    private static void click(ScenarioBuilder g, String label) {
        g.step(label, ctx -> HeldKeys.raw(AresWitherQueenInput.ATTACK_KEY));
        g.settleMs(120).step(label + " :let go", ctx -> HeldKeys.release(ctx.mc().player));
    }

    /** Minecraft's facing for a yaw, level. */
    private static Vec3 forward(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vec3(-Math.sin(radians), 0, Math.cos(radians));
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
    private static MontageInstance instance(@Nullable Entity entity, @Nullable String montageRef) {
        AnimationBlueprintComponent animation = serverAnimation(entity);
        if (animation == null || montageRef == null) {
            return null;
        }
        for (MontageInstance instance : animation.montages().instances()) {
            if (instance.isValid() && !instance.isStopped() && montageRef.equals(instance.assetRef())) {
                return instance;
            }
        }
        return null;
    }

    private static boolean playing(@Nullable Entity entity, @Nullable String montageRef) {
        return instance(entity, montageRef) != null;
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
