package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.gui.editor.view.TransportBar;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Slider;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.Component;

/**
 * The simulation's transport, under the viewport while it runs (ours — UE's PhAT has none): Persona's transport over the
 * simulation's own clock — a tick back, pause / go on, a tick on, back to the start of what was kept, back to now, the
 * rate (slow motion) — and the last ten seconds to drag back through, to find the moment something went through
 * something. Looking back only shows what was drawn; going on carries on from now. While nothing simulates, the preview
 * animation's: start over, pause / play, the rate — one rate for both.
 */
final class SimulationBar extends UIElement {

    private final PhysicsSimulation simulation;
    private final BooleanSupplier hasAnimation;
    private final TransportBar simulating;
    private final TransportBar animating;
    private final Slider.Horizontal history = new Slider.Horizontal();
    private final Label when = new Label();
    /** Shown while something is pinned */
    private final Button releasePins = new Button();

    SimulationBar(PhysicsSimulation simulation, TransportBar.Target animation, BooleanSupplier hasAnimation) {
        this.simulation = simulation;
        this.hasAnimation = hasAnimation;
        addClass("es-physics-simulation-bar");
        setId("es_physics_sim_bar");
        layout(l -> {
            l.widthPercent(100);
            l.height(16);
            l.paddingHorizontal(2);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(4);
        });
        simulating = new TransportBar(target(), "es_physics_sim");
        addChild(simulating);
        animating = new TransportBar(animation, "es_physics_anim");
        addChild(animating);

        history.setRange(-PhysicsSimulation.HISTORY, 0);
        history.setValue(0f, false);
        history.setId("es_physics_sim_history");
        history.layout(l -> l.flex(1));
        history.style(style -> style.tooltips(Component.translatable("es.physics.sim.history.tips")));
        history.setOnValueChanged(value -> {
            float[] kept = simulation.kept();
            if (kept != null) {
                simulation.review(kept[1] + value);
            }
        });
        addChild(history);

        when.setId("es_physics_sim_when");
        when.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        when.layout(l -> l.width(52).heightPercent(100));
        addChild(when);

        releasePins
                .setText("es.physics.sim.release_pins")
                .setOnClick(e -> simulation.releasePins())
                .setId("es_physics_sim_release_pins");
        releasePins.style(style -> style.tooltips(Component.translatable("es.physics.sim.release_pins.tips")));
        addChild(releasePins);

        follow();
    }

    /**
     * Shown while simulating, or while there is a preview animation to play; the slider and the time follow the simulation
     * unless the slider is in the hand. ⚠️ Called by the viewport's tick: a hidden element gets no ticks of its own, so it
     * could never show itself again.
     */
    void follow() {
        boolean running = simulation.isRunning();
        boolean visible = running || hasAnimation.getAsBoolean();
        if (isDisplayed() != visible) {
            setDisplay(visible);
        }
        if (!visible) {
            return;
        }
        show(simulating, running);
        show(history, running);
        show(when, running);
        show(animating, !running);
        show(releasePins, running && !simulation.pinned().isEmpty());
        if (!running) {
            return;
        }
        float[] kept = simulation.kept();
        Float reviewing = simulation.reviewing();
        float back = kept == null || reviewing == null ? 0 : reviewing - kept[1];
        if (!history.isDragging()) {
            history.setValue(back, false);
        }
        String now = reviewing == null
                ? Component.translatable(simulation.isPaused() ? "es.physics.sim.paused" : "es.physics.sim.live")
                        .getString()
                : String.format(Locale.ROOT, "%.2f s", back);
        if (!now.equals(shown)) {
            shown = now;
            when.setText(Component.literal(now));
        }
    }

    private String shown = "";

    private static void show(UIElement element, boolean shown) {
        if (element.isDisplayed() != shown) {
            element.setDisplay(shown);
        }
    }

    private TransportBar.Target target() {
        return new TransportBar.Target() {
            @Override
            public boolean isPlaying() {
                return !simulation.isPaused();
            }

            @Override
            public void play() {
                simulation.resume();
            }

            @Override
            public void pause() {
                simulation.pause();
            }

            /** The first moment kept */
            @Override
            public void toStart() {
                float[] kept = simulation.kept();
                if (kept != null) {
                    simulation.review(kept[0]);
                }
            }

            @Override
            public boolean canScrub() {
                return true;
            }

            /** Now, still paused */
            @Override
            public void toEnd() {
                float[] kept = simulation.kept();
                if (kept != null) {
                    simulation.review(kept[1]);
                }
            }

            @Override
            public void stepBackward() {
                simulation.stepBackward();
            }

            @Override
            public void stepForward() {
                simulation.stepForward();
            }

            @Override
            public float playRate() {
                return simulation.rate();
            }

            @Override
            public void setPlayRate(float rate) {
                simulation.setRate(rate);
            }
        };
    }
}
