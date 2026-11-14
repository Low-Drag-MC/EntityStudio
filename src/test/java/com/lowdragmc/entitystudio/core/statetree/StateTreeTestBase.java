package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/**
 * Unreal's {@code FStateTreeTestBase}, with the automation log rules ({@code AutomationTest.cpp}: the output device's
 * {@code Serialize}, {@code InternalStopTest}, {@code HasMetExpectedMessages}, {@code IsExpectedMessage}): an Error logged
 * during a test that the test did not declare fails it, and a declared message must have turned up exactly as often as
 * declared by the end of the test (after its last Stop) — a count of 0 meaning at least once. As Unreal's, a declared
 * message — {@link #expectError} or {@link #expectWarning} alike — matches a warning or an error. Warnings fail nothing
 * unless declared. Every execution context's log is looked at, and the runtime's own log
 * ({@link StateTreeLog#DEFAULT}, used where there is no context, as Unreal's global log is).
 */
abstract class StateTreeTestBase {

    /** One declared message: a piece of its text, how many times (0 = at least once). */
    private record Expected(String text, int count) {}

    private static final String DEFAULT_LOGGER = "EntityStudio/StateTree";
    private static final List<String> DEFAULT_WARNINGS = Collections.synchronizedList(new ArrayList<>());
    private static final List<String> DEFAULT_ERRORS = Collections.synchronizedList(new ArrayList<>());
    private static final List<Expected> EXPECTED = Collections.synchronizedList(new ArrayList<>());

    static {
        CaptureAppender appender = new CaptureAppender();
        appender.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration configuration = context.getConfiguration();
        configuration.addAppender(appender);
        configuration.getRootLogger().addAppender(appender, Level.WARN, null);
        context.updateLoggers();
        StateTreeLog.DEFAULT.warning("StateTreeTestBase probe");
        if (!DEFAULT_WARNINGS.remove("[es] state tree: StateTreeTestBase probe")) {
            throw new IllegalStateException(
                    "the runtime's own log is not reaching the tests — check the slf4j binding");
        }
    }

    /** The runtime's own log, kept for the test. */
    private static final class CaptureAppender extends AbstractAppender {
        CaptureAppender() {
            super("StateTreeTestCapture", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (!DEFAULT_LOGGER.equals(event.getLoggerName())) {
                return;
            }
            String message = event.getMessage().getFormattedMessage();
            if (event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                DEFAULT_ERRORS.add(message);
            } else if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                DEFAULT_WARNINGS.add(message);
            }
        }
    }

    @BeforeEach
    final void beginLogChecks() {
        StateTreeTestSupport.LOGS.clear();
        DEFAULT_WARNINGS.clear();
        DEFAULT_ERRORS.clear();
        EXPECTED.clear();
    }

    /** Unreal's {@code AddExpectedError(Text, Contains, Count)}. */
    static void expectError(String text, int count) {
        EXPECTED.add(new Expected(text, count));
    }

    /** Unreal's {@code AddExpectedMessage(Text, ELogVerbosity::Warning, Contains, Count)} — the same as an expected error. */
    static void expectWarning(String text, int count) {
        EXPECTED.add(new Expected(text, count));
    }

    @AfterEach
    final void endLogChecks() {
        List<String> errors = new ArrayList<>(DEFAULT_ERRORS);
        List<String> warnings = new ArrayList<>(DEFAULT_WARNINGS);
        synchronized (StateTreeTestSupport.LOGS) {
            for (StateTreeTestSupport.CapturingLog log : StateTreeTestSupport.LOGS) {
                errors.addAll(log.errors);
                warnings.addAll(log.warnings);
            }
        }
        List<String> problems = new ArrayList<>();
        synchronized (EXPECTED) {
            for (Expected expected : EXPECTED) {
                int found = 0;
                for (List<String> pool : List.of(errors, warnings)) {
                    for (int i = pool.size() - 1; i >= 0; i--) {
                        if (pool.get(i).contains(expected.text())) {
                            pool.remove(i);
                            found++;
                        }
                    }
                }
                if (expected.count() == 0 ? found == 0 : found != expected.count()) {
                    problems.add("expected '" + expected.text() + "' "
                            + (expected.count() == 0 ? "at least once" : expected.count() + " time(s)") + ", it came "
                            + found);
                }
            }
        }
        for (String error : errors) {
            problems.add("unexpected error: " + error);
        }
        if (!problems.isEmpty()) {
            fail(String.join("\n", problems));
        }
    }
}
