package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The warning says the thing that is missing — which, for fifteen call sites, it once did not: slf4j takes {@code {}}
 * and half the codebase wrote {@code %s}, so the log said "no attribute set called '%s'", never the id. A warning whose
 * entire job is to name an asset and which names none is worse than no warning: it proves the code noticed and tells
 * the reader nothing.
 *
 * <p>Unit tests of a logging helper, which normally would not be worth writing: several things this project warns
 * about are otherwise completely silent — a value dropped on load, a reference that resolved to nothing — so the
 * message is the whole of the user-visible behaviour.
 */
class WarnOnceTest {

    @BeforeEach
    void forget() {
        WarnOnce.forget();
    }

    @Test
    void itSaysSomethingOncePerKey() {
        assertFalse(WarnOnce.said("a"));
        WarnOnce.warn("a", "something");
        assertTrue(WarnOnce.said("a"));

        // a second key still gets its line — "the same problem" is the caller's key, not the text
        assertFalse(WarnOnce.said("b"));
        WarnOnce.warn("b", "something");
        assertTrue(WarnOnce.said("b"));
    }

    @Test
    void bothPlaceholderStylesAreFilledIn() {
        assertEqualsText("[es] no effect called 'estest:x'", WarnOnce.render("no effect called '{}'", "estest:x"));
        assertEqualsText("[es] no effect called 'estest:x'", WarnOnce.render("no effect called '%s'", "estest:x"));
    }

    /** Several of the printf-style messages name two things, and both have to arrive. */
    @Test
    void severalArgumentsAllArrive() {
        assertEqualsText("[es] the effect 'a' names 'b'", WarnOnce.render("the effect '%s' names '%s'", "a", "b"));
        assertEqualsText("[es] the effect 'a' names 'b'", WarnOnce.render("the effect '{}' names '{}'", "a", "b"));
    }

    /**
     * A message with a bare {@code %} and no argument is not a format string, and must not be treated as one —
     * {@code String.format} would throw, and a warning that throws turns a diagnostic into an outage.
     */
    @Test
    void aMessageThatIsNotAFormatStringIsLeftAlone() {
        assertEqualsText(
                "[es] the dial is at 50% of Minecraft's", WarnOnce.render("the dial is at 50% of Minecraft's"));
    }

    /**
     * An exception given for the last {@code {}} is named there. slf4j's own two-argument substitution takes a trailing
     * throwable to be the stack trace to print and leaves its {@code {}} as text — and this class prints no stack trace
     * from it, so "could not build its section: {}" said nothing about why.
     */
    @Test
    void anExceptionGivenForAPlaceholderIsNamedInIt() {
        assertEqualsText(
                "[es] could not build 'abp': java.lang.IllegalStateException: no view",
                WarnOnce.render("could not build '{}': {}", "abp", new IllegalStateException("no view")));
    }

    /** And a broken format string costs the text, not the run. */
    @Test
    void aBrokenFormatStringStillSaysSomething() {
        String rendered = WarnOnce.render("expected %d", "not a number");
        assertTrue(rendered.contains("not a number"), rendered);
    }

    private static void assertEqualsText(String expected, String actual) {
        Assertions.assertEquals(expected, actual);
    }
}
