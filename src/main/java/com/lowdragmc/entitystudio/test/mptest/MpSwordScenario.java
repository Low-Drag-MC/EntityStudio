package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordInputExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The sword character across the wire</b>: a driver wears it, a watcher looks on, and every
 * state the driver's keys decide has to arrive on the watcher through replication alone — the
 * watcher's copy never runs a key handler.
 *
 * <ul>
 *   <li>the watcher draws the driver's body with the <b>driver's</b> skin, not its own;</li>
 *   <li>R while walking: the draw montage plays on every copy — on the upper-body slot, so every
 *       copy sees the body walk on under it — and {@code Armed}, an animation variable the driver's
 *       script wrote, reads true on the watcher's proxy through the blueprint's replicated variable
 *       block;</li>
 *   <li>a second click inside the window moves every copy to stage 2 <b>within the same instance</b>:
 *       a section jump, replicated as a section, not as a second play;</li>
 *   <li>V standing still: the back-flip plays everywhere and its root motion is a layered move on
 *       the watcher's copy of the mover;</li>
 *   <li>R again: {@code Armed} reads false everywhere.</li>
 * </ul>
 */
@LDLRegister(
        name = "es_mp_sword",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpSwordScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId("hfman");
    private static final String MOUNT = "body";
    private static final String NAME = "HfMan";
    private static final String LIGHT_ID = "es.mp.sword.light_id";
    private static final String PREDICTED_ARMED = "es.mp.sword.predicted_armed";
    private static final String DRAW_FROM = "es.mp.sword.draw.from";
    private static final String CLICKED_AT = "es.mp.sword.clicked_at";
    private static final String RELEASED = "es.mp.sword.released";
    private static final String MISSING =
            "this process has no " + PREFAB + " — the sword character comes from hf_man.glb, which is not "
                    + "in the repository. Build it once with `gradlew runClient -PldTest=es_sword`, then re-run "
                    + "runMpTest (syncMpAssets copies runs/client/ldlib2 into every multi-process run directory).";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "script", "rpc", "character", "replication", "needs-library")
                .scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the sword character", sc -> sc.check(MISSING, EsMpFixtures.has(PREFAB)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(PREFAB))));
        s.server("stand the driver facing +Z, the watcher behind them", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("mount the character on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, PREFAB, "replace");
        });
        s.serverWaitUntil("the server builds its tree and has a mover", sc -> EsMpStage.driverMover(sc) != null);

        List<String> serverWindows = new CopyOnWriteArrayList<>();
        MontageListener[] windowListener = new MontageListener[1];
        s.server("listen on the server for every window", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            sc.check("the server's copy has its animation component", blueprint != null);
            if (blueprint != null) {
                // tagged with the section it opened in: stage 2's window opens 0.2 s after the
                // jump, sooner than the barriers between "saw the jump" and any clearing step
                windowListener[0] = new MontageListener() {
                    @Override
                    public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                        MontageInstance instance = blueprint.montages().instance(instanceId);
                        serverWindows.add(notifyName + "@" + (instance == null ? "?" : instance.currentSection()));
                    }
                };
                blueprint.montages().addListener(windowListener[0]);
                // and the tag windows — the combo window is one — off the ability system component,
                // with the playing montage's section at the moment the tag was taken
                var system = com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(blueprint.owner());
                sc.check("the server's copy has its ability system", system != null);
                if (system != null) {
                    system.addTagListener(
                            com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                            (tag, now, was) -> {
                                if (now > was) {
                                    MontageInstance playing = blueprint
                                                    .montages()
                                                    .instances()
                                                    .isEmpty()
                                            ? null
                                            : blueprint.montages().instances().get(0);
                                    serverWindows.add(
                                            tag.name() + "@" + (playing == null ? "?" : playing.currentSection()));
                                }
                            });
                }
            }
        });
        s.client(EsMpStage.DRIVER, "the driver wears it", b -> b.step("get behind the body", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("the tree builds here and takes the controls", ctx -> EsMpClient.ownMover(ctx) != null)
                .settleMs(1_000)
                .step("let the controls settle before anything is pressed", ctx -> {}));
        s.client(EsMpStage.WATCHER, "the watcher can see it, in the driver's skin", b -> b.timeoutMs(25_000)
                .waitUntil("the driver's tree reached this copy", ctx -> blueprintOn(ctx) != null)
                .step("look at the driver, and watch what the drawer binds", ctx -> {
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                    MeshDrawing.recordTextures(true);
                })
                .timeoutMs(15_000)
                .waitUntil(
                        "this copy drew the driver's body with the DRIVER's skin and the blade with its own texture",
                        ctx -> {
                            var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                            LocalPlayer me = ctx.mc().player;
                            var drawn = MeshDrawing.recordedTexturesByMaterial();
                            ctx.log("bound " + drawn);
                            if (!(driver instanceof AbstractClientPlayer remote) || me == null) {
                                return false;
                            }
                            ctx.log("driver's skin " + remote.getSkin().texture() + ", mine "
                                    + me.getSkin().texture());
                            // by material: the skin material with the driver's skin — which is not this
                            // player's — and the blade's materials with the blade's texture
                            var body = drawn.get(MaterialData.PLAYER);
                            boolean blade = drawn.entrySet().stream()
                                    .anyMatch(e -> !e.getKey().equals(MaterialData.PLAYER)
                                            && e.getValue().getPath().contains("hf_murasama"));
                            return body != null
                                    && body.equals(remote.getSkin().texture())
                                    && !body.equals(me.getSkin().texture())
                                    && blade;
                        })
                .step("stop watching", ctx -> MeshDrawing.recordTextures(false)));

        // ⚠️ The same built-in material on a body that is NOT a player: it is drawn in the skin of
        // whoever is looking, so the one NPC reads as "me" on both machines while the driver reads
        // as the driver on both — one material, three different textures across two clients.
        s.server("an NPC in the same prefab, at the driver's feet", sc -> {
            var source = sc.player(EsMpStage.DRIVER)
                    .createCommandSourceStack()
                    .withPermission(4)
                    .withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + PREFAB);
        });
        s.allClients(
                "every copy draws the NPC in the skin of the player looking, and the driver in the driver's",
                b -> b.timeoutMs(20_000)
                        .waitUntil("the NPC reached this copy", ctx -> npcNearDriver(ctx) != null)
                        .step("look at the driver and watch what the drawer binds", ctx -> {
                            EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                            MeshDrawing.recordTextures(true);
                        })
                        .timeoutMs(15_000)
                        .waitUntil("the NPC's body wears MY skin here, the driver's body the driver's", ctx -> {
                            StudioEntity npc = npcNearDriver(ctx);
                            LocalPlayer me = ctx.mc().player;
                            var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                            if (npc == null || me == null || !(driver instanceof AbstractClientPlayer remote)) {
                                return false;
                            }
                            var onNpc = MeshDrawing.recordedTexturesForEntity(npc.getId())
                                    .get(MaterialData.PLAYER);
                            var onDriver = MeshDrawing.recordedTexturesForEntity(driver.getId())
                                    .get(MaterialData.PLAYER);
                            ctx.log(who(ctx) + ": NPC body " + onNpc + ", driver body " + onDriver + "; my skin "
                                    + me.getSkin().texture() + ", driver's "
                                    + remote.getSkin().texture());
                            return me.getSkin().texture().equals(onNpc)
                                    && remote.getSkin().texture().equals(onDriver);
                        })
                        .check("and on the watcher those are two different skins from one material", ctx -> {
                            LocalPlayer me = ctx.mc().player;
                            var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
                            return isDriver(ctx)
                                    || (me != null
                                            && driver instanceof AbstractClientPlayer remote
                                            && !me.getSkin()
                                                    .texture()
                                                    .equals(remote.getSkin().texture()));
                        })
                        .step("stop watching", ctx -> MeshDrawing.recordTextures(false)));
        s.server("the NPC goes away", sc -> EsMpStage.command(sc, "kill @e[type=entitystudio:studio_entity]"));

        // 1. R: the draw everywhere, and Armed on the watcher through replication
        // ⚠️ Walking: the draw is an upper-body montage, so the driver's body keeps moving under it
        // — and the watcher, whose copy runs no key handler, has to see the same body walk on
        s.allClients(
                "the driver presses R while walking and every copy draws the blade without stopping",
                b -> b.settleMs(600)
                        .step("the driver walks", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.holdForward(ctx);
                            }
                        })
                        .settleMs(150)
                        .step("and presses R, still walking", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.holdForwardAnd(ctx, SwordInputExample.DRAW_KEY);
                            }
                        })
                        .step("lets go of R, keeps walking", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.release(ctx);
                                EsMpClient.holdForward(ctx);
                            }
                        })
                        .timeoutMs(10_000)
                        .waitUntil("the draw plays on this copy — under a key on the driver", ctx -> {
                            MontageInstance draw = activeOn(ctx, NAME + SwordCharacterExample.DRAW);
                            ctx.log(who(ctx) + " instances " + instancesOn(ctx));
                            if (draw == null || (isDriver(ctx) && draw.predictionKey() == 0)) {
                                return false;
                            }
                            // sampled the poll the driver first sees its own play: the server has not
                            // even received the request, so whatever Armed reads now, the driver wrote
                            ctx.put(
                                    PREDICTED_ARMED,
                                    EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, SwordCharacterExample.ARMED));
                            ctx.put(DRAW_FROM, driverPosition(ctx));
                            return true;
                        })
                        .check(
                                "on the driver, Armed was already true the frame the play was seen — the client's own write, not the server's",
                                ctx -> !isDriver(ctx) || ctx.<Float>get(PREDICTED_ARMED) > 0.5f)
                        .check("on the upper-body slot, on every copy", ctx -> {
                            MontageInstance draw = activeOn(ctx, NAME + SwordCharacterExample.DRAW);
                            return draw != null && draw.montage().isValidSlot(SwordCharacterExample.UPPER_BODY_SLOT);
                        })
                        .timeoutMs(3_000)
                        .waitUntil("and this copy sees the driver's body walk on under it", ctx -> {
                            MontageInstance draw = activeOn(ctx, NAME + SwordCharacterExample.DRAW);
                            Vec3 from = ctx.get(DRAW_FROM);
                            Vec3 now = driverPosition(ctx);
                            if (draw == null || from == null || now == null) {
                                return false;
                            }
                            double moved = now.distanceTo(from);
                            ctx.log(who(ctx) + " draw @" + draw.position() + " moved " + moved);
                            return moved > 0.5;
                        })
                        .step("the driver stops", ctx -> {
                            if (isDriver(ctx)) {
                                EsMpClient.release(ctx);
                            }
                        })
                        .timeoutMs(10_000)
                        .waitUntil(
                                "and this copy's blueprint says the blade is out — on the watcher, that came down the wire",
                                ctx -> {
                                    float armed = EsMpClient.graphFloat(
                                            ctx, EsMpStage.DRIVER_NAME, SwordCharacterExample.ARMED);
                                    ctx.log(who(ctx) + " armed " + armed);
                                    return armed > 0.5f;
                                }));
        s.serverWaitUntil("the server played the draw under the driver's key and set Armed", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            // the server evaluates no pose graph: what it knows is its variable context, which is
            // what it replicates to the watcher
            return instances != null
                    && instances.stream()
                            .anyMatch(i -> (NAME + SwordCharacterExample.DRAW)
                                            .equals(i.montage().name())
                                    && i.predictionKey() != 0)
                    && blueprint.animContext().getBool(SwordCharacterExample.ARMED, false);
        });

        // 2. two clicks: the first stage everywhere, then stage 2 inside the same instance everywhere
        s.allClients("the draw is over on every copy", b -> b.timeoutMs(10_000).waitUntil("idle again", ctx -> {
            List<MontageInstance> instances = instancesOn(ctx);
            return instances != null && instances.isEmpty();
        }));
        s.allClients("the driver clicks and every copy plays the first stage", b -> b.step("the driver clicks", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, SwordInputExample.ATTACK_KEY);
                    }
                })
                .settleMs(150)
                .step("holds it", ctx -> {})
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("stage 1 plays on this copy", ctx -> {
                    MontageInstance light = activeOn(ctx, NAME + SwordCharacterExample.LIGHT);
                    ctx.log(who(ctx) + " light "
                            + (light == null ? null : light.currentSection() + " key " + light.predictionKey()));
                    if (light == null
                            || !"1".equals(light.currentSection())
                            || (isDriver(ctx) && light.predictionKey() == 0)) {
                        return false;
                    }
                    ctx.put(LIGHT_ID, light.instanceId());
                    return true;
                }));
        s.serverWaitUntil(
                "stage 1's combo window opened on the server",
                sc -> serverWindows.contains(SwordCharacterExample.COMBO_WINDOW.name() + "@1"));
        s.allClients(
                "the driver clicks again inside the window, and every copy moves to stage 2 in the same instance",
                b -> b.timeoutMs(6_000).waitUntil("click, and see stage 2 arrive", ctx -> {
                    if (isDriver(ctx)) {
                        if (ctx.get(CLICKED_AT, null) == null) {
                            ctx.put(CLICKED_AT, System.nanoTime());
                            EsMpClient.hold(ctx, SwordInputExample.ATTACK_KEY);
                            return false;
                        }
                        long since = System.nanoTime() - ctx.<Long>get(CLICKED_AT);
                        if (since > 150_000_000L && ctx.get(RELEASED, null) == null) {
                            ctx.put(RELEASED, true);
                            EsMpClient.release(ctx);
                        }
                    }
                    MontageInstance light = activeOn(ctx, NAME + SwordCharacterExample.LIGHT);
                    ctx.log(who(ctx) + " light "
                            + (light == null
                                    ? null
                                    : light.currentSection() + " id " + light.instanceId() + " (stage 1 was id "
                                            + ctx.get(LIGHT_ID) + ")"));
                    return light != null
                            && "2".equals(light.currentSection())
                            && light.instanceId() == ctx.<Integer>get(LIGHT_ID);
                }));
        s.serverWaitUntil("the server's copy is in stage 2 too", sc -> {
            MontageInstance light = activeOn(serverBlueprint(sc), NAME + SwordCharacterExample.LIGHT);
            return light != null && "2".equals(light.currentSection());
        });
        // stage 1's own damage window opened before the second click; stage 2's is the one tagged @2
        s.serverWaitUntil(
                "and stage 2's damage window opened there",
                sc -> serverWindows.contains(
                        com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DAMAGE_WINDOW + "@2"));

        // 3. V standing still: the back-flip, and its travel as a layered move on every copy
        s.serverWaitUntil("the chain is over on the server", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.allClients("the driver taps V and every copy flips back", b -> b.timeoutMs(10_000)
                .waitUntil("idle on this copy too", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                })
                .step("the driver taps V", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, SwordInputExample.DODGE_KEY);
                    }
                })
                .settleMs(150)
                .step("holds it", ctx -> {})
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil("the dodge plays on this copy from its back section", ctx -> {
                    MontageInstance dodge = activeOn(ctx, NAME + SwordCharacterExample.DODGE);
                    var script = EsMpClient.scriptOf(ctx, EsMpStage.DRIVER_NAME);
                    ctx.log(who(ctx) + " dodge "
                            + (dodge == null
                                    ? null
                                    : dodge.currentSection() + " @" + dodge.position() + " key "
                                            + dodge.predictionKey())
                            + "; all " + instancesOn(ctx) + "; script "
                            + (script == null
                                    ? "none"
                                    : script.runner() == null
                                            ? "no runner"
                                            : script.runner().hasFailed() ? "FAILED" : "ok"));
                    // ⚠️ position() is the montage's, and the back section starts 1.6 s into it — no
                    // "early in the play" bound here, the section name is the whole claim
                    return dodge != null
                            && SwordCharacterExample.DODGE_B.equals(dodge.currentSection())
                            && (!isDriver(ctx) || dodge.predictionKey() != 0);
                })
                .waitUntil("and this copy's mover carries it as a layered move", ctx -> {
                    var mover = EsMpClient.moverOf(ctx, EsMpStage.DRIVER_NAME);
                    return mover != null
                            && mover.state().layered.moves().stream()
                                    .anyMatch(move -> move instanceof MontageRootMotionMove);
                }));
        s.serverWaitUntil("the server played the dodge under the driver's key", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            var instances = blueprint == null ? null : blueprint.montages().instances();
            return instances != null
                    && instances.stream()
                            .anyMatch(i -> (NAME + SwordCharacterExample.DODGE)
                                            .equals(i.montage().name())
                                    && i.predictionKey() != 0);
        });

        // 4. R again: sheathed everywhere
        s.serverWaitUntil("the dodge is over on the server", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            return blueprint != null && blueprint.montages().instances().isEmpty();
        });
        s.allClients("the driver presses R again and every copy sheathes", b -> b.timeoutMs(10_000)
                .waitUntil("idle on this copy too", ctx -> {
                    List<MontageInstance> instances = instancesOn(ctx);
                    return instances != null && instances.isEmpty();
                })
                .step("the driver presses R", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.hold(ctx, SwordInputExample.DRAW_KEY);
                    }
                })
                .settleMs(150)
                .step("holds it", ctx -> {})
                .step("and lets go", ctx -> {
                    if (isDriver(ctx)) {
                        EsMpClient.release(ctx);
                    }
                })
                .timeoutMs(10_000)
                .waitUntil(
                        "the sheathe plays on this copy",
                        ctx -> activeOn(ctx, NAME + SwordCharacterExample.SHEATHE) != null)
                .timeoutMs(10_000)
                .waitUntil("and this copy's blueprint says the blade is away", ctx -> {
                    float armed = EsMpClient.graphFloat(ctx, EsMpStage.DRIVER_NAME, SwordCharacterExample.ARMED);
                    return armed >= 0f && armed < 0.5f; // −1 is "no blueprint", not "away"
                }));

        s.server("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
        s.teardownAllClients("give the keyboard and the camera back", b -> b.step(
                        "stop watching textures", ctx -> MeshDrawing.recordTextures(false))
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("hand the driver back to vanilla", sc -> {
            AnimationBlueprintComponent blueprint = serverBlueprint(sc);
            if (blueprint != null && windowListener[0] != null) {
                blueprint.montages().removeListener(windowListener[0]);
            }
            EsMpStage.unmount(sc, MOUNT);
            EsMpStage.creative(sc);
        });
    }

    private static boolean isDriver(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player != null
                && EsMpStage.DRIVER_NAME.equals(player.getGameProfile().getName());
    }

    private static String who(TestContext ctx) {
        return isDriver(ctx) ? "driver" : "watcher";
    }

    /** The studio entity nearest the driver on this client — the NPC the scenario spawned beside it. */
    @Nullable
    private static StudioEntity npcNearDriver(TestContext ctx) {
        var level = ctx.mc().level;
        var driver = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        if (level == null || driver == null) {
            return null;
        }
        StudioEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof StudioEntity studio && studio.distanceToSqr(driver) < best) {
                best = studio.distanceToSqr(driver);
                nearest = studio;
            }
        }
        return nearest;
    }

    /** Where this client has the driver's body — its own, or the proxy it draws. */
    @Nullable
    private static Vec3 driverPosition(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : player.position();
    }

    /** The driver's animation component as this client has it — its own, or the proxy it draws. */
    @Nullable
    private static AnimationBlueprintComponent blueprintOn(TestContext ctx) {
        var player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    @Nullable
    private static List<MontageInstance> instancesOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprintOn(ctx);
        return blueprint == null ? null : blueprint.montages().instances();
    }

    @Nullable
    private static MontageInstance activeOn(TestContext ctx, String montageName) {
        return activeOn(blueprintOn(ctx), montageName);
    }

    @Nullable
    private static MontageInstance activeOn(@Nullable AnimationBlueprintComponent blueprint, String montageName) {
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive() && montageName.equals(instance.montage().name())) {
                return instance;
            }
        }
        return null;
    }

    @Nullable
    private static AnimationBlueprintComponent serverBlueprint(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(EsMpStage.DRIVER), AnimationBlueprintComponent.class);
    }
}
