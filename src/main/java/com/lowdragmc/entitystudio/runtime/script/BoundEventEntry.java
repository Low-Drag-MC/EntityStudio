package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * <b>An entry node that a declared event starts</b> — Unreal's component-bound event: the script is
 * subscribed to the event on whatever the event's locator finds for it, and every firing its filters let
 * through runs the node, with the firing as the run's extra ({@code ESEventCall}).
 *
 * <p>The generic {@code Event} node is one; a node whose shape Unreal gives its own node type (an input
 * action) is another. Either way nothing about the event is written into {@code ScriptComponent}.
 */
public interface BoundEventEntry {

    /** The event it starts on, or null while none is picked. */
    @Nullable
    ESEvent<?, ?> event();

    /** Which object's source it hears, by name; blank for the event's own default. */
    String objectName();

    /**
     * The event's filters the node fixes as options, by filter name — an input action's action, which decides
     * the node's pins. A filter with no value here lets everything through; one the node offers as a pin is
     * the node's own to check when it runs.
     */
    Map<String, String> filterOptions();
}
