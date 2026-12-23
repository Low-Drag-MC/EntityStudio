package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.*;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Giving an entity a mover, the way the framework works: attach a prefab that has one.
 *
 * <p>A mover is a component on a prefab, and an entity has one because something attached that prefab — true of a
 * boss, a player and a vanilla pig. The movement profile this replaced was a registry id in a field only
 * {@code StudioEntity} had, which made "which things can move" a question about our class hierarchy.
 *
 * <p>The prefab is served from an in-memory library ({@link ESAssets}) rather than a file because a GameTest has no
 * project folder. A real one comes out of the library the same way.
 */
public final class MoverPrefabs {

    /** The reference the mover prefab is served under. */
    public static final ResourceLocation REF = ResourceLocation.fromNamespaceAndPath("estest", "mover");
    /** The mount id it is attached with. */
    public static final String MOUNT = "body";

    private MoverPrefabs() {}

    /**
     * Attaches a prefab carrying a mover, and hands back the live component.
     *
     * <p>{@code ESMountFlags.CONTROL} because this prefab is the entity's movement: without it the prefab is
     * decoration, and its mover observes the entity instead of moving it.
     *
     * @param tune runs on the component before it is attached — where a test says what it is testing
     *             (a walk speed, a mode, a backend)
     * @return the mover now attached, or null if the tree did not build
     */
    @Nullable
    public static CharacterMovementComponent give(Entity entity, Consumer<CharacterMovementComponent> tune) {
        return give(entity, ESMountFlags.CONTROL_ONLY, tune);
    }

    /**
     * The same, under whatever {@link ESMountFlags} the test is about: a parameter rather than near-identical
     * helpers, because the flags are what a mount test varies.
     */
    public static CharacterMovementComponent give(Entity entity, int flags, Consumer<CharacterMovementComponent> tune) {
        install(tune);
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, flags));
        // the tree is built by the entity tick; a test that wants the mover in the same breath as
        // asking for it should not have to know that
        ESLevelRuntime.tick(entity);
        return ESEntityRuntime.mover(entity) instanceof CharacterMovementComponent character ? character : null;
    }

    /** The same at default settings. */
    @Nullable
    public static CharacterMovementComponent give(Entity entity) {
        return give(entity, mover -> {});
    }

    /**
     * The controller steering this entity — Unreal's {@code GetController}, and where the two input locks are.
     * Through {@code drivingController} rather than off the tree the test built: that is the lookup production uses,
     * so a test reaching the locks proves the lookup reaches them too.
     */
    @Nullable
    public static ControllerComponent controller(Entity entity) {
        return ESEntityRuntime.drivingController(entity);
    }

    /**
     * Attaches the same prefab as decoration — no {@code ESMountFlags.CONTROL} — so its mover watches the entity
     * instead of moving it.
     *
     * <p>Wings on a pig. The pig is already moved by its own AI on the server and by vanilla's interpolation on every
     * client, and a second thing pushing it is not an exception but an entity travelling at twice the speed it
     * animates at, with nothing logged.
     */
    @Nullable
    public static CharacterMovementComponent observe(Entity entity) {
        install(mover -> {});
        IESEntity.of(entity).addESMount(new ESMount("wings", REF, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(entity);
        return ESEntityRuntime.mover(entity) instanceof CharacterMovementComponent character ? character : null;
    }

    /**
     * Asks this entity's prefab to walk forward at {@code speed} blocks per second: a setting on a component that
     * produces intent, not (as before) a replicated tag on an entity class that turned it into intent itself.
     */
    public static void walk(Entity entity, float speed) {
        var walker = ESEntityRuntime.find(entity, WalkForwardComponent.class);
        if (walker == null) {
            throw new IllegalStateException("this entity carries no walk_forward component");
        }
        walker.setSpeed(speed);
    }

    /**
     * Attaches an arbitrary prefab as an entity's {@link ESMount#BODY} and hands back its tree.
     *
     * <p>The general form of the two above. A test that wants an entity carrying some component says what the prefab
     * holds and gets the live tree; there is no second route by which a component reaches an entity, and no test
     * should invent one.
     *
     * @param build makes the prefab's root, called once per instantiation
     */
    @Nullable
    public static PrefabInstance giveBody(Entity entity, Supplier<ESObject> build) {
        return giveBody(entity, ESMountFlags.CONTROL_ONLY, build);
    }

    /** The same, under whatever {@link ESMountFlags} the test is about — see {@link #give(Entity, int, Consumer)}. */
    @Nullable
    public static PrefabInstance giveBody(Entity entity, int flags, Supplier<ESObject> build) {
        return giveBody(entity, flags, ESAssets.NONE, build);
    }

    /**
     * The same, with a library behind the prefab — so the tree the entity ticks is also the tree that resolves the
     * test's assets. Re-adopting the root into a second {@code PrefabInstance} carrying the library instead gives a
     * tree {@code ESEntityRuntime} does not tick: its timers never advance and every latent node inside it waits for
     * ever, with no warning.
     */
    @Nullable
    public static PrefabInstance giveBody(Entity entity, int flags, ESAssets assets, Supplier<ESObject> build) {
        mountBody(entity, flags, assets, build);
        ESLevelRuntime.tick(entity);
        return ESEntityRuntime.instance(entity, MOUNT);
    }

    /** The same, standing by for its first tick (doc 97), which is the entity's own to come. */
    @Nullable
    public static PrefabInstance giveBodyStandingBy(
            Entity entity, int flags, ESAssets assets, Supplier<ESObject> build) {
        mountBody(entity, flags, assets, build);
        ESLevelRuntime.standByNow(entity);
        return ESEntityRuntime.instance(entity, MOUNT);
    }

    private static void mountBody(Entity entity, int flags, ESAssets assets, Supplier<ESObject> build) {
        ESAssets.installServer(ESAssets.builder()
                .source(onePrefab(ref -> build.get()))
                .source(ESGameTestHelpers.asSource(assets))
                .build());
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, flags));
    }

    /** The reference the nested prefab is served under. */
    public static final ResourceLocation NESTED_REF = ResourceLocation.fromNamespaceAndPath("estest", "nested");

    /**
     * Attaches a prefab that contains another prefab, each with a mover.
     *
     * <p>The nested one is placed into the outer template the way reading a prefab places the ones it
     * holds (doc 42 §4), so an instance carries both movers from the moment it exists.
     */
    @Nullable
    public static PrefabInstance giveNesting(Entity entity) {
        // One template per prefab, as a library hands out (AssetSource's identity contract): built
        // afresh on every ask, each would have new ids, and nothing could look an instance's object up
        // in its own template — which is how a live tree finds which prefab an object was nested from.
        Map<String, ESObject> templates = new HashMap<>();
        ESAssets.installServer(ESAssets.of(
                AssetSource.of(ESAssetKinds.PREFAB, ref -> templates.computeIfAbsent(ref, MoverPrefabs::nesting))));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return ESEntityRuntime.instance(entity, MOUNT);
    }

    /** An outer prefab carrying a mover and, on a socket, an occurrence of a second one. */
    @Nullable
    private static ESObject nesting(String ref) {
        if (REF.toString().equals(ref)) {
            ESObject root = new ESObject("Outer");
            root.addComponent(new CharacterMovementComponent());
            ESObject socket = new ESObject("socket");
            root.addChild(socket);
            PrefabUtility.instantiatePrefab(socket, NESTED_REF, id -> nesting(id.toString()));
            return root;
        }
        if (NESTED_REF.toString().equals(ref)) {
            ESObject root = new ESObject("Nested");
            root.addComponent(new CharacterMovementComponent());
            return root;
        }
        return null;
    }

    /** Points the server's library at {@link #source}. */
    private static void install(Consumer<CharacterMovementComponent> tune) {
        ESAssets.installServer(ESAssets.of(source(tune)));
    }

    /** {@link #REF} — an object carrying a movement component — for a test composing its own library. */
    public static AssetSource source(Consumer<CharacterMovementComponent> tune) {
        return onePrefab(ref -> {
            ESObject root = new ESObject();
            root.setName("Mover");
            CharacterMovementComponent mover = new CharacterMovementComponent();
            tune.accept(mover);
            root.addComponent(mover);
            // the stand-in for an AI, at zero until a test asks for a speed — see MoverPrefabs.walk
            root.addComponent(new WalkForwardComponent());
            // and whoever is steering it, Unreal's AController, where the input locks live (Unreal's mover has
            // no such API); a body with no controller is, correctly, never ignored
            root.addComponent(new ControllerComponent());
            return root;
        });
    }

    /** Exactly one prefab, {@link #REF}, built per lookup by {@code build}. */
    private static AssetSource onePrefab(Function<String, ESObject> build) {
        return AssetSource.of(ESAssetKinds.PREFAB, ref -> REF.toString().equals(ref) ? build.apply(ref) : null);
    }
}
