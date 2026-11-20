package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * Whether one component of a control's value has a floor, a ceiling, both or neither.
 *
 * @implNote Unreal's {@code FRigControlLimitEnabled}.
 */
public final class RigControlLimit {

    public boolean minimum;
    public boolean maximum;

    public RigControlLimit() {}

    public RigControlLimit(boolean minimum, boolean maximum) {
        this.minimum = minimum;
        this.maximum = maximum;
    }

    public RigControlLimit set(boolean minimum, boolean maximum) {
        this.minimum = minimum;
        this.maximum = maximum;
        return this;
    }

    public boolean any() {
        return minimum || maximum;
    }
}
