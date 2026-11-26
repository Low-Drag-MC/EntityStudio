package com.lowdragmc.entitystudio.runtime.wind;

/**
 * How a {@link WindSourceComponent} blows.
 *
 * @implNote Unreal's {@code EWindSourceType}. A class of its own rather than a {@code Type} nested in the component, as
 *     its name is what a script's enum picker lists it by.
 */
public enum WindSourceType {
    /** The same way everywhere in the level, along its object's forward */
    DIRECTIONAL,
    /** Out from its object every way, as far as its radius */
    POINT
}
