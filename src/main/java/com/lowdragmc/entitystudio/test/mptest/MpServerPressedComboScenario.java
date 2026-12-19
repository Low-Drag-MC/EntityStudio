package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.combo.ComboRun;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A combo the server presses for a player (doc 94, gap 8): the combo starts where the player is, and goes where that
 * player's client says, so the server's press is taken there as the player's own — the client starts it, predicted, the
 * server follows, and a second press takes it on to its next move on both.
 *
 * <ol>
 *   <li>The server presses the combo's input for the driver: the driver's client starts its first move, under a key of
 *       its own, and the server runs the same move.</li>
 *   <li>The server presses it again during that move: the move after it follows on the driver's client and on the
 *       server, and the run ends with it.</li>
 *   <li>Pressed and held, then let go while input is blocked: the driver's client lets go of it too (doc 94 §12,
 *       review item 4) — once it held it down for good, and its next tap counted as a long hold.</li>
 *   <li>Pressed and held, the grant taken away, then let go: the driver's client lets go all the same.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_server_pressed_combo",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpServerPressedComboScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_combo_kit");
    private static final String COMBO = "estest:mp_server_combo";
    private static final String ABILITIES = "estest:mp_server_combo_abilities";
    private static final String MOVES_TAG = "estest.mp_server_combo";
    private static final GameplayTag INPUT = GameplayTag.of("input.estest.mp_server_combo");
    private static final String GRAPH_NAME = "MpServerCombo";
    private static final String FIRST = "Strike";
    private static final String SECOND = "Strike2";
    private static final UUID FIRST_ID = UUID.fromString("3f6c2a10-7b1e-4d0a-9c55-1a2b3c4d5e01");
    private static final UUID SECOND_ID = UUID.fromString("3f6c2a10-7b1e-4d0a-9c55-1a2b3c4d5e02");
    private static final UUID ENTRY_LINK = UUID.fromString("3f6c2a10-7b1e-4d0a-9c55-1a2b3c4d5e03");
    private static final UUID NEXT_LINK = UUID.fromString("3f6c2a10-7b1e-4d0a-9c55-1a2b3c4d5e04");

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "combo", "prediction")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures and the combo", sc -> {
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
        s.server("dress the driver: the built-in player, then the combo beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, KIT_MOUNT, KIT, "additive");
        });
        s.serverWaitUntil("the server gave the combo to the driver's body", sc -> combo(system(sc)) != null);
        s.client(EsMpStage.DRIVER, "the driver's client has it", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its combo and its body are here",
                        ctx -> combo(AbilitySystems.of(driver(ctx))) != null
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null));

        s.server("the server presses the combo's input for the driver, and lets it go", sc -> {
            system(sc).abilityInputTagPressed(INPUT);
            system(sc).abilityInputTagReleased(INPUT);
        });
        s.client(EsMpStage.DRIVER, "⭐ the driver's client", b -> b.timeoutMs(5_000)
                .waitUntil("starts the first move", ctx -> FIRST.equals(move(AbilitySystems.of(driver(ctx)))))
                .check(
                        "predicted, under a key of its own",
                        ctx ->
                                AbilitySystems.of(driver(ctx))
                                        .activations(combo(AbilitySystems.of(driver(ctx)))
                                                .handle())
                                        .stream()
                                        .anyMatch(run -> run.activationKey().isLocalClientKey())));
        s.serverWaitUntil("⭐ and the server runs the same move", sc -> FIRST.equals(move(system(sc))));

        s.server("the server presses it again during the move", sc -> {
            system(sc).abilityInputTagPressed(INPUT);
            system(sc).abilityInputTagReleased(INPUT);
        });
        s.client(EsMpStage.DRIVER, "⭐ the driver's client", b -> b.step(
                        "from now", ctx -> pressedAt = System.currentTimeMillis())
                .timeoutMs(8_000)
                .waitUntil(
                        "goes on to the next move, or gives up",
                        ctx -> SECOND.equals(move(AbilitySystems.of(driver(ctx))))
                                || System.currentTimeMillis() - pressedAt > GIVE_UP_MS)
                .step(
                        "goes on to the next move",
                        ctx -> ctx.check(
                                "goes on to the next move — " + state(AbilitySystems.of(driver(ctx))),
                                SECOND.equals(move(AbilitySystems.of(driver(ctx)))))));
        s.serverWaitUntil("⭐ and so does the server", sc -> SECOND.equals(move(system(sc))));
        s.client(EsMpStage.DRIVER, "the run ends with it", b -> b.timeoutMs(8_000)
                .waitUntil("here", ctx -> !combo(AbilitySystems.of(driver(ctx))).isActive()));
        s.serverWaitUntil("and on the server", sc -> !combo(system(sc)).isActive());

        s.server("the server presses it, and holds it", sc -> system(sc).abilityInputTagPressed(INPUT));
        s.client(EsMpStage.DRIVER, "the driver's client holds it", b -> b.timeoutMs(5_000)
                .waitUntil("held here, its grant marked held", ctx -> held(AbilitySystems.of(driver(ctx)))));
        s.server("input blocked, the server lets it go", sc -> {
            system(sc).addLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
            system(sc).abilityInputTagReleased(INPUT);
            system(sc).removeLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        });
        s.client(EsMpStage.DRIVER, "⭐ the driver's client", b -> b.timeoutMs(5_000)
                .waitUntil(
                        "lets it go too, though the input was blocked", ctx -> !held(AbilitySystems.of(driver(ctx)))));

        s.server("the server presses it again, and holds it", sc -> system(sc).abilityInputTagPressed(INPUT));
        s.client(EsMpStage.DRIVER, "the driver's client holds it", b -> b.timeoutMs(5_000)
                .waitUntil("held here", ctx -> held(AbilitySystems.of(driver(ctx)))));
        s.server("the grant taken away, the server lets it go", sc -> {
            system(sc).clearAbility(combo(system(sc)).handle());
            system(sc).abilityInputTagReleased(INPUT);
        });
        s.client(EsMpStage.DRIVER, "⭐ the driver's client", b -> b.timeoutMs(5_000)
                .waitUntil("lets it go too, though its grant is gone", ctx -> !AbilitySystems.of(driver(ctx))
                        .isInputTagHeld(INPUT)));

        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * The combo — {@code Strike} from its input, {@code Strike2} after it from the same input — its ability, and the
     * prefab granting it. The same on every process, ids included: a client names the link it took by id, and a
     * graph built afresh in each process with new ids would have the server refuse every press after the first.
     */
    static void install() {
        ComboGraph graph = new ComboGraph();
        String montage = EsMpFixtures.attackMontageRef();
        ComboMove first = graph.addMove(new ComboMove(FIRST_ID).setName(FIRST).setMontage(montage));
        ComboMove second =
                graph.addMove(new ComboMove(SECOND_ID).setName(SECOND).setMontage(montage));
        graph.addLink(new ComboLink(ENTRY_LINK, null, first.id()).setInput(INPUT));
        graph.addLink(new ComboLink(NEXT_LINK, first.id(), second.id()).setInput(INPUT));
        var library = ResourceFolders.library(ComboGraphResource.INSTANCE);
        var path = library.createSubPath(GRAPH_NAME);
        if (library.hasResource(path)) {
            library.removeResource(path);
        }
        if (!library.addResource(path, graph)) {
            throw new IllegalStateException("could not write the combo graph");
        }
        AbilitySettings settings = new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(MOVES_TAG)), null, null, null, null, "", "", null, null)
                .withComboGraph(path.getPathWithType());
        GameplayAbilities.register(COMBO, settings, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {}

            @Override
            public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
                if (SECOND.equals(move) || interrupted) {
                    run.endAbility();
                }
            }
        });
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(ABILITIES, List.of(new AbilitySetDef.Entry(COMBO, INPUT)), List.of(), List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("ComboKit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            return root;
        });
    }

    private static AbilitySystemComponent system(ServerContext sc) {
        return AbilitySystems.of(sc.player(EsMpStage.DRIVER));
    }

    /** Whether the combo's input is held on {@code system}: in its table, and its grant marked held. */
    private static boolean held(@Nullable AbilitySystemComponent system) {
        AbilitySpec spec = combo(system);
        return spec != null && system.isInputTagHeld(INPUT) && spec.isInputPressed();
    }

    private static String move(@Nullable AbilitySystemComponent system) {
        return system == null ? "" : system.getComboMove(null);
    }

    /** When the driver's client began to wait for the second move — a field, because the steps run here. */
    private static long pressedAt;

    private static final long GIVE_UP_MS = 6_000;

    /** What the combo is doing here, for a failure to say. */
    private static String state(@Nullable AbilitySystemComponent system) {
        AbilitySpec spec = combo(system);
        if (spec == null) {
            return "no combo";
        }
        ComboRun going = system.goingCombo(spec);
        return (spec.isActive() ? "active, " : "not active, ") + (going == null ? "no run" : going.debugString());
    }

    @Nullable
    private static AbilitySpec combo(@Nullable AbilitySystemComponent system) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(COMBO)) {
                return spec;
            }
        }
        return null;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static Player driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }
}
