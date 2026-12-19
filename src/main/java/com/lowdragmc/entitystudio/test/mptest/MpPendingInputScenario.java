package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Pending and last movement input on a mover-driven player, both ends (doc 94 §12, review item 1). A move a key starts
 * reads them as it activates, on the driver's client and on the server.
 *
 * <ol>
 *   <li>D and the move's key pressed in the same frame, standing: the driver's pending input is that frame's D, right
 *       of the view, while its last is still nothing — the frame's keys, before any tick took them. The server, which
 *       has no frames, answers its last for its pending.</li>
 *   <li>D held for a while, then the key: the server's pending input is its last, which is the D it was sent.</li>
 *   <li>As 1 with the walk locked on the driver's client: its pending input is nothing.</li>
 * </ol>
 *
 * <p>What each end reads, not the bug the review found: the input script here is the client's alone, so the server's
 * copy has no script listening and answered its last before the fix too. A server whose script listens is
 * {@code InputProducerGameTest.theServersPendingInputIsItsLast}.
 */
@LDLRegister(
        name = "es_mp_pending_input",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpPendingInputScenario implements MPScenario {

    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_pending_kit");
    private static final String PROBE = "estest:mp_pending_probe";
    private static final String KEYS = "estest:mp_pending_keys";
    private static final String ABILITIES = "estest:mp_pending_abilities";
    private static final GameplayTag PROBE_INPUT = GameplayTag.of("input.estest.mp_pending_probe");
    private static final String PROBE_KEY = "key.keyboard.r";

    /** What the move read as it activated, in this process. */
    private record Read(Vector3f pending, Vector3f last, float view) {}

    @Nullable
    private static volatile Read read;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "input", "movement", "prediction")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures and the kit", sc -> {
            EsMpFixtures.install();
            install();
        });
        s.allClients(
                "and on each client",
                b -> b.step("write", ctx -> {
                    EsMpFixtures.install();
                    install();
                }));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -1, 6, 180f));
        s.serverSettle(20);
        s.server("give the driver a mover steered by its keys, and the kit", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.STRAFE_LOCKED, "control");
            EsMpStage.mount(sc, KIT_MOUNT, KIT, "additive");
        });
        s.serverWaitUntil(
                "the server gave the move to the body",
                sc -> EsMpStage.driverMover(sc) != null
                        && probe(AbilitySystems.of(sc.player(EsMpStage.DRIVER))) != null);
        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b.timeoutMs(25_000)
                .settleMs(500)
                .waitUntil("its move is here, and this copy predicts", ctx -> {
                    MovementComponent mover = EsMpClient.ownMover(ctx);
                    return mover != null
                            && mover.role() == MovementRole.AUTONOMOUS
                            && probe(AbilitySystems.of(EsMpClient.self(ctx))) != null;
                }));

        s.server("1: forget what the server read", sc -> read = null);
        s.client(EsMpStage.DRIVER, "1: D and the move in the same frame, standing", b -> b.step(
                        "forget", ctx -> read = null)
                .step(
                        "press D and R in the next frame",
                        ctx -> EsMpClient.atNextFrame(() -> {
                            EsMpClient.holdRight(ctx);
                            EsMpClient.hold(ctx, PROBE_KEY);
                        }))
                .timeoutMs(5_000)
                .waitUntil("the move read them", ctx -> read != null)
                .step("let go", EsMpClient::release)
                .check("⭐ pending: that frame's D, right of the view", ctx -> rightOfView(ctx, read.pending()))
                .check("and the last: nothing yet, no tick having taken it", ctx -> small(ctx, read.last())));
        s.serverWaitUntil("1: the server ran the move", sc -> read != null);
        s.server("1: ⭐ the server", sc -> sc.check("answers its last for its pending", same(sc)));

        s.serverSettle(20);
        s.server("2: forget what the server read", sc -> read = null);
        s.client(EsMpStage.DRIVER, "2: D held, then the move", b -> b.step("forget", ctx -> read = null)
                .step("hold D", EsMpClient::holdRight)
                .ticks(10)
                .step("and press R", ctx -> EsMpClient.hold(ctx, PROBE_KEY))
                .timeoutMs(5_000)
                .waitUntil("the move read them", ctx -> read != null)
                .step("let go", EsMpClient::release)
                .check("pending: D, right of the view", ctx -> rightOfView(ctx, read.pending()))
                .check("and the last too", ctx -> rightOfView(ctx, read.last())));
        s.serverWaitUntil("2: the server ran the move", sc -> read != null);
        s.server("2: ⭐ the server", sc -> {
            sc.check("has the D it was sent for its last", read.last().length() > 0.5f);
            sc.check("and answers it for its pending", same(sc));
        });

        s.serverSettle(20);
        s.client(EsMpStage.DRIVER, "3: D and the move in the same frame, the walk locked", b -> b.step(
                        "forget", ctx -> read = null)
                .step("lock the walk", ctx -> lockWalk(ctx, true))
                .step(
                        "press D and R in the next frame",
                        ctx -> EsMpClient.atNextFrame(() -> {
                            EsMpClient.holdRight(ctx);
                            EsMpClient.hold(ctx, PROBE_KEY);
                        }))
                .timeoutMs(5_000)
                .waitUntil("the move read them", ctx -> read != null)
                .step("let go, and unlock", ctx -> {
                    EsMpClient.release(ctx);
                    lockWalk(ctx, false);
                })
                .check("⭐ pending: nothing, the walk being locked", ctx -> small(ctx, read.pending())));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
        });
    }

    /** Whether {@code push} is a full push a quarter right of the view the move was started with. */
    private static boolean rightOfView(TestContext ctx, Vector3f push) {
        Read seen = read;
        float yaw = seen.view() * Mth.DEG_TO_RAD;
        // a yaw's forward is (-sin, 0, cos); a quarter right of it, (-cos, 0, -sin)
        float along = push.x * -Mth.cos(yaw) + push.z * -Mth.sin(yaw);
        ctx.log("view " + seen.view() + ", push " + push + ", along the right " + along);
        return along > 0.9f;
    }

    private static boolean small(TestContext ctx, Vector3f push) {
        ctx.log("read " + push);
        return push.length() < 0.05f;
    }

    private static void lockWalk(TestContext ctx, boolean locked) {
        MovementComponent mover = EsMpClient.ownMover(ctx);
        ctx.check("the driver's mover is here", mover != null);
        mover.inputLocks().lock(CharacterIntentBlock.MOVE, locked);
    }

    private static boolean same(ServerContext sc) {
        Read seen = read;
        sc.log("the server: pending " + seen.pending() + ", last " + seen.last());
        return seen.pending().distance(seen.last()) < 1e-4f;
    }

    /** The kit: the move reading both vectors as it starts, its key, and the prefab granting them. */
    static void install() {
        GameplayAbilities.register(PROBE, AbilitySettings.NONE, () -> run -> {
            Entity body = run.getAvatarActorFromActorInfo();
            if (body != null) {
                read = new Read(
                        ActorLibrary.getPendingMovementInputVector(body),
                        ActorLibrary.getLastMovementInputVector(body),
                        body.getYRot());
            }
            run.end(false);
        });
        InputActions.register(
                PROBE, new InputActionDef().valueType(InputValueType.BOOL).inputTags(PROBE_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(PROBE_KEY), new InputMappingDef(PROBE)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(
                        ABILITIES, List.of(new AbilitySetDef.Entry(PROBE, PROBE_INPUT)), List.of(), List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("PendingKit");
            root.addComponent(new AbilitySystemComponent());
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    @Nullable
    private static AbilitySpec probe(@Nullable AbilitySystemComponent system) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(PROBE)) {
                return spec;
            }
        }
        return null;
    }
}
