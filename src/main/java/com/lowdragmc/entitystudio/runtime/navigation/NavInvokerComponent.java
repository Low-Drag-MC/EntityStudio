package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Has navigation built round its body — Unreal's {@code UNavigationInvokerComponent} (doc 50 §5.11): for a body
 * that follows no path itself — a player, a spawner, a camp — so the AI that come to it find the ground there built.
 * A {@code path_following} builds round its own body already. While it runs, and on the server, which builds.
 */
@ScriptClass(category = "es_ai/es_navigation")
public class NavInvokerComponent extends ESComponent {

    public static final String TYPE = "nav_invoker";

    /**
     * Within this many blocks, navigation is built.
     *
     * @implNote Unreal's {@code TileGenerationRadius}, 3000 cm.
     */
    @Configurable(name = "es.nav_invoker.generation_radius", tips = "es.nav_invoker.generation_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 8f)
    @ScriptProperty(readOnly = true, getter = "generationRadius")
    private float generationRadius = 30f;

    /**
     * Beyond this many blocks from every invoker, built navigation is let go of.
     *
     * @implNote Unreal's {@code TileRemovalRadius}.
     */
    @Configurable(name = "es.nav_invoker.removal_radius", tips = "es.nav_invoker.removal_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 8f)
    @ScriptProperty(readOnly = true, getter = "removalRadius")
    private float removalRadius = 50f;

    @Nullable
    private NavInvoker invoker;

    @Nullable
    private NavigationSystem invokerSystem;

    @Override
    public String type() {
        return TYPE;
    }

    /** Not as it is switched on: ground is built round a body that is in play. */
    @Override
    public void onBeginPlay() {
        startInvoking();
    }

    @Override
    public void onDisable() {
        stopInvoking();
    }

    public float generationRadius() {
        return generationRadius;
    }

    public float removalRadius() {
        return removalRadius;
    }

    /**
     * How far round its body navigation is built, and how far it is kept — Unreal's {@code SetGenerationRadii}: taken up
     * the next time the range is looked at, about a second on. 0 builds nothing.
     */
    public void setGenerationRadii(float generationRadius, float removalRadius) {
        this.generationRadius = Math.max(0f, generationRadius);
        this.removalRadius = Math.max(0f, removalRadius);
        if (this.generationRadius <= 0f) {
            stopInvoking();
        } else if (hasBegunPlay()) {
            startInvoking();
        }
    }

    /**
     * Its body an invoker in the level it is in, reading the radii as they are now — while it is there. A body that
     * goes to another level has its tree built again there (a player through a portal: {@code ESLevelRuntime.forget}
     * on leaving, {@code MpDimensionHopScenario}), and this with it.
     */
    private void startInvoking() {
        Entity host = hostEntity();
        if (invoker != null
                || host == null
                || !(host.level() instanceof ServerLevel server)
                || generationRadius <= 0f) {
            return;
        }
        invoker = new NavInvoker() {
            @Override
            public Vec3 position() {
                return host.position();
            }

            @Override
            public double generationRadius() {
                return generationRadius;
            }

            @Override
            public double removalRadius() {
                return Math.max(removalRadius, generationRadius);
            }

            @Override
            public boolean isValid() {
                return isActive() && !host.isRemoved() && host.level() == server;
            }
        };
        invokerSystem = NavigationSystem.of(server);
        invokerSystem.addInvoker(invoker);
    }

    private void stopInvoking() {
        if (invoker != null && invokerSystem != null) {
            invokerSystem.removeInvoker(invoker);
        }
        invoker = null;
        invokerSystem = null;
    }
}
