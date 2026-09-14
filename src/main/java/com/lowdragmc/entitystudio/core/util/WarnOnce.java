package com.lowdragmc.entitystudio.core.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Says something out loud once per key, and then stops.
 *
 * <p>Every layer here has the same failure to report: a mismatch that repeats — an unregistered
 * kind met on every load, a wire index dropped on every correction, an ambiguous reference resolved
 * on every frame. Said per occurrence it is a log nobody reads; said once it is the one line that
 * explains the bug. Four copies of that set had grown, one of them a plain {@code HashSet} touched
 * from both a network thread and the client thread, so it lives here instead.
 *
 * <p>⚠️ <b>Keyed by the caller, not by the message.</b> The key is what "the same problem" means at
 * the call site — usually the id or the index that went wrong, so a second bad id still gets its
 * line. A key of the message alone would swallow it.
 *
 * <p>⚠️ Only the JDK and slf4j, so that {@code core} may use it: {@code core/movement} is scanned
 * for references to Minecraft and LDLib2 ({@code ArchitectureGuardTest}) and a replayed solver is
 * exactly where a repeating warning comes from.
 */
public final class WarnOnce {

    private static final Logger LOGGER = LoggerFactory.getLogger(WarnOnce.class);
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private WarnOnce() {
    }

    /** Logs {@code message} with slf4j's {@code {}} placeholders, the first time this key is seen. */
    public static void warn(String key, String message, Object... args) {
        if (WARNED.add(key)) {
            LOGGER.warn("[es] " + message, args);
        }
    }

    /** For tests: the next warning with a key already seen is logged again. */
    public static void forget() {
        WARNED.clear();
    }

    /**
     * Whether this key has been warned about — so that "it said so" can be asserted.
     *
     * <p>⚠️ Without it, a warning is only observable by reading the log, and a test that greps a log
     * is a test that passes when the message is reworded. Several of the things this project warns
     * about are <b>otherwise silent</b> (a value dropped on load, a call absorbed, a target that
     * resolved to nothing): the warning is the entire user-visible behaviour, so it is the thing
     * worth asserting.
     */
    public static boolean said(String key) {
        return WARNED.contains(key);
    }
}
