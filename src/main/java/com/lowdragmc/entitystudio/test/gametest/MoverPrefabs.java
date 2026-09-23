package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import net.minecraft.nbt.CompoundTag;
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
 * <p>The prefab is served from an in-memory {@link PrefabAssets.Resolver} rather than a file because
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
        return giveBody(entity, flags, PrefabAssets.NONE, build);
    }

    /**
     * The same, with a <b>library</b> behind the prefab — so the tree the entity ticks is also the
     * tree that resolves the test's assets.
     *
     * <p>⚠️ See {@link BuiltResolver} for why that matters and what it cost to find out.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance giveBody(
            Entity entity, int flags, PrefabAssets.Resolver assets,
            java.util.function.Supplier<ESObject> build) {
        PrefabAssets.installServer(new BuiltResolver(build, assets));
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
        PrefabAssets.installServer(new NestingResolver());
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, REF, ESMountFlags.CONTROL_ONLY));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(entity);
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(entity, MOUNT);
    }

    /** An outer prefab carrying a mover and, on a socket, an occurrence of a second one. */
    private record NestingResolver() implements PrefabAssets.Resolver {

        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            if (REF.equals(ref)) {
                ESObject root = new ESObject("Outer");
                root.addComponent(new CharacterMovementComponent());
                ESObject socket = new ESObject("socket");
                root.addChild(socket);
                com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility.instantiatePrefab(
                        socket, NESTED_REF, this::prefabTemplate);
                return root;
            }
            if (NESTED_REF.equals(ref)) {
                ESObject root = new ESObject("Nested");
                root.addComponent(new CharacterMovementComponent());
                return root;
            }
            return null;
        }

        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }
    }

    /**
     * Points both sides' libraries at a resolver serving {@link #REF}.
     *
     * <p>Both, because the tree is built on whichever side is ticking and a GameTest server drives
     * one while the integrated client may hold the other.
     */
    private static void install(Consumer<CharacterMovementComponent> tune) {
        PrefabAssets.installServer(new MoverResolver(tune));
    }

    /**
     * A library with exactly one prefab in it, built by whatever the caller handed over — and, for
     * everything that is not that prefab, whatever library the caller handed over with it.
     *
     * <p>⚠️⚠️ <b>The delegation is what makes a mounted tree usable at all.</b> Without it a test
     * that needed its own assets had to mount the body and then <i>re-adopt</i> the same root into a
     * second {@code PrefabInstance} carrying the right library — and that second tree is not the one
     * {@code ESEntityRuntime} ticks, so <b>its timers never advance</b>. Components still ticked
     * (the ticking list was built from the mounted tree's objects), so the only symptom was that
     * every latent node inside it waited for ever: a {@code Delay} that never completed, an ability
     * task that never came back, with no warning anywhere. Found by the first ability that tried to
     * wind up.
     */
    private record BuiltResolver(java.util.function.Supplier<ESObject> build, PrefabAssets.Resolver inner)
            implements PrefabAssets.Resolver {

        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            return REF.equals(ref) ? build.get() : inner.prefabTemplate(ref);
        }

        @Override
        public Mesh mesh(String ref) {
            return inner.mesh(ref);
        }

        @Override
        public MaterialData material(String ref) {
            return inner.material(ref);
        }

        @Override
        public Clip clip(String ref) {
            return inner.clip(ref);
        }

        @Override
        public Skeleton skeleton(String ref) {
            return inner.skeleton(ref);
        }

        @Override
        public BlendSpace blendSpace(String ref) {
            return inner.blendSpace(ref);
        }

        @Override
        public CompoundTag blueprintIr(String ref) {
            return inner.blueprintIr(ref);
        }

        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return inner.blueprintEventGraph(ref);
        }

        @Override
        public CompoundTag script(String ref) {
            return inner.script(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
            return inner.montage(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
            return inner.effect(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
            return inner.ability(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
            return inner.attributeSet(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
            return inner.targetingPreset(ref);
        }

        /**
         * ⚠️⚠️ Every kind is forwarded <b>by hand</b> here, and a kind that is missing falls through
         * to the interface's {@code default null} — which is silence, not an error. Adding
         * {@code es_calculation} cost exactly that: three game tests read "the hit did nothing"
         * because the formula was never found, and the only clue was one {@code WarnOnce} line.
         */
        @Override
        public CompoundTag calculation(String ref) {
            return inner.calculation(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.input.InputActionDef inputAction(String ref) {
            return inner.inputAction(ref);
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.input.InputContextDef inputContext(String ref) {
            return inner.inputContext(ref);
        }
    }

    /** A library with exactly one prefab in it: an object carrying a movement component. */
    private record MoverResolver(Consumer<CharacterMovementComponent> tune) implements PrefabAssets.Resolver {

        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            if (!REF.equals(ref)) {
                return null;
            }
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
        }

        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }
    }
}
