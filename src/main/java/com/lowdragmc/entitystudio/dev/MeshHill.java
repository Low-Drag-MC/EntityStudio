package com.lowdragmc.entitystudio.dev;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Ground that is not blocks: a hill of a mesh, drawn and solid. Made in memory, so only a client in the same process as
 * the server sees it.
 */
public final class MeshHill {

    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "dev_mesh_hill");

    public static final String TAG = "es_dev_mesh_hill";

    private static final String REF = PREFAB.toString();
    private static final int CELLS = 20;
    private static final float WIDE = 10f;

    private static boolean registered;

    private MeshHill() {}

    /** How high it is, {@code x, z} from its middle. */
    public static double height(double x, double z) {
        return 0.8 + 0.4 * Math.sin(x * 0.9 + 0.4) + 0.3 * Math.cos(z * 1.1);
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        Mesh hill = mesh();
        CollisionMesh solid = CollisionMesh.of(hill);
        MaterialData stone = MaterialData.defaultMaterial("DevMeshHill")
                .withParam(
                        BuiltinShaders.BASE_COLOR,
                        MaterialValue.texture(TextureBinding.of(new GameTextureSource(
                                ResourceLocation.withDefaultNamespace("textures/block/stone_bricks.png"), false))));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.MESH, ref -> ref.equals(REF) ? hill : null));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.COLLISION_MESH, ref -> ref.equals(REF) ? solid : null));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.MATERIAL, ref -> ref.equals(REF) ? stone : null));
        Prefabs.register(PREFAB, () -> {
            ESObject root = new ESObject("DevMeshHill");
            MeshRendererComponent renderer = root.addComponent(new MeshRendererComponent());
            renderer.setMeshName(REF);
            renderer.setMaterials(new String[] {REF});
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.MESH;
            collider.shape().mesh = AssetRef.of(REF);
            collider.shape().meshTwoSided = true;
            collider.setProfile(CollisionProfiles.BLOCK_ALL);
            root.addComponent(collider);
            return root;
        });
    }

    static void place(ServerLevel level, Vec3 at) {
        register();
        StudioEntities.spawn(level, PREFAB, at, new Quaternionf(), StudioEntities.Options.DEFAULT, null)
                .addTag(TAG);
        stand(level, EntityType.VILLAGER, at, -2, 2);
        stand(level, EntityType.HORSE, at, 1.5, 1.5);
    }

    private static void stand(ServerLevel level, EntityType<? extends Mob> type, Vec3 at, double x, double z) {
        Mob mob = type.create(level);
        mob.moveTo(at.x + x, at.y + height(x, z) + 0.05, at.z + z, 30f, 0f);
        mob.setNoAi(true);
        mob.addTag(TAG);
        level.addFreshEntity(mob);
    }

    static void clear(ServerLevel level) {
        List<Entity> placed = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.getTags().contains(TAG)) {
                placed.add(entity);
            }
        }
        placed.forEach(Entity::discard);
    }

    private static Mesh mesh() {
        int row = CELLS + 1;
        float[] positions = new float[row * row * 3];
        float[] normals = new float[row * row * 3];
        float[] uvs = new float[row * row * 2];
        int[] triangles = new int[CELLS * CELLS * 6];
        int next = 0;
        Vector3f normal = new Vector3f();
        for (int i = 0; i <= CELLS; i++) {
            for (int j = 0; j <= CELLS; j++) {
                int v = i * row + j;
                float x = (i / (float) CELLS - 0.5f) * WIDE;
                float z = (j / (float) CELLS - 0.5f) * WIDE;
                positions[v * 3] = x;
                positions[v * 3 + 1] = (float) height(x, z);
                positions[v * 3 + 2] = z;
                normal.set((float) (height(x - 0.05, z) - height(x + 0.05, z)), 0.1f, (float)
                                (height(x, z - 0.05) - height(x, z + 0.05)))
                        .normalize();
                normals[v * 3] = normal.x;
                normals[v * 3 + 1] = normal.y;
                normals[v * 3 + 2] = normal.z;
                uvs[v * 2] = x;
                uvs[v * 2 + 1] = z;
                if (i < CELLS && j < CELLS) {
                    for (int corner : new int[] {v, v + 1, v + row + 1, v, v + row + 1, v + row}) {
                        triangles[next++] = corner;
                    }
                }
            }
        }
        return new Mesh("DevMeshHill", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, uvs, null, null, null, triangles)
        });
    }
}
