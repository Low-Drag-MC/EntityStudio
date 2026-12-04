package com.lowdragmc.entitystudio.test;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.example.KatanaWeaponExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a side has of a wearer's katana (doc 76 §10.25): the built-in player on {@link ESMount#BODY}, the katana on
 * {@link KatanaWeaponExample#MOUNT}. Common code: the server asks it too.
 */
public final class KatanaWeaponProbe {

    /** The katana's name in the tests: its prefab is {@code PrefabLoader.defaultId(PrefabLoader.nameFrom(NAME))}. */
    public static final String NAME = "UitestKatana";

    /** The blade and what it is attached to are one point: float noise, no more. */
    public static final float GAP = 1e-3f;

    private KatanaWeaponProbe() {}

    /** Whether {@code wearer}'s ability system holds the katana's three abilities. */
    public static boolean granted(@Nullable Entity wearer) {
        AbilitySystemComponent system = wearer == null ? null : AbilitySystems.of(wearer);
        if (system == null) {
            return false;
        }
        int found = 0;
        for (AbilitySpec spec : system.abilities()) {
            String id = spec.def().id();
            if (id.equals(KatanaWeaponExample.DRAW_ABILITY)
                    || id.equals(KatanaWeaponExample.SHEATHE_ABILITY)
                    || id.equals(KatanaWeaponExample.ATTACK_ABILITY)) {
                found++;
            }
        }
        return found == 3;
    }

    /** The blade's object, the one that moves between the sheath and the hand. */
    @Nullable
    public static ESObject blade(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, KatanaWeaponExample.MOUNT);
        return tree == null ? null : KatanaWeaponExample.bladeOf(tree.root());
    }

    /** Whether the blade is in the hand here. */
    public static boolean drawn(@Nullable Entity wearer) {
        ESObject blade = blade(wearer);
        return blade != null && KatanaWeaponExample.isDrawn(blade);
    }

    /** Whether the armed stance is on here. */
    public static boolean stance(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, KatanaWeaponExample.MOUNT);
        AnimLayerOverlayComponent overlay =
                tree == null ? null : tree.root().getComponent(AnimLayerOverlayComponent.class);
        return overlay != null && overlay.isEnabled();
    }

    /** How far the blade is from where it should be: the body's grip when drawn, the sheath's holster when not. */
    public static float gap(@Nullable Entity wearer) {
        ESObject blade = blade(wearer);
        if (blade == null) {
            return Float.MAX_VALUE;
        }
        ESObject at = KatanaWeaponExample.isDrawn(blade)
                ? bodyObject(wearer, KatanaWeaponExample.HAND)
                : find(tree(wearer, KatanaWeaponExample.MOUNT), KatanaWeaponExample.HOLSTER);
        if (at == null) {
            return Float.MAX_VALUE;
        }
        return world(blade).distance(world(at));
    }

    /** The montage playing on {@code wearer}'s body here, or null. */
    @Nullable
    public static MontageInstance playing(@Nullable Entity wearer) {
        PrefabInstance tree = tree(wearer, ESMount.BODY);
        AnimationBlueprintComponent body =
                tree == null ? null : tree.root().getComponent(AnimationBlueprintComponent.class);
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

    /** Whether the montage playing here is the one named {@code suffix} (the example names them after the prefab). */
    public static boolean playing(@Nullable Entity wearer, String suffix) {
        MontageInstance instance = playing(wearer);
        return instance != null && instance.montage().name().endsWith(suffix);
    }

    private static Vector3f world(ESObject object) {
        return object.transform().localToWorld().getTranslation(new Vector3f());
    }

    @Nullable
    private static ESObject bodyObject(@Nullable Entity wearer, String name) {
        return find(tree(wearer, ESMount.BODY), name);
    }

    @Nullable
    private static ESObject find(@Nullable PrefabInstance tree, String name) {
        if (tree == null) {
            return null;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(tree.root(), byName);
        return byName.get(name);
    }

    @Nullable
    private static PrefabInstance tree(@Nullable Entity wearer, String mount) {
        return wearer == null ? null : ESEntityRuntime.instance(wearer, mount);
    }
}
