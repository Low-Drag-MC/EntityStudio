package com.lowdragmc.entitystudio.core.statetree;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Where a state tree says what went wrong</b> — Unreal's {@code STATETREE_LOG} warnings and errors. The default goes to the
 * log; a test puts its own in to count what it expects (Unreal's {@code AddExpectedError}).
 */
public interface StateTreeLog {

    void warning(String message);

    void error(String message);

    /** What Unreal says at its {@code Log} verbosity — nothing wrong, only what was done. */
    default void info(String message) {
    }

    /** Into a compiler log — what a tree's link has to say while it compiles. */
    static StateTreeLog forCompiler(StateTreeCompilerLog log) {
        return new StateTreeLog() {
            @Override
            public void warning(String message) {
                log.warning("", message);
            }

            @Override
            public void error(String message) {
                log.error("", message);
            }
        };
    }

    /** The log — no game classes, so the runtime runs under JUnit as it is. */
    StateTreeLog DEFAULT = new StateTreeLog() {
        private static final Logger LOGGER = LoggerFactory.getLogger("EntityStudio/StateTree");

        @Override
        public void warning(String message) {
            LOGGER.warn("[es] state tree: {}", message);
        }

        @Override
        public void error(String message) {
            LOGGER.error("[es] state tree: {}", message);
        }

        @Override
        public void info(String message) {
            LOGGER.info("[es] state tree: {}", message);
        }
    };
}
