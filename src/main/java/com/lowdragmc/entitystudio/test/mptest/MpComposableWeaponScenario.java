package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.animation.Montages;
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
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimBlueprints;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A weapon worn beside the built-in player, over the network (doc 76): the driver wears {@code es:player} and, on a
 * mount of its own, a weapon prefab carrying an overlay, an ability grant and an input context; the watcher looks on.
 *
 * <ol>
 *   <li>Both clients link the weapon's overlay into the driver's body, gathered from the mount on each side.</li>
 *   <li>The weapon's ability set brings an attribute (its ammunition) to the body on every side, at the server's
 *       value.</li>
 *   <li>The driver's key starts the granted ability, which plays its montage on the body's upper-body slot, on the
 *       driver and on the watcher.</li>
 *   <li>The server alone points the worn overlay elsewhere and back, and switches it off and on — it is ticked
 *       Replicates: both clients follow.</li>
 *   <li>The server alone gives the body an attribute set from code and takes it back: both clients follow.</li>
 *   <li>The server alone moves, turns and hides an object on the weapon, swaps the item it shows and switches that
 *       off — both ticked Replicates: both clients follow.</li>
 *   <li>Taken off, the overlay and the ammunition go on both clients and the ability from the driver's ability
 *       system.</li>
 * </ol>
 *
 * <p>Needs no library: the built-in player is in the jar, and everything else is registered from Java on every process
 * ({@link #install}), which is also the Java route for all of it.
 */
@LDLRegister(
        name = "es_mp_composable_weapon",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpComposableWeaponScenario implements MPScenario {

    private static final String BODY = ESMount.BODY;
    private static final String HAND = "mainhand";
    private static final ResourceLocation WEAPON = ResourceLocation.fromNamespaceAndPath("estest", "mp_weapon");
    private static final String STANCE = "estest:mp_weapon_stance";
    private static final String THRUST = "estest:mp_weapon_thrust";
    private static final String KEYS = "estest:mp_weapon_keys";
    private static final String KIT = "estest:mp_weapon_kit";
    private static final String AMMO_SET = "estest:mp_weapon_ammo_set";
    private static final String AMMO = "estest:mp_weapon_ammo";
    private static final String BONUS_SET = "estest:mp_weapon_bonus_set";
    private static final String BONUS = "estest:mp_weapon_bonus";
    private static final GameplayTag THRUST_INPUT = GameplayTag.of("input.estest.mp_weapon_thrust");
    private static final String THRUST_KEY = "key.keyboard.r";

    /** The watcher's: whether the thrust started on the driver's body as it sees it. */
    private static volatile boolean watcherSawThrust;

    /** The server's: the attribute set it gave from code, to take back by. */
    private static AbilitySystemComponent.AttributeGrant bonusGrant = AbilitySystemComponent.AttributeGrant.NONE;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "animation", "ability", "replication")
                .scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("register the weapon on the server", sc -> install());
        s.allClients("and on each client", b -> b.step("register", ctx -> install()));
        // behind the driver and looking at it: a body nobody draws is not animated, so its overlays are not gathered
        s.server("stand the watcher behind the driver, facing it", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the weapon beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            // as a skin, as DefaultPlayerBody wears it: the driver's activation reaches its ability system all the same
            EsMpStage.mount(sc, BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, HAND, WEAPON, "additive");
        });
        s.serverWaitUntil("⭐ the server gave the weapon's ability to the body's ability system", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && thrust(system) != null;
        });
        s.server("spend some of the ammunition its set brought", sc -> AbilitySystems.of(sc.player(EsMpStage.DRIVER))
                .attributes()
                .setBase(AMMO, 2f));
        s.client(EsMpStage.DRIVER, "the driver's copy has it", b -> b.timeoutMs(25_000)
                .waitUntil("⭐ the server's value, not the base", ctx -> ammo(self(ctx)) == 2f));
        s.client(EsMpStage.WATCHER, "and so does the watcher's", b -> b.timeoutMs(25_000)
                .waitUntil("⭐ the server's value here too", ctx -> ammo(driverSeenBy(ctx)) == 2f));

        s.client(EsMpStage.WATCHER, "the watcher sees the weapon's stance on the driver", b -> b.timeoutMs(25_000)
                .waitUntil("⭐ linked into the driver's body here", ctx -> linksStance(driverSeenBy(ctx)))
                // listened for from here: the thrust is over in a second, before the watcher's next turn comes
                .step("listen for the driver's montages", ctx -> {
                    watcherSawThrust = false;
                    body(driverSeenBy(ctx)).montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageStarted(MontageInstance instance) {
                            watcherSawThrust |= THRUST.equals(instance.assetRef());
                        }
                    });
                }));

        s.client(EsMpStage.DRIVER, "the driver's key plays the weapon's thrust", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("⭐ linked into its own body", ctx -> linksStance(self(ctx)))
                .timeoutMs(25_000)
                .waitUntil(
                        "its own ability system was told of the ability",
                        ctx -> self(ctx) != null
                                && AbilitySystems.of(self(ctx)) != null
                                && thrust(AbilitySystems.of(self(ctx))) != null)
                .settleMs(80)
                .step("press R", ctx -> EsMpClient.hold(ctx, THRUST_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("⭐ the thrust plays on its body", ctx -> plays(self(ctx))));

        s.client(EsMpStage.WATCHER, "the watcher saw the thrust", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ played on the driver's body here", ctx -> watcherSawThrust));

        s.server("the server points the worn overlay at nothing", sc -> overlay(sc.player(EsMpStage.DRIVER))
                .setBlueprintRef(""));
        bothSee(s, "the stance go", MpComposableWeaponScenario::unlinksStance);
        s.server("and back at the stance", sc -> overlay(sc.player(EsMpStage.DRIVER))
                .setBlueprintRef(STANCE));
        bothSee(s, "the stance come back", MpComposableWeaponScenario::linksStance);
        s.server("the server switches the overlay off", sc -> overlay(sc.player(EsMpStage.DRIVER))
                .setEnabled(false));
        bothSee(s, "the stance go", MpComposableWeaponScenario::unlinksStance);
        s.server("and on again", sc -> overlay(sc.player(EsMpStage.DRIVER)).setEnabled(true));
        bothSee(s, "the stance come back", MpComposableWeaponScenario::linksStance);

        s.server("the server alone gives the body an attribute set, from code", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            bonusGrant = system.grantAttributeSet(AttributeSets.get(BONUS_SET));
            system.attributes().setBase(BONUS, 3f);
        });
        bothSee(s, "it at the server's value", entity -> bonus(entity) == 3f);
        s.server("and takes it back", sc -> AbilitySystems.of(sc.player(EsMpStage.DRIVER))
                .removeAttributeSet(bonusGrant));
        bothSee(s, "it go", entity -> lacks(entity, BONUS));

        s.server("the server alone moves, turns and hides the weapon's tassel", sc -> {
            ESObject tassel = tassel(sc.player(EsMpStage.DRIVER));
            tassel.transform().localPosition(0f, 0.5f, 0.25f);
            tassel.transform().setLocalRotationDegrees(new Vector3f(0f, 45f, 0f));
            tassel.setVisible(false);
        });
        bothSee(s, "the tassel moved, turned and hidden", entity -> {
            ESObject tassel = tassel(entity);
            return tassel != null
                    && tassel.transform().localPosition().distance(0f, 0.5f, 0.25f) < 1f / 1024f
                    && Math.abs(ESTransform.degrees(tassel.transform().localRotation()).y - 45f) < 0.5f
                    && !tassel.isVisible();
        });
        s.server("and swaps the item it shows, then switches that off", sc -> {
            ItemRendererComponent charm = charm(sc.player(EsMpStage.DRIVER));
            charm.setStack(new ItemStack(Items.GOLD_NUGGET));
            charm.setEnabled(false);
        });
        bothSee(s, "the gold nugget, switched off", entity -> {
            ItemRendererComponent charm = charm(entity);
            return charm != null && charm.stack().is(Items.GOLD_NUGGET) && !charm.isEnabled();
        });

        s.server("take the weapon off", sc -> EsMpStage.unmount(sc, HAND));
        s.serverWaitUntil("⭐ its ability went with it", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player(EsMpStage.DRIVER));
            return system != null && thrust(system) == null;
        });
        s.client(EsMpStage.WATCHER, "the watcher sees the stance go", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ unlinked here", ctx -> unlinksStance(driverSeenBy(ctx)))
                .timeoutMs(10_000)
                .waitUntil("⭐ and the ammunition", ctx -> lacks(driverSeenBy(ctx), AMMO)));
        s.client(EsMpStage.DRIVER, "and so does the driver", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ unlinked from its own body", ctx -> unlinksStance(self(ctx)))
                .timeoutMs(10_000)
                .waitUntil(
                        "⭐ and its ability system lost the ability",
                        ctx -> AbilitySystems.of(self(ctx)) != null && thrust(AbilitySystems.of(self(ctx))) == null)
                .timeoutMs(10_000)
                .waitUntil("⭐ and the ammunition", ctx -> lacks(self(ctx), AMMO)));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, HAND);
            EsMpStage.unmount(sc, BODY);
        });
    }

    /**
     * Everything the weapon is, registered from Java: the stance (a blueprint implementing one of the built-in player's
     * layers, standing, with its sneaking idle), the thrust's montage and ability, the key, and the prefab. The same on
     * every process, and again harmlessly: each registry keeps the first.
     */
    static void install() {
        AnimBlueprints.register(STANCE, new AnimBlueprintSource() {
            @Override
            public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
                AnimGraphBuilder builder = new AnimGraphBuilder();
                builder.mainRoot(new OutputPoseNode(null, builder.nextStateSlot()));
                builder.layer(new IRLayer(PlayerAnimLayers.IDLE, List.of()));
                builder.root(
                        PlayerAnimLayers.IDLE,
                        new OutputPoseNode(
                                new SequencePlayerNode(
                                        builder.clipSlot(PlayerModelAssets.clipRef("sneak_idle")),
                                        ValuePin.constant(1f),
                                        LoopMode.LOOP,
                                        0f,
                                        builder.nextStateSlot()),
                                builder.nextStateSlot()));
                return builder.build();
            }

            @Override
            public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
                return null;
            }
        });
        String clip = PlayerModelAssets.clipRef("trident_throw_right");
        Montages.register(
                THRUST,
                new Montage(
                        THRUST,
                        Montage.DEFAULT_GROUP,
                        List.of(new MontageSlotTrack(
                                PlayerAnimLayers.SLOT_UPPER_BODY, List.of(new MontageSegment(clip, 0f, 1f)))),
                        List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                        new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                        new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                        -1f,
                        true,
                        "",
                        0,
                        new NotifyEvent[0]));
        GameplayAbilities.register(THRUST, AbilitySettings.NONE, () -> new GameplayAbility() {
            @Override
            public void onActivate(AbilityActivation run) {
                run.system().playMontage(run, THRUST, 1f, "", 0f);
                run.end(false);
            }
        });
        InputActions.register(
                THRUST, new InputActionDef().valueType(InputValueType.BOOL).inputTags(THRUST_INPUT));
        InputContextDef keys = new InputContextDef();
        keys.bind(new InputBinding(KeySpec.raw(THRUST_KEY), new InputMappingDef(THRUST)));
        InputContexts.register(KEYS, keys);
        AttributeSets.register(AttributeSetDef.of(AMMO_SET, AttributeDef.atLeast(AMMO, 6f, 0f)));
        AttributeSets.register(AttributeSetDef.of(BONUS_SET, AttributeDef.atLeast(BONUS, 1f, 0f)));
        AbilitySets.register(
                KIT,
                new AbilitySetDef(
                        KIT, List.of(new AbilitySetDef.Entry(THRUST, THRUST_INPUT)), List.of(), List.of(AMMO_SET)));
        Prefabs.unregister(WEAPON);
        Prefabs.register(WEAPON, () -> {
            ESObject root = new ESObject("Weapon");
            // ticked: the server alone points it elsewhere and switches it off below
            AnimLayerOverlayComponent overlay = root.addComponent(new AnimLayerOverlayComponent());
            overlay.setBlueprintRef(STANCE);
            overlay.setReplicated(true);
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(KIT));
            InputContextComponent controls = new InputContextComponent();
            controls.setContextRef(KEYS);
            root.addComponent(controls);
            // what the server alone moves and swaps, both ticked Replicates
            ESObject tassel = new ESObject("Tassel");
            tassel.setReplicated(true);
            ItemRendererComponent charm = new ItemRendererComponent();
            charm.setStack(new ItemStack(Items.IRON_NUGGET));
            charm.setReplicated(true);
            tassel.addComponent(charm);
            root.addChild(tassel);
            return root;
        });
    }

    @Nullable
    private static ESObject tassel(@Nullable Entity entity) {
        PrefabInstance tree = entity == null ? null : ESEntityRuntime.instance(entity, HAND);
        return tree == null || tree.root().childObjects().isEmpty()
                ? null
                : tree.root().childObjects().getFirst();
    }

    @Nullable
    private static ItemRendererComponent charm(@Nullable Entity entity) {
        ESObject tassel = tassel(entity);
        return tassel == null ? null : tassel.getComponent(ItemRendererComponent.class);
    }

    @Nullable
    private static AbilitySpec thrust(AbilitySystemComponent system) {
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(THRUST)) {
                return spec;
            }
        }
        return null;
    }

    /** The weapon's ammunition on {@code entity} as this side has it; NaN while it has none. */
    private static float ammo(@Nullable Entity entity) {
        return base(entity, AMMO);
    }

    private static float bonus(@Nullable Entity entity) {
        return base(entity, BONUS);
    }

    private static float base(@Nullable Entity entity, String attribute) {
        AbilitySystemComponent system = entity == null ? null : AbilitySystems.of(entity);
        return system != null && system.attributes().has(attribute)
                ? system.attributes().base(attribute)
                : Float.NaN;
    }

    /** The body is here, and has not got {@code attribute}. */
    private static boolean lacks(@Nullable Entity entity, String attribute) {
        AbilitySystemComponent system = entity == null ? null : AbilitySystems.of(entity);
        return system != null && !system.attributes().has(attribute);
    }

    private static AnimLayerOverlayComponent overlay(Entity driver) {
        return ESEntityRuntime.instance(driver, HAND).root().getComponent(AnimLayerOverlayComponent.class);
    }

    /** The driver, then the watcher, wait until each sees {@code what} on the driver. */
    private static void bothSee(MPScenarioBuilder s, String what, Predicate<Entity> seen) {
        s.client(EsMpStage.DRIVER, "the driver sees " + what, b -> b.timeoutMs(10_000)
                .waitUntil("⭐ on its own body", ctx -> seen.test(self(ctx))));
        s.client(EsMpStage.WATCHER, "the watcher sees " + what, b -> b.timeoutMs(10_000)
                .waitUntil("⭐ on the driver's body here", ctx -> seen.test(driverSeenBy(ctx))));
    }

    @Nullable
    private static AnimationBlueprintComponent body(@Nullable Entity entity) {
        PrefabInstance tree = entity == null ? null : ESEntityRuntime.instance(entity, BODY);
        return tree == null ? null : tree.root().getComponent(AnimationBlueprintComponent.class);
    }

    /** Listed and linked: the list alone says it was gathered, not that its layer runs. */
    private static boolean linksStance(@Nullable Entity entity) {
        AnimationBlueprintComponent body = body(entity);
        return body != null
                && body.linkedLayerRefs().contains(STANCE)
                && body.instance() != null
                && body.instance().linkedImplementation(PlayerAnimLayers.IDLE) != null;
    }

    private static boolean unlinksStance(@Nullable Entity entity) {
        AnimationBlueprintComponent body = body(entity);
        return body != null
                && !body.linkedLayerRefs().contains(STANCE)
                && body.instance() != null
                && body.instance().linkedImplementation(PlayerAnimLayers.IDLE) == null;
    }

    private static boolean plays(@Nullable Entity entity) {
        AnimationBlueprintComponent body = body(entity);
        if (body == null) {
            return false;
        }
        for (MontageInstance instance : body.montages().instances()) {
            if (instance.isValid() && THRUST.equals(instance.assetRef())) {
                return true;
            }
        }
        return false;
    }

    /** Through {@link EsMpClient}: this class is loaded on the dedicated server too. */
    @Nullable
    private static Entity self(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    @Nullable
    private static Entity driverSeenBy(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }
}
