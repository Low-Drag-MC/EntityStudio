package com.lowdragmc.entitystudio.client.input;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.junit.jupiter.api.Test;

/**
 * The order of the three listeners on {@code RenderFrameEvent.Pre} that share one frame: the frame's length measured,
 * then the input evaluated by it, then the trees advanced. Measured after the input, every timed trigger runs one frame
 * behind; advanced before it, every pose reads last frame's input. Nothing throws either way, so the order is pinned
 * here.
 */
class FrameLengthOrderTest {

    private static EventPriority priority(Class<?> owner, String method) throws NoSuchMethodException {
        return owner.getDeclaredMethod(method, RenderFrameEvent.Pre.class)
                .getAnnotation(SubscribeEvent.class)
                .priority();
    }

    /** {@link EventPriority} runs in declaration order, HIGHEST first. */
    private static boolean before(EventPriority first, EventPriority second) {
        return first.ordinal() < second.ordinal();
    }

    @Test
    void theFrameIsMeasuredBeforeTheInputReadsItAndTheInputLandsBeforeTheTreesAdvance() throws Exception {
        EventPriority measured = priority(ESFrameDriver.class, "onFrameStart");
        EventPriority evaluated = priority(ESClientInput.class, "onRenderFrame");
        EventPriority advanced = priority(ESFrameDriver.class, "onRenderFrame");
        assertTrue(before(measured, evaluated), "measured at " + measured + ", read at " + evaluated);
        assertTrue(before(evaluated, advanced), "input lands at " + evaluated + ", trees advance at " + advanced);
    }
}
