package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Changes the ground's area round its body — Unreal's {@code UNavModifierComponent} (doc 60 §3.1): the cells in
 * its box become {@link #areaClass} — by default {@link NavAreas#NULL}, nobody — or, with an area to replace, only the
 * cells of that one. The box is the body's own when it has one that is in the way, otherwise {@link #failsafeExtent}
 * round it ({@link #boxOf}); it follows the body, and what it leaves and comes to is built again. While it runs, and on
 * the server, which builds.
 */
@ScriptClass(category = "es_ai/es_navigation")
public class NavModifierComponent extends ESComponent {

    public static final String TYPE = "nav_modifier";

    /**
     * The area given inside the box. Blank changes nothing.
     *
     * @implNote Unreal's {@code AreaClass}.
     */
    @Configurable(name = "es.nav_modifier.area_class", tips = "es.nav_modifier.area_class.tips")
    @ScriptProperty(readOnly = true, getter = "areaClass")
    private NavAreaName areaClass = NavAreaName.of(NavAreas.NULL);

    /**
     * Only the cells of this area are given it. Blank: every cell.
     *
     * @implNote Unreal's {@code AreaClassToReplace}.
     */
    @Configurable(name = "es.nav_modifier.area_class_to_replace", tips = "es.nav_modifier.area_class_to_replace.tips")
    @ScriptProperty(readOnly = true, getter = "areaClassToReplace")
    private NavAreaName areaClassToReplace = NavAreaName.NONE;

    /** Half the box, blocks, round where the body is when it has no box of its own — Unreal's {@code FailsafeExtent}. */
    @Configurable(name = "es.nav_modifier.failsafe_extent", tips = "es.nav_modifier.failsafe_extent.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 0.5f)
    private final Vector3f failsafeExtent = new Vector3f(1f, 1f, 1f);

    /** Whether the ground a body's height under the box is in it too — Unreal's {@code bIncludeAgentHeight}. */
    @Configurable(name = "es.nav_modifier.include_agent_height", tips = "es.nav_modifier.include_agent_height.tips")
    private boolean includeAgentHeight = true;

    @Nullable
    private NavModifierSource source;

    @Nullable
    private NavigationSystem sourceSystem;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        start();
    }

    @Override
    public void onDisable() {
        stop();
    }

    public NavAreaName areaClass() {
        return areaClass;
    }

    public NavAreaName areaClassToReplace() {
        return areaClassToReplace;
    }

    public Vector3f failsafeExtent() {
        return failsafeExtent;
    }

    public boolean includeAgentHeight() {
        return includeAgentHeight;
    }

    /**
     * The area given inside the box from now on; built again by the next tick.
     *
     * @param area a ground area's id; blank changes nothing
     * @implNote Unreal's {@code SetAreaClass}.
     */
    @ScriptCallable(name = "setAreaClass")
    public void setAreaClass(@Nullable NavAreaName area) {
        this.areaClass = area == null ? NavAreaName.NONE : area;
    }

    /**
     * Only the cells of this area given it from now on; built again by the next tick.
     *
     * @param area a ground area's id; blank for every cell
     * @implNote Unreal's {@code SetAreaClassToReplace}.
     */
    @ScriptCallable(name = "setAreaClassToReplace")
    public void setAreaClassToReplace(@Nullable NavAreaName area) {
        this.areaClassToReplace = area == null ? NavAreaName.NONE : area;
    }

    public void setFailsafeExtent(float x, float y, float z) {
        failsafeExtent.set(Math.max(0f, x), Math.max(0f, y), Math.max(0f, z));
    }

    public void setIncludeAgentHeight(boolean includeAgentHeight) {
        this.includeAgentHeight = includeAgentHeight;
    }

    /**
     * The modifier it lays now, or null — when it is off, has no body, or names an area nobody registered (an area to
     * replace nobody registered as well: replacing nothing, it changes nothing).
     */
    @Nullable
    public NavModifier modifier() {
        Entity host = hostEntity();
        NavArea area = areaClass.resolve();
        NavArea replace = areaClassToReplace.resolve();
        if (host == null || area == null || !areaClassToReplace.isBlank() && replace == null) {
            return null;
        }
        AABB box = boxOf(host, failsafeExtent);
        return new NavModifier(
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, area, replace, includeAgentHeight);
    }

    /**
     * The box a modifier on {@code host} covers: its own, when it has one that is in navigation's way — what Unreal's
     * component reads from the actor's collision — or {@code extent} each way round its middle. Not the box of a body
     * that moves itself, a living one or one a mover moves: Unreal's character capsule does not affect navigation (the
     * {@code ACharacter} constructor calls {@code SetCanEverAffectNavigation(false)}, and the pawn's
     * {@code bCanAffectNavigationGeneration}, which we have no counterpart for, is what turns it back on), so a
     * modifier on a character has its failsafe box round the capsule's middle.
     */
    static AABB boxOf(Entity host, Vector3f extent) {
        AABB own = host.getBoundingBox();
        boolean hasBox = own.getXsize() > 0 && own.getYsize() > 0 && own.getZsize() > 0;
        if (hasBox && !(host instanceof LivingEntity) && DrivenEntities.drivingMover(host) == null) {
            return own;
        }
        Vec3 middle = hasBox ? own.getCenter() : host.position();
        return new AABB(
                middle.x - extent.x,
                middle.y - extent.y,
                middle.z - extent.z,
                middle.x + extent.x,
                middle.y + extent.y,
                middle.z + extent.z);
    }

    private void start() {
        Entity host = hostEntity();
        if (source != null || host == null || !(host.level() instanceof ServerLevel server)) {
            return;
        }
        source = NavModifierSource.of(host, this::isActive, this::modifier);
        sourceSystem = NavigationSystem.of(server);
        sourceSystem.addModifierSource(source);
    }

    private void stop() {
        if (source != null && sourceSystem != null) {
            sourceSystem.removeModifierSource(source);
        }
        source = null;
        sourceSystem = null;
    }
}
