package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What one draw knows about where it is — handed to every texture source resolver and material pass
 * provider, so a source can be "the wearer's skin" and a material "whatever the wearer has on".
 *
 * @param host  the entity wearing the mesh — in an editor preview, the local player standing in for
 *              one ({@code VanillaDrawing.hostFor}); null for an asset tile or a tree in the world
 *              with no host
 * @param owner the object the renderer is on, or null where there is none — an asset tile
 * @param preview whether this is an editor's preview rather than the world
 */
public record MaterialDrawContext(@Nullable Entity host, @Nullable ESObject owner, boolean preview) {

    /** Nothing to go on: an asset tile, a material's own preview. */
    public static final MaterialDrawContext NONE = new MaterialDrawContext(null, null, true);
}
