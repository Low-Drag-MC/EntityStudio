package com.lowdragmc.entitystudio.core.util;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;

/**
 * Says something out loud once per key, and then stops.
 *
 * <p>Every layer here has the same failure to report: a mismatch that repeats — an unregistered
 * kind met on every load, a wire index dropped on every correction, an ambiguous reference resolved
 * on every frame. Said per occurrence it is a log nobody reads; said once it is the one line that
 * explains the bug. One shared set, safe across threads: of the copies it replaced, one was a plain {@code HashSet}
 * touched from both a network thread and the client thread.
 *
 * <p>Keyed by the caller, not by the message. The key is what "the same problem" means at
 * the call site — usually the id or the index that went wrong, so a second bad id still gets its
 * line. A key of the message alone would swallow it.
 *
 * <p>Only the JDK and slf4j, so that {@code core} may use it: {@code core/movement} is scanned
 * for references to Minecraft and LDLib2 ({@code ArchitectureGuardTest}) and a replayed solver is
 * exactly where a repeating warning comes from.
 */
public final class WarnOnce {

    private static final Logger LOGGER = LoggerFactory.getLogger(WarnOnce.class);
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private WarnOnce() {}

    /**
     * Logs {@code message} the first time this key is seen, filling in either style of placeholder.
     *
     * <p>Both because call sites use both: slf4j takes only {@code {}}, and with it alone every {@code %s} warning
     * logged the placeholder itself ("nothing called '%s' is registered") — a warning whose one purpose is to name the
     * missing thing, naming nothing. Accepting both keeps that from coming back with the next call site written in the
     * other convention.
     */
    public static void warn(String key, String message, Object... args) {
        if (WARNED.add(key)) {
            // a trailing exception is named in the text and its stack printed — said once, it can afford both
            if (args.length > 0 && args[args.length - 1] instanceof Throwable cause) {
                LOGGER.warn(render(message, args), cause);
            } else {
                LOGGER.warn(render(message, args));
            }
        }
    }

    /**
     * The same, with what was thrown — its stack logged too, the once: a failure that is caught and gone past (an
     * ability's teardown, a listener) must still say where it came from, or its author is left with a class name.
     */
    public static void warn(String key, Throwable thrown, String message, Object... args) {
        if (WARNED.add(key)) {
            LOGGER.warn(render(message, args), thrown);
        }
    }

    /**
     * The line that would be logged, filled in. Public so a test can assert it: a test that greps a log file passes
     * when the message is reworded.
     */
    public static String render(String message, Object... args) {
        if (args.length > 0
                && !message.contains("{}")
                && PRINTF.matcher(message).find()) {
            // formatted here rather than handed to the logger: slf4j would print the %s as text
            return "[es] " + safeFormat(message, args);
        }
        // slf4j's own substitution. The three-argument form: the two-argument one takes a trailing exception for a
        // stack trace and leaves its {} as text
        return "[es] " + MessageFormatter.arrayFormat(message, args, null).getMessage();
    }

    private static final Pattern PRINTF = Pattern.compile("%[-#+ 0,(]*\\d*(\\.\\d+)?[sdfxXeE]");

    /** A warning must never be the thing that throws — a bad format string costs the text, not the run. */
    private static String safeFormat(String message, Object... args) {
        try {
            return String.format(message, args);
        } catch (RuntimeException e) {
            return message + " " + Arrays.toString(args);
        }
    }

    /** For tests: the next warning with a key already seen is logged again. */
    public static void forget() {
        WARNED.clear();
    }

    /**
     * Whether this key has been warned about — so that "it said so" can be asserted. Several of the things warned about
     * are otherwise silent (a value dropped on load, a call absorbed, a target that resolved to nothing): the warning is
     * the entire user-visible behaviour, so it is the thing worth asserting.
     */
    public static boolean said(String key) {
        return WARNED.contains(key);
    }

    /**
     * Whether any key beginning with {@code prefix} has been warned about — for "nothing of this kind was said",
     * where the key's end (an exception's class, a name) is whatever went wrong.
     */
    public static boolean saidAny(String prefix) {
        for (String key : WARNED) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
