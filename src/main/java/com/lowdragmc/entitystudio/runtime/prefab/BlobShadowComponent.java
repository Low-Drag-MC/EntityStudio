package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The round shadow Minecraft draws on the ground under an entity, as wide and as dark as this says: under a prefab's own
 * entity, which has none otherwise, and in the place of the one a mob or a player has. The first that runs on an entity
 * counts; with none running the entity keeps its own.
 *
 * <p>Read every frame from its fields, so a script or an animation changes it by changing them. Its place is the
 * entity's feet, wherever its object is; its object's scale and the entity's widen it.
 *
 * @implNote Unity's Blob Shadow projector. The shadows a shader pack casts are a mesh renderer's Cast Shadow; packs that
 *     do turn Minecraft's round ones off.
 */
@ScriptClass(category = "es_rendering")
public class BlobShadowComponent extends ESComponent {

    public static final String TYPE = "blob_shadow";

    /** The widest Minecraft draws one, blocks. */
    public static final float MAX_RADIUS = 32f;

    /** How far it reaches from the middle, in blocks, at a scale of 1; 0 for no shadow. A player's is 0.5. */
    @Configurable(name = "es.blob_shadow.radius", tips = "es.blob_shadow.radius.tips")
    @ConfigNumber(
            range = {0f, MAX_RADIUS},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"size", "width"})
    public float radius = 0.5f;

    /** How dark it is, from 0 to 1, a mob's; it still fades with the height of the feet and the distance of the eye. */
    @Configurable(name = "es.blob_shadow.strength", tips = "es.blob_shadow.strength.tips")
    @ConfigNumber(
            range = {0f, 1f},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"opacity", "darkness"})
    public float strength = 1f;

    @Override
    public String type() {
        return TYPE;
    }

    /** The one that says what shadow {@code entity} has now; null when it has its own. */
    @Nullable
    public static BlobShadowComponent of(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        List<BlobShadowComponent> all = runtime.findAllCached(BlobShadowComponent.class);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).isActive()) {
                return all.get(i);
            }
        }
        return null;
    }

    /** How far it reaches as it is drawn, blocks; 0 while its object is not shown. */
    public float drawnRadius() {
        ESObject object = owner();
        PrefabInstance tree = tree();
        if (object == null || tree == null || !object.isVisibleInTree()) {
            return 0f;
        }
        Vector3f scale = object.transform().localToWorld().getScale(new Vector3f());
        return radius * Math.max(scale.x, scale.z) * tree.hostScale();
    }
}
