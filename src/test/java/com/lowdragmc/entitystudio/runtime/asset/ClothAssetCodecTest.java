package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothConfig;
import com.lowdragmc.entitystudio.core.cloth.ClothConfigTest;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** A cloth on disk: every authored field back as it went, through the bytes; a missing one its default. */
class ClothAssetCodecTest {

    @Test
    void aClothWithEveryFieldSetComesBackEqual() throws IOException, IllegalAccessException {
        float[] positions = {0, 0, 0, 1, 0, 0, 1, -1, 0, 0, -1, 0};
        SubMesh quad = new SubMesh(
                0,
                positions,
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[8],
                null,
                new byte[16],
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {0, 3, 2, 0, 2, 1});
        Mesh mesh = new Mesh("quad", new String[] {"root"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {quad});
        ClothAsset asset = ClothAsset.create("es:meshes/cape", mesh, 0, -1);
        asset.physicsAsset = "es:physics/body";
        asset.simSubmesh = 3;
        asset.hideSimMesh = false;
        asset.useMultipleInfluences = true;
        asset.skinningKernelRadius = 0.4f;
        asset.smoothTransition = true;
        asset.skinBlend = new float[] {0, 0.25f, 0.5f, 1};
        asset.masks.get(0).values[2] = 0.7f;
        asset.masks.add(new ClothMask("Stiff hem", ClothTarget.EDGE_STIFFNESS, false, new float[] {1, 0.5f, 0, 0.25f}));
        asset.masks.add(new ClothMask("Ends", ClothTarget.TETHER_ENDS, true, new float[] {0, 0, 1, 1}));

        ClothConfig c = asset.config;
        c.massMode = ClothConfig.MassMode.TOTAL;
        c.uniformMass = 0.002f;
        c.totalMass = 1.5f;
        c.density = 0.2f;
        c.minPerParticleMass = 0.0003f;
        c.useBendingElements = true;
        c.bucklingRatio = 0.4f;
        c.useGeodesicTethers = false;
        c.collisionThickness = 0.03f;
        c.friction = 0.3f;
        c.useCcd = true;
        c.useSelfCollisions = true;
        c.selfCollisionThickness = 0.035f;
        c.selfCollisionFriction = 0.45f;
        c.useSelfIntersections = true;
        c.useSelfCollisionSpheres = true;
        c.selfCollisionSphereRadius = 0.012f;
        c.selfCollisionSphereStiffness = 0.65f;
        c.selfCollisionSphereRadiusCullMultiplier = 2.5f;
        c.useLegacyBackstop = true;
        c.damping = 0.05f;
        c.localDamping = 0.2f;
        c.enableOuterDrag = true;
        c.enableOuterLift = true;
        c.useGravityOverride = true;
        c.gravityScale = 0.5f;
        c.gravity.set(1, -3, 2);
        c.velocityScaleSpace = ClothConfig.VelocityScaleSpace.COMPONENT;
        c.linearVelocityScale.set(0.1f, 0.2f, 0.3f);
        c.enableLinearVelocityClamping = true;
        c.maxLinearVelocity.set(4, 5, 6);
        c.enableLinearAccelerationClamping = true;
        c.maxLinearAcceleration.set(100, 200, 300);
        c.angularVelocityScale = 0.6f;
        c.enableAngularVelocityClamping = true;
        c.maxAngularVelocity = 50;
        c.enableAngularAccelerationClamping = true;
        c.maxAngularAcceleration = 900;
        c.fictitiousForces = ClothConfig.FictitiousForces.APPLIED_SCALE;
        c.fictitiousAngularScale = 1.5f;
        c.iterationCount = 3;
        c.maxIterationCount = 7;
        c.subdivisionCount = 2;
        float k = 0.1f;
        for (ClothTarget target : ClothTarget.values()) {
            if (c.weighted(target) != null) {
                c.weighted(target).set(k, 1 - k);
                k += 0.03f;
            }
        }
        // every field, not the whole: one left at its default would come back equal however the codec dropped it. A
        // field added later and not set above is moved here, so it is covered too
        ClothConfig defaults = new ClothConfig();
        for (Field field : configFields()) {
            if (Objects.equals(field.get(defaults), field.get(c))) {
                ClothConfigTest.move(field, c);
            }
            assertNotEquals(field.get(defaults), field.get(c), field.getName() + " moved off its default");
        }

        ClothAsset back = ClothAssetCodec.read(throughBytes(ClothAssetCodec.write(asset)));
        assertEquals(asset, back);
    }

    /**
     * Each setting on its own, moved off its default, comes back moved and as it went: a setting the codec forgot would
     * come back as its default, which a cloth with everything set can hide behind another's difference.
     */
    @Test
    void eachSettingOnItsOwnComesBackAsItWent() throws IOException, IllegalAccessException {
        int checked = 0;
        for (Field field : configFields()) {
            ClothAsset asset = new ClothAsset();
            ClothConfigTest.move(field, asset.config);
            ClothAsset back = ClothAssetCodec.read(throughBytes(ClothAssetCodec.write(asset)));
            assertEquals(field.get(asset.config), field.get(back.config), field.getName() + " came back as it went");
            assertNotEquals(field.get(new ClothConfig()), field.get(back.config), field.getName() + " not its default");
            assertEquals(asset.config, back.config, field.getName() + ": and nothing else changed");
            checked++;
        }
        assertTrue(checked > 50, "the settings were found: " + checked);
    }

    /** The configuration's settings: its public instance fields. */
    private static List<Field> configFields() {
        List<Field> fields = new ArrayList<>();
        for (Field field : ClothConfig.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && Modifier.isPublic(field.getModifiers())) {
                fields.add(field);
            }
        }
        return fields;
    }

    @Test
    void aMissingValueReadsAsItsDefault() {
        ClothAsset back = ClothAssetCodec.read(new CompoundTag());
        ClothAsset fresh = new ClothAsset();
        assertEquals(fresh.config, back.config);
        assertEquals(-1, back.simSubmesh);
        assertEquals(fresh.skinningKernelRadius, back.skinningKernelRadius);
    }

    private static CompoundTag throughBytes(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }
}
