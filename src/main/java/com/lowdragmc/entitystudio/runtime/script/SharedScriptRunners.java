package com.lowdragmc.entitystudio.runtime.script;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * <b>One runner per script asset per side</b> — what a notify handler shares.
 *
 * <p>Unreal's notify blueprint is one {@code const} object per asset, shared by every mesh that
 * plays the clip ({@code UAnimNotify} is the class default object; doc 24 §5.1). A
 * {@code ScriptNotifyHandler} is likewise one object on the clip, and a thousand pigs playing that
 * clip should not deserialise a thousand graphs. So the runner is looked up here by the asset's
 * tag — <b>by identity</b>, which is the resolver's contract for "the same asset": the library
 * hands back the same tag until the file is saved over, at which point the old runner is simply
 * abandoned to the weak map and a new one is built.
 *
 * <p><b>Per side, because an executor is not thread-safe.</b> A single-player world is one process
 * holding a client and an integrated server, each delivering notifies on its own thread; one runner
 * between them would be two threads in one executor. Two maps, keyed by which side asked.
 *
 * <p>⚠️ Shared means shared: a node that keeps state across runs keeps it across <i>entities</i>
 * here, exactly as in Unreal. {@code EsScriptNodes.AnimNotify} says so to the author.
 */
public final class SharedScriptRunners {

    private static final Map<CompoundTag, EsScriptRunner> CLIENT = new WeakHashMap<>();
    private static final Map<CompoundTag, EsScriptRunner> SERVER = new WeakHashMap<>();

    private SharedScriptRunners() {
    }

    /** The runner for a script tag on one side, built on first sight; null for a tag that does not load. */
    @Nullable
    public static synchronized EsScriptRunner get(@Nullable CompoundTag graphTag, boolean clientSide) {
        if (graphTag == null || graphTag.isEmpty()) {
            return null;
        }
        Map<CompoundTag, EsScriptRunner> side = clientSide ? CLIENT : SERVER;
        EsScriptRunner runner = side.get(graphTag);
        if (runner == null && !side.containsKey(graphTag)) {
            runner = EsScriptRunner.of(graphTag);
            side.put(graphTag, runner);   // null too: a graph that failed to load is not retried every crossing
        }
        return runner;
    }

    /** Forgets every runner. For tests, and for an editor that wants a clean slate. */
    public static synchronized void clear() {
        CLIENT.clear();
        SERVER.clear();
    }
}
