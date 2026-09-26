package com.lowdragmc.entitystudio.runtime.event;

/**
 * <b>One firing, as a script run carries it</b>: which event, raised by what, handing over what. A node
 * after the entry that wants the payload itself — a hit, an overlap — asks the run for it by type, as it
 * always has; the run looks inside this.
 */
public record ESEventCall(ESEvent<?, ?> event, Object source, Object payload) {
}
