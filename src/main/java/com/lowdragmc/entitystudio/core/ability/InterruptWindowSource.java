package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

/**
 * <b>A notify that is an interruptible window</b> — what {@link InterruptWindows#of} looks for on a montage's notify
 * track. An interface for the reason {@code WarpWindowSource} is one: the notify types live a layer up, the scan here.
 */
public interface InterruptWindowSource {

    /**
     * The abilities that may cut the move short inside this window, by their asset tags — matched as any other tag
     * requirement is, a tag standing for everything under it.
     */
    GameplayTagContainer interruptibleBy();
}
