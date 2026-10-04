package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Giving an entity a mover, the way the framework actually works: <b>attach a prefab that has one</b>.
 *
 * <p>This replaces {@code StudioEntity.setMovementProfile}, and the difference is the whole point of
 * the change it belongs to. A profile id was a string naming a set of numbers held in a registry,
 * installed into a field that only {@code StudioEntity} had — so "which things can move" was a
 * question about our class hierarchy. A mover is a component; it lives on a prefab; an entity has one
 * because something attached that prefab. That is true of a boss, of a player, and of a vanilla pig.
 *
 * <p>The prefab is served from an in-memory library ({@link ESAssets}) rather than a file because
 * a GameTest has no project folder — which is the same reason the existing tests already install one.
 * A real one comes out of the library exactly the same way.
 */
public final class MoverPrefabs {

    /** The reference the mover prefab is served under. */
    public static final ResourceLocation REF =
            ResourceLocation.fromNamespaceAndPath("estest", "mover");
    /** The mount id it is attached with. */
    public static final String MOUNT = "body";

    private MoverPrefabs() {
    }

    /**
     * Attaches a prefab carrying a mover, and hands back the live component.
     *
     * <p>{@code ESMountFlags.CONTROL} because this prefab <b>is</b> the entity's movement: without it
     * would attach it as decoration, and its mover would observe the entity instead of moving it.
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
     * The same, under whatever {@link ESMountFlags} the test is about.
     *
     * <p>The flags are a parameter rather than three near-identical helpers because they are exactly
     * what a mount test varies — and because {@code observe} below existed as a separate method only
     * to say "the same prefab, without CONTROL", which is a flag and not a different operation.
     */
    public static CharacterMovementComponent give(Entity entity, int flags,
                                                  Consumer<CharacterMovementComponent> tune) {
        install(tune);
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, flags));
        // the tree is built by the entity tick; a test that wants the mover in the same breath as
        // asking for it should not have to know that
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(entity)
                instanceof CharacterMovementComponent character ? character : null;
    }

    /** The same at default settings. */
    @Nullable
    public static CharacterMovementComponent give(Entity entity) {
        return give(entity, mover -> {
        });
    }

    /**
     * The controller steering this entity — Unreal's {@code GetController}, and where the two input
     * locks are.
     *
     * <p>Through {@code drivingController} rather than off the tree the test built, deliberately:
     * that is the lookup production uses, so a test reaching the locks proves the lookup reaches
     * them too.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.control.ControllerComponent controller(
            Entity entity) {
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingController(entity);
    }

    /**
     * Attaches the same prefab as decoration — no {@code ESMountFlags.CONTROL} — so its mover
     * <b>watches</b> the entity instead of moving it.
     *
     * <p>Wings on a pig. The pig is already being moved, by its own AI on the server and by
     * vanilla's interpolation on every client, and a second thing pushing it is not an exception —
     * it is an entity travelling at twice the speed it animates at, with nothing logged.
     */
    @Nullable
    public static CharacterMovementComponent observe(Entity entity) {
        install(mover -> {
        });
        IESEntity.of(entity).addESMount(new ESMount("wings", REF, ESMountFlags.ADDITIVE));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(entity)
                instanceof CharacterMovementComponent character ? character : null;
    }

    /**
     * Asks this entity's prefab to walk forward at {@code speed} blocks per second.
     *
     * <p>The replacement for {@code entity.setAuthoredFloat(WALK_SPEED, …)}, and the difference is
     * the point: a speed is a setting on a component that produces intent, not a replicated tag on
     * an entity class that turns it into intent itself.
     */
    public static void walk(Entity entity, float speed) {
        var walker = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(entity,
                com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.class);
        if (walker == null) {
            throw new IllegalStateException("this entity carries no walk_forward component");
        }
        walker.setSpeed(speed);
    }

    /**
     * Attaches an arbitrary prefab as an entity's {@link ESMount#BODY} and hands back its tree.
     *
     * <p>The general form the two above are special cases of. A test that wants an entity carrying
     * <i>some</i> component says what the prefab holds and gets the live tree; there is no second
     * route by which a component reaches an entity, and no test should invent one.
     *
     * @param build makes the prefab's root, called once per instantiation
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance giveBody(
            Entity entity, java.util.function.Supplier<ESObject> build) {
        return giveBody(entity, ESMountFlags.CONTROL_ONLY, build);
    }

    /** The same, under whatever {@link ESMountFlags} the test is about — see {@link #give(Entity, int, Consumer)}. */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance giveBody(
            Entity entity, int flags, java.util.function.Supplier<ESObject> build) {
        return giveBody(entity, flags, ESAssets.NONE, build);
    }

    /**
     * The same, with a <b>library</b> behind the prefab — so the tree the entity ticks is also the
     * tree that resolves the test's assets.
     *
     * <p>⚠️⚠️ That is what makes a mounted tree usable at all. Re-adopting the root into a second
     * {@code PrefabInstance} carrying the library gives a tree {@code ESEntityRuntime} does not tick,
     * so its timers never advance and every latent node inside it waits for ever, with no warning.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance giveBody(
            Entity entity, int flags, ESAssets assets,
            java.util.function.Supplier<ESObject> build) {
        ESAssets.installServer(ESAssets.builder().source(onePrefab(ref -> build.get()))
                .source(ESGameTestHelpers.asSource(assets)).build());
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, flags));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(entity, MOUNT);
    }

    /** The reference the nested prefab is served under. */
    public static final ResourceLocation NESTED_REF =
            ResourceLocation.fromNamespaceAndPath("estest", "nested");

    /**
     * Attaches a prefab that <b>contains another prefab</b>, each with a mover.
     *
     * <p>The nested one is placed into the outer template the way reading a prefab places the ones it
     * holds (doc 42 §4), so an instance carries both movers from the moment it exists.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance giveNesting(Entity entity) {
        // ⚠️ One template per prefab, as a library hands out (AssetSource's identity contract): built
        // afresh on every ask, each would have new ids, and nothing could look an instance's object up
        // in its own template — which is how a live tree finds which prefab an object was nested from.
        java.util.Map<String, ESObject> templates = new java.util.HashMap<>();
        ESAssets.installServer(ESAssets.of(AssetSource.of(ESAssetKinds.PREFAB,
                ref -> templates.computeIfAbsent(ref, MoverPrefabs::nesting))));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, ESMountFlags.CONTROL_ONLY));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(entity, MOUNT);
    }

    /** An outer prefab carrying a mover and, on a socket, an occurrence of a second one. */
    @Nullable
    private static ESObject nesting(String ref) {
        if (REF.toString().equals(ref)) {
            ESObject root = new ESObject("Outer");
            root.addComponent(new CharacterMovementComponent());
            ESObject socket = new ESObject("socket");
            root.addChild(socket);
            com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility.instantiatePrefab(
                    socket, NESTED_REF, id -> nesting(id.toString()));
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
            root.addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
            // ⚠️ And whoever is steering it. Unreal's AController, which is where the input locks
            // live: a test that reached for them on the mover would be testing an API the engine
            // does not have there, and a body with no controller is — correctly — never ignored.
            root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
            return root;
        });
    }

    /** Exactly one prefab, {@link #REF}, built per lookup by {@code build}. */
    private static AssetSource onePrefab(java.util.function.Function<String, ESObject> build) {
        return AssetSource.of(ESAssetKinds.PREFAB, ref -> REF.toString().equals(ref) ? build.apply(ref) : null);
    }
}
