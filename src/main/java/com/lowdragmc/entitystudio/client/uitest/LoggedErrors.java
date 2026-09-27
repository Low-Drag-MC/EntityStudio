package com.lowdragmc.entitystudio.client.uitest;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>Errors the game logged and carried on from</b>, on the render thread, between {@link #open()} and
 * {@link #close()}.
 *
 * <p>For a gesture whose failure is a caught exception: LDLib2 logs a configurator that threw while refreshing and
 * draws the next frame as if nothing happened, so a check on the screen or on the model passes over it. The log is
 * the only place it shows — which is where an author found the one {@code MovementInputScenario} guards against.
 */
public final class LoggedErrors {

    private static final List<String> ERRORS = new CopyOnWriteArrayList<>();
    private static final AbstractAppender APPENDER = new AbstractAppender("es_uitest_logged_errors", null, null,
            true, Property.EMPTY_ARRAY) {
        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.ERROR) && "Render thread".equals(event.getThreadName())) {
                ERRORS.add(event.getLoggerName() + ": " + event.getMessage().getFormattedMessage()
                        + (event.getThrown() == null ? "" : " (" + event.getThrown() + ")"));
            }
        }
    };

    private LoggedErrors() {
    }

    /** Starts collecting, from nothing. */
    public static void open() {
        ERRORS.clear();
        if (!APPENDER.isStarted()) {
            APPENDER.start();
        }
        root().addAppender(APPENDER);
    }

    /** Stops collecting; what was collected stays readable. Safe to call when not open. */
    public static void close() {
        root().removeAppender(APPENDER);
    }

    public static List<String> errors() {
        return List.copyOf(ERRORS);
    }

    private static Logger root() {
        return (Logger) LogManager.getRootLogger();
    }
}
