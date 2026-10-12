package com.lowdragmc.entitystudio.runtime.script;

/**
 * <b>A kind of graph whose every run is over before it returns</b> — Unreal's function graph (a {@code const} or a
 * returning {@code BlueprintImplementableEvent} is overridden as one, {@code EdGraphSchema_K2.cpp:932-938}): it is asked
 * something and answers, so nothing in it may wait — no latent call, no task ({@code ScriptMembers.holdsTasks}). A damage
 * formula's graph, a state tree condition's and consideration's.
 */
public interface EsFunctionGraph {
}
