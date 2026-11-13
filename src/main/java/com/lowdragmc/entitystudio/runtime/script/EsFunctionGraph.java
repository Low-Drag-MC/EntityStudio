package com.lowdragmc.entitystudio.runtime.script;

/**
 * A kind of graph whose every run is over before it returns — Unreal's function graph (a {@code const} or a returning
 * {@code BlueprintImplementableEvent} is overridden as one): it is asked something and answers, so nothing in it may
 * wait — no latent call, no task ({@code ScriptMembers.holdsTasks}). A damage formula's graph, a state tree
 * condition's and consideration's.
 */
public interface EsFunctionGraph {}
