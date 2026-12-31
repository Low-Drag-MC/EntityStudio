package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.asSource;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.noBlend;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.StateNotify;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.example.ComposableWeaponExample;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBlueprintAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySets;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.AttributeGrant;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.asset.AnimLayerInterfaceCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Prefabs worn beside the body changing it without replacing it (doc 76): an overlay's layers, an ability grant, the
 * built-in player's layers, slots and ability system, and what one mount finds on another.
 *
 * <p>The layer fixture is two joints: {@code root} carries the body's walk (x = 5), {@code spine} what its {@code Upper}
 * layer does — nothing of its own, 2 from the low overlay, 9 from the high one. Reading {@code spine.x} reads who runs
 * the layer; reading {@code root.x} that the walk under it went on.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComposableExtensionGameTest {

    private static final float EPS = 1e-3f;
    private static final int ROOT = 0;
    private static final int SPINE = 1;

    private static final String MAIN_BP = "estest:cx_main";
    private static final String LOW_BP = "estest:cx_low";
    private static final String HIGH_BP = "estest:cx_high";
    private static final String TRAIL_BP = "estest:cx_trail";
    private static final ResourceLocation MAIN_UPDATE = id("cx_main_update");

    private static final ResourceLocation BODY = id("cx_body");
    private static final ResourceLocation LOW = id("cx_low_overlay");
    private static final ResourceLocation HIGH = id("cx_high_overlay");
    private static final ResourceLocation TRAIL = id("cx_trail_overlay");
    private static final ResourceLocation ARMED_WEAPON = id("cx_armed_weapon");
    private static final ResourceLocation MOVER = id("cx_mover");
    private static final ResourceLocation WATCHER = id("cx_watcher");

    private ComposableExtensionGameTest() {}

    // ---- overlays: who runs a layer ----

    /** An overlay is on while its mount is; of two implementing the same layer, the later mount's runs it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void overlaysFollowTheirMountsAndTheLaterMountRunsTheLayer(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            assertEq(helper, "the walk", 5f, poseX(host, abp, ROOT), EPS);
            assertEq(helper, "nothing linked: the layer's own body", 0f, poseX(host, abp, SPINE), EPS);

            es.addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            es.addESMount(new ESMount("high", HIGH, ESMountFlags.ADDITIVE));
            assertEq(helper, "⭐ the later mount runs the layer", 9f, poseX(host, abp, SPINE), EPS);
            assertEq(helper, "and the walk under it went on", 5f, poseX(host, abp, ROOT), EPS);

            es.removeESMount("high");
            assertEq(helper, "⭐ taking it off hands the layer back to the earlier", 2f, poseX(host, abp, SPINE), EPS);
            es.removeESMount("low");
            assertEq(helper, "and the last one off, to the layer's own body", 0f, poseX(host, abp, SPINE), EPS);

            es.addESMount(new ESMount("high", HIGH, ESMountFlags.ADDITIVE));
            es.addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            assertEq(helper, "mounted the other way round, the other one runs it", 2f, poseX(host, abp, SPINE), EPS);
        });
        helper.succeed();
    }

    /**
     * A window on a clip an overlay plays is delivered where the body's own are — the body's bones, its side, its
     * services: an effect on a weapon's walk once never spawned in a world, the layer knowing none of them — and ends
     * when the overlay is taken off, as Unreal's unlinked layer is uninitialized; the effect would play on otherwise.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverlaysWindowLandsOnTheBodyAndEndsWithIt(GameTestHelper helper) {
        withLayerFixture(() -> {
            WhereState.CALLS.clear();
            WhereState.lastEnv = null;
            WhereState.lastBones = null;
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            es.addESMount(new ESMount("trail", TRAIL, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            assertEq(helper, "the overlay runs the layer", 4f, poseX(host, abp, SPINE), EPS);
            assertTrue(helper, "its window opened: " + WhereState.CALLS, WhereState.CALLS.contains("BEGIN"));
            assertTrue(
                    helper,
                    "⭐ delivered where the body's are",
                    WhereState.lastEnv == abp.instance().notifyEnvironment());
            assertTrue(
                    helper,
                    "⭐ with the body's bones",
                    WhereState.lastBones != null && WhereState.lastBones != BoneLocator.NONE);

            es.removeESMount("trail");
            assertEq(helper, "taken off", 0f, poseX(host, abp, SPINE), EPS);
            assertEq(
                    helper, "⭐ and its window ended with it", "END", WhereState.CALLS.get(WhereState.CALLS.size() - 1));
            assertEq(helper, "once", 1, (int)
                    WhereState.CALLS.stream().filter("END"::equals).count());
        });
        helper.succeed();
    }

    /** Records where it was delivered, and its phases. */
    public static final class WhereState extends StateNotify<Void> {
        static final List<String> CALLS = new ArrayList<>();
        static NotifyEnvironment lastEnv;
        static BoneLocator lastBones;
        public static final NotifyType<WhereState> TYPE =
                NotifyTypes.register(NotifyType.builder("es_test:cx_where", NotifyKind.STATE, WhereState::new)
                        .build());

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public Void begin(NotifyContext ctx) {
            CALLS.add("BEGIN");
            lastEnv = ctx.env();
            lastBones = ctx.bones();
            return null;
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable Void state) {}

        @Override
        public void end(NotifyContext ctx, @Nullable Void state) {
            CALLS.add("END");
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {}
    }

    /**
     * What code links goes over what prefabs declare, and unlinking hands the layer back. A copy that is told the
     * server's links (a client) ends up running the same overlay, whatever it has worn — the order is sent, not
     * worked out again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatCodeLinksGoesOverOverlaysAndACopyRunsTheSame(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(host).addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            assertEq(helper, "the overlay runs the layer", 2f, poseX(host, abp, SPINE), EPS);

            Pig copy = pig(helper, new BlockPos(5, 2, 2));
            IESEntity.of(copy).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(copy).addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent copied = bodyBlueprint(copy);

            abp.linkAnimClassLayers(HIGH_BP);
            assertEq(helper, "⭐ linked from code, over the prefab's", 9f, poseX(host, abp, SPINE), EPS);
            assertTrue(
                    helper,
                    "the Layer Overlays set on the component are left alone",
                    abp.layerRefs().isEmpty());
            assertEq(helper, "and the order says why", List.of(LOW_BP, HIGH_BP), abp.linkedLayerRefs());
            tellNet(abp, copied);
            assertEq(helper, "⭐ a copy told the links runs the same overlay", 9f, poseX(copy, copied, SPINE), EPS);

            abp.unlinkAnimClassLayers(HIGH_BP);
            assertEq(helper, "⭐ unlinked: back to the prefab's", 2f, poseX(host, abp, SPINE), EPS);
            tellNet(abp, copied);
            assertEq(helper, "and the copy follows", 2f, poseX(copy, copied, SPINE), EPS);
        });
        helper.succeed();
    }

    /**
     * An overlay previewed on its main blueprint, as the blueprint editor runs one: what the document supplies is
     * linked over every worn overlay, rebuilt when it changes, kept while an edit does not build, and gone when taken
     * off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLiveOverlayGoesOverTheWornOnesAndFollowsItsDocument(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(host).addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            assertEq(helper, "the worn overlay runs the layer", 2f, poseX(host, abp, SPINE), EPS);

            AtomicReference<CompoundTag> document =
                    new AtomicReference<>(AnimGraphIRCodec.write(overlayIr("high", false)));
            abp.setLiveOverlay(document::get, () -> null);
            assertEq(helper, "⭐ the document goes over it", 9f, poseX(host, abp, SPINE), EPS);
            AnimGraphInstance built = abp.linkedInstances().get(AnimationBlueprintComponent.LIVE_OVERLAY);
            assertTrue(helper, "under its own name", built != null);
            assertEq(
                    helper,
                    "listed last",
                    List.of(LOW_BP, AnimationBlueprintComponent.LIVE_OVERLAY),
                    abp.linkedLayerRefs());

            document.set(AnimGraphIRCodec.write(overlayIr(null, false)));
            settleLiveOverlay(host);
            assertEq(helper, "⭐ an edit is followed", 0f, poseX(host, abp, SPINE), EPS);
            AnimGraphInstance edited = abp.linkedInstances().get(AnimationBlueprintComponent.LIVE_OVERLAY);
            assertTrue(helper, "by a new instance", edited != null && edited != built);

            document.set(AnimGraphIRCodec.write(brokenOverlayIr()));
            settleLiveOverlay(host);
            document.set(null);
            settleLiveOverlay(host);
            assertTrue(
                    helper,
                    "⭐ an edit that does not build, or a graph half way through one, keeps the last good one",
                    abp.linkedInstances().get(AnimationBlueprintComponent.LIVE_OVERLAY) == edited);

            abp.setLiveOverlay(null, null);
            assertEq(helper, "⭐ taken off: the worn one again", 2f, poseX(host, abp, SPINE), EPS);
            assertTrue(
                    helper,
                    "and gone",
                    !abp.linkedInstances().containsKey(AnimationBlueprintComponent.LIVE_OVERLAY)
                            && abp.linkedLayerRefs().equals(List.of(LOW_BP)));
        });
        helper.succeed();
    }

    /** Past the cadence a live overlay's document is looked at on. */
    private static void settleLiveOverlay(LivingEntity host) {
        for (int i = 0; i < 25; i++) {
            frameThenTick(host);
        }
    }

    /**
     * A weapon with a blueprint of its own (a bowstring) does not take the body's overlays — they are the body's — and
     * an overlay switched off goes, with no mount coming or going to notice it by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void overlaysGoToTheBodysBlueprintAndGoWhenSwitchedOff(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", ARMED_WEAPON, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent body = bodyBlueprint(host);
            PrefabInstance weaponTree = ESEntityRuntime.instance(host, "weapon");
            AnimationBlueprintComponent weapon = weaponTree.root().getComponent(AnimationBlueprintComponent.class);
            assertEq(helper, "the body takes the weapon's overlay", 9f, poseX(host, body, SPINE), EPS);
            assertEq(
                    helper,
                    "⭐ the weapon's own blueprint does not",
                    0f,
                    weapon.animationPose().tx(SPINE),
                    EPS);
            assertTrue(
                    helper,
                    "⭐ a montage played from the weapon's tree plays on the weapon's own blueprint",
                    MontagePlays.blueprintOf(weaponTree.root()) == weapon);

            AnimLayerOverlayComponent overlay = weaponTree.root().getComponent(AnimLayerOverlayComponent.class);
            overlay.setEnabled(false);
            assertEq(helper, "⭐ switched off: gone, no mount having changed", 0f, poseX(host, body, SPINE), EPS);
            overlay.setEnabled(true);
            assertEq(helper, "and back", 9f, poseX(host, body, SPINE), EPS);

            es.updateESMount(new ESMount("weapon", ARMED_WEAPON, ESMountFlags.CONTROL));
            ESLevelRuntime.tick(host);
            assertTrue(
                    helper,
                    "the same tree, worn as the controls",
                    ESEntityRuntime.instance(host, "weapon") == weaponTree);
            assertTrue(
                    helper,
                    "⭐ its blueprint now the entity's: the overlay goes to it",
                    weapon.linkedLayerRefs().contains(overlay.blueprintRef()));
            assertEq(helper, "⭐ and leaves the body's", 0f, poseX(host, body, SPINE), EPS);
        });
        helper.succeed();
    }

    /** A clip only a worn overlay plays is saved again: the overlay plays the new one, the body's own graph runs on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipOfAWornOverlaySavedAgainIsPlayed(GameTestHelper helper) {
        Clip[] high = {constX("high", "spine", 9f)};
        withLayerFixture(high, () -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(host).addESMount(new ESMount("weapon", HIGH, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent body = bodyBlueprint(host);
            assertEq(helper, "the overlay plays", 9f, poseX(host, body, SPINE), EPS);
            AnimGraphInstance running = body.instance();

            high[0] = constX("high", "spine", 4f);
            // a binding everybody shares is looked at twice a second at most, by the clock
            long until = System.nanoTime() + 5_000_000_000L;
            while (poseX(host, body, SPINE) == 9f && System.nanoTime() < until) {
                Thread.onSpinWait();
            }
            assertEq(helper, "⭐ saved again, the new one", 4f, poseX(host, body, SPINE), EPS);
            assertTrue(helper, "⭐ and the body's own graph was not started over", body.instance() == running);
        });
        helper.succeed();
    }

    /**
     * A worn overlay pointed elsewhere or switched off by the server says so, and a copy sent its state follows: the
     * other blueprint linked, then nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWornOverlayChangedByTheServerIsSentToItsCopies(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig worn = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(worn).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(worn).addESMount(new ESMount("weapon", LOW, ESMountFlags.ADDITIVE));
            Pig seen = pig(helper, new BlockPos(5, 2, 2));
            IESEntity.of(seen).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(seen).addESMount(new ESMount("weapon", LOW, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(worn);
            AnimationBlueprintComponent copyBody = bodyBlueprint(seen);
            assertEq(helper, "the copy runs the worn overlay", 2f, poseX(seen, copyBody, SPINE), EPS);
            AnimLayerOverlayComponent authority =
                    ESEntityRuntime.instance(worn, "weapon").root().getComponent(AnimLayerOverlayComponent.class);
            AnimLayerOverlayComponent copy =
                    ESEntityRuntime.instance(seen, "weapon").root().getComponent(AnimLayerOverlayComponent.class);
            // Replicates ticked, as its prefab would have it for a server changing it alone; both sides alike
            authority.setReplicated(true);
            copy.setReplicated(true);

            authority.clearStateDirty();
            authority.setBlueprintRef(HIGH_BP);
            assertTrue(helper, "⭐ pointed elsewhere: it says so", authority.isStateDirty());
            tellNet(authority, copy);
            assertEq(helper, "⭐ the copy links the other", 9f, poseX(seen, copyBody, SPINE), EPS);

            authority.clearStateDirty();
            authority.setEnabled(false);
            assertTrue(helper, "⭐ switched off: it says so", authority.isStateDirty());
            tellNet(authority, copy);
            assertTrue(helper, "⭐ the copy switched off too", !copy.isEnabled());
            assertEq(helper, "and links nothing", List.of(), copyBody.linkedLayerRefs());
            assertEq(helper, "⭐ its pose the body's own again", 0f, poseX(seen, copyBody, SPINE), EPS);
        });
        helper.succeed();
    }

    /**
     * A weapon swapped for another built the same way, on the same mount, brings its own overlay: its components were
     * switched on before its tree joined the body, and the trees' shape is what it was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWeaponSwappedForOneBuiltTheSameWayBringsItsOverlay(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", LOW, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            assertEq(helper, "the first weapon's overlay", 2f, poseX(host, abp, SPINE), EPS);
            // what tells a swap from a rebuild, and what a layer's warnings name
            assertEq(
                    helper,
                    "the body is keyed by its blueprint",
                    MAIN_BP,
                    abp.instance().linkKey());
            assertEq(
                    helper,
                    "the overlay by its",
                    LOW_BP,
                    abp.linkedInstances().get(LOW_BP).linkKey());

            es.addESMount(new ESMount("weapon", HIGH, ESMountFlags.ADDITIVE));
            assertEq(helper, "⭐ the second one's", 9f, poseX(host, abp, SPINE), EPS);
            assertEq(helper, "and only it", List.of(HIGH_BP), abp.linkedLayerRefs());
        });
        helper.succeed();
    }

    /** An overlay naming the body's own blueprint is left out: it would run every layer and update a second time. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodysOwnBlueprintIsNotLinkedOverItself(GameTestHelper helper) {
        ResourceLocation self = id("cx_self_overlay");
        Prefabs.register(self, () -> overlayPrefab("Self", MAIN_BP));
        try {
            withLayerFixture(() -> {
                Pig host = pig(helper, new BlockPos(2, 2, 2));
                IESEntity es = IESEntity.of(host);
                es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
                es.addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
                es.addESMount(new ESMount("self", self, ESMountFlags.ADDITIVE));
                AnimationBlueprintComponent abp = bodyBlueprint(host);
                assertEq(helper, "the other overlay still runs the layer", 2f, poseX(host, abp, SPINE), EPS);
                assertEq(helper, "⭐ the body's own blueprint is left out", List.of(LOW_BP), abp.linkedLayerRefs());
                assertTrue(
                        helper,
                        "and no second instance of it was built",
                        !abp.linkedInstances().containsKey(MAIN_BP));
            });
        } finally {
            Prefabs.unregister(self);
        }
        helper.succeed();
    }

    /**
     * Which blueprint is the body's does not hang on the order the trees were built in: a weapon with a blueprint of
     * its own worn before the body, or the body worn again after it, and the body's still takes the overlays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodysBlueprintIsTheBodysWhateverWasWornFirst(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount("weapon", ARMED_WEAPON, ESMountFlags.ADDITIVE));
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            AnimationBlueprintComponent body = bodyBlueprint(host);
            assertTrue(
                    helper,
                    "⭐ worn after the weapon, the body's blueprint is the entity's",
                    ESEntityRuntime.of(host).find(AnimationBlueprintComponent.class) == body);
            assertEq(helper, "⭐ and takes the weapon's overlay", 9f, poseX(host, body, SPINE), EPS);

            es.removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            body = bodyBlueprint(host);
            assertTrue(
                    helper,
                    "⭐ worn again, last of the mounts: still the body's",
                    ESEntityRuntime.of(host).find(AnimationBlueprintComponent.class) == body);
            assertEq(helper, "⭐ and the overlay is on it", 9f, poseX(host, body, SPINE), EPS);
        });
        helper.succeed();
    }

    /**
     * What one mount finds on another: a montage played from a prefab with no blueprint plays on the body's, and the
     * body's Get Owning Movement is the mover driving the entity from another mount — not one only watching.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherMountsMontageAndMoverAreTheBodys(GameTestHelper helper) {
        withLayerFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            es.addESMount(new ESMount("low", LOW, ESMountFlags.ADDITIVE));
            AnimationBlueprintComponent abp = bodyBlueprint(host);
            PrefabInstance lowTree = ESEntityRuntime.instance(host, "low");
            assertTrue(
                    helper,
                    "⭐ a montage played from a prefab with no blueprint plays on the body's",
                    MontagePlays.blueprintOf(lowTree.root()) == abp);

            poseX(host, abp, ROOT);
            assertTrue(helper, "no mover anywhere: none", abp.instance().movementSource() == null);
            es.addESMount(new ESMount("watcher", WATCHER, ESMountFlags.ADDITIVE));
            poseX(host, abp, ROOT);
            assertTrue(
                    helper,
                    "⭐ a mover on a mount that does not drive is not the body's",
                    abp.instance().movementSource() == null);
            es.addESMount(new ESMount("mover", MOVER, ESMountFlags.CONTROL));
            poseX(host, abp, ROOT);
            assertTrue(
                    helper,
                    "⭐ the one driving the entity is",
                    abp.instance().movementSource() == ESEntityRuntime.drivingMover(host)
                            && abp.instance().movementSource() != null);
            es.removeESMount("mover");
            poseX(host, abp, ROOT);
            assertTrue(helper, "and goes with its mount", abp.instance().movementSource() == null);
        });
        helper.succeed();
    }

    // ---- reading the main blueprint ----

    /**
     * An overlay's Event Graph reads what the main blueprint worked out this update, of every kind of variable, and the
     * pin takes the type the main blueprint declares; a name it does not declare reads as not found.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverlayReadsTheMainBlueprintsVariables(GameTestHelper helper) {
        withLayerFixture(() -> {
            Skeleton skeleton = skeleton();
            AnimGraphInstance main = instance(mainIr(), skeleton);
            main.setEventGraph((inst, dt) -> {
                inst.setParamRaw(inst.paramIndex("MoveSpeed"), 6.25f);
                int facing = inst.paramIndex("Facing");
                inst.setParamRaw(facing, 1f);
                inst.setParamRaw(facing + 1, 2f);
                inst.setParamRaw(facing + 2, 3f);
                inst.setParamRaw(inst.paramIndex("IsArmed"), 1f);
                inst.setRef(inst.refIndex("Weapon"), "katana");
            });

            EsEventGraph graph = new EsEventGraph(true);
            graph.setVariableTypes(name -> switch (name) {
                case "OutSpeed" -> VarType.FLOAT;
                case "OutFacing" -> VarType.VECTOR;
                case "OutArmed", "OutFound", "OutMissingFound" -> VarType.BOOL;
                case "OutWeapon" -> STRING_REF;
                default -> null;
            });
            var model = graph.graphModel;
            NodeModel entry = GraphAuthoring.require(model, EsEventNodes.Entry.class);
            NodeModel speed = readMain(model, "MoveSpeed", 0f);
            NodeModel facing = readMain(model, "Facing", 120f);
            NodeModel armed = readMain(model, "IsArmed", 240f);
            NodeModel weapon = readMain(model, "Weapon", 360f);
            NodeModel missing = readMain(model, "NotThere", 480f);
            assertEq(
                    helper,
                    "⭐ the pin takes the main blueprint's type",
                    TypeHandles.BOOL,
                    ESGameTestHelpers.port(armed, "out", false).getDataTypeHandle());

            NodeModel last = entry;
            String lastPort = "next";
            Object[][] writes = {
                {"OutSpeed", speed, "out"},
                {"OutFacing", facing, "out"},
                {"OutArmed", armed, "out"},
                {"OutWeapon", weapon, "out"},
                {"OutFound", speed, "found"},
                {"OutMissingFound", missing, "found"}
            };
            for (int i = 0; i < writes.length; i++) {
                NodeModel set =
                        GraphAuthoring.addNode(model, EsEventNodes.SetVariable.class, new Vector2f(400 + i * 200, 0));
                GraphAuthoring.setOption(set, "var", writes[i][0]);
                GraphAuthoring.wire(model, last, lastPort, set, "trigger");
                GraphAuthoring.wire(model, (NodeModel) writes[i][1], (String) writes[i][2], set, "value");
                last = set;
                lastPort = "next";
            }
            assertTrue(helper, "it may run off the render thread", graph.unsafeNodeName() == null);

            AnimGraphInstance overlay = instance(overlayIr(null, true), skeleton);
            overlay.setEventGraph(EventGraphExecution.create(graph, true));
            assertEq(helper, "linked", 1, main.linkLayers(overlay));
            main.update(1f / 60f);
            assertEq(helper, "⭐ a number, this update's", 6.25f, overlay.getParam(overlay.paramIndex("OutSpeed")), EPS);
            int out = overlay.paramIndex("OutFacing");
            assertEq(
                    helper,
                    "a vector, every component",
                    new Vector3f(1f, 2f, 3f),
                    new Vector3f(overlay.getParam(out), overlay.getParam(out + 1), overlay.getParam(out + 2)));
            assertEq(helper, "a boolean", 1f, overlay.getParam(overlay.paramIndex("OutArmed")), EPS);
            assertEq(helper, "a reference", "katana", overlay.getRef(overlay.refIndex("OutWeapon")));
            assertEq(helper, "found", 1f, overlay.getParam(overlay.paramIndex("OutFound")), EPS);
            assertEq(
                    helper,
                    "⭐ a name the main blueprint has not got is not found",
                    0f,
                    overlay.getParam(overlay.paramIndex("OutMissingFound")),
                    EPS);
        });
        helper.succeed();
    }

    /**
     * Run under a main blueprint whose variable of that name is of another type — a vector where the reader was written
     * for a number — the read is not found and gives the pin's zero, not the vector's first component.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMainVariableOfAnotherTypeIsNotFound(GameTestHelper helper) {
        withLayerFixture(() -> {
            Skeleton skeleton = skeleton();
            AnimGraphInstance main = instance(mainIr(VarType.VECTOR), skeleton);
            main.setEventGraph((inst, dt) -> {
                int speed = inst.paramIndex("MoveSpeed");
                inst.setParamRaw(speed, 6.25f);
                inst.setParamRaw(speed + 1, 7f);
                inst.setParamRaw(speed + 2, 8f);
            });

            EsEventGraph graph = new EsEventGraph(true);
            graph.setVariableTypes(name -> switch (name) {
                case "OutSpeed" -> VarType.FLOAT;
                case "OutMissingFound" -> VarType.BOOL;
                default -> null;
            });
            var model = graph.graphModel;
            NodeModel entry = GraphAuthoring.require(model, EsEventNodes.Entry.class);
            NodeModel speed = readMain(model, "MoveSpeed", 0f);
            NodeModel setSpeed = GraphAuthoring.addNode(model, EsEventNodes.SetVariable.class, new Vector2f(400, 0));
            GraphAuthoring.setOption(setSpeed, "var", "OutSpeed");
            GraphAuthoring.wire(model, entry, "next", setSpeed, "trigger");
            GraphAuthoring.wire(model, speed, "out", setSpeed, "value");
            // a bool that starts true, so the write of "not found" is seen
            NodeModel setFound = GraphAuthoring.addNode(model, EsEventNodes.SetVariable.class, new Vector2f(600, 0));
            GraphAuthoring.setOption(setFound, "var", "OutMissingFound");
            GraphAuthoring.wire(model, setSpeed, "next", setFound, "trigger");
            GraphAuthoring.wire(model, speed, "found", setFound, "value");

            AnimGraphInstance overlay = instance(overlayIr(null, true), skeleton);
            overlay.setEventGraph(EventGraphExecution.create(graph, true));
            assertEq(helper, "linked", 1, main.linkLayers(overlay));
            main.update(1f / 60f);
            assertEq(helper, "⭐ not found", 0f, overlay.getParam(overlay.paramIndex("OutMissingFound")), EPS);
            assertEq(helper, "and the pin's zero", 0f, overlay.getParam(overlay.paramIndex("OutSpeed")), EPS);
        });
        helper.succeed();
    }

    // ---- ability grants ----

    /**
     * A weapon worn before the body gives its attributes, abilities and the effects of its sets as the body arrives, to
     * the body's ability system; taken off, every one of them goes, a running ability ending — and an attribute the
     * body had of its own stays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantFollowsTheBodyAndTakesEverythingBack(GameTestHelper helper) {
        Grants g = grants();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount("weapon", g.weapon, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            assertTrue(helper, "no ability system before the body", AbilitySystems.of(host) == null);

            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(helper, "⭐ the built-in player brings one", asc != null);
            AbilityGrantComponent grant =
                    ESEntityRuntime.instance(host, "weapon").root().getComponent(AbilityGrantComponent.class);
            assertTrue(helper, "⭐ given to it once it came", grant.grantedTo() == asc);
            AbilitySpec setSpec = findSpec(asc, g.setAbility);
            assertTrue(helper, "the set's ability", setSpec != null);
            assertTrue(helper, "the row's ability", findSpec(asc, g.rowAbility) != null);
            assertEq(
                    helper,
                    "the set's lasting effect",
                    1,
                    asc.getActiveEffects(null).size());
            assertTrue(
                    helper,
                    "⭐ the attribute set's new attribute",
                    asc.attributes().has(STAMINA));
            assertEq(helper, "at its base", 30f, asc.attributes().base(STAMINA), EPS);

            assertTrue(helper, "the given ability starts", asc.tryActivateAbility(setSpec.handle()));
            es.removeESMount("weapon");
            ESLevelRuntime.tick(host);
            assertEq(helper, "⭐ taken off: the running ability ended", 1, g.ends.get());
            assertTrue(helper, "both abilities gone", findSpec(asc, g.setAbility) == null);
            assertTrue(helper, "both abilities gone", findSpec(asc, g.rowAbility) == null);
            assertEq(helper, "the effect gone", 0, asc.getActiveEffects(null).size());
            assertTrue(
                    helper, "⭐ the attribute it added gone", !asc.attributes().has(STAMINA));
            assertTrue(
                    helper,
                    "⭐ one its set shares with the body's own stays",
                    asc.attributes().has(AttributeSets.HEALTH));
        } finally {
            g.close();
        }
        helper.succeed();
    }

    /** The body replaced while the weapon is worn: the grants leave the old ability system and go to the new one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantMovesToANewBody(GameTestHelper helper) {
        Grants g = grants();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", g.weapon, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent first = AbilitySystems.of(host);
            assertTrue(helper, "given to the first body", findSpec(first, g.rowAbility) != null);

            es.removeESMount(ESMount.BODY);
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent second = AbilitySystems.of(host);
            assertTrue(helper, "a new ability system", second != null && second != first);
            AbilityGrantComponent grant =
                    ESEntityRuntime.instance(host, "weapon").root().getComponent(AbilityGrantComponent.class);
            assertTrue(helper, "⭐ the grants followed it", grant.grantedTo() == second);
            assertTrue(helper, "⭐ the ability is there", findSpec(second, g.rowAbility) != null);
            assertTrue(helper, "and the attribute", second.attributes().has(STAMINA));
            assertTrue(
                    helper,
                    "⭐ nothing was taken off the old one: it went with its body",
                    first.attributes().has(STAMINA));
        } finally {
            g.close();
        }
        helper.succeed();
    }

    /**
     * The whole body going at once — despawned, unloaded, its player logged out — takes nothing back first, whichever
     * mount is released first: what was given goes with it, and taking it off would run its removal on a body that is
     * going.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyGoingAwayIsNotTakenFromFirst(GameTestHelper helper) {
        Grants g = grants();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount("weapon", g.weapon, ESMountFlags.ADDITIVE));
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(
                    helper, "given to the body", asc != null && asc.attributes().has(STAMINA));
            host.discard();
            assertTrue(helper, "the body went", asc.isDestroyed());
            assertTrue(
                    helper,
                    "⭐ the weapon, released before it, took nothing off it",
                    asc.attributes().has(STAMINA));
        } finally {
            g.close();
        }
        helper.succeed();
    }

    /**
     * An attribute a grant added and took back leaves Minecraft's as it was: armour a set gave is the body's own again
     * once the set is taken back, and the set's once more when it is given again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttributeTakenBackLeavesMinecraftsAsItWas(GameTestHelper helper) {
        ResourceLocation body = id("cx_vitals_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent()).setAttributeSets(List.of(AttributeSets.VITALS));
            return root;
        });
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(helper, "no armour of its own", !asc.attributes().has(AttributeSets.ARMOR));
            AttributeSetDef armour =
                    AttributeSetDef.of("estest:cx_armour_set", AttributeDef.atLeast(AttributeSets.ARMOR, 7f, 0f));
            for (int i = 0; i < 2; i++) {
                AttributeGrant grant = asc.grantAttributeSet(armour);
                ESLevelRuntime.tick(host);
                assertEq(
                        helper, "⭐ given: the set's armour", 7f, (float) host.getAttributeValue(Attributes.ARMOR), EPS);
                asc.removeAttributeSet(grant);
                ESLevelRuntime.tick(host);
                assertEq(
                        helper,
                        "⭐ taken back: the body's own again",
                        0f,
                        (float) host.getAttributeValue(Attributes.ARMOR),
                        EPS);
            }
        } finally {
            Prefabs.unregister(body);
        }
        helper.succeed();
    }

    /**
     * Two grants of one attribute share it: it stays until the last of them is given back, and one the body had of its
     * own is never taken. A ceiling granted and given back bounds nothing again, rather than holding what was under it
     * at zero, however often it comes and goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void grantsShareAttributesAndGiveCeilingsBack(GameTestHelper helper) {
        String charge = "estest:cx_charge";
        String maxCharge = "estest:cx_max_charge";
        AttributeSetDef chargeSet = AttributeSetDef.of(
                "estest:cx_charge_set", AttributeDef.atLeast(charge, 40f, 0f).withMaxAttribute(maxCharge));
        AttributeSetDef ceilingSet = AttributeSetDef.of(
                "estest:cx_ceiling_set",
                AttributeDef.atLeast(maxCharge, 50f, 0f),
                AttributeDef.atLeast(AttributeSets.HEALTH, 99f, 0f));
        Pig host = pig(helper, new BlockPos(2, 2, 2));
        IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
        ESLevelRuntime.tick(host);
        AbilitySystemComponent asc = AbilitySystems.of(host);
        assertTrue(helper, "the built-in player's ability system", asc != null);

        AttributeGrant first = asc.grantAttributeSet(chargeSet);
        AttributeGrant second = asc.grantAttributeSet(chargeSet);
        assertEq(helper, "both grants hold it", List.of(charge), second.attributes());
        asc.removeAttributeSet(first);
        assertTrue(
                helper,
                "⭐ one given back: the other still holds it",
                asc.attributes().has(charge));
        assertEq(helper, "and the set is still given", List.of(chargeSet.id()), asc.grantedAttributeSets());
        asc.removeAttributeSet(second);
        assertTrue(helper, "⭐ gone with the last", !asc.attributes().has(charge));
        assertEq(helper, "and so is the set", List.of(), asc.grantedAttributeSets());

        AttributeGrant ceiling = asc.grantAttributeSet(ceilingSet);
        assertEq(helper, "⭐ the body's own health is not held by a grant", List.of(maxCharge), ceiling.attributes());
        asc.removeAttributeSet(ceiling);
        assertTrue(helper, "⭐ and is not taken with it", asc.attributes().has(AttributeSets.HEALTH));

        ceiling = asc.grantAttributeSet(ceilingSet);
        AttributeGrant held = asc.grantAttributeSet(chargeSet);
        for (int i = 0; i < 3; i++) {
            asc.removeAttributeSet(ceiling);
            ceiling = asc.grantAttributeSet(ceilingSet);
        }
        asc.attributes().setBase(charge, 80f);
        assertEq(helper, "under its ceiling", 50f, asc.attribute(charge), EPS);
        asc.attributes().setBase(maxCharge, 30f);
        assertEq(helper, "⭐ pulled down as the ceiling comes down", 30f, asc.attribute(charge), EPS);
        asc.removeAttributeSet(ceiling);
        asc.attributes().setBase(charge, 70f);
        assertEq(helper, "⭐ the ceiling given back bounds nothing", 70f, asc.attribute(charge), EPS);
        asc.removeAttributeSet(held);
        helper.succeed();
    }

    /**
     * Two weapons giving one attribute set share it (doc 94, gap 9): worn together, the body has the set's attributes
     * once; either taken off, in either order, the other still holds them at the value they had — stamina spent stays
     * spent, a new weapon worn meanwhile changes nothing — and the last taken off takes them. Worn again, they start
     * from the set's defaults: what has to outlive every weapon belongs on the body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void weaponsGivingOneSetShareItsValuesUntilTheLastGoes(GameTestHelper helper) {
        String stamina = "estest:cx_shared_stamina";
        String staminaSet = "estest:cx_shared_stamina_set";
        AttributeSets.register(AttributeSetDef.of(staminaSet, AttributeDef.atLeast(stamina, 100f, 0f)));
        ResourceLocation blade = id("cx_shared_blade");
        ResourceLocation bow = id("cx_shared_bow");
        for (ResourceLocation weapon : List.of(blade, bow)) {
            Prefabs.unregister(weapon);
            Prefabs.register(weapon, () -> {
                ESObject root = new ESObject("Weapon");
                root.addComponent(new AbilityGrantComponent()).setAttributeSetRefs(List.of(staminaSet));
                return root;
            });
        }
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("blade", blade, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(
                    helper,
                    "the blade gives it",
                    asc != null && asc.attributes().has(stamina));
            asc.attributes().setBase(stamina, 40f);

            es.addESMount(new ESMount("bow", bow, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            assertEq(helper, "⭐ the bow worn as well changes nothing", 40f, asc.attribute(stamina), EPS);
            assertEq(helper, "the set given once", List.of(staminaSet), asc.grantedAttributeSets());

            es.removeESMount("blade");
            ESLevelRuntime.tick(host);
            assertTrue(
                    helper,
                    "⭐ the blade taken off: the bow still holds it",
                    asc.attributes().has(stamina));
            assertEq(helper, "⭐ spent stays spent", 40f, asc.attribute(stamina), EPS);

            es.addESMount(new ESMount("blade", blade, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            es.removeESMount("bow");
            ESLevelRuntime.tick(host);
            assertEq(helper, "⭐ the other way round, the same", 40f, asc.attribute(stamina), EPS);

            es.removeESMount("blade");
            ESLevelRuntime.tick(host);
            assertTrue(
                    helper, "⭐ the last taken off takes it", !asc.attributes().has(stamina));
            es.addESMount(new ESMount("bow", bow, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            assertEq(helper, "⭐ worn again, it starts from the set's", 100f, asc.attribute(stamina), EPS);
        } finally {
            Prefabs.unregister(blade);
            Prefabs.unregister(bow);
        }
        helper.succeed();
    }

    /**
     * An ability set's attribute sets come with it, before its effects — so its effect adding to the set's own
     * attribute finds it — and go with it, but for one the body had of its own. Given from code, the handles hold them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySetGivesItsAttributesFirstAndTakesThemBack(GameTestHelper helper) {
        Kit k = kit();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", k.weapon, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(helper, "⭐ the set's attribute", asc.attributes().has(AMMO));
            assertEq(helper, "at its base", 6f, asc.attributes().base(AMMO), EPS);
            assertEq(helper, "⭐ and the set's effect found it", 10f, asc.attribute(AMMO), EPS);

            es.removeESMount("weapon");
            ESLevelRuntime.tick(host);
            assertTrue(
                    helper, "⭐ taken off: the attribute gone", !asc.attributes().has(AMMO));
            assertEq(helper, "and the effect", 0, asc.getActiveEffects(null).size());
            assertTrue(helper, "⭐ the body's own health stays", asc.attributes().has(AttributeSets.HEALTH));

            AbilitySystemComponent.AbilitySetHandles handles = asc.giveAbilities(k.set);
            assertEq(
                    helper,
                    "⭐ given from code, the handles hold it",
                    List.of(AMMO),
                    handles.attributes().getFirst().attributes());
            asc.takeAbilitySet(handles);
            assertTrue(
                    helper, "and taking them back takes it", !asc.attributes().has(AMMO));
        } finally {
            k.close();
        }
        helper.succeed();
    }

    /** A body's own ability set gives it attributes of its own: there from the start, and held by no grant. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodysOwnAbilitySetsAttributesAreItsOwn(GameTestHelper helper) {
        Kit k = kit();
        ResourceLocation body = id("cx_kit_body");
        Prefabs.unregister(body);
        Prefabs.register(body, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AbilitySystemComponent()).setAbilitySetRefs(List.of(k.set.id()));
            return root;
        });
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, body, ESMountFlags.SKIN));
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            assertTrue(helper, "⭐ its set's attribute", asc.attributes().has(AMMO));
            assertEq(helper, "with its set's effect on it", 10f, asc.attribute(AMMO), EPS);
            assertEq(helper, "⭐ its own, not a grant: none sent as given", List.of(), asc.grantedAttributeSets());
            AttributeGrant another = asc.grantAttributeSet(AttributeSets.get(AMMO_SET));
            asc.removeAttributeSet(another);
            assertTrue(
                    helper,
                    "⭐ held by no grant, so not given back with one",
                    asc.attributes().has(AMMO));
        } finally {
            Prefabs.unregister(body);
            k.close();
        }
        helper.succeed();
    }

    /**
     * An attribute set the server alone gives from code reaches a copy with the server's value — one coming into range
     * late included — and goes from it when the last grant of it is taken back. The copy's own attributes stay.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSetGivenOnTheServerAloneReachesItsCopies(GameTestHelper helper) {
        Kit k = kit();
        try {
            Pig worn = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(worn).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(worn);
            AbilitySystemComponent authority = AbilitySystems.of(worn);
            AbilitySystemComponent.AbilitySetHandles first = authority.giveAbilities(k.set);
            AttributeGrant second = authority.grantAttributeSet(AttributeSets.get(AMMO_SET));
            authority.attributes().setBase(AMMO, 2f);

            Pig seen = pig(helper, new BlockPos(5, 2, 2));
            IESEntity.of(seen).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(seen);
            AbilitySystemComponent copy = AbilitySystems.of(seen);
            tellNet(authority, copy);
            assertEq(
                    helper,
                    "⭐ the copy has it, at the server's value",
                    2f,
                    copy.attributes().base(AMMO),
                    EPS);
            assertEq(helper, "and lists it once", List.of(AMMO_SET), copy.grantedAttributeSets());

            authority.takeAbilitySet(first);
            tellNet(authority, copy);
            assertTrue(
                    helper,
                    "⭐ one grant taken back: the other still holds it",
                    copy.attributes().has(AMMO));

            authority.removeAttributeSet(second);
            tellNet(authority, copy);
            assertTrue(
                    helper,
                    "⭐ the last taken back: gone from the copy",
                    !copy.attributes().has(AMMO));
            assertTrue(helper, "and its own health stays", copy.attributes().has(AttributeSets.HEALTH));
            assertEq(helper, "nothing listed", List.of(), copy.grantedAttributeSets());
        } finally {
            k.close();
        }
        helper.succeed();
    }

    /**
     * A grant switched off takes back what it gave and gives it again switched on; the ability system it gives to
     * switched off is let go, and given to again within a second of coming back — no mount changed to notice it by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGrantOrItsTargetSwitchedOffAndOnGivesAgain(GameTestHelper helper) {
        Grants g = grants();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", g.weapon, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            AbilityGrantComponent grant =
                    ESEntityRuntime.instance(host, "weapon").root().getComponent(AbilityGrantComponent.class);
            assertTrue(
                    helper,
                    "given",
                    grant.grantedTo() == asc && asc.attributes().has(STAMINA));

            grant.setEnabled(false);
            assertTrue(helper, "⭐ the grant switched off: given to nothing", grant.grantedTo() == null);
            assertTrue(helper, "⭐ and all of it taken back", !asc.attributes().has(STAMINA));
            assertTrue(helper, "the ability too", findSpec(asc, g.rowAbility) == null);
            grant.setEnabled(true);
            assertTrue(helper, "⭐ on again: given again", grant.grantedTo() == asc);
            assertTrue(helper, "all of it", asc.attributes().has(STAMINA) && findSpec(asc, g.rowAbility) != null);

            asc.setEnabled(false);
            ESLevelRuntime.tick(host);
            assertTrue(helper, "⭐ its ability system switched off: let go", grant.grantedTo() == null);
            asc.setEnabled(true);
            for (int i = 0; i < 20; i++) {
                ESLevelRuntime.tick(host);
            }
            assertTrue(helper, "⭐ back on: given to again within a second", grant.grantedTo() == asc);
            assertTrue(helper, "all of it", asc.attributes().has(STAMINA) && findSpec(asc, g.rowAbility) != null);
        } finally {
            g.close();
        }
        helper.succeed();
    }

    /** An ability grant changed while it gives gives again: what it gave before goes, what it names now comes. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityGrantChangedWhileItGivesGivesAgain(GameTestHelper helper) {
        Kit k = kit();
        try {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("weapon", k.weapon, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            AbilityGrantComponent grant =
                    ESEntityRuntime.instance(host, "weapon").root().getComponent(AbilityGrantComponent.class);
            assertTrue(helper, "the set's attribute", asc.attributes().has(AMMO));

            grant.setAbilitySetRefs(List.of());
            assertTrue(
                    helper, "⭐ emptied: the attribute goes", !asc.attributes().has(AMMO));
            assertEq(
                    helper,
                    "⭐ and the set's effect",
                    0,
                    asc.getActiveEffects(null).size());

            grant.setAbilitySetRefs(List.of(k.set.id()));
            assertEq(helper, "⭐ named again: it comes back, with its effect", 10f, asc.attribute(AMMO), EPS);
        } finally {
            k.close();
        }
        helper.succeed();
    }

    /**
     * The whole of a worn skill: its input tag pressed, the ability it granted starts and plays its montage on the
     * body's upper-body slot.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKeyStartsAGrantedAbilityThatPlaysOnTheBody(GameTestHelper helper) {
        GameplayTag key = GameplayTag.of("input.estest.cx_swing");
        String montageRef = "estest:cx_swing";
        Montage swing = montage(montageRef, PlayerAnimLayers.SLOT_UPPER_BODY, PlayerModelAssets.clipRef("swing_right"));
        float[] length = {Float.NaN};
        AbilityDef ability = GameplayAbilities.register(
                "estest:cx_swing_ability", AbilitySettings.NONE, () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {
                        length[0] = run.system().playMontage(run, montageRef, 1f, "", 0f);
                    }
                });
        ResourceLocation skill = id("cx_skill");
        Prefabs.unregister(skill);
        Prefabs.register(skill, () -> {
            ESObject root = new ESObject("Skill");
            root.addComponent(new AbilityGrantComponent())
                    .setAbilityEntries(List.of(
                            new AbilitySetDef.Entry(ability.id(), AbilitySpec.NO_INPUT, GameplayTagContainer.of(key))));
            return root;
        });
        ESAssets previous = ESAssets.server();
        try {
            ESAssets.installServer(ESAssets.builder()
                    .source(AssetSource.of(ESAssetKinds.MONTAGE, ref -> montageRef.equals(ref) ? swing : null))
                    .source(asSource(previous))
                    .build());
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            es.addESMount(new ESMount("skill", skill, ESMountFlags.ADDITIVE));
            ESLevelRuntime.tick(host);
            ESLevelRuntime.tick(host);
            AbilitySystemComponent asc = AbilitySystems.of(host);
            AnimationBlueprintComponent body = bodyBlueprint(host);

            asc.abilityInputTagPressed(key);
            assertTrue(helper, "⭐ the key started the ability, which played its montage", length[0] > 0f);
            boolean playing = false;
            for (MontageInstance instance : body.montages().instances()) {
                playing |= instance.isValid() && instance.montage() == swing;
            }
            assertTrue(helper, "⭐ on the body's blueprint", playing);
            assertEq(helper, "the ability system's current montage", montageRef, asc.getCurrentMontage());
        } finally {
            ESAssets.installServer(previous);
            Prefabs.unregister(skill);
        }
        helper.succeed();
    }

    // ---- the built-in player ----

    /**
     * The built-in player's ability system takes nothing from Minecraft: two players, one wearing it, are hurt, armoured,
     * fall, heal and soak with absorption alike.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void thePlayersAbilitySystemLeavesMinecraftAlone(GameTestHelper helper) {
        ServerPlayer worn = player(helper, 1.5);
        ServerPlayer plain = player(helper, 4.5);
        try {
            IESEntity.of(worn).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            ESLevelRuntime.tick(worn);
            ESLevelRuntime.tick(plain);
            AbilitySystemComponent asc = AbilitySystems.of(worn);
            assertTrue(helper, "the one wearing it has an ability system", asc != null);
            assertTrue(helper, "the other has none", AbilitySystems.of(plain) == null);
            Pig attacker = pig(helper, new BlockPos(3, 2, 6));

            for (ServerPlayer player : List.of(worn, plain)) {
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                player.hurt(player.damageSources().mobAttack(attacker), 7f);
            }
            same(helper, "an armoured hit", worn, plain);
            // the hits went through it: what it holds for health is the health bar, not a number nothing moved
            assertEq(helper, "its health is the player's", worn.getHealth(), asc.attribute(AttributeSets.HEALTH), EPS);
            for (ServerPlayer player : List.of(worn, plain)) {
                player.hurt(player.damageSources().mobAttack(attacker), 3f);
            }
            same(helper, "the hurt cooldown", worn, plain);
            for (ServerPlayer player : List.of(worn, plain)) {
                player.invulnerableTime = 0;
                player.causeFallDamage(8f, 1f, player.damageSources().fall());
            }
            same(helper, "a fall", worn, plain);
            for (ServerPlayer player : List.of(worn, plain)) {
                player.heal(2.5f);
            }
            same(helper, "healing", worn, plain);
            for (ServerPlayer player : List.of(worn, plain)) {
                player.invulnerableTime = 0;
                player.setAbsorptionAmount(4f);
                player.hurt(player.damageSources().mobAttack(attacker), 5f);
            }
            same(helper, "absorption", worn, plain);
            assertEq(helper, "and its soak", plain.getAbsorptionAmount(), worn.getAbsorptionAmount(), EPS);
            assertEq(helper, "and still its health", worn.getHealth(), asc.attribute(AttributeSets.HEALTH), EPS);
        } finally {
            leave(helper, worn);
            leave(helper, plain);
        }
        helper.succeed();
    }

    /**
     * The built-in player's blueprint offers every layer it promises with the signature it promises; an overlay of
     * one state changes that state alone; the main hand's grip goes on the main hand's arm for either handedness; the
     * upper body's layer reaches the spine and what hangs from it, never the hips or the legs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePlayersLayersReplaceOnlyWhatTheyAreFor(GameTestHelper helper) {
        AnimationBlueprint built = PlayerBlueprintAsset.build();
        for (String name : PlayerAnimLayers.ALL) {
            AbpLayer layer = built.layer(name);
            assertTrue(helper, "declares " + name, layer != null);
            assertEq(
                    helper,
                    name + "'s inputs",
                    PlayerAnimLayers.takesInPose(name) ? List.of(PlayerAnimLayers.IN_POSE) : List.of(),
                    layer.inputs());
        }
        PlayerGraph player = playerGraph(helper, built);
        int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
        int moving = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();
        int leg = player.skeleton.indexOf("upper_leg_l");
        int armR = player.skeleton.indexOf("upper_arm_r");
        int armL = player.skeleton.indexOf("upper_arm_l");

        AnimGraphInstance idleOverlay = player.overlay(PlayerAnimLayers.IDLE, false, "estest:cx_idle_pose");
        LocalPose standing = player.pose(stand, false, null);
        LocalPose standingOver = player.pose(stand, false, idleOverlay);
        assertTrue(helper, "⭐ an Idle overlay changes standing", differs(standing, standingOver, leg));
        idleOverlay = player.overlay(PlayerAnimLayers.IDLE, false, "estest:cx_idle_pose");
        assertTrue(
                helper,
                "⭐ and not moving",
                !differs(player.pose(moving, false, null), player.pose(moving, false, idleOverlay), leg));
        int riding = VanillaPlayerAnimUpdate.BaseState.RIDE.ordinal();
        AnimGraphInstance rideOverlay = player.overlay(PlayerAnimLayers.RIDE, false, "estest:cx_idle_pose");
        assertTrue(
                helper,
                "⭐ a Ride overlay changes riding",
                differs(player.pose(riding, false, null), player.pose(riding, false, rideOverlay), leg));
        rideOverlay = player.overlay(PlayerAnimLayers.RIDE, false, "estest:cx_idle_pose");
        assertTrue(helper, "⭐ and not standing", !differs(standing, player.pose(stand, false, rideOverlay), leg));

        for (boolean leftHanded : new boolean[] {false, true}) {
            LocalPose holding = player.pose(stand, leftHanded, null);
            LocalPose gripped = player.pose(
                    stand, leftHanded, player.overlay(PlayerAnimLayers.MAIN_HAND_HOLD, true, "estest:cx_grip"));
            int main = leftHanded ? armL : armR;
            int off = leftHanded ? armR : armL;
            assertTrue(
                    helper,
                    "⭐ the grip is on the main hand, left-handed: " + leftHanded,
                    differs(holding, gripped, main));
            assertTrue(
                    helper, "⭐ and not on the off hand, left-handed: " + leftHanded, !differs(holding, gripped, off));
        }

        int hips = player.skeleton.indexOf("hips");
        int spine = player.skeleton.indexOf("spine");
        LocalPose upright = player.pose(
                stand, false, player.overlay(PlayerAnimLayers.UPPER_BODY_POSE, true, "estest:cx_whole_body"));
        assertTrue(helper, "⭐ the upper body's layer turns the spine", differs(standing, upright, spine));
        assertTrue(
                helper,
                "⭐ and not the hips or the legs, whatever it does to them",
                !differs(standing, upright, hips) && !differs(standing, upright, leg));
        helper.succeed();
    }

    /**
     * The built-in player answers an overlay's fade (design doc 92): its own layers set no fade time, so an overlay
     * without one still cuts in as before; one with a Blend In Time fades in over that time at the Inertialization node
     * after the post-process layer, and lands exactly on the cut's pose once it is over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePlayerFadesAnOverlayInWhenItSetsATime(GameTestHelper helper) {
        AnimationBlueprint built = PlayerBlueprintAsset.build();
        for (AbpLayer layer : built.layers()) {
            assertTrue(
                    helper,
                    "the player's own " + layer.name() + " sets no fade",
                    layer.blend().isNone());
        }
        PlayerGraph player = playerGraph(helper, built);
        int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
        int spine = player.skeleton.indexOf("spine");
        AnimGraphInstance cut = player.fresh(stand, false);
        AnimGraphInstance faded = player.fresh(stand, false);
        assertEq(
                helper,
                "one Inertialization in the player's graph",
                1,
                faded.nodesOf(com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationNode.class)
                        .size());
        LocalPose cutPose = new LocalPose(player.skeleton.jointCount());
        LocalPose fadedPose = new LocalPose(player.skeleton.jointCount());
        cut.update(0f);
        faded.update(0f);
        for (int i = 0; i < 4; i++) {
            cut.update(0.05f);
            faded.update(0.05f);
        }
        cut.evaluate(cutPose);
        faded.evaluate(fadedPose);
        LocalPose before = new LocalPose(player.skeleton.jointCount());
        before.copyFrom(cutPose);
        assertTrue(helper, "the same before the switch", !differs(cutPose, fadedPose, spine));

        cut.linkLayers(player.overlay(PlayerAnimLayers.UPPER_BODY_POSE, true, "estest:cx_whole_body"));
        faded.linkLayers(player.overlay(
                PlayerAnimLayers.UPPER_BODY_POSE,
                true,
                "estest:cx_whole_body",
                IRLayerBlend.NONE.withBlendIn(0.2f, "")));
        cut.update(0.05f);
        faded.update(0.05f);
        cut.evaluate(cutPose);
        faded.evaluate(fadedPose);
        assertTrue(helper, "⭐ without a time the spine is there at once", differs(before, cutPose, spine));
        assertTrue(helper, "⭐ with one it is on its way", differs(cutPose, fadedPose, spine));
        assertTrue(helper, "⭐ and has left where it was", differs(before, fadedPose, spine));
        for (int i = 0; i < 4; i++) {
            cut.update(0.05f);
            faded.update(0.05f);
        }
        cut.evaluate(cutPose);
        faded.evaluate(fadedPose);
        assertTrue(helper, "⭐ after the 0.2 s the two agree", !differs(cutPose, fadedPose, spine));
        helper.succeed();
    }

    /**
     * The update's weight for an arm's hold: the built-in hold is half of the arm, and only while the hand holds an
     * item; a hold an overlay implements is all of it, held or not. The layer that counts is the hand's: the main
     * hand's for the right arm, or for the left of a left-handed player.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlaysGripIsTheWholeArm(GameTestHelper helper) {
        PlayerGraph graph = playerGraph(helper, PlayerBlueprintAsset.build());
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(PlayerPrefab.ID);
        try {
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(new AnimBlueprintSource() {
                @Override
                public CompiledAnimGraph compile(@javax.annotation.Nullable RootMotionMode rootMotionOverride) {
                    return graph.binding().graph();
                }

                @Override
                public EventGraphRunner newEventRunner(CompiledAnimGraph compiled) {
                    return new VanillaPlayerAnimUpdate();
                }
            });
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            assertTrue(helper, "the player's blueprint resolved", instance != null);
            instance.setHost(tree.root());
            String right = VanillaPlayerAnimUpdate.RIGHT_WEIGHT;
            String left = VanillaPlayerAnimUpdate.LEFT_WEIGHT;

            assertEq(helper, "empty-handed, the built-in hold is off", 0f, settled(instance, right), EPS);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            assertEq(helper, "holding a stick, it is half the arm", 0.5f, settled(instance, right), EPS);

            AnimGraphInstance grip = graph.overlay(PlayerAnimLayers.MAIN_HAND_HOLD, true, "estest:cx_grip");
            assertTrue(helper, "the grip links", instance.linkLayers(grip) > 0);
            assertEq(helper, "⭐ an overlay's grip is the whole arm", 1f, settled(instance, right), EPS);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            assertEq(helper, "⭐ held or not", 1f, settled(instance, right), EPS);
            assertEq(helper, "⭐ the off hand's arm is left alone", 0f, settled(instance, left), EPS);

            player.setMainArm(HumanoidArm.LEFT);
            assertEq(helper, "⭐ left-handed, the grip is the left arm's", 1f, settled(instance, left), EPS);
            assertEq(helper, "⭐ and the right arm is the off hand's", 0f, settled(instance, right), EPS);

            player.swing(InteractionHand.MAIN_HAND);
            instance.runEventGraphs(0.05f);
            assertEq(
                    helper,
                    "a swing is still the swing's",
                    (float) VanillaPlayerAnimUpdate.ArmAction.SWING.ordinal(),
                    instance.getParam(instance.paramIndex(VanillaPlayerAnimUpdate.LEFT)),
                    EPS);
            // nothing ticks the player here to end the swing
            player.swinging = false;

            instance.linkLayers(null);
            player.setMainArm(HumanoidArm.RIGHT);
            assertEq(helper, "⭐ unlinked, empty-handed is off again", 0f, settled(instance, right), EPS);
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** {@code variable} after the update has had a second to fade to it. */
    private static float settled(AnimGraphInstance instance, String variable) {
        for (int i = 0; i < 20; i++) {
            instance.runEventGraphs(0.05f);
        }
        return instance.getParam(instance.paramIndex(variable));
    }

    /**
     * The built-in player's montage slots: an upper-body montage leaves the legs and lets the head go on looking; a
     * full-body one has the head as well, and the cape is still hung off a chestplate under it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePlayersMontageSlotsCoverWhatTheyPromise(GameTestHelper helper) {
        PlayerGraph player = playerGraph(helper, PlayerBlueprintAsset.build());
        int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
        int leg = player.skeleton.indexOf("upper_leg_l");
        int arm = player.skeleton.indexOf("upper_arm_r");
        int head = player.skeleton.indexOf("head");
        int cape = player.skeleton.indexOf("cape");
        Quaternionf clipTurn = new Quaternionf().rotationX(1.2f);

        LocalPose none = player.pose(stand, false, null);
        LocalPose upper = player.montagePose(stand, PlayerAnimLayers.SLOT_UPPER_BODY);
        assertTrue(helper, "⭐ upper body: the arm plays it", differs(none, upper, arm));
        assertTrue(helper, "⭐ upper body: the legs do not", !differs(none, upper, leg));
        assertTrue(
                helper,
                "⭐ upper body: the head still looks where the player looks",
                Math.abs(clipTurn.dot(upper.getRotation(head, new Quaternionf()))) < 0.99f);

        LocalPose full = player.montagePose(stand, PlayerAnimLayers.SLOT_FULL_BODY);
        assertTrue(helper, "⭐ full body: the legs play it", differs(none, full, leg));
        assertTrue(
                helper,
                "⭐ full body: the head is the montage's",
                Math.abs(clipTurn.dot(full.getRotation(head, new Quaternionf()))) > 0.999f);
        LocalPose bindPose = new LocalPose(player.skeleton.jointCount());
        player.skeleton.copyBindPoseTo(bindPose);
        Vector3f bind = bindPose.getTranslation(cape, new Vector3f());
        assertEq(
                helper,
                "⭐ full body: the cape is still moved off the chestplate",
                bind.y + CAPE_OFFSET_Y,
                full.ty(cape),
                EPS);
        helper.succeed();
    }

    // ---- animation layer interfaces ----

    /**
     * An interface written and read back is the same interface; a layer without a name, or named twice, is dropped,
     * since no blueprint could declare it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInterfaceIsSavedAndReadAsItWas(GameTestHelper helper) {
        AnimLayerInterface written = new AnimLayerInterface(
                List.of(new IRLayer("Idle", List.of()), new IRLayer("Grip", List.of("In Pose", "Aim"))));
        assertEq(
                helper,
                "⭐ read back as written",
                written,
                AnimLayerInterfaceCodec.read(AnimLayerInterfaceCodec.write(written)));
        AnimLayerInterface messy = new AnimLayerInterface(
                List.of(new IRLayer("Idle", List.of()), new IRLayer("", List.of()), new IRLayer("Idle", List.of("X"))));
        assertEq(
                helper,
                "a blank one and the second Idle dropped",
                List.of(new IRLayer("Idle", List.of())),
                AnimLayerInterfaceCodec.read(AnimLayerInterfaceCodec.write(messy))
                        .layers());
        assertEq(
                helper,
                "⭐ the built-in player's is registered, as its layers",
                PlayerAnimLayers.INTERFACE,
                ESAssets.client().get(ESAssetKinds.ANIM_LAYER_INTERFACE, PlayerAnimLayers.INTERFACE_ID));
        helper.succeed();
    }

    /**
     * Implementing an interface declares its layers with its inputs, empty, and holds them — not renamed, removed or
     * given other inputs — until it is no longer implemented; it is saved with the blueprint; and the built-in player's
     * blueprint implements its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void implementingAnInterfaceDeclaresItsLayersAndHoldsThem(GameTestHelper helper) {
        AnimationBlueprint blueprint = new AnimationBlueprint();
        AbpLayer own = blueprint.addLayer();
        blueprint.renameLayer(own, PlayerAnimLayers.IDLE);
        blueprint.setLayerInputs(own, List.of("Something"));
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        for (IRLayer wanted : PlayerAnimLayers.INTERFACE.layers()) {
            AbpLayer layer = blueprint.layer(wanted.name());
            assertTrue(helper, "⭐ declares " + wanted.name(), layer != null);
            assertEq(helper, wanted.name() + "'s inputs", wanted.inputs(), layer.inputs());
        }
        assertEq(helper, "⭐ a layer it had of that name is given the interface's inputs", List.of(), own.inputs());
        AbpLayer grip = blueprint.layer(PlayerAnimLayers.MAIN_HAND_HOLD);
        assertEq(helper, "held: the interface's", PlayerAnimLayers.INTERFACE_ID, blueprint.interfaceOf(grip));
        assertTrue(
                helper,
                "⭐ not renamed",
                !blueprint.renameLayer(grip, "Grip") && !blueprint.canRenameLayer(grip, "Grip"));
        assertTrue(helper, "⭐ not given other inputs", !blueprint.setLayerInputs(grip, List.of("A", "B")));
        assertTrue(helper, "⭐ not removed", !blueprint.removeLayer(grip) && blueprint.layer(grip.name()) == grip);

        AnimationBlueprint read = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
        assertEq(helper, "⭐ saved with the blueprint", List.of(PlayerAnimLayers.INTERFACE_ID), read.layerInterfaces());
        assertTrue(
                helper,
                "and held after reading",
                read.interfaceOf(read.layer(PlayerAnimLayers.MAIN_HAND_HOLD)) != null);

        blueprint.setLayerInterfaces(List.of());
        assertTrue(helper, "no longer implemented: the layer stays", blueprint.layer(grip.name()) == grip);
        assertTrue(helper, "and is an ordinary layer again", blueprint.renameLayer(grip, "Grip"));

        assertEq(
                helper,
                "⭐ the built-in player's blueprint implements the built-in player's interface",
                List.of(PlayerAnimLayers.INTERFACE_ID),
                PlayerBlueprintAsset.build().layerInterfaces());
        helper.succeed();
    }

    /**
     * The point of the interface: a blueprint implementing the built-in player's, with only Idle filled, links into
     * the built-in player's and changes standing alone — every layer it left empty is left to the player's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverlayFillingOneLayerOfTheInterfaceChangesThatOne(GameTestHelper helper) {
        AnimationBlueprint overlay = new AnimationBlueprint();
        overlay.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        var idle = overlay.layer(PlayerAnimLayers.IDLE).graph().graphModel;
        NodeModel clip = GraphAuthoring.addNode(idle, SequencePlayerEditorNode.class, new Vector2f(-300, 0));
        GraphAuthoring.setOption(clip, "clip", "estest:cx_idle_pose");
        GraphAuthoring.wire(idle, clip, "pose", GraphAuthoring.require(idle, OutputPoseEditorNode.class), "result");
        CompileResult compiled = AnimGraphCompiler.compile(AnimGraphIRCodec.read(
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(overlay).getCompound("ir")));
        assertTrue(helper, "the overlay compiles: " + compiled.report(), compiled.success());

        PlayerGraph player = playerGraph(helper, PlayerBlueprintAsset.build());
        int leg = player.skeleton.indexOf("upper_leg_l");
        int arm = player.skeleton.indexOf("upper_arm_r");
        int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
        int moving = VanillaPlayerAnimUpdate.BaseState.LOCOMOTION.ordinal();
        AnimGraphInstance standingOverlay = AnimGraphBinding.bind(
                        compiled.graph(), player.skeleton, player.clips::apply)
                .newInstance();
        AnimGraphInstance withOverlay = player.fresh(stand, false);
        assertEq(helper, "⭐ only Idle's one call site linked", 1, withOverlay.linkLayers(standingOverlay));
        LocalPose standing = player.pose(stand, false, null);
        LocalPose standingOver = player.run(withOverlay);
        assertTrue(helper, "⭐ standing changed", differs(standing, standingOver, leg));
        assertTrue(helper, "⭐ the hold it left empty is the player's own", !differs(standing, standingOver, arm));
        AnimGraphInstance movingOverlay = AnimGraphBinding.bind(compiled.graph(), player.skeleton, player.clips::apply)
                .newInstance();
        assertTrue(
                helper,
                "⭐ and moving is the player's own",
                !differs(player.pose(moving, false, null), player.pose(moving, false, movingOverlay), leg));
        helper.succeed();
    }

    /**
     * The weapon example's stance ({@code /es example weapon}) fills exactly the three layers it says — standing,
     * moving and the main hand's grip, called once, once and twice — and leaves the rest of the player's interface to
     * the player.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWeaponExamplesStanceFillsItsThreeLayers(GameTestHelper helper) {
        CompileResult compiled = AnimGraphCompiler.compile(AnimGraphIRCodec.read(AnimationBlueprintResource.INSTANCE
                .serializeBlueprint(ComposableWeaponExample.stance())
                .getCompound("ir")));
        assertTrue(helper, "the stance compiles: " + compiled.report(), compiled.success());
        PlayerGraph player = playerGraph(helper, PlayerBlueprintAsset.build());
        AnimGraphInstance stance = AnimGraphBinding.bind(
                        compiled.graph(), player.skeleton, player.clips::apply, ref -> ESAssets.server()
                                .get(ESAssetKinds.BLEND_SPACE, ref))
                .newInstance();
        int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
        AnimGraphInstance body = player.fresh(stand, false);
        assertEq(helper, "⭐ Idle, Move and both arms' main-hand grip call sites", 4, body.linkLayers(stance));
        int leg = player.skeleton.indexOf("upper_leg_l");
        assertTrue(
                helper,
                "⭐ and standing is its crouch",
                differs(player.pose(stand, false, null), player.run(body), leg));
        helper.succeed();
    }

    // ---- fixtures ----

    private static final VarType STRING_REF = VarType.reference("estest_cx_string", "String", String.class, 0);
    private static final String STAMINA = "estest:cx_stamina";
    private static final float CAPE_OFFSET_Y = 0.1f;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static Skeleton skeleton() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0)};
        return new Skeleton(joints, new LocalPose(joints.length));
    }

    private static Clip constX(String name, String joint, float x) {
        Track track = new Track(
                joint, TrackPath.TRANSLATION, Interpolation.STEP, new float[] {0f, 1f}, new float[] {x, 0, 0, x, 0, 0});
        return new Clip(name, 1f, true, new Track[] {track}, new NotifyEvent[0], null);
    }

    /** A loop holding the spine out, with a window over the whole of it: an effect a weapon's walk plays as it goes. */
    private static Clip trail() {
        Track track = new Track("spine", TrackPath.TRANSLATION, Interpolation.STEP, new float[] {0f, 1f}, new float[] {
            4f, 0, 0, 4f, 0, 0
        });
        return new Clip(
                "trail",
                1f,
                true,
                new Track[] {track},
                new NotifyEvent[] {NotifyEvent.state(1, 0f, 1f, 0, new WhereState())},
                null);
    }

    private static Clip turnedX(String name, float radians, String... joints) {
        Quaternionf q = new Quaternionf().rotationX(radians);
        Track[] tracks = new Track[joints.length];
        for (int i = 0; i < joints.length; i++) {
            tracks[i] = new Track(joints[i], TrackPath.ROTATION, Interpolation.STEP, new float[] {0f, 1f}, new float[] {
                q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w
            });
        }
        return new Clip(name, 1f, true, tracks, new NotifyEvent[0], null);
    }

    private static Montage montage(String id, String slot, String clipRef) {
        return new Montage(
                id,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clipRef, 0f, 1f)))),
                Montage.defaultSections(),
                noBlend(),
                noBlend(),
                -1f,
                false,
                "",
                0,
                new NotifyEvent[0]);
    }

    private static IRNode node(List<IRNode> nodes, String type, Map<String, Object> options) {
        IRNode node = new IRNode(UUID.randomUUID(), type, options);
        nodes.add(node);
        return node;
    }

    /** A layer body passing its input through, or playing {@code clip} from the spine up over it. */
    private static IRGraph layerBody(@javax.annotation.Nullable String clip) {
        List<IRNode> nodes = new ArrayList<>();
        List<IRWire> wires = new ArrayList<>();
        IRNode in = node(nodes, NodeTypeIds.LAYER_INPUT_POSE, Map.of("index", 0));
        IRNode out = node(nodes, NodeTypeIds.OUTPUT_POSE, Map.of());
        if (clip == null) {
            wires.add(new IRWire(in.id(), "pose", out.id(), "result"));
        } else {
            IRNode player = node(nodes, NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", clip));
            IRNode blend = node(
                    nodes,
                    NodeTypeIds.LAYERED_BLEND_PER_BONE,
                    Map.of("layers", 1, "layer0.bones", new String[] {"spine"}, "layer0.depths", new int[] {0}));
            wires.add(new IRWire(in.id(), "pose", blend.id(), "base"));
            wires.add(new IRWire(player.id(), "pose", blend.id(), "blend0"));
            wires.add(new IRWire(blend.id(), "pose", out.id(), "result"));
        }
        return new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.LAYER, nodes, wires, List.of(), Map.of());
    }

    /** The body's blueprint: the walk, then the {@code Upper} layer, with the variables an overlay reads. */
    private static IRGraph mainIr() {
        return mainIr(VarType.FLOAT);
    }

    /** @param speedType what {@code MoveSpeed} is declared as — a float in the blueprint the readers are written for */
    private static IRGraph mainIr(VarType speedType) {
        List<IRNode> nodes = new ArrayList<>();
        IRNode walk = node(nodes, NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", "walk"));
        IRNode call = node(nodes, NodeTypeIds.LINKED_ANIM_LAYER, Map.of("layer", "Upper"));
        IRNode out = node(nodes, NodeTypeIds.OUTPUT_POSE, Map.of());
        return new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                nodes,
                List.of(
                        new IRWire(walk.id(), "pose", call.id(), "in0"),
                        new IRWire(call.id(), "pose", out.id(), "result")),
                List.of(
                        new IRVariable("MoveSpeed", speedType, speedType.defaults()),
                        new IRVariable("Facing", VarType.VECTOR, VarType.VECTOR.defaults()),
                        new IRVariable("IsArmed", VarType.BOOL, 0f),
                        IRVariable.reference("Weapon", STRING_REF)),
                Map.of(IRGraph.layerKey("Upper"), layerBody(null)),
                RootMotionMode.DEFAULT,
                List.of(new IRLayer("Upper", List.of("In Pose"))));
    }

    /** An overlay implementing {@code Upper} with {@code clip} from the spine up, and the variables a reader writes. */
    private static IRGraph overlayIr(@javax.annotation.Nullable String clip, boolean outputs) {
        List<IRNode> nodes = new ArrayList<>();
        node(nodes, NodeTypeIds.OUTPUT_POSE, Map.of());
        List<IRVariable> variables = outputs
                ? List.of(
                        new IRVariable("OutSpeed", VarType.FLOAT, 0f),
                        new IRVariable("OutFacing", VarType.VECTOR, VarType.VECTOR.defaults()),
                        new IRVariable("OutArmed", VarType.BOOL, 0f),
                        IRVariable.reference("OutWeapon", STRING_REF),
                        new IRVariable("OutFound", VarType.BOOL, 0f),
                        new IRVariable("OutMissingFound", VarType.BOOL, 1f))
                : List.of();
        return new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                nodes,
                List.of(),
                variables,
                Map.of(IRGraph.layerKey("Upper"), layerBody(clip)),
                RootMotionMode.DEFAULT,
                List.of(new IRLayer("Upper", List.of("In Pose"))));
    }

    /** An overlay whose layer outputs a node of no type there is: it does not compile. */
    private static IRGraph brokenOverlayIr() {
        List<IRNode> nodes = new ArrayList<>();
        IRNode unknown = node(nodes, "estest:cx_no_such_node", Map.of());
        IRNode out = node(nodes, NodeTypeIds.OUTPUT_POSE, Map.of());
        IRGraph layer = new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.LAYER,
                nodes,
                List.of(new IRWire(unknown.id(), "pose", out.id(), "result")),
                List.of(),
                Map.of());
        List<IRNode> main = new ArrayList<>();
        node(main, NodeTypeIds.OUTPUT_POSE, Map.of());
        return new IRGraph(
                IRGraph.CURRENT_VERSION,
                IRGraph.ANIMGRAPH,
                main,
                List.of(),
                List.of(),
                Map.of(IRGraph.layerKey("Upper"), layer),
                RootMotionMode.DEFAULT,
                List.of(new IRLayer("Upper", List.of("In Pose"))));
    }

    private static CompoundTag blueprintAsset(IRGraph ir, List<String> javaUpdates) {
        CompoundTag tag = new CompoundTag();
        tag.put("ir", AnimGraphIRCodec.write(ir));
        tag.putInt("irVersion", IRGraph.CURRENT_VERSION);
        if (!javaUpdates.isEmpty()) {
            ListTag list = new ListTag();
            javaUpdates.forEach(update -> list.add(StringTag.valueOf(update)));
            tag.put(AnimationBlueprint.JAVA_UPDATES_TAG, list);
        }
        return tag;
    }

    private static AnimGraphInstance instance(IRGraph ir, Skeleton skeleton) {
        CompileResult compiled = AnimGraphCompiler.compile(ir);
        if (!compiled.success()) {
            throw new IllegalStateException(compiled.report().toString());
        }
        Map<String, Clip> clips = Map.of("walk", constX("walk", "root", 5f));
        return AnimGraphBinding.bind(compiled.graph(), skeleton, clips::get).newInstance();
    }

    private static ESObject rigged(String name, Skeleton skeleton, String blueprint) {
        ESObject root = new ESObject(name);
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObject(skeleton.joint(i).name());
            int parent = skeleton.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bones[i]);
        }
        AnimationBlueprintComponent abp = root.addComponent(new AnimationBlueprintComponent());
        abp.setSkeletonRef("estest:cx_skeleton");
        abp.setRootBone(bones[0]);
        abp.setBones(bones);
        abp.setBlueprintRef(blueprint);
        return root;
    }

    private static ESObject overlayPrefab(String name, String blueprint) {
        ESObject root = new ESObject(name);
        root.addComponent(new AnimLayerOverlayComponent()).setBlueprintRef(blueprint);
        return root;
    }

    /** Runs {@code body} with the layer fixture's assets installed and its prefabs registered, then takes them away. */
    private static void withLayerFixture(Runnable body) {
        withLayerFixture(new Clip[] {constX("high", "spine", 9f)}, body);
    }

    /** The same, with the clip {@link #HIGH_BP} plays in {@code high}: another put there is that clip saved again. */
    private static void withLayerFixture(Clip[] high, Runnable body) {
        Skeleton skeleton = skeleton();
        BlueprintJavaUpdates.register(
                MAIN_UPDATE,
                () -> (inst, dt) -> {},
                List.of(new BlueprintJavaUpdates.Variable("MoveSpeed", VarType.FLOAT)));
        ESAssets previous = ESAssets.server();
        List<ResourceLocation> prefabs = List.of(BODY, LOW, HIGH, TRAIL, ARMED_WEAPON, MOVER, WATCHER);
        prefabs.forEach(Prefabs::unregister);
        Prefabs.register(BODY, () -> rigged("Body", skeleton, MAIN_BP));
        Prefabs.register(LOW, () -> overlayPrefab("Low", LOW_BP));
        Prefabs.register(HIGH, () -> overlayPrefab("High", HIGH_BP));
        Prefabs.register(TRAIL, () -> overlayPrefab("Trail", TRAIL_BP));
        Prefabs.register(ARMED_WEAPON, () -> {
            ESObject root = rigged("Weapon", skeleton, MAIN_BP);
            root.addComponent(new AnimLayerOverlayComponent()).setBlueprintRef(HIGH_BP);
            return root;
        });
        Prefabs.register(MOVER, () -> {
            ESObject root = new ESObject("Mover");
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        Prefabs.register(WATCHER, () -> {
            ESObject root = new ESObject("Watcher");
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        try {
            ESAssets.installServer(ESAssets.builder()
                    .put(ESAssetKinds.SKELETON, "estest:cx_skeleton", skeleton)
                    .put(ESAssetKinds.CLIP, "walk", constX("walk", "root", 5f))
                    .put(ESAssetKinds.CLIP, "low", constX("low", "spine", 2f))
                    .source(AssetSource.of(ESAssetKinds.CLIP, ref -> "high".equals(ref) ? high[0] : null))
                    .put(ESAssetKinds.CLIP, "trail", trail())
                    .put(ESAssetKinds.BLUEPRINT, MAIN_BP, blueprintAsset(mainIr(), List.of(MAIN_UPDATE.toString())))
                    .put(ESAssetKinds.BLUEPRINT, LOW_BP, blueprintAsset(overlayIr("low", false), List.of()))
                    .put(ESAssetKinds.BLUEPRINT, HIGH_BP, blueprintAsset(overlayIr("high", false), List.of()))
                    .put(ESAssetKinds.BLUEPRINT, TRAIL_BP, blueprintAsset(overlayIr("trail", false), List.of()))
                    .build());
            body.run();
        } finally {
            ESAssets.installServer(previous);
            prefabs.forEach(Prefabs::unregister);
        }
    }

    private static AnimationBlueprintComponent bodyBlueprint(LivingEntity host) {
        ESLevelRuntime.tick(host);
        return ESEntityRuntime.instance(host, ESMount.BODY).root().getComponent(AnimationBlueprintComponent.class);
    }

    /** One tick for the mounts, a frame for the pose (twice: an overlay is gathered, then linked), then the joint. */
    private static float poseX(LivingEntity host, AnimationBlueprintComponent abp, int joint) {
        ESLevelRuntime.tick(host);
        frameThenTick(host);
        frameThenTick(host);
        return abp.animationPose().tx(joint);
    }

    /** What a client watching {@code from} is sent of it, read into {@code to}. */
    private static void tellNet(ESComponent from, ESComponent to) {
        var schema = from.stateSchema();
        long mask = from.watcherMask(schema);
        ESStateBytes bytes = new ESStateBytes();
        schema.write(from, mask, bytes);
        schema.read(to, mask, ESStateBytes.reading(bytes.toByteArray()));
    }

    private static NodeModel readMain(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            String variable,
            float y) {
        NodeModel read = GraphAuthoring.addNode(model, EsEventNodes.GetMainVariable.class, new Vector2f(100, y));
        GraphAuthoring.setOption(read, EsEventNodes.GetMainVariable.BLUEPRINT_OPTION, MAIN_BP);
        GraphAuthoring.setOption(read, EsEventNodes.GetMainVariable.VARIABLE_OPTION, variable);
        return read;
    }

    private record Grants(ResourceLocation weapon, AbilityDef setAbility, AbilityDef rowAbility, AtomicInteger ends) {
        void close() {
            Prefabs.unregister(weapon);
        }
    }

    /**
     * A weapon granting an attribute set (stamina, and health, which the body has already), an ability set (an ability
     * and a lasting effect) and one ability of its own.
     */
    private static Grants grants() {
        AtomicInteger ends = new AtomicInteger();
        AttributeSets.register(AttributeSetDef.of(
                "estest:cx_stamina_set",
                AttributeDef.atLeast(STAMINA, 30f, 0f),
                AttributeDef.atLeast(AttributeSets.HEALTH, 99f, 0f)));
        AbilityDef setAbility = GameplayAbilities.register(
                "estest:cx_set_ability",
                AbilitySettings.of(
                        GameplayTagContainer.of(GameplayTag.of("estest.cx.granted")), null, null, null, null, "", ""),
                () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {}

                    @Override
                    public void onEnd(AbilityActivation run, boolean cancelled) {
                        ends.incrementAndGet();
                    }
                });
        AbilityDef rowAbility =
                GameplayAbilities.register("estest:cx_row_ability", AbilitySettings.NONE, () -> new GameplayAbility() {
                    @Override
                    public void onActivate(AbilityActivation run) {}
                });
        EffectDef lasting = GameplayEffects.register(
                EffectDef.builder("estest:cx_lasting").lasting(60f).build());
        AbilitySetDef set = AbilitySets.register(
                "estest:cx_weapon_set",
                new AbilitySetDef(
                        "estest:cx_weapon_set",
                        List.of(new AbilitySetDef.Entry(setAbility.id(), AbilitySpec.NO_INPUT)),
                        List.of(new EffectEntry(lasting.id(), List.of()))));
        ResourceLocation weapon = id("cx_granting_weapon");
        Prefabs.unregister(weapon);
        Prefabs.register(weapon, () -> {
            ESObject root = new ESObject("Weapon");
            AbilityGrantComponent grant = root.addComponent(new AbilityGrantComponent());
            grant.setAttributeSetRefs(List.of("estest:cx_stamina_set"));
            grant.setAbilitySetRefs(List.of(set.id()));
            grant.setAbilityEntries(List.of(new AbilitySetDef.Entry(rowAbility.id(), AbilitySpec.NO_INPUT)));
            return root;
        });
        return new Grants(weapon, setAbility, rowAbility, ends);
    }

    private static final String AMMO = "estest:cx_ammo";
    private static final String AMMO_SET = "estest:cx_ammo_set";

    private record Kit(AbilitySetDef set, ResourceLocation weapon) {
        void close() {
            Prefabs.unregister(weapon);
        }
    }

    /**
     * An ability set carrying an attribute set (ammunition at 6, and health, which the body has) and a lasting effect
     * adding 4 to the ammunition, and a weapon granting it.
     */
    private static Kit kit() {
        AttributeSets.register(AttributeSetDef.of(
                AMMO_SET, AttributeDef.atLeast(AMMO, 6f, 0f), AttributeDef.atLeast(AttributeSets.HEALTH, 99f, 0f)));
        EffectDef loaded = GameplayEffects.register(EffectDef.builder("estest:cx_loaded")
                .infinite()
                .modifier(EffectModifier.of(AMMO, ModOp.ADD_BASE, 4f))
                .build());
        AbilitySetDef set = AbilitySets.register(
                "estest:cx_kit",
                new AbilitySetDef(
                        "estest:cx_kit",
                        List.of(),
                        List.of(new EffectEntry(loaded.id(), List.of())),
                        List.of(AMMO_SET)));
        ResourceLocation weapon = id("cx_kit_weapon");
        Prefabs.unregister(weapon);
        Prefabs.register(weapon, () -> {
            ESObject root = new ESObject("Weapon");
            root.addComponent(new AbilityGrantComponent()).setAbilitySetRefs(List.of(set.id()));
            return root;
        });
        return new Kit(set, weapon);
    }

    private static AbilitySpec findSpec(AbilitySystemComponent asc, AbilityDef def) {
        for (AbilitySpec spec : asc.abilities()) {
            if (spec.def().equals(def)) {
                return spec;
            }
        }
        return null;
    }

    private static ServerPlayer player(GameTestHelper helper, double x) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(x, 2, 1.5)));
        // a mount is sent to the player and to every player tracking it, mock players included, whose connections take
        // no attachments until told they do (as DefaultPlayerBodyGameTest)
        for (ServerPlayer each : helper.getLevel().getServer().getPlayerList().getPlayers()) {
            ChannelAttributes.getOrCreateCommonChannels(each.connection.getConnection(), ConnectionProtocol.PLAY)
                    .add(SyncAttachmentsPayload.TYPE.id());
        }
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        IESEntity body = IESEntity.of(player);
        for (ESMount mount : List.copyOf(body.esMounts())) {
            body.removeESMount(mount.id());
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void same(GameTestHelper helper, String what, LivingEntity worn, LivingEntity plain) {
        assertEq(
                helper,
                "⭐ " + what + ": the same health as a player not wearing it",
                plain.getHealth(),
                worn.getHealth(),
                EPS);
    }

    private static boolean differs(LocalPose a, LocalPose b, int joint) {
        Quaternionf qa = a.getRotation(joint, new Quaternionf());
        Quaternionf qb = b.getRotation(joint, new Quaternionf());
        return Math.abs(qa.dot(qb)) < 0.9999f;
    }

    /** The built-in player's blueprint, compiled and bound with its own clips and the few a test adds. */
    private record PlayerGraph(AnimGraphBinding binding, Skeleton skeleton, Function<String, Clip> clips) {

        AnimGraphInstance fresh(int base, boolean leftHanded) {
            AnimGraphInstance instance = binding.newInstance();
            instance.setMontagePlayer(new MontagePlayer(clips::apply));
            set(instance, VanillaPlayerAnimUpdate.BASE, base);
            set(instance, VanillaPlayerAnimUpdate.SPEED, 3f);
            set(instance, VanillaPlayerAnimUpdate.RATE, 1f);
            set(instance, VanillaPlayerAnimUpdate.ACTION_RATE, 1f);
            set(instance, VanillaPlayerAnimUpdate.RIGHT_WEIGHT, 1f);
            set(instance, VanillaPlayerAnimUpdate.LEFT_WEIGHT, 1f);
            set(instance, VanillaPlayerAnimUpdate.HEAD_WEIGHT, 1f);
            set(instance, VanillaPlayerAnimUpdate.HEAD_YAW, 0f, 30f, 0f);
            set(instance, VanillaPlayerAnimUpdate.CAPE_OFFSET, 0f, CAPE_OFFSET_Y, 0f);
            set(instance, VanillaPlayerAnimUpdate.LEFT_HANDED, leftHanded ? 1f : 0f);
            return instance;
        }

        LocalPose pose(int base, boolean leftHanded, @javax.annotation.Nullable AnimGraphInstance overlay) {
            AnimGraphInstance instance = fresh(base, leftHanded);
            if (overlay != null && instance.linkLayers(overlay) == 0) {
                throw new IllegalStateException("the overlay linked nothing");
            }
            return run(instance);
        }

        LocalPose montagePose(int base, String slot) {
            AnimGraphInstance instance = fresh(base, false);
            Montage montage = montage("estest:cx_" + slot, slot, "estest:cx_turn");
            instance.montages().play(montage, 1f, 0f, true);
            return run(instance);
        }

        private LocalPose run(AnimGraphInstance instance) {
            instance.update(0f);
            for (int i = 0; i < 4; i++) {
                if (instance.montages() != null) {
                    instance.montages().advance(0.05f);
                    instance.montages().snapshotForEvaluation();
                }
                instance.update(0.05f);
            }
            LocalPose pose = new LocalPose(skeleton.jointCount());
            instance.evaluate(pose);
            return pose;
        }

        /** An overlay implementing {@code layer} (with or without its input) by playing {@code clip}. */
        AnimGraphInstance overlay(String layer, boolean takesPose, String clip) {
            return overlay(layer, takesPose, clip, IRLayerBlend.NONE);
        }

        /** The same, fading in and out as {@code blend} says when it is linked and unlinked. */
        AnimGraphInstance overlay(String layer, boolean takesPose, String clip, IRLayerBlend blend) {
            List<IRNode> nodes = new ArrayList<>();
            List<IRWire> wires = new ArrayList<>();
            IRNode player = node(nodes, NodeTypeIds.SEQUENCE_PLAYER, Map.of("clip", clip));
            IRNode out = node(nodes, NodeTypeIds.OUTPUT_POSE, Map.of());
            wires.add(new IRWire(player.id(), "pose", out.id(), "result"));
            IRGraph body = new IRGraph(IRGraph.CURRENT_VERSION, IRGraph.LAYER, nodes, wires, List.of(), Map.of());
            List<IRNode> mainNodes = new ArrayList<>();
            node(mainNodes, NodeTypeIds.OUTPUT_POSE, Map.of());
            IRGraph ir = new IRGraph(
                    IRGraph.CURRENT_VERSION,
                    IRGraph.ANIMGRAPH,
                    mainNodes,
                    List.of(),
                    List.of(),
                    Map.of(IRGraph.layerKey(layer), body),
                    RootMotionMode.DEFAULT,
                    List.of(new IRLayer(layer, takesPose ? List.of(PlayerAnimLayers.IN_POSE) : List.of(), blend)));
            CompileResult compiled = AnimGraphCompiler.compile(ir);
            if (!compiled.success()) {
                throw new IllegalStateException(compiled.report().toString());
            }
            return AnimGraphBinding.bind(compiled.graph(), skeleton, clips::apply)
                    .newInstance();
        }

        private static void set(AnimGraphInstance instance, String name, float... values) {
            int slot = instance.paramIndex(name);
            for (int i = 0; slot >= 0 && i < values.length; i++) {
                instance.setParamRaw(slot + i, values[i]);
            }
        }
    }

    private static PlayerGraph playerGraph(GameTestHelper helper, AnimationBlueprint blueprint) {
        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        CompileResult compiled = AnimGraphCompiler.compile(AnimGraphIRCodec.read(asset.getCompound("ir")));
        assertTrue(helper, "the player's blueprint compiles: " + compiled.report(), compiled.success());
        Skeleton skeleton = PlayerModelAssets.INSTANCE.skeleton();
        Map<String, Clip> ours = Map.of(
                "estest:cx_idle_pose", turnedX("estest:cx_idle_pose", 0.8f, "upper_leg_l", "upper_leg_r"),
                "estest:cx_grip", turnedX("estest:cx_grip", -1.1f, "upper_arm_r", "upper_arm_l"),
                "estest:cx_whole_body", turnedX("estest:cx_whole_body", 0.9f, "hips", "spine", "upper_leg_l"),
                "estest:cx_turn", turnedX("estest:cx_turn", 1.2f, "upper_arm_r", "head", "upper_leg_l"));
        Function<String, Clip> clips =
                ref -> ours.containsKey(ref) ? ours.get(ref) : ESAssets.server().get(ESAssetKinds.CLIP, ref);
        AnimGraphBinding binding =
                AnimGraphBinding.bind(compiled.graph(), skeleton, clips::apply, ref -> ESAssets.server()
                        .get(ESAssetKinds.BLEND_SPACE, ref));
        assertTrue(
                helper,
                "every clip of the player's found: " + binding.diagnostics(),
                binding.diagnostics().isEmpty());
        return new PlayerGraph(binding, skeleton, clips);
    }
}
