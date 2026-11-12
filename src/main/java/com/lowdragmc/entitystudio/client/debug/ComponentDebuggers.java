package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.client.debug.builtin.AbilitySystemDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.AnimationBlueprintDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.AnimationDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.CameraDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.CharacterMoverDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.ColliderDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.ControllerDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.InputContextDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.MotionWarpingDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.MoverDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.PlayerInputDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.PoseSourceDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.ScriptDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.SpringArmDebugger;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.debug.DebugClassChain;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Which {@link ComponentDebugger}s a component class has</b> — Unity's {@code CustomEditor} lookup,
 * except that a class gets every debugger on its chain rather than the nearest one: see
 * {@link ComponentDebugger} on inheritance.
 *
 * <p>Register from client setup (a debugger is a client thing; what the server reads for one is a
 * {@code ComponentReading}, registered at common setup). Global and append-only; the chain of each
 * class is worked out once and kept, and forgotten whenever something registers.
 */
public final class ComponentDebuggers {

    /** One registration: a debugger and the class or interface it was registered for. */
    public record Entry(Class<?> target, ComponentDebugger<?> debugger) {}

    /** class → the debuggers registered on exactly that class, in registration order. */
    private static final Map<Class<?>, List<Entry>> BY_TARGET = new LinkedHashMap<>();
    /** class → its whole chain, base first. Cleared by {@link #register}. */
    private static final Map<Class<?>, List<Entry>> RESOLVED = new ConcurrentHashMap<>();

    private ComponentDebuggers() {}

    /**
     * Gives every component of {@code target} — and of every subclass, or every implementor when it is
     * an interface — a section drawn by {@code debugger}. Call it from client setup.
     */
    public static synchronized <C> void register(Class<C> target, ComponentDebugger<C> debugger) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(debugger, "debugger");
        List<Entry> here = BY_TARGET.computeIfAbsent(target, k -> new ArrayList<>());
        for (Entry entry : here) {
            if (entry.debugger() == debugger) {
                return;
            }
            if (entry.debugger().titleKey().equals(debugger.titleKey())) {
                // two sections under one title on one class are one debugger registered twice — and, as with
                // two readings under one id, the second not being added should not be silent. (By title, not
                // by class: one class made into several debuggers, as ComponentReading.of makes readings, is
                // several debuggers.)
                WarnOnce.warn(
                        "debugger-twice-" + target.getName() + "-" + debugger.titleKey(),
                        "a debugger titled '{}' is already registered for {}; {} was not added",
                        debugger.titleKey(),
                        target.getSimpleName(),
                        debugger);
                return;
            }
        }
        here.add(new Entry(target, debugger));
        RESOLVED.clear();
    }

    /**
     * Takes a debugger out again — for a scenario that registers one of its own: the registry outlives the
     * scenario, and every later one would show it.
     */
    public static synchronized void removeForTests(Class<?> target, ComponentDebugger<?> debugger) {
        List<Entry> here = BY_TARGET.get(target);
        if (here != null && here.removeIf(entry -> entry.debugger() == debugger)) {
            RESOLVED.clear();
        }
    }

    /** The shipped ones — called from client setup. */
    public static void bootstrap() {
        register(MovementComponent.class, MoverDebugger.INSTANCE);
        register(CharacterMovementComponent.class, CharacterMoverDebugger.INSTANCE);
        register(AbilitySystemComponent.class, AbilitySystemDebugger.INSTANCE);
        register(PoseSourceComponent.class, PoseSourceDebugger.INSTANCE);
        register(
                com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent.class,
                com.lowdragmc.entitystudio.client.debug.builtin.RigidBodyDebugger.INSTANCE);
        register(
                com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent.class,
                com.lowdragmc.entitystudio.client.debug.builtin.PhysicsConstraintDebugger.INSTANCE);
        register(AnimationBlueprintComponent.class, AnimationBlueprintDebugger.INSTANCE);
        register(AnimationComponent.class, AnimationDebugger.INSTANCE);
        register(ColliderComponent.class, ColliderDebugger.INSTANCE);
        register(PlayerInputComponent.class, PlayerInputDebugger.INSTANCE);
        register(InputContextComponent.class, InputContextDebugger.INSTANCE);
        register(ControllerComponent.class, ControllerDebugger.INSTANCE);
        register(
                com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent.class,
                com.lowdragmc.entitystudio.client.debug.builtin.PerceptionDebugger.INSTANCE);
        register(ScriptComponent.class, ScriptDebugger.INSTANCE);
        register(
                com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent.class,
                com.lowdragmc.entitystudio.client.debug.builtin.StateTreeDebugger.INSTANCE);
        register(MotionWarpingComponent.class, MotionWarpingDebugger.INSTANCE);
        register(CameraComponent.class, CameraDebugger.INSTANCE);
        register(SpringArmComponent.class, SpringArmDebugger.INSTANCE);
    }

    /** Every debugger a component of {@code type} shows, base class first; empty for one with none. */
    public static List<Entry> chain(Class<?> type) {
        List<Entry> found = RESOLVED.get(type);
        return found != null ? found : resolve(type);
    }

    /** Whether a component has anything to show — what decides if the debugger lists it. */
    public static boolean has(ESComponent component) {
        return !chain(component.getClass()).isEmpty();
    }

    /**
     * <b>One debugger's lines</b> — the window's ({@link ComponentDebugger#describe}).
     *
     * <p>⚠️ A debugger that throws writes its failure instead, in its own place: this runs while a frame
     * is drawn, and the other debuggers — and the frame — must survive it.
     */
    public static void describe(ComponentDebugger<?> debugger, DebugContext<?> context, List<DebugLine> into) {
        describe(debugger, context, into, false);
    }

    /** One debugger's lines for {@code F3 + E} ({@link ComponentDebugger#describeBrief}), guarded the same way. */
    public static void describeBrief(ComponentDebugger<?> debugger, DebugContext<?> context, List<DebugLine> into) {
        describe(debugger, context, into, true);
    }

    private static void describe(
            ComponentDebugger<?> debugger, DebugContext<?> context, List<DebugLine> into, boolean brief) {
        try {
            if (brief) {
                debugger.describeBrief(context.as(), into);
            } else {
                debugger.describe(context.as(), into);
            }
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "debug-describe-" + debugger.getClass().getName(),
                    "the debugger '{}' could not describe {}: {}",
                    debugger.titleKey(),
                    context.address(),
                    e);
            into.add(new DebugLine("  could not describe this: " + e, DebugLine.BAD));
        }
    }

    /** One debugger's section, or a section saying why there is none. */
    public static DebugSection createSection(ComponentDebugger<?> debugger, DebugContext<?> context) {
        try {
            return debugger.createSection(context.as());
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "debug-section-" + debugger.getClass().getName(),
                    "the debugger '{}' could not build its section for {}: {}",
                    debugger.titleKey(),
                    context.address(),
                    e);
            return LinesSection.failed("could not build this section: " + e);
        }
    }

    /** Resolves and stores under the lock — see {@code ComponentReadings.resolve} for why both. */
    private static synchronized List<Entry> resolve(Class<?> type) {
        List<Entry> cached = RESOLVED.get(type);
        if (cached != null) {
            return cached;
        }
        List<Entry> found = new ArrayList<>();
        for (Class<?> level : DebugClassChain.of(type)) {
            List<Entry> here = BY_TARGET.get(level);
            if (here != null) {
                found.addAll(here);
            }
        }
        List<Entry> result = List.copyOf(found);
        RESOLVED.put(type, result);
        return result;
    }
}
