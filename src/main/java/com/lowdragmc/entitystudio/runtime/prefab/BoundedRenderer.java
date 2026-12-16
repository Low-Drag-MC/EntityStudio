package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;

/**
 * A renderer whose bounds and culling can be set ({@link BoundsSettings}, doc 62 §7) — Unreal's primitive component, and
 * what its blueprints reach of them: two setters, and the three settings that are {@code BlueprintReadOnly}.
 */
@ScriptClass(category = "es_rendering")
public interface BoundedRenderer {

    BoundsSettings boundsSettings();

    /**
     * Grows its bounds about their middle by {@code newBoundsScale}, for a part animated past what it would be culled
     * by. Less than 0, or not a finite number, changes nothing.
     *
     * @param newBoundsScale how many times as big; 1 leaves them as they are
     * @implNote Unreal's {@code SetBoundsScale}.
     */
    @ScriptCallable
    default void setBoundsScale(@ScriptPin(defaultValue = "1") float newBoundsScale) {
        // an infinite box makes the frustum test NaN (0 × ∞) and culls it whenever the view is level
        if (newBoundsScale >= 0f && Float.isFinite(newBoundsScale)) {
            boundsSettings().boundsScale = newBoundsScale;
            boundsSettingsChanged();
        }
    }

    /**
     * Blocks from the camera past which it is not drawn, 0 for none. Less than 0, or no number, changes nothing.
     *
     * @param newCullDistance blocks from the camera, 0 for none
     * @implNote Unreal's {@code SetCullDistance}, which ignores a negative distance too.
     */
    @ScriptCallable(displayName = "Set Max Draw Distance")
    default void setCullDistance(float newCullDistance) {
        if (newCullDistance >= 0f) {
            boundsSettings().maxDrawDistance = newCullDistance;
            boundsSettingsChanged();
        }
    }

    /** After one of the setters here changed its {@link #boundsSettings()}: for a renderer drawn otherwise then. */
    default void boundsSettingsChanged() {}

    /**
     * Blocks from the camera past which it is not drawn, 0 for none: what Set Max Draw Distance sets.
     *
     * @implNote Unreal's {@code LDMaxDrawDistance}, which its editor shows as Desired Max Draw Distance.
     */
    @ScriptProperty(keywords = {"ld max draw distance", "cull distance"})
    default float desiredMaxDrawDistance() {
        return boundsSettings().maxDrawDistance;
    }

    /**
     * Blocks from the camera nearer than which it is not drawn, 0 for none.
     *
     * @implNote Unreal's {@code MinDrawDistance}.
     */
    @ScriptProperty
    default float minDrawDistance() {
        return boundsSettings().minDrawDistance;
    }

    /**
     * Whether it is drawn however far it is.
     *
     * @implNote Unreal's {@code bNeverDistanceCull}.
     */
    @ScriptProperty
    default boolean neverDistanceCull() {
        return boundsSettings().neverDistanceCull;
    }
}
