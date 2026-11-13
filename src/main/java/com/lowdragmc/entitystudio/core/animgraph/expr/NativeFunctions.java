package com.lowdragmc.entitystudio.core.animgraph.expr;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of callable functions — empty until something fills it, the same inversion {@code ESComponents} and
 * {@code ESAssets} use.
 *
 * <p>{@code core} cannot name an entity, a level or a bone, so functions that read them have to be registered from
 * outside. That also makes this the extension point a third party wants: registering a function is how a mod adds a
 * node without touching the compiler or the machine. So every registration is wrapped in a guard ({@link #register}):
 * a registry third parties write into cannot assume they got it right.
 */
public final class NativeFunctions {

    private static final System.Logger LOGGER = System.getLogger("EntityStudio/NativeFunctions");

    private static final Map<String, NativeFunction> BY_NAME = new LinkedHashMap<>();

    private NativeFunctions() {}

    /**
     * Later registrations replace earlier ones, so a host can override a built-in.
     *
     * <p>The function is wrapped so that a throw cannot take the graph down. Unguarded, one mod's arithmetic slip
     * escapes the VM loop and the update, again next frame for every entity, with a stack trace naming the VM rather
     * than the author. Guarded, the call yields zeroes, the function is disabled, and everything else keeps running.
     */
    public static void register(NativeFunction function) {
        BY_NAME.put(function.name(), new Guarded(function));
    }

    @Nullable
    public static NativeFunction get(String name) {
        return BY_NAME.get(name);
    }

    public static Collection<NativeFunction> all() {
        return Collections.unmodifiableCollection(BY_NAME.values());
    }

    /** Tests register their own; without this one case leaks into the next. */
    public static void clear() {
        BY_NAME.clear();
    }

    /**
     * Wraps a registered function so one throwing implementation degrades to zeroes instead of killing every graph
     * that calls it. Disabled on the first throw rather than retried: it runs per entity per frame, so "log and
     * continue" would flood the log, and an implementation that threw on an input will throw again on the next frame's
     * identical one. Reported once, then silent.
     */
    private static final class Guarded implements NativeFunction {
        private final NativeFunction delegate;
        private volatile boolean disabled;

        Guarded(NativeFunction delegate) {
            this.delegate = delegate;
        }

        @Override
        public String name() {
            return delegate.name();
        }

        @Override
        public int[] argWidths() {
            return delegate.argWidths();
        }

        @Override
        public int resultWidth() {
            return delegate.resultWidth();
        }

        @Override
        public boolean pure() {
            return delegate.pure();
        }

        @Override
        public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
            if (disabled) {
                zeroResult(regs, dstBase);
                return;
            }
            try {
                delegate.invoke(host, regs, argsBase, dstBase);
            } catch (RuntimeException | StackOverflowError | AssertionError failure) {
                disabled = true;
                zeroResult(regs, dstBase);
                LOGGER.log(
                        System.Logger.Level.ERROR,
                        "native function '" + delegate.name() + "' threw and is disabled for this "
                                + "session; every graph calling it now reads zero",
                        failure);
            }
        }

        /**
         * Zero, not "leave the registers alone": a scratch register holds whatever the last
         * expression left there, so declining to write would feed a stale number from an unrelated
         * calculation into the pose — a wrong value that looks plausible is worse than a flat one.
         */
        private void zeroResult(float[] regs, int dstBase) {
            for (int c = 0; c < delegate.resultWidth() && dstBase + c < regs.length; c++) {
                regs[dstBase + c] = 0f;
            }
        }

        /** Visible for tests: whether the guard has tripped. */
        boolean isDisabled() {
            return disabled;
        }
    }

    /** Whether a registered function has been disabled by the guard. False if it is not registered. */
    public static boolean isDisabled(String name) {
        return BY_NAME.get(name) instanceof Guarded guarded && guarded.isDisabled();
    }
}
