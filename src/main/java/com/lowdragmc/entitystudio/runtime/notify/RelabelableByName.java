package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.Notify;

/**
 * The notify types whose identity is a name the author types — named, montage and script, each in an instant and a
 * window flavour, and the attack, motion warp and script root motion windows. Each carries one {@code @Configurable}
 * name field and answers {@link Notify#relabel} with the same four lines; this is those four lines, once.
 *
 * <p>{@link #relabelName} rather than {@code relabel}: {@link Notify} already declares a concrete {@code relabel}, and
 * a superclass method always beats an interface default ("class wins"), so a default named {@code relabel} would
 * compile and then silently never run. Each type overrides {@code relabel} and forwards here, the one arrangement the
 * compiler can check.
 *
 * <p>Not a base class because these types sit in two hierarchies — {@code ConfiguredInstantNotify} and
 * {@code ConfiguredStateNotify} — and Java has one superclass.
 */
public interface RelabelableByName {

    String name();

    void setName(String name);

    /**
     * Sets the name, treating null as empty.
     *
     * @return whether anything changed — an unchanged name must not bump the document's version, or
     *         retyping a name into the same name would push a history entry that undoes nothing
     */
    default boolean relabelName(String label) {
        String next = label == null ? "" : label;
        if (next.equals(name())) {
            return false;
        }
        setName(next);
        return true;
    }
}
