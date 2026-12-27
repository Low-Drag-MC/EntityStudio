package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Bodies in the level before their first tick (doc 97): their trees built and their volumes in, nothing of them run,
 * told, saved or sent, until they tick. A chunk next to a forced one is the case: loaded, its entities tracked, and not
 * ticked, as everything between the simulation distance and the view distance is.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StandByGameTest {

    private static final String BATCH = "es_stand_by";
    /** One each for those that reload the level's prefabs, which drops every tree in it. */
    private static final String RELOADS = "es_stand_by_reload";

    private static final String RELOADS_TOO = "es_stand_by_reload_floor";

    /** Forty blocks across, its top a block above where its body stands. */
    private static final ResourceLocation FLOOR = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_floor");
    /** The same three blocks higher over its body. */
    private static final ResourceLocation HIGHER = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_higher");
    /** The same twenty blocks under its body: which is loaded, and ticks, after what stands on it. */
    private static final ResourceLocation SUNK = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_sunk");

    private static final ResourceLocation FALLER = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_faller");
    /** One whose mover lets it tip. */
    private static final ResourceLocation TIPPER = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_tipper");

    private static final ResourceLocation WATCHER = ResourceLocation.fromNamespaceAndPath("estest", "stand_by_watcher");

    static {
        ESComponents.register(ESComponentType.of(Witness.TYPE, Witness::new));
        Prefabs.register(FLOOR, () -> floor(0f));
        Prefabs.register(HIGHER, () -> floor(3f));
        Prefabs.register(SUNK, () -> floor(-20f));
        Prefabs.register(FALLER, () -> {
            ESObject root = new ESObject("faller");
            root.addComponent(new CharacterMovementComponent());
            return root;
        });
        Prefabs.register(TIPPER, () -> {
            ESObject root = new ESObject("tipper");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            mover.settings().get(CharacterMovementSettings.TYPE).shouldRemainVertical = false;
            root.addComponent(mover);
            return root;
        });
        Prefabs.register(WATCHER, () -> {
            ESObject root = new ESObject("watcher");
            root.addComponent(new Witness());
            AIPerceptionComponent eyes = new AIPerceptionComponent();
            eyes.configureSense(new SightSenseConfig());
            root.addComponent(eyes);
            return root;
        });
    }

    private StandByGameTest() {}

    /** Says what has been done to it, and holds a number that is saved and sent. */
    static final class Witness extends ESComponent {
        static final String TYPE = "estest:stand_by_witness";

        int enabled;
        int begun;
        int ticks;
        int held;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(Witness.class)
                    .varInt(
                            "held",
                            ESStateField.NET | ESStateField.SAVE,
                            probe -> probe.held,
                            (probe, next) -> probe.held = next);
        }

        void hold(int value) {
            held = value;
            markStateDirty();
        }

        @Override
        public void onEnable() {
            enabled++;
        }

        @Override
        public void onBeginPlay() {
            begun++;
        }

        @Override
        public void updateTick(float deltaSeconds) {
            ticks++;
        }
    }

    private static ESObject floor(float up) {
        ESObject root = new ESObject("floor");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(20f, 0.5f, 4f);
        collider.offset().set(0f, 0.5f + up, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        root.addComponent(collider);
        root.addComponent(new Witness());
        return root;
    }

    /** Two chunks far from everything, side by side: {@code ticking} is forced, {@code beside} is loaded by it alone. */
    private record Ground(ServerLevel level, ChunkPos ticking, ChunkPos beside, int y) {

        static Ground of(GameTestHelper helper, int apart) {
            BlockPos far = helper.absolutePos(new BlockPos(0, 60, 0)).offset(0, 0, 3072 + 128 * apart);
            ChunkPos ticking = new ChunkPos(far);
            return new Ground(helper.getLevel(), ticking, new ChunkPos(ticking.x + 1, ticking.z), far.getY());
        }

        void force(ChunkPos chunk, boolean on) {
            level.setChunkForced(chunk.x, chunk.z, on);
        }

        Vec3 in(ChunkPos chunk) {
            return new Vec3(chunk.getMinBlockX() + 8.5, y, chunk.getMinBlockZ() + 8.5);
        }

        boolean ticks(ChunkPos chunk) {
            return level.isPositionEntityTicking(BlockPos.containing(in(chunk)));
        }

        /** Its mounts on it as it comes in, as one read from disk. */
        StudioEntity put(ResourceLocation prefab, Vec3 at) {
            StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(level);
            body.setPos(at);
            body.setPrefabRef(prefab);
            level.addFreshEntity(body);
            return body;
        }
    }

    @Nullable
    private static PrefabInstance treeOf(StudioEntity body) {
        return ESEntityRuntime.instance(body, ESMount.BODY);
    }

    private static <T extends ESComponent> T part(StudioEntity body, Class<T> type) {
        PrefabInstance tree = treeOf(body);
        T part = tree == null ? null : tree.root().getComponentInChildren(type);
        if (part == null) {
            // the test's failure, not the server's crash
            throw new GameTestAssertException("no " + type.getSimpleName() + " on " + body);
        }
        return part;
    }

    private static boolean standsBy(StudioEntity body) {
        PrefabInstance tree = treeOf(body);
        return tree != null && tree.isStandingBy();
    }

    /**
     * A floor whose body is loaded and not ticked is stood on, and nothing else of it has happened: no Begin Play, no
     * tick, no listener told, nothing it would save or send. Moved, given another prefab or reloaded, it is where and
     * what it is now. Once it ticks it is a body like any, told of once; gone, nothing of it is left.
     */
    @GameTest(template = "empty", batch = RELOADS, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aFloorIsStoodOnBeforeItsBodyTicks(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Ground ground = Ground.of(helper, 0);
        ServerLevel level = ground.level();
        StudioEntity[] floor = new StudioEntity[1];
        StudioEntity[] faller = new StudioEntity[1];
        List<String> told = new ArrayList<>();
        ground.force(ground.ticking(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "one chunk ticks", ground.ticks(ground.ticking())))
                .thenExecute(() -> {
                    floor[0] = ground.put(FLOOR, ground.in(ground.beside()));
                    EntityLifecycle.ON_MOUNT_BUILT.listen(floor[0], built -> told.add("built"));
                    EntityLifecycle.ON_MOUNT_RELEASED.listen(floor[0], gone -> told.add("released"));
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ built, to stand by", standsBy(floor[0])))
                .thenExecute(() -> {
                    assertTrue(helper, "the chunk beside it does not tick", !ground.ticks(ground.beside()));
                    assertTrue(
                            helper,
                            "⭐ its volume in the level",
                            part(floor[0], ColliderComponent.class).isInWorld());
                    // over the ticking half of it, a block up
                    faller[0] = ground.put(FALLER, ground.in(ground.ticking()).add(0, 2, 0));
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ stood on", ground.y() + 1.0, faller[0].getY(), 0.1);
                    Witness witness = part(floor[0], Witness.class);
                    assertEq(helper, "switched on once", 1, witness.enabled);
                    assertEq(helper, "⭐ not begun", 0, witness.begun);
                    assertEq(helper, "⭐ not ticked", 0, witness.ticks);
                    assertTrue(helper, "⭐ nobody told: " + told, told.isEmpty());
                    assertTrue(
                            helper,
                            "⭐ nothing it would save",
                            floor[0].getExistingDataOrNull(ESAttachments.STATE) == null);
                    assertTrue(helper, "⭐ nothing it would send", ESStateSync.fullMessage(floor[0]) == null);
                    floor[0].setPos(floor[0].position().add(0, 2, 0));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ moved, its volume is where it is",
                            ground.y() + 2.5,
                            part(floor[0], ColliderComponent.class).worldPositionAbsolute().y,
                            1e-3);
                    floor[0].setPrefabRef(HIGHER);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ given another prefab, that one's is there",
                            ground.y() + 5.5,
                            part(floor[0], ColliderComponent.class).worldPositionAbsolute().y,
                            1e-3);
                    assertTrue(helper, "still nobody told: " + told, standsBy(floor[0]) && told.isEmpty());
                    PrefabInstance was = treeOf(floor[0]);
                    ESLevelRuntime.reloadPrefabs(level);
                    assertTrue(helper, "dropped for a reload", was.isDestroyed() && treeOf(floor[0]) == null);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ reloaded, built again",
                            standsBy(floor[0])
                                    && part(floor[0], ColliderComponent.class).isInWorld());
                    ground.force(ground.beside(), true);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "it ticks", !standsBy(floor[0]) && part(floor[0], Witness.class).ticks > 2))
                .thenExecute(() -> {
                    Witness witness = part(floor[0], Witness.class);
                    assertEq(helper, "⭐ switched on once, not again", 1, witness.enabled);
                    assertEq(helper, "⭐ begun once", 1, witness.begun);
                    assertEq(helper, "⭐ told of once", List.of("built"), told);
                    assertTrue(
                            helper,
                            "⭐ saved from here on",
                            floor[0].getExistingDataOrNull(ESAttachments.STATE) != null);
                    ColliderComponent volume = part(floor[0], ColliderComponent.class);
                    floor[0].discard();
                    faller[0].discard();
                    assertTrue(helper, "⭐ gone, its volume with it", !volume.isInWorld());
                    assertTrue(helper, "⭐ and its trees", ESEntityRuntime.of(floor[0]) == null);
                    ground.force(ground.beside(), false);
                    ground.force(ground.ticking(), false);
                })
                .thenSucceed();
    }

    /**
     * A body read from disk together with the floor it stands on, and before it, never falls: every body of the batch
     * is in the level before the first of them moves. Nor when a reload drops and builds again all there is.
     */
    @GameTest(template = "empty", batch = RELOADS_TOO, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aBodyLoadedWithItsFloorNeverFalls(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Ground ground = Ground.of(helper, 4);
        ServerLevel level = ground.level();
        StudioEntity[] bodies = new StudioEntity[2];
        double[] stood = new double[1];
        ground.force(ground.ticking(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks(ground.ticking())))
                .thenExecute(() -> {
                    bodies[0] = ground.put(SUNK, ground.in(ground.ticking()).add(0, 20, 0));
                    bodies[1] = ground.put(FALLER, ground.in(ground.ticking()).add(0, 1.5, 0));
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    stood[0] = bodies[1].getY();
                    assertEq(helper, "stands on it", ground.y() + 1.0, stood[0], 0.1);
                    ground.force(ground.ticking(), false);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "both unloaded", bodies[0].isRemoved() && bodies[1].isRemoved()))
                .thenExecuteAfter(2, () -> ground.force(ground.ticking(), true))
                .thenWaitUntil(() -> {
                    for (int i = 0; i < bodies.length; i++) {
                        bodies[i] =
                                level.getEntity(bodies[i].getUUID()) instanceof StudioEntity back ? back : bodies[i];
                        assertTrue(helper, "loaded again", !bodies[i].isRemoved());
                    }
                })
                .thenExecuteFor(
                        20,
                        () -> assertEq(helper, "⭐ stands, from its first tick on", stood[0], bodies[1].getY(), 0.01))
                .thenExecute(() -> {
                    assertTrue(helper, "and it did tick", treeOf(bodies[1]) != null && !standsBy(bodies[1]));
                    ESLevelRuntime.reloadPrefabs(level);
                    assertTrue(helper, "dropped", treeOf(bodies[0]) == null && treeOf(bodies[1]) == null);
                })
                .thenExecuteFor(5, () -> assertEq(helper, "⭐ nor falls for a reload", stood[0], bodies[1].getY(), 0.01))
                .thenExecute(() -> {
                    assertTrue(helper, "built again", treeOf(bodies[1]) != null && !standsBy(bodies[1]));
                    for (StudioEntity body : bodies) {
                        body.discard();
                    }
                    ground.force(ground.ticking(), false);
                })
                .thenSucceed();
    }

    /**
     * A body unloaded, loaded where nothing ticks, and unloaded again keeps what it was saved with: what stands by for
     * it is its prefab's, and is not saved over it. Loaded where it ticks, it has it back.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatNeverTickedIsSavedAsItWasRead(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 1);
        ServerLevel level = ground.level();
        StudioEntity[] body = new StudioEntity[1];
        UUID[] id = new UUID[1];
        CompoundTag[] state = new CompoundTag[1];
        ground.force(ground.beside(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks(ground.beside())))
                .thenExecute(() -> {
                    body[0] = ground.put(FLOOR, ground.in(ground.beside()));
                    id[0] = body[0].getUUID();
                })
                .thenWaitUntil(() -> assertTrue(helper, "it ticks", part(body[0], Witness.class).ticks > 1))
                .thenExecute(() -> {
                    part(body[0], Witness.class).hold(7);
                    state[0] = stateOf(body[0]);
                    ground.force(ground.beside(), false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "unloaded", body[0].isRemoved()))
                .thenExecuteAfter(2, () -> ground.force(ground.ticking(), true))
                .thenWaitUntil(() -> {
                    body[0] = level.getEntity(id[0]) instanceof StudioEntity back ? back : body[0];
                    assertTrue(helper, "loaded beside what ticks", !body[0].isRemoved() && standsBy(body[0]));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(helper, "and not ticked", standsBy(body[0]) && !ground.ticks(ground.beside()));
                    assertEq(helper, "its prefab's number stands by", 0, part(body[0], Witness.class).held);
                    assertEq(helper, "⭐ saved as it was read", state[0], stateOf(body[0]));
                    ground.force(ground.ticking(), false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "unloaded again", body[0].isRemoved()))
                .thenExecuteAfter(2, () -> ground.force(ground.beside(), true))
                .thenWaitUntil(() -> {
                    body[0] = level.getEntity(id[0]) instanceof StudioEntity back ? back : body[0];
                    assertTrue(
                            helper,
                            "loaded where it ticks",
                            !body[0].isRemoved() && treeOf(body[0]) != null && part(body[0], Witness.class).ticks > 2);
                })
                .thenExecute(() -> {
                    assertEq(helper, "⭐ its own number back", 7, part(body[0], Witness.class).held);
                    body[0].discard();
                    ground.force(ground.beside(), false);
                })
                .thenSucceed();
    }

    /**
     * Whoever asks a body standing by which way it faces and where it is hears what the body does, though its mover, which
     * answers for it, has not begun; turned and moved meanwhile, what it does now; and it begins as it stands.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyStandingByFacesTheWayItWasPut(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 3);
        StudioEntity[] body = new StudioEntity[1];
        StudioEntity[] tipped = new StudioEntity[1];
        ground.force(ground.ticking(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "one chunk ticks", ground.ticks(ground.ticking())))
                .thenExecute(() -> {
                    body[0] = ground.put(FALLER, ground.in(ground.beside()));
                    body[0].setYRot(90f);
                    tipped[0] = ground.put(TIPPER, ground.in(ground.beside()).add(0, 0, 4));
                })
                .thenWaitUntil(() -> assertTrue(helper, "stands by", standsBy(body[0])))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ the way it was put", 90f, Simulations.yawOf(body[0]), 1e-3f);
                    body[0].setYRot(-45f);
                    body[0].setPos(body[0].position().add(1, 0, 0));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    CharacterMovementComponent mover = part(body[0], CharacterMovementComponent.class);
                    assertEq(helper, "⭐ turned since", -45f, Simulations.yawOf(body[0]), 1e-3f);
                    assertEq(
                            helper, "⭐ and moved", body[0].getX(), mover.state().locationX(), 1e-6);
                    // as an editor's tools put one: through its mover
                    Simulations.moveTo(body[0], body[0].position(), 135f, 0f);
                    assertTrue(helper, "the other stands by too", standsBy(tipped[0]));
                    Simulations.moveTo(tipped[0], tipped[0].position(), 45f, 25f);
                    ground.force(ground.beside(), true);
                })
                .thenWaitUntil(() -> assertTrue(helper, "it ticks", !standsBy(body[0])))
                .thenIdle(3)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ begun as it stood", 135f, Simulations.yawOf(body[0]), 1e-3f);
                    assertEq(helper, "⭐ and tipped as it was put", 25f, Simulations.pitchOf(tipped[0]), 1e-3f);
                    tipped[0].discard();
                    CharacterMovementComponent mover = part(body[0], CharacterMovementComponent.class);
                    mover.state().roll = 20f;
                    mover.setEnabled(false);
                    mover.setEnabled(true);
                    assertEq(helper, "⭐ off and on again, it leans as it did", 20f, mover.state().roll, 1e-3f);
                    body[0].discard();
                    ground.force(ground.beside(), false);
                    ground.force(ground.ticking(), false);
                })
                .thenSucceed();
    }

    private static CompoundTag stateOf(StudioEntity body) {
        return ESGameTestHelpers.savedState(body.saveWithoutId(new CompoundTag()))
                .copy();
    }

    /** What costs its level a turn every tick waits for the body to tick: a listener of the senses. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyStandingByListensForNothing(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 2);
        StudioEntity[] body = new StudioEntity[1];
        ground.force(ground.ticking(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "one chunk ticks", ground.ticks(ground.ticking())))
                .thenExecute(() -> body[0] = ground.put(WATCHER, ground.in(ground.beside())))
                .thenWaitUntil(() -> assertTrue(helper, "stands by", standsBy(body[0])))
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ no listener", !listens(ground.level(), body[0]));
                    ground.force(ground.beside(), true);
                })
                .thenWaitUntil(() -> assertTrue(helper, "it ticks", part(body[0], Witness.class).ticks > 0))
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ a listener once it ticks", listens(ground.level(), body[0]));
                    body[0].discard();
                    ground.force(ground.beside(), false);
                    ground.force(ground.ticking(), false);
                })
                .thenSucceed();
    }

    /** Killed before it ticks, a body whose ability system gives way — to nobody — still has its death told. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyStandingByDiesAsAnyDoes(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 5);
        IronGolem golem = EntityType.IRON_GOLEM.create(ground.level());
        golem.setPos(ground.in(ground.beside()));
        IESEntity.of(golem).addESMount(new ESMount(DefaultMounts.DEFAULT_ID, BodyPresets.POISE, ESMountFlags.FALLBACK));
        ground.force(ground.ticking(), true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "one chunk ticks", ground.ticks(ground.ticking())))
                .thenExecute(() -> ground.level().addFreshEntity(golem))
                .thenWaitUntil(() -> {
                    PrefabInstance tree = ESEntityRuntime.instance(golem, DefaultMounts.DEFAULT_ID);
                    assertTrue(helper, "stands by", tree != null && tree.isStandingBy());
                })
                .thenExecute(() -> {
                    List<GameplayEventData> deaths = new ArrayList<>();
                    AbilitySystems.of(golem).addEventListener(EsGameplayTags.EVENT_DEATH, deaths::add);
                    golem.hurt(golem.damageSources().generic(), 100_000f);
                    assertTrue(helper, "it is dead", golem.isDeadOrDying());
                    assertEq(helper, "⭐ and its death told", 1, deaths.size());
                    golem.discard();
                    ground.force(ground.ticking(), false);
                })
                .thenSucceed();
    }

    private static boolean listens(ServerLevel level, StudioEntity body) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        return system != null && system.listener(part(body, AIPerceptionComponent.class)) != null;
    }
}
