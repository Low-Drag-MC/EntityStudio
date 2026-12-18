package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.JumpImpulseMove;
import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.core.movement.layered.LaunchMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToDynamicMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveToMove;
import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.core.movement.layered.RadialImpulseMove;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Layered moves written in Java, offered to {@code Queue Layered Move} beside the movement graphs an author drew and
 * named by id as one is. This class registers Unreal's shipped ones ({@link #bootstrap()}); a mod registers its own.
 *
 * <p>One implementation per move: the Java class in {@code core/movement/layered} is the move, and an entry here only
 * says which of its properties become the node's pins (named as Unreal's struct names them) and fills them in. So
 * {@code es:launch} queues a {@link LaunchMove}, not a graph that imitates one.
 *
 * <p>No curve pins: the curves (Path Offset, Time Mapping, Distance Falloff, Magnitude Over Time) are left null, as a
 * script has no pin type that carries a curve. A move that needs one is a Java move queued by hand, or a graph that
 * draws it.
 *
 * <p>Pin defaults differ from Unreal's struct defaults where those queue a move that does nothing: Jump Impulse's
 * speed is 0 there (vanilla's jump here), Jump To's distance and height are −1 over one millisecond, and Radial
 * Impulse's magnitude is 0 (vanilla's jump speed here). Linear Velocity lasts a second, as Jump To and Move To do,
 * where Unreal's runs until ended; a velocity added for one tick barely shows. Jump Impulse's duration is our class's
 * one tick, where Unreal's is a tenth of a second.
 *
 * <p>Registered eagerly on both dists ({@link #bootstrap()}, from common setup): a script names one of these on the
 * client while it is being drawn and on the server when it runs.
 */
public final class MoveGraphs {

    /** What a built-in hands the node: its pins, as a movement graph declares its parameters, and the move they fill in. */
    public interface Entry {
        /** The pins, in order, with the defaults an untouched one sends. */
        List<EventParams.Param> parameters();

        /** A fresh move, filled in from what the pins carry. */
        LayeredMove create(Arguments arguments);
    }

    /**
     * What the node's pins carry, by name — and the body the move is queued on, for a move that starts
     * where it stands. The typed readers answer the zero of their kind for a pin that carries nothing.
     */
    public interface Arguments {
        /** What the pin carries, or null when nothing defines it. */
        @Nullable
        Object value(String name);

        @Nullable
        Entity body();

        default float number(String name) {
            return value(name) instanceof Number number ? number.floatValue() : 0f;
        }

        default Vector3f vector(String name) {
            return switch (value(name)) {
                case Vector3fc vector -> new Vector3f(vector);
                case Vector3dc vector -> new Vector3f((float) vector.x(), (float) vector.y(), (float) vector.z());
                case null, default -> new Vector3f();
            };
        }

        /** A place in the level, read whole: a far one would lose its fraction as a float. */
        default Vector3d position(String name) {
            return switch (value(name)) {
                case Vector3dc position -> new Vector3d(position);
                case Vector3fc position -> new Vector3d(position);
                case null, default -> new Vector3d();
            };
        }

        default boolean flag(String name) {
            return value(name) instanceof Boolean flag && flag;
        }

        @Nullable
        default Entity entity(String name) {
            return value(name) instanceof Entity entity ? entity : null;
        }

        default String text(String name) {
            return value(name) instanceof String text ? text : "";
        }

        /** An enum pin — {@code otherwise} when it carries none of that enum. */
        default <E extends Enum<E>> E choice(String name, E otherwise) {
            Object value = value(name);
            Class<E> type = otherwise.getDeclaringClass();
            return type.isInstance(value) ? type.cast(value) : otherwise;
        }
    }

    public static final ResourceLocation LINEAR_VELOCITY = id("linear_velocity");
    public static final ResourceLocation JUMP_IMPULSE = id("jump_impulse");
    public static final ResourceLocation JUMP_TO = id("jump_to");
    public static final ResourceLocation MOVE_TO = id("move_to");
    public static final ResourceLocation MOVE_TO_DYNAMIC = id("move_to_dynamic");
    public static final ResourceLocation RADIAL_IMPULSE = id("radial_impulse");
    public static final ResourceLocation LAUNCH = id("launch");
    public static final ResourceLocation MULTI_JUMP = id("multi_jump");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }

    private static final AssetRegistry<Entry> REGISTRY = AssetRegistry.listing(ESAssetKinds.MOVE_GRAPH);

    private MoveGraphs() {}

    /**
     * Every one Unreal ships ({@code BasicLayeredMoves.h}, {@code LaunchMove.h}, {@code MultiJumpLayeredMove.h}), bar
     * the montage's root motion, which a montage queues itself. Idempotent.
     */
    public static synchronized void bootstrap() {
        register(
                LINEAR_VELOCITY,
                entry(
                        List.of(
                                vector("Velocity"), number("Duration", 1f),
                                flag("Velocity Start Relative", false), flag("Velocity Always Relative", false)),
                        args -> {
                            LinearVelocityMove move = new LinearVelocityMove();
                            move.velocity.set(args.vector("Velocity"));
                            move.duration = args.number("Duration");
                            move.space = args.flag("Velocity Always Relative")
                                    ? LinearVelocityMove.Space.ALWAYS_RELATIVE
                                    : args.flag("Velocity Start Relative")
                                            ? LinearVelocityMove.Space.START_RELATIVE
                                            : LinearVelocityMove.Space.WORLD;
                            return move;
                        }));
        register(
                JUMP_IMPULSE,
                entry(
                        List.of(number("Upwards Speed", 8.4f), number("Duration", 0f)),
                        args -> JumpImpulseMove.of(args.number("Upwards Speed"), args.number("Duration"))));
        register(
                JUMP_TO,
                entry(
                        List.of(
                                number("Jump Distance", 4f),
                                number("Jump Height", 1.5f),
                                number("Duration", 1f),
                                flag("Use Actor Rotation", true),
                                number("Jump Rotation", 0f)),
                        args -> {
                            JumpToMove move = JumpToMove.of(
                                    args.number("Jump Distance"), args.number("Jump Height"), args.number("Duration"));
                            move.useBodyYaw = args.flag("Use Actor Rotation");
                            move.jumpYaw = args.number("Jump Rotation");
                            return move;
                        }));
        register(
                MOVE_TO,
                entry(
                        List.of(
                                position("Target Location"),
                                number("Duration", 1f),
                                flag("Restrict Speed To Expected", false)),
                        args -> {
                            MoveToMove move = MoveToMove.between(
                                    startOf(args), args.position("Target Location"), args.number("Duration"));
                            move.restrictSpeedToExpected = args.flag("Restrict Speed To Expected");
                            return move;
                        }));
        register(
                MOVE_TO_DYNAMIC,
                entry(
                        List.of(
                                entity("Location Actor"),
                                position("Target Location"),
                                number("Duration", 1f),
                                flag("Restrict Speed To Expected", false)),
                        args -> {
                            MoveToDynamicMove move = new MoveToDynamicMove();
                            Entity actor = args.entity("Location Actor");
                            // where it starts moving to, and all it moves to without an actor to follow
                            Vector3d target = actor == null
                                    ? args.position("Target Location")
                                    : new Vector3d(actor.getX(), actor.getY(), actor.getZ());
                            move.start.set(startOf(args));
                            move.target.set(target);
                            move.duration = args.number("Duration");
                            move.restrictSpeedToExpected = args.flag("Restrict Speed To Expected");
                            move.locationEntity = actor == null ? move.locationEntity : actor.getId();
                            return move;
                        }));
        register(
                RADIAL_IMPULSE,
                entry(
                        List.of(
                                position("Location"),
                                entity("Location Actor"),
                                number("Radius", 1f),
                                number("Magnitude", 8.4f),
                                flag("Is Push", true),
                                flag("No Vertical Velocity", false),
                                flag("Use Fixed World Direction", false),
                                number("Fixed World Yaw", 0f),
                                number("Fixed World Pitch", 0f),
                                number("Duration", 0f)),
                        args -> {
                            Vector3d at = args.position("Location");
                            RadialImpulseMove move = RadialImpulseMove.pushFrom(
                                    at.x, at.y, at.z, args.number("Radius"), args.number("Magnitude"));
                            Entity actor = args.entity("Location Actor");
                            if (actor != null) {
                                move.locationEntity = actor.getId();
                                move.location.set(actor.getX(), actor.getY(), actor.getZ());
                            }
                            move.push = args.flag("Is Push");
                            move.noVerticalVelocity = args.flag("No Vertical Velocity");
                            move.useFixedWorldDirection = args.flag("Use Fixed World Direction");
                            move.fixedWorldYaw = args.number("Fixed World Yaw");
                            move.fixedWorldPitch = args.number("Fixed World Pitch");
                            move.duration = args.number("Duration");
                            return move;
                        }));
        register(LAUNCH, entry(List.of(vector("Launch Velocity"), mode("Force Movement Mode")), args -> {
            Vector3f velocity = args.vector("Launch Velocity");
            return LaunchMove.of(velocity.x, velocity.y, velocity.z, args.text("Force Movement Mode"));
        }));
        register(
                MULTI_JUMP,
                entry(
                        List.of(count("Maximum In Air Jumps", 1), number("Upwards Speed", 8.4f)),
                        args -> MultiJumpMove.of(
                                Math.round(args.number("Maximum In Air Jumps")), args.number("Upwards Speed"))));
    }

    /**
     * Registering twice under one id keeps the first.
     *
     * <p>{@code entry} declares the move's own pins; the ones every layered move has (Unreal's {@code FLayeredMoveBase}
     * properties, which every one of its {@code Make} nodes shows) are added here, after them, so a move somebody else
     * registers has them too. Each starts at what a fresh move of that kind holds, as a {@code Make} node starts at the
     * struct's constructor.
     */
    public static Entry register(String id, Entry entry) {
        Entry registered = REGISTRY.get(id);
        return registered != null ? registered : REGISTRY.register(id, withBaseProperties(entry));
    }

    public static Entry register(ResourceLocation id, Entry entry) {
        return register(id.toString(), entry);
    }

    public static void unregister(String id) {
        REGISTRY.unregister(id);
    }

    /** Unreal's {@code FLayeredMoveBase} properties, as the pins after a built-in's own. */
    public static final String MIX_MODE = "Mix Mode";

    public static final String PRIORITY = "Priority";
    /** Added only to a move that does not declare its own. */
    public static final String DURATION = "Duration";

    public static final String FINISH_VELOCITY_MODE = "Finish Velocity Mode";
    public static final String FINISH_SET_VELOCITY = "Finish Set Velocity";
    public static final String FINISH_CLAMP_VELOCITY = "Finish Clamp Velocity";

    private static Entry withBaseProperties(Entry own) {
        List<EventParams.Param> ownPins = own.parameters();
        boolean ownDuration = ownPins.stream().anyMatch(pin -> pin.name().equals(DURATION));
        LayeredMove fresh = own.create(new Declared(ownPins));
        List<EventParams.Param> pins = new ArrayList<>(ownPins);
        pins.add(new EventParams.Param(MIX_MODE, enumType(MoveMixMode.class), fresh.mixMode));
        pins.add(count(PRIORITY, fresh.priority));
        if (!ownDuration) {
            pins.add(number(DURATION, fresh.duration));
        }
        pins.add(new EventParams.Param(FINISH_VELOCITY_MODE, enumType(FinishVelocity.Mode.class), fresh.finish.mode));
        pins.add(new EventParams.Param(FINISH_SET_VELOCITY, KGTypeHandles.VEC3, new Vector3f(fresh.finish.velocity)));
        pins.add(number(FINISH_CLAMP_VELOCITY, fresh.finish.clamp));
        return new WithBaseProperties(own, List.copyOf(pins), ownDuration);
    }

    /** A built-in's own entry, and the properties every layered move has laid over what it made. */
    private record WithBaseProperties(Entry own, List<EventParams.Param> parameters, boolean ownDuration)
            implements Entry {
        @Override
        public LayeredMove create(Arguments arguments) {
            LayeredMove move = own.create(arguments);
            move.mixMode = arguments.choice(MIX_MODE, move.mixMode);
            if (arguments.value(PRIORITY) instanceof Number priority) {
                move.priority = priority.intValue();
            }
            if (!ownDuration && arguments.value(DURATION) instanceof Number duration) {
                move.duration = duration.floatValue();
            }
            move.finish.mode = arguments.choice(FINISH_VELOCITY_MODE, move.finish.mode);
            if (arguments.value(FINISH_SET_VELOCITY) instanceof Vector3fc
                    || arguments.value(FINISH_SET_VELOCITY) instanceof Vector3dc) {
                move.finish.velocity.set(arguments.vector(FINISH_SET_VELOCITY));
            }
            if (arguments.value(FINISH_CLAMP_VELOCITY) instanceof Number clamp) {
                move.finish.clamp = clamp.floatValue();
            }
            return move;
        }
    }

    /** Every pin at its declared default, and no body — what a fresh move of the kind is made from. */
    private record Declared(List<EventParams.Param> pins) implements Arguments {
        @Nullable
        @Override
        public Object value(String name) {
            for (EventParams.Param pin : pins) {
                if (pin.name().equals(name)) {
                    return pin.declaredDefault();
                }
            }
            return null;
        }

        @Nullable
        @Override
        public Entity body() {
            return null;
        }
    }

    /** The move under this reference, or null: then it is a movement graph file. */
    @Nullable
    public static Entry get(@Nullable String ref) {
        return REGISTRY.get(ref);
    }

    /**
     * What the node calls a pin of the move under {@code ref}: a built-in's in the player's language, the settings every
     * layered move has by the names a movement graph's Proposed Move gives them; a graph's parameter by the name its
     * author gave it. A pin another mod's move declares and its lang file does not name reads as its name in words.
     */
    public static Component pinLabel(@Nullable String ref, String pin) {
        String key = pinKey(ref, pin);
        return key == null ? Component.literal(pin) : Component.translatableWithFallback(key, MemberDocs.words(pin));
    }

    /** What a built-in's pin does, or null for a graph's parameter or a pin no lang file says anything about. */
    @Nullable
    public static Component pinTips(@Nullable String ref, String pin) {
        String key = pinKey(ref, pin);
        return key != null && Language.getInstance().has(key + ".tips") ? Component.translatable(key + ".tips") : null;
    }

    @Nullable
    private static String pinKey(@Nullable String ref, String pin) {
        if (get(ref) == null) {
            return null;
        }
        return switch (pin) {
            case MIX_MODE -> "es.move.setting.mix_mode";
            case PRIORITY -> "es.move.setting.priority";
            case DURATION -> "es.move.setting.duration";
            case FINISH_VELOCITY_MODE -> "es.move.setting.finish_mode";
            case FINISH_SET_VELOCITY -> "es.move.setting.finish_velocity";
            case FINISH_CLAMP_VELOCITY -> "es.move.setting.finish_clamp";
            default -> "es.layered_move.pin." + pin.toLowerCase(Locale.ROOT).replace(' ', '_');
        };
    }

    public static List<String> ids() {
        return REGISTRY.ids();
    }

    // ---- building entries ----

    private record Simple(List<EventParams.Param> parameters, Function<Arguments, LayeredMove> factory)
            implements Entry {
        @Override
        public LayeredMove create(Arguments arguments) {
            return factory.apply(arguments);
        }
    }

    private static Entry entry(List<EventParams.Param> parameters, Function<Arguments, LayeredMove> factory) {
        return new Simple(parameters, factory);
    }

    private static EventParams.Param number(String name, float declared) {
        return new EventParams.Param(name, TypeHandles.FLOAT, declared);
    }

    /** A whole number, Unreal's {@code int32} — read through {@link Arguments#number} like any other. */
    private static EventParams.Param count(String name, int declared) {
        return new EventParams.Param(name, TypeHandles.INT, declared);
    }

    private static EventParams.Param vector(String name) {
        return new EventParams.Param(name, KGTypeHandles.VEC3, new Vector3f());
    }

    private static EventParams.Param position(String name) {
        return new EventParams.Param(name, KGTypeHandles.VEC3D, new Vector3d());
    }

    private static EventParams.Param flag(String name, boolean declared) {
        return new EventParams.Param(name, TypeHandles.BOOL, declared);
    }

    private static EventParams.Param entity(String name) {
        return new EventParams.Param(name, KGTypeHandles.ENTITY, null);
    }

    /** An enum as a pin type, which the graph draws as a dropdown of its constants. */
    private static TypeHandle enumType(Class<? extends Enum<?>> type) {
        return TypeHandle.create(type.getName());
    }

    /** A movement mode by id, picked from the modes the movers have as every mode pin is; blank names none. */
    private static EventParams.Param mode(String name) {
        return new EventParams.Param(name, EsMovementTypeHandles.MOVEMENT_MODE, "");
    }

    /** Where the body stands — Unreal's {@code StartLocation}, which a Blueprint wires from the actor. */
    private static Vector3d startOf(Arguments args) {
        Entity body = args.body();
        return body == null ? new Vector3d() : new Vector3d(body.getX(), body.getY(), body.getZ());
    }
}
