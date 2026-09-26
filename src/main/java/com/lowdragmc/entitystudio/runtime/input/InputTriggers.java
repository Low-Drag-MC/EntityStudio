package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.input.triggers.ChordBlockerTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.DownTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldAndReleaseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PulseTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedTapTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.ReleasedTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.TapTrigger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link InputTrigger} anyone has declared.
 *
 * <p>By id, never by index. Unlike the movement block registries this one is <b>not</b> on any wire:
 * a trigger runs on the machine with the keyboard and what crosses the network is the request it
 * helped produce. So registration order carries no risk here, and there is no bootstrap ordering
 * trap to guard against — which is worth saying, because the two registries next door look the same
 * and are not.
 *
 * <p>What it is for is the asset: a saved trigger is an id and its authored fields, and this is what
 * turns the id back into an object.
 *
 * <p>{@link #ids()} is the enumeration a dedicated action inspector would list in an "add trigger"
 * menu. There is no such inspector yet — the assets are edited through the generic configurator —
 * so today the only caller is the test that checks the built-ins all registered. Said plainly rather
 * than described as though the menu existed.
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

    private InputTriggers() {
    }

    public static synchronized void register(String id, Supplier<InputTrigger> factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** A fresh instance with default settings, or null when nothing claims that id. */
    public static synchronized InputTrigger create(String id) {
        Supplier<InputTrigger> factory = BY_ID.get(id);
        return factory == null ? null : factory.get();
    }

    /** Registration order, which is the order the editor's menu shows. */
    public static synchronized Set<String> ids() {
        return Set.copyOf(BY_ID.keySet());
    }
}
