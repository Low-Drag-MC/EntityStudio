package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FollowPoseComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * A blade that bends as it is swung, animated in Blender on the same armature as the body swinging it (doc 76 §10.6),
 * worn beside the built-in player. One export, {@value #FILE} in the library's {@code sources/} folder: the built-in
 * player's skeleton and meshes, three blade bones under {@code grip_r} with the blade's mesh on them, and one take,
 * {@value #SLASH_CLIP}, swinging the right arm while the blade bends one way and whips the other.
 *
 * <p>The weapon is that import with the body's meshes left out (the body wearing it draws its own), and three things
 * more: a Follow Pose on its rig, the rig attached to the body's root; an Ability Grant whose ability plays the take on
 * the body, as a montage; an Input Context binding the key. The body's blueprint plays the montage; the blade's bones
 * take the body's bones of their names, and the take's own tracks for the three the body does not have. One montage,
 * played once: the weapon has no blueprint, no montage and no script of its own.
 *
 * <p>The file is exported with Blender's defaults and imported with the import's, as the built-in player's own file
 * is: a joint of the take is the player's joint of its name.
 */
public final class BladeWeaponExample {

    public static final String MOUNT = ComposableWeaponExample.MOUNT;
    public static final String FILE = "es_test_blade.glb";
    /** The built-in player's meshes, which the export carries along with the blade's. */
    private static final Set<String> BODY_MESHES = Set.of("body", "arms_wide");

    public static final String SLASH_CLIP = "es_test_slash";
    public static final String SLASH_KEY = "key.keyboard.r";
    public static final GameplayTag SLASH_INPUT = GameplayTag.of("input.esexample.blade_slash");

    /**
     * @param prefab the weapon
     * @param clip   the take, as the source's cache holds it
     */
    public record Built(ResourceLocation prefab, String montage, String ability, String keys, String clip) {}

    private BladeWeaponExample() {}

    /** @param name the prefab's name; every asset is named after it */
    public static Built install(String name) {
        SnowSwordExample.Registered blade = source(FILE);
        String clip = new SourceClips(blade.model().uuid()).require(SLASH_CLIP, "the slash");

        String montage = writeAsset(MontageResource.INSTANCE, name + "Slash", montage(name + "Slash", clip));
        String ability = writeAsset(
                AbilityResource.INSTANCE,
                name + "Slash",
                AbilityCodec.write(AbilityDef.of("", abilityGraph(montage), AbilitySettings.NONE)));
        String action = writeAsset(
                InputActionResource.INSTANCE,
                name + "Slash",
                new InputActionDef().valueType(InputValueType.BOOL).inputTags(SLASH_INPUT));
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SLASH_KEY), new InputMappingDef(action)));
        String keys = writeAsset(InputContextResource.INSTANCE, name + "Keys", context);

        ESObject root = new ESObject(name);
        ESObject rig = PrefabBuilder.instantiate(root, blade.model());
        if (rig == null) {
            throw new IllegalStateException(FILE + " has no mesh in its cache: re-import it and try again");
        }
        Set<String> left = new HashSet<>(BODY_MESHES);
        for (ESObject child : List.copyOf(rig.childObjects())) {
            if (left.remove(child.name())) {
                child.setParent(null, false);
            }
        }
        if (!left.isEmpty()) {
            throw new IllegalStateException(FILE + " has no mesh " + left + ": is it the built-in player's export?");
        }
        // the import puts a clip player on a model with takes; this one's takes are the body's
        AnimationComponent imported = rig.getComponent(AnimationComponent.class);
        if (imported != null) {
            rig.removeComponent(imported);
        }
        String skeletonRef = PrefabBuilder.skeletonRefOf(blade.model());
        ESObject[] bones = bones(rig, skeletonRef);
        FollowPoseComponent follow = rig.addComponent(new FollowPoseComponent());
        follow.setRootBone(bones[0]);
        follow.setBones(bones);
        follow.setSkeletonRef(skeletonRef);
        // the rig where the body's is: its bones then coincide with the body's of their names
        rig.setAttachment(ESMount.BODY, "");

        root.addComponent(new AbilityGrantComponent())
                .setAbilityEntries(List.of(new AbilitySetDef.Entry(ability, SLASH_INPUT)));
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(keys);
        root.addComponent(controls);
        root.setPreMounts(List.of(new PreMount(ESMount.BODY, PlayerPrefab.ID_STRING, ESMountFlags.SKIN)));
        root.setPreMountedAs(MOUNT);
        return new Built(writePrefab(name, root), montage, ability, keys, clip);
    }

    /** The library's entry for {@code file} as it was imported, or one made at the import's defaults. */
    private static SnowSwordExample.Registered source(String file) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found != null && found.fileName().equalsIgnoreCase(file)) {
                SourceCache.ensureParsed(found);
                return new SnowSwordExample.Registered(entry.getKey(), found);
            }
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = SourceModel.create(file);
        SourceCache.ensureParsed(model);
        String ref = writeAsset(SourceModelResource.INSTANCE, file.substring(0, file.lastIndexOf('.')), model);
        return new SnowSwordExample.Registered(ref, model);
    }

    /** The objects the import made for the skeleton's joints, in its order. */
    private static ESObject[] bones(ESObject rig, String skeletonRef) {
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef);
        if (skeleton == null || skeleton.jointCount() == 0) {
            throw new IllegalStateException("no skeleton " + skeletonRef + " for " + FILE);
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(rig, byName);
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = byName.get(skeleton.joint(i).name());
        }
        if (bones[0] == null) {
            throw new IllegalStateException("the import of " + FILE + " has no object for its root joint");
        }
        return bones;
    }

    /** The take on the full-body slot, once. */
    private static Montage montage(String name, String clip) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        PlayerAnimLayers.SLOT_FULL_BODY,
                        List.of(new MontageSegment(clip, 0f, 0f, SourceClips.durationOf(clip), 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(0.15f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    /** Play Montage And Wait, and End Ability as it lets go. */
    private static CompoundTag abilityGraph(String montage) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = InputExample.playMontageAndWait(model, montage, 300, 0);
        wire(model, activate, "next", play, "trigger");
        NodeModel end = ComboGraphExamples.endAbility(model, new Vector2f(700, 0));
        for (String pin : List.of("onBlendOut", "onInterrupted", "onCancelled")) {
            wire(model, play, pin, end, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
