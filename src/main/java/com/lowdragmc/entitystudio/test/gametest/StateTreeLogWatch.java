package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.statetree.StateTreeLog;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;

/**
 * <b>A GameTest fails on a state tree error it did not expect</b> — as Unreal's automation tests fail on an Error nobody
 * declared, and as the JUnit ports do ({@code StateTreeTestBase}): a failure the tree recovers from — a task failing, the
 * root selected again — is only ever an ERROR line, which a test would otherwise pass straight through (doc 52 §3.10.1). A
 * body {@link #watch watched} fails its test on the next tick after an ERROR the state tree log writes about it — the
 * component begins each line with its body — unless the test {@link #expect expected} it. One written on the tick the test
 * succeeds is not seen.
 */
public final class StateTreeLogWatch {

    // ⚠️ not LOGGER: inside an appender that name is AbstractLifeCycle's status logger, and a String is never equal to
    // it
    private static final String LOGGER_NAME = "EntityStudio/StateTree";
    private static final String PROBE = "StateTreeLogWatch probe";
    private static final List<String> ERRORS = new CopyOnWriteArrayList<>();
    private static final Map<Entity, List<String>> EXPECTED = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile boolean installed;
    private static volatile long installedAt;
    private static volatile boolean probed;

    private StateTreeLogWatch() {}

    /** From now, an ERROR the state tree log writes about {@code body} fails the test — unless {@link #expect expected}. */
    public static void watch(GameTestHelper helper, Entity body) {
        install();
        int[] next = {ERRORS.size()};
        String mark = "/" + body.getId() + ", l=";
        helper.onEachTick(() -> {
            // a watch that hears nothing passes everything: the probe written as it was put in must have come through
            if (!probed && System.nanoTime() - installedAt > 2_000_000_000L) {
                throw new GameTestAssertException("the state tree log does not reach StateTreeLogWatch");
            }
            while (next[0] < ERRORS.size()) {
                String error = ERRORS.get(next[0]++);
                if (error.contains(mark) && !expected(body, error)) {
                    throw new GameTestAssertException("a state tree error the test did not expect: " + error);
                }
            }
        });
    }

    /** Errors about {@code body} the test means to cause: each holding one of {@code parts}. */
    public static void expect(Entity body, String... parts) {
        EXPECTED.computeIfAbsent(body, b -> new CopyOnWriteArrayList<>()).addAll(List.of(parts));
    }

    private static boolean expected(Entity body, String error) {
        for (String part : EXPECTED.getOrDefault(body, List.of())) {
            if (error.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static synchronized void install() {
        if (installed) {
            return;
        }
        AbstractAppender appender =
                new AbstractAppender("EsStateTreeLogWatch", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        if (!LOGGER_NAME.equals(event.getLoggerName())) {
                            return;
                        }
                        String message = event.getMessage().getFormattedMessage();
                        if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                            ERRORS.add(message);
                        } else if (message.endsWith(PROBE)) {
                            probed = true;
                        }
                    }
                };
        appender.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration configuration = context.getConfiguration();
        configuration.addAppender(appender);
        configuration.getRootLogger().addAppender(appender, Level.WARN, null);
        context.updateLoggers();
        installed = true;
        installedAt = System.nanoTime();
        StateTreeLog.DEFAULT.warning(PROBE);
    }
}
