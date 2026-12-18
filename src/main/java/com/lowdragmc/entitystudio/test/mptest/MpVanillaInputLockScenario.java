package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MontageCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputContexts;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.VanillaMoveWindows;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.io.File;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * An Input Lock Window on the built-in player, which no mover of ours drives (doc 94, gap 7), with the driver's real
 * keys: a swing whose window locks the walk and the jump, and ends the swing on a request to move once it has passed.
 *
 * <ol>
 *   <li>W held, the body walks; G with it starts the swing, and once its window opens the body neither walks nor, with
 *       space held as well, jumps.</li>
 *   <li>The window passed, W still held: the walk ends the swing, on the driver's client and on the server, and the
 *       body walks again — but does not jump on the space held through the window.</li>
 * </ol>
 */
@LDLRegister(
        name = "es_mp_vanilla_input_lock",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpVanillaInputLockScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String KIT_MOUNT = "kit";
    private static final ResourceLocation KIT = ResourceLocation.fromNamespaceAndPath("estest", "mp_lock_kit");
    private static final String SWING = "estest:mp_lock_swing";
    private static final String KEYS = "estest:mp_lock_keys";
    private static final String ABILITIES = "estest:mp_lock_abilities";
    private static final GameplayTag SWING_INPUT = GameplayTag.of("input.estest.mp_lock_swing");
    private static final String SWING_KEY = "key.keyboard.g";
    private static final String GLOBAL = "ldlib2/resources/global/";
    private static final String CLIP_FILE = "MpStill.es_animation.nbt";
    private static final String MONTAGE_FILE = "MpLockSwing.es_montage.nbt";
    private static final float SECONDS = 4f;
    /** The window: from 0.2 s for two seconds — long enough to press, settle and watch inside it. */
    private static final float OPENS = 0.2f;

    private static final float LASTS = 2f;

    private static final String MARK = "es.mp.lock.mark";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "movement", "player")
                .scenarioTimeoutMs(150_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the swing", sc -> install());
        s.allClients("and on each client", b -> b.step("write", ctx -> install()));
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -3, 6, 180f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the swing beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, KIT_MOUNT, KIT, "additive");
        });
        s.serverWaitUntil(
                "the server gave the swing to the body",
                sc -> swing(AbilitySystems.of(sc.player(EsMpStage.DRIVER))) != null);

        s.client(EsMpStage.DRIVER, "the driver walks, and swings", b -> b.step(
                        "behind the shoulder: a body nobody draws is not animated", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil(
                        "its swing is here",
                        ctx -> swing(AbilitySystems.of(self(ctx))) != null
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null)
                .step("hold W", EsMpClient::holdForward)
                .ticks(4)
                .step("note where it is", ctx -> ctx.put(MARK, self(ctx).position()))
                .ticks(6)
                .check("set up: it walks", ctx -> flat(ctx.get(MARK), self(ctx).position()) > 0.5)
                .step("press G with it", ctx -> EsMpClient.holdForwardAnd(ctx, SWING_KEY))
                .timeoutMs(5_000)
                .waitUntil("the window opens", MpVanillaInputLockScenario::locked)
                .step("and hold space as well", ctx -> EsMpClient.holdForwardJumpAnd(ctx, SWING_KEY))
                // the walk's speed dies away over a few ticks of ground friction
                .ticks(6)
                .step("note where it is", ctx -> ctx.put(MARK, self(ctx).position()))
                .ticks(8)
                .check("⭐ inside the window it neither walks nor jumps", ctx -> {
                    Vec3 from = ctx.get(MARK);
                    Vec3 now = self(ctx).position();
                    ctx.log(String.format(Locale.ROOT, "went %.3f across, %.3f up", flat(from, now), now.y - from.y));
                    return locked(ctx) && flat(from, now) < 0.05 && Math.abs(now.y - from.y) < 0.01;
                })
                .timeoutMs(5_000)
                .waitUntil("the window closes", ctx -> !locked(ctx))
                .step("note where it is", ctx -> ctx.put(MARK, self(ctx).position()))
                .timeoutMs(2_000)
                .waitUntil(
                        "⭐ the walk ends the swing here",
                        ctx -> !playing(self(ctx))
                                && !swing(AbilitySystems.of(self(ctx))).isActive())
                .ticks(8)
                .check("⭐ and the body walks again, but does not jump on the space held through the window", ctx -> {
                    Vec3 from = ctx.get(MARK);
                    Vec3 now = self(ctx).position();
                    ctx.log(String.format(Locale.ROOT, "went %.3f across, %.3f up", flat(from, now), now.y - from.y));
                    return flat(from, now) > 0.5 && Math.abs(now.y - from.y) < 0.01;
                })
                .step("let go", EsMpClient::release));
        s.timeoutMs(3_000).serverWaitUntil("⭐ and on the server the swing ended too", sc -> {
            Player driver = sc.player(EsMpStage.DRIVER);
            return !playing(driver) && !swing(AbilitySystems.of(driver)).isActive();
        });

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, KIT_MOUNT);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * The swing: a still clip four seconds long, a window locking the walk and the jump over {@link #OPENS} to
     * {@link #LASTS} after, ending the swing on a request to move once passed; its ability, its key, and the prefab
     * granting them. The same on every process.
     */
    static void install() {
        File clipFile = asset(CLIP_FILE);
        Clip still = new Clip("MpStill", SECONDS, false, new Track[0], Clip.NO_NOTIFIES, null);
        if (!AssetFile.write(clipFile, "es_animation", ClipCodec.write(still))) {
            throw new IllegalStateException("could not write the still clip into " + clipFile);
        }
        Montage montage = ESGameTestHelpers.montageOf(
                "MpLockSwing",
                AssetFile.refFor(clipFile),
                SECONDS,
                Montage.defaultSections(),
                ESGameTestHelpers.noBlend(),
                true,
                NotifyEvent.state(
                        1,
                        OPENS,
                        LASTS,
                        0,
                        new InputLockWindowNotify(
                                List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.JUMP), true)));
        File montageFile = asset(MONTAGE_FILE);
        if (!AssetFile.write(montageFile, "es_montage", MontageCodec.write(montage))) {
            throw new IllegalStateException("could not write the swing into " + montageFile);
        }
        String montageRef = AssetFile.refFor(montageFile);
        GameplayAbilities.register(SWING, AbilitySettings.NONE, () -> run -> play(run, montageRef));
        InputActions.register(
                SWING, new InputActionDef().valueType(InputValueType.BOOL).inputTags(SWING_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(SWING)));
        InputContexts.register(KEYS, keys);
        AbilitySets.register(
                ABILITIES,
                new AbilitySetDef(
                        ABILITIES, List.of(new AbilitySetDef.Entry(SWING, SWING_INPUT)), List.of(), List.of()));
        Prefabs.unregister(KIT);
        Prefabs.register(KIT, () -> {
            ESObject root = new ESObject("LockKit");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(ABILITIES));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            return root;
        });
    }

    private static void play(AbilityActivation run, String montageRef) {
        PlayMontageAndWaitTask montage = PlayMontageAndWaitTask.playMontageAndWait(
                run,
                "",
                montageRef,
                1f,
                "",
                true,
                0f,
                false,
                run.system().owner(),
                true,
                0,
                MoveMixMode.OVERRIDE_ALL,
                RootMotionTurn.MOVER_SETTING);
        montage.onCompleted.add(event -> run.end(false));
        montage.onInterrupted.add(event -> run.end(true));
        montage.onCancelled.add(event -> run.end(true));
        run.beginTask(montage);
    }

    private static File asset(String name) {
        return new File(LDLib2.getAssetsDir(), GLOBAL + name);
    }

    /** Whether the walk is locked on this client's own body. */
    private static boolean locked(TestContext ctx) {
        VanillaMoveWindows windows = VanillaMoveWindows.existing(self(ctx));
        return windows != null && windows.inputLocks().isLocked(CharacterIntentBlock.MOVE);
    }

    private static boolean playing(@Nullable Entity body) {
        AnimationBlueprintComponent blueprint =
                body == null ? null : ESEntityRuntime.find(body, AnimationBlueprintComponent.class);
        return blueprint != null && blueprint.montages().instances().stream().anyMatch(MontageInstance::isActive);
    }

    @Nullable
    private static AbilitySpec swing(@Nullable AbilitySystemComponent system) {
        if (system == null) {
            return null;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(SWING)) {
                return spec;
            }
        }
        return null;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    private static Player self(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    private static double flat(Vec3 from, Vec3 to) {
        return Math.hypot(to.x - from.x, to.z - from.z);
    }
}
