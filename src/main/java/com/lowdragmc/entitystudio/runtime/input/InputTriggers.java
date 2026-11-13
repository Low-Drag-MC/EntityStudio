package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.input.triggers.ChordBlockerTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.DownTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldAndReleaseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PulseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ReleasedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedTapTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link InputTrigger} anyone has declared: a saved trigger is an id and its authored fields, and this
 * turns the id back into an object.
 *
 * <p>By id, and not on any wire, unlike the movement block registries that look the same: a trigger runs on the
 * machine with the keyboard and only the request it helped produce crosses the network. So registration order
 * carries no risk.
 */
public final class InputTriggers {

    private static final Map<String, Supplier<InputTrigger>> BY_ID = new LinkedHashMap<>();

    static {
        register(DownTrigger.ID, DownTrigger::new);
        register(PressedTrigger.ID, PressedTrigger::new);
        register(ReleasedTrigger.ID, ReleasedTrigger::new);
        register(HoldTrigger.ID, HoldTrigger::new);
        register(HoldAndReleaseTrigger.ID, HoldAndReleaseTrigger::new);
        register(TapTrigger.ID, TapTrigger::new);
        register(RepeatedTapTrigger.ID, RepeatedTapTrigger::new);
        register(RepeatedPressTrigger.ID, RepeatedPressTrigger::new);
        register(PulseTrigger.ID, PulseTrigger::new);
        register(ChordTrigger.ID, ChordTrigger::new);
        register(ChordBlockerTrigger.BLOCKER_ID, ChordBlockerTrigger::new);
    }

    private InputTriggers() {}

    public static synchronized void register(String id, Supplier<InputTrigger> factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** A fresh instance with default settings, or null when nothing claims that id. */
    public static synchronized InputTrigger create(String id) {
        Supplier<InputTrigger> factory = BY_ID.get(id);
        return factory == null ? null : factory.get();
    }

    /** Every registered id, unordered; the editor's kind menu sorts them ({@link InputChains}). */
    public static synchronized Set<String> ids() {
        return Set.copyOf(BY_ID.keySet());
    }
}
