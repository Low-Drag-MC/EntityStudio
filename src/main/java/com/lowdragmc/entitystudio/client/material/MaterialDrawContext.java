package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What one draw knows about where it is — handed to every texture source resolver and material pass
 * provider, so a source can be "the wearer's skin" and a material "whatever the wearer has on".
 *
 * @param host    the entity wearing the mesh — in an editor preview, the local player standing in for
 *                one ({@code VanillaDrawing.hostFor}); null for an asset tile or a tree in the world
 *                with no host
 * @param owner   the object the renderer is on, or null where there is none — an asset tile
 * @param preview whether this is an editor's preview rather than the world
 * @param worldUi the World UI whose own panel this draws, whose picture the World UI source shows; null for a mesh,
 *                which shows its object's
 */
public record MaterialDrawContext(
        @Nullable Entity host, @Nullable ESObject owner, boolean preview, @Nullable WorldUIComponent worldUi) {

    /** Nothing to go on: an asset tile, a material's own preview. */
    public static final MaterialDrawContext NONE = new MaterialDrawContext(null, null, true);

    /** A mesh's draw. */
    public MaterialDrawContext(@Nullable Entity host, @Nullable ESObject owner, boolean preview) {
        this(host, owner, preview, null);
    }
}
