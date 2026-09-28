package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptArgs;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * <b>Calling a member from a node</b>: the arguments off the pins, the target off its pin, the side check,
 * the call. Shared by the three member nodes and nothing else; the Java API it lands in is the member itself.
 *
 * <p>⚠️ <b>A member that throws drops that one call and says so once</b> — the node goes on. Every other
 * node here lets an exception out and the runner switches the whole script off for its host; a script
 * author cannot fix a Java method's exception, and one bad call silencing everything else the script does
 * is the harder failure to find.
 */
final class MemberCalls {

    private MemberCalls() {
    }

    /** Where a call runs at all — Unreal absorbs the others silently ({@code Actor.cpp:5486-5487, :5533-5538}). */
    static boolean sideAllows(ScriptSide side, @Nullable ScriptContext context) {
        if (context == null) {
            return side == ScriptSide.BOTH;
        }
        return switch (side) {
            case BOTH -> true;
            case AUTHORITY_ONLY -> context.isServer();
            case COSMETIC -> !context.isDedicatedServer();
        };
    }

    /**
     * What a node's target means: one object to call on, or — for an {@code each} member — several; none when
     * there is nothing, said once (unless the class's rule says absence is normal). Nothing is said while no
     * script is running — the editor pulling a pin to draw it.
     */
    static List<Object> targets(Class<?> owner, boolean each, Function<String, Object> pins,
                                @Nullable NodeModel node, @Nullable ScriptContext context, String title) {
        MemberTargets.Rule rule = MemberTargets.ruleFor(owner);
        List<Object> into = new ArrayList<>(1);
        boolean hasPin = rule.pin(owner) != null;
        if (hasPin && node != null && ScriptTargets.wired(node, ScriptTargets.PORT)) {
            Object value = pins.apply(ScriptTargets.PORT);
            if (value == null) {
                MemberTargets.warnNothingArrived(rule, title, context);
                return into;
            }
            rule.wired(value, context, owner, each, into);
        } else {
            rule.unwired(context, owner, each, into);
        }
        if (into.isEmpty() && context != null) {
            MemberTargets.warnNotFound(rule, title, owner, context);
        }
        return into;
    }

    /** Calls a function as a node asks: on each target, or once for a static one. The last call's result. */
    @Nullable
    static Object call(MemberFunction function, Function<String, Object> pins, @Nullable NodeModel node,
                       @Nullable ScriptContext context, String title) {
        if (!sideAllows(function.side(), context)) {
            return null;
        }
        ScriptArgs args = new PinArgs(function, pins, context);
        if (function.isStatic()) {
            return invoke(function, null, args, title);
        }
        Object result = null;
        for (Object target : targets(function.owner(), function.each(), pins, node, context, title)) {
            result = invoke(function, target, args, title);
        }
        return result;
    }

    @Nullable
    private static Object invoke(MemberFunction function, @Nullable Object target, ScriptArgs args, String title) {
        try {
            return function.invoker().invoke(target, args);
        } catch (RuntimeException | LinkageError e) {
            warnThrew(function, title, e);
            return null;
        }
    }

    /** A property's value on its target, or null. */
    @Nullable
    static Object read(MemberProperty property, Object target, String title) {
        try {
            return property.getter().get(target);
        } catch (RuntimeException | LinkageError e) {
            warnThrew(property, title, e);
            return null;
        }
    }

    /**
     * Writes a property, through its setter when it has one. A field written directly on a component marks
     * the component's state dirty after, as Unreal's compiler marks a replicated property it sets from
     * Blueprint ({@code VariableSetHandler.cpp:235-256}) — a spurious mark costs nothing ({@code ESStateSync}).
     */
    static void write(MemberProperty property, Object target, @Nullable Object value, String title) {
        if (property.setter() == null) {
            return;
        }
        try {
            property.setter().set(target, value);
            if (property.directWrite() && target instanceof ESComponent component) {
                component.markStateDirty();
            }
        } catch (RuntimeException | LinkageError e) {
            warnThrew(property, title, e);
        }
    }

    private static void warnThrew(Member member, String title, Throwable e) {
        String key = "member-threw:" + member.ref() + ":" + e.getClass().getName();
        boolean first = !WarnOnce.said(key);
        WarnOnce.warn(key, "{} ({}) threw {} — this call was dropped, the script goes on", title, member.ref(),
                e.toString());
        if (first) {
            // the one place the stack is worth having: the member's author reads it, not the script's
            EntityStudio.LOGGER.warn("[es] where {} threw", member.ref(), e);
        }
    }

    /** The arguments, read off the pins as the parameters' own types. */
    private static final class PinArgs implements ScriptArgs {
        private final Object[] values;

        PinArgs(MemberFunction function, Function<String, Object> pins, @Nullable ScriptContext context) {
            List<MemberParam> params = function.params();
            values = new Object[params.size()];
            for (int i = 0; i < values.length; i++) {
                MemberParam param = params.get(i);
                Object raw = pins.apply(param.name());
                if (raw == null && param.defaultToSelf()) {
                    raw = MemberTargets.selfFor(param.type(), context);
                }
                Object value = param.pin().java(raw);
                values[i] = value != null ? value : PinTypes.zero(param.type());
            }
        }

        @Override
        @Nullable
        public Object get(int index) {
            return values[index];
        }

        @Override
        public boolean getBoolean(int index) {
            return values[index] instanceof Boolean flag && flag;
        }

        @Override
        public byte getByte(int index) {
            return values[index] instanceof Number number ? number.byteValue() : 0;
        }

        @Override
        public short getShort(int index) {
            return values[index] instanceof Number number ? number.shortValue() : 0;
        }

        @Override
        public char getChar(int index) {
            return values[index] instanceof Character character ? character : '\0';
        }

        @Override
        public int getInt(int index) {
            return values[index] instanceof Number number ? number.intValue() : 0;
        }

        @Override
        public long getLong(int index) {
            return values[index] instanceof Number number ? number.longValue() : 0L;
        }

        @Override
        public float getFloat(int index) {
            return values[index] instanceof Number number ? number.floatValue() : 0f;
        }

        @Override
        public double getDouble(int index) {
            return values[index] instanceof Number number ? number.doubleValue() : 0d;
        }
    }
}
