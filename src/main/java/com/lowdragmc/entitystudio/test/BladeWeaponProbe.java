package com.lowdragmc.entitystudio.test;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FollowPoseComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a side has of a wearer's blade (doc 76 §10.6), for {@code es_blade_weapon} and {@code es_mp_blade_weapon}: the
 * built-in player on {@link ESMount#BODY}, the blade weapon on {@link #MOUNT}. Common code: the server asks it too.
 */
public final class BladeWeaponProbe {

    /** The weapon's name in the tests: its prefab is {@code PrefabLoader.defaultId(PrefabLoader.nameFrom(NAME))}. */
    public static final String NAME = "UitestBlade";

    public static final String MOUNT = "mainhand";

    /** The two blade bones the take bends. */
    public static final String[] BENDING = {"blade_1", "blade_2"};

    /** The body's and the blade's grips are one matrix copied: float noise, no more. */
    public static final float GAP = 1e-3f;

    public static final float DEGREE = (float) Math.toRadians(1);

    /** The most the body's root may turn in the swing: the take keys none; turned round it is half a circle. */
    public static final float TURN = 5f * DEGREE;

    /** The least the grip goes from where it rested, under the body's root: the arm swinging, not the body moving. */
    public static final float SWING = 0.3f;

    private BladeWeaponProbe() {}

    /** What the frames of a swing showed, from a wearer at rest. */
    public static final class Seen {
        /** The body's grip under the body's root, at rest. */
        private final Vector3f rest;

        public int frames;
        public float maxGap;
        public float maxError;
        public float maxBend;
        public float maxTravel;
        public float maxTurn;

        /** @param wearer at rest, before the swing */
        public Seen(Entity wearer) {
            rest = gripUnderRoot(wearer);
        }

        /** One frame of {@code wearer} as this side draws it: the grips, the blade's bend, where the body is. */
        public void record(Entity wearer) {
            frames++;
            maxGap = Math.max(maxGap, gripGap(wearer));
            maxTravel = Math.max(maxTravel, gripUnderRoot(wearer).distance(rest));
            for (String bone : BENDING) {
                maxBend = Math.max(maxBend, bend(wearer, bone));
            }
            maxTurn = Math.max(maxTurn, bodyTurn(wearer));
        }

        /** Every frame: the grips together, the arm swung, the blade bent a long way, the body facing ahead. */
        public boolean swung() {
            return frames >= 10 && maxGap < GAP && maxTravel > SWING && maxBend > 20f * DEGREE && maxTurn < TURN;
        }

        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT,
                    "%d frames at full weight: grip gap %.6f at most; grip went %.3f from where it rested; "
                            + "blade %.2f° off the take at most, bent %.1f° at most; body turned %.1f° at most",
                    frames,
                    maxGap,
                    maxTravel,
                    Math.toDegrees(maxError),
                    Math.toDegrees(maxBend),
                    Math.toDegrees(maxTurn));
        }
    }

    /** Whether {@code wearer}'s blade follows its body's blueprint here. */
    public static boolean following(@Nullable Entity wearer) {
        FollowPoseComponent follow = follow(wearer);
        AnimationBlueprintComponent body = body(wearer);
        return follow != null
                && body != null
                && body.instance() != null
                && follow.isFollowing()
                && follow.getLeaderPoseComponent() == body;
    }

    /** Whether {@code wearer}'s ability system holds what the blade grants. */
    public static boolean granted(@Nullable Entity wearer) {
        PrefabInstance blade = tree(wearer, MOUNT);
        AbilitySystemComponent system = wearer == null ? null : AbilitySystems.of(wearer);
        AbilityGrantComponent grant = blade == null ? null : blade.root().getComponent(AbilityGrantComponent.class);
        if (system == null || grant == null || grant.abilityEntries().isEmpty()) {
            return false;
        }
        // by what the reference resolves to: the library's id is not spelled as the reference is
        AbilityDef ability =
                system.resolveAbility(grant.abilityEntries().getFirst().ability());
        if (ability == null) {
            return false;
        }
        for (AbilitySpec spec : system.abilities()) {
            if (spec.def().id().equals(ability.id())) {
                return true;
            }
        }
        return false;
    }

    /** The montage playing on {@code wearer}'s body here; the only one these tests play. */
    @Nullable
    public static MontageInstance slash(@Nullable Entity wearer) {
        AnimationBlueprintComponent body = body(wearer);
        if (body == null) {
            return null;
        }
        for (MontageInstance instance : body.montages().instances()) {
            if (instance.isValid() && instance.isPlaying()) {
                return instance;
            }
        }
        return null;
    }

    /** The names of the objects the weapon draws a mesh on. */
    public static List<String> meshes(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, MOUNT);
        List<String> names = new ArrayList<>();
        if (tree != null) {
            for (MeshRendererBase renderer :
                    tree.root().getComponentsInChildren(MeshRendererBase.class, new ArrayList<>())) {
                names.add(renderer.owner().name());
            }
        }
        return names;
    }

    /** How far the blade's grip is from the body's, in blocks of the tree. */
    public static float gripGap(Entity wearer) {
        return bone(wearer, MOUNT, "grip_r")
                .transform()
                .worldPosition()
                .distance(bone(wearer, ESMount.BODY, "grip_r").transform().worldPosition());
    }

    /** How far the blade's {@code bone} is turned from its rest under its parent, radians. */
    public static float bend(Entity wearer, String bone) {
        Skeleton skeleton = follow(wearer).poseSkeleton();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        return angle(local(wearer, bone), bind.getRotation(skeleton.indexOf(bone), new Quaternionf()));
    }

    /**
     * How far the body's root joint is turned from its rest under the body's object, radians. The take keys none of
     * its turn: a take whose root track comes out of a frame other than the body's turns the whole body round.
     */
    public static float bodyTurn(Entity wearer) {
        Skeleton skeleton = body(wearer).poseSkeleton();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        return angle(localOf(bodyRoot(wearer)), bind.getRotation(0, new Quaternionf()));
    }

    /** The body's grip under the body's root joint: where the arm has it, wherever the body is. */
    private static Vector3f gripUnderRoot(Entity wearer) {
        Vector3f grip =
                new Vector3f(bone(wearer, ESMount.BODY, "grip_r").transform().worldPosition());
        return new Matrix4f(bodyRoot(wearer).transform().localToWorld())
                .invert()
                .transformPosition(grip);
    }

    private static ESObject bodyRoot(Entity wearer) {
        return bone(wearer, ESMount.BODY, body(wearer).poseSkeleton().joint(0).name());
    }

    /** The blade's {@code bone}'s rotation under its parent, as it is drawn. */
    public static Quaternionf local(Entity wearer, String bone) {
        return localOf(bone(wearer, MOUNT, bone));
    }

    private static Quaternionf localOf(ESObject object) {
        return localMatrix(object).getNormalizedRotation(new Quaternionf());
    }

    private static Matrix4f localMatrix(ESObject object) {
        // copies: both hand back the object's own matrix
        return new Matrix4f(object.parent().transform().localToWorld())
                .invert()
                .mul(new Matrix4f(object.transform().localToWorld()));
    }

    public static float angle(Quaternionf a, Quaternionf b) {
        float dot = Math.min(1f, Math.abs(a.dot(b)));
        return 2f * (float) Math.acos(dot);
    }

    /** The object named {@code name} in {@code wearer}'s tree on {@code mount}. */
    public static ESObject bone(Entity wearer, String mount, String name) {
        Map<String, ESObject> byName = new HashMap<>();
        PrefabInstance tree = tree(wearer, mount);
        if (tree != null) {
            ESObject.collectByName(tree.root(), byName);
        }
        ESObject found = byName.get(name);
        if (found == null) {
            throw new IllegalStateException("no " + name + " on " + mount);
        }
        return found;
    }

    @Nullable
    private static AnimationBlueprintComponent body(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, ESMount.BODY);
        return tree == null ? null : tree.root().getComponent(AnimationBlueprintComponent.class);
    }

    @Nullable
    private static FollowPoseComponent follow(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(FollowPoseComponent.class);
    }

    @Nullable
    private static PrefabInstance tree(@Nullable Entity wearer, String mount) {
        return wearer == null ? null : ESEntityRuntime.instance(wearer, mount);
    }
}
