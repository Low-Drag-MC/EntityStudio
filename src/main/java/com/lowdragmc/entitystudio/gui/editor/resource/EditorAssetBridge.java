package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimLayerInterfaceDocument;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ComponentRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ObjectRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.PrefabRefRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.SceneRefRow;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigElementRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.effects.EditorEffectLibrary;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectParameterReadout;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequencePlayerRows;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Teaches the runtime where the client's assets are and how to draw an asset-reference row: the one place where "the
 * library" is allowed to be the editor's library (doc 17 §3).
 *
 * <p>Both directions are inversions: {@link ESAssets} and {@link InspectorFields} declare what a component needs, and
 * this installs the editor's answer. Nothing under {@code client/prefab} or {@code runtime/prefab} names
 * {@code AssetLookup}, so the same components run headless.
 */
public final class EditorAssetBridge {

    /** The client's prefab files: its {@link ESAssetKinds#PREFAB} source and the editor's writable library. */
    private static final PrefabLoader.Cache PREFABS = new PrefabLoader.Cache();

    private static boolean installed;

    private EditorAssetBridge() {}

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        registerPickers();
        // the asset files only for a kind no Resource holds: the library reads the same files, and two readers would
        // hand out two instances of one asset
        ESAssets.installClient(ESAssets.of(
                new LibrarySource(), new AssetFile.Source(kind -> AssetPickers.resourceOf(kind) == null), PREFABS));
        InspectorFields.install(new EditorFields());
    }

    /** The prefabs as writable files, for Apply, nesting and saving (doc 42 §6). */
    public static PrefabUtility.Library prefabs() {
        return PREFABS;
    }

    /** Every kind with a {@link Resource}, looked up there ({@link AssetLookup#findByRef}). */
    private static final class LibrarySource implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (AssetPickers.resourceOf(kind) == null) {
                return null;
            }
            // Builds the library if nothing has yet (idempotent). SourceCache.init attaches the cache and prefab
            // providers, and its only other caller runs when the editor's Resources panel first opens, so a client
            // that never opened the editor had an empty library and drew nothing.
            SourceCache.init();
            // Asked while the game plays: rescanning a large library's folders stops that frame for a tenth of a
            // second. Whoever writes assets says so (AssetLookup.invalidate), so what is known needs no rescan.
            T known = AssetLookup.isScanned(AssetPickers.resourceOf(kind)) ? AssetPickers.findKnown(kind, ref) : null;
            return known != null ? known : AssetPickers.find(kind, ref);
        }

        @Nullable
        @Override
        public <T> T findKnown(ESAssetKind<T> kind, String ref) {
            if (AssetPickers.resourceOf(kind) == null) {
                return null;
            }
            SourceCache.init();
            Resource<?> resource = AssetPickers.resourceOf(kind);
            if (!AssetLookup.isScanned(resource)) {
                // whoever wrote assets said so: the one rescan that makes what was written known
                AssetLookup.refresh(resource);
            }
            return AssetPickers.findKnown(kind, ref);
        }

        @Override
        public void release(ESAssetKind<?> kind, String ref) {
            AssetPickers.hold(kind, ref, false);
        }

        @Override
        public void keep(ESAssetKind<?> kind, String ref) {
            AssetPickers.hold(kind, ref, true);
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            var resource = AssetPickers.resourceOf(kind);
            if (resource == null) {
                return List.of();
            }
            SourceCache.init();
            List<String> refs = new ArrayList<>();
            for (var entry : AssetLookup.listRefs(resource)) {
                // the registered sources list these themselves, under their bare ids
                if (!RegistryRefs.isPickerRef(entry.getKey())) {
                    refs.add(entry.getKey());
                }
            }
            return refs;
        }
    }

    // ---- inspector rows ----

    private static final class EditorFields implements InspectorFields.Factory {
        @Override
        public Configurator assetRef(
                String name, ESAssetKind<?> kind, Supplier<String> getter, Consumer<String> setter) {
            return AssetPickers.row(name, kind, getter, setter);
        }

        @Override
        public String assetName(ESAssetKind<?> kind, String ref) {
            return AssetPickers.nameOf(kind, ref);
        }

        @Override
        public Configurator clothRef(
                String name, Supplier<String> meshRef, Supplier<String> getter, Consumer<String> setter) {
            return new ClothRefConfigurator(name, meshRef, getter, setter);
        }

        @Override
        public Configurator objectRef(
                String name, Supplier<ESObjectRef> getter, Consumer<ESObject> setter, Supplier<ESObject> root) {
            return new ObjectRefConfigurator(name, () -> getter.get().resolve(root.get()), setter, root);
        }

        @Override
        public Configurator componentRef(
                String name, Supplier<ESComponentRef> getter, Consumer<ESComponent> setter, Supplier<ESObject> root) {
            return componentRef(name, List.of(ESComponent.class), getter, setter, root);
        }

        @Override
        public Configurator componentRef(
                String name,
                List<Class<? extends ESComponent>> types,
                Supplier<ESComponentRef> getter,
                Consumer<ESComponent> setter,
                Supplier<ESObject> root) {
            return new ComponentRefConfigurator(
                    name,
                    () -> getter.get().resolve(root.get()),
                    component -> {
                        if (component == null || InspectorFields.takes(types, component)) {
                            setter.accept(component);
                        }
                    },
                    types,
                    root);
        }

        @Override
        public Configurator gameplayTag(String name, Supplier<String> getter, Consumer<String> setter) {
            return new GameplayTagConfigurator(name, getter, setter, false);
        }

        @Override
        public Configurator tagContainer(String name, Supplier<String> getter, Consumer<String> setter) {
            return new GameplayTagContainerConfigurator(name, getter, setter, false);
        }

        @Override
        public Configurator tagQuery(String name, Supplier<String> getter, Consumer<String> setter) {
            return new GameplayTagQueryConfigurator(name, getter, setter, false);
        }

        @Override
        public Configurator prefabClass(
                String name, Predicate<ESObject> accepts, Supplier<String> getter, Consumer<String> setter) {
            return PrefabRefRow.classRow(name, accepts, getter, setter);
        }

        @Override
        public Configurator effectParameters(
                Supplier<String> effectRef, Supplier<List<GameplayTag>> given, Consumer<GameplayTag> add) {
            return new EffectParameterReadout(() -> EditorEffectLibrary.readsOf(effectRef.get()), given, add);
        }

        @Override
        public Configurator rigElement(
                String name,
                Supplier<RigElementKey> getter,
                Consumer<RigElementKey> setter,
                Supplier<@Nullable RigHierarchy> hierarchy,
                Predicate<RigElement> accepts) {
            return new RigElementRefConfigurator(name, getter, setter, hierarchy).accepting(accepts);
        }
    }

    /**
     * The built-in kinds' libraries and pickers. An add-on registers its own the same way, after
     * registering the kind with {@code ESAssetKinds.register} on both sides.
     */
    private static void registerPickers() {
        AssetPickers.register(ESAssetKinds.MESH, MeshResource.INSTANCE, ref -> Icons.MESH);
        AssetPickers.register(ESAssetKinds.MATERIAL, MaterialResource.INSTANCE, EditorAssetBridge::materialPreview);
        AssetPickers.register(
                ESAssetKinds.SHADER_GRAPH,
                ESShaderGraphResource.INSTANCE,
                ref -> ESShaderGraphResource.INSTANCE.getIcon());
        AssetPickers.register(ESAssetKinds.CLIP, ClipResource.INSTANCE, ref -> ClipResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.SKELETON, SkeletonResource.INSTANCE, ref -> SkeletonResource.INSTANCE.getIcon());
        AssetPickers.register(ESAssetKinds.IK_RIG, IKRigResource.INSTANCE, ref -> IKRigResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.IK_RETARGETER,
                IKRetargeterResource.INSTANCE,
                ref -> IKRetargeterResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.PHYSICS_ASSET,
                PhysicsAssetResource.INSTANCE,
                ref -> PhysicsAssetResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.PHYSICAL_MATERIAL,
                PhysicalMaterialResource.INSTANCE,
                ref -> PhysicalMaterialResource.INSTANCE.getIcon());
        AssetPickers.register(ESAssetKinds.CLOTH, ClothResource.INSTANCE, ref -> ClothResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.BLUEPRINT,
                AnimationBlueprintResource.INSTANCE,
                ref -> AnimationBlueprintResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.ANIM_LAYER_INTERFACE,
                AnimLayerInterfaceResource.INSTANCE,
                AnimLayerInterfaceDocument.class,
                (ref, document) -> document.toInterface(),
                AnimLayerInterfaceDocument::of,
                ref -> AnimLayerInterfaceResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.BLEND_SPACE, BlendSpaceResource.INSTANCE, ref -> BlendSpaceResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.INPUT_ACTION, InputActionResource.INSTANCE, ref -> InputActionResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.INPUT_CONTEXT,
                InputContextResource.INSTANCE,
                ref -> InputContextResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.TARGETING_PRESET,
                TargetingPresetResource.INSTANCE,
                ref -> TargetingPresetResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.GAMEPLAY_CUE,
                GameplayCueResource.INSTANCE,
                GameplayCueDocument.class,
                (ref, document) -> document.toDef(),
                GameplayCueDocument::of,
                ref -> GameplayCueResource.INSTANCE.getIcon());
        AssetPickers.register(ESAssetKinds.SCRIPT, ScriptResource.INSTANCE, ref -> ScriptResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.MONTAGE, MontageResource.INSTANCE, ref -> MontageResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.SEQUENCE, SequenceResource.INSTANCE, ref -> SequenceResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.MOVE_GRAPH, MoveGraphResource.INSTANCE, ref -> MoveGraphResource.INSTANCE.getIcon());
        // LDLib2's own resource. A Java interface (UIProviders) is a factory, not a template: its entry is a template
        // of its description page, which is what LDLib2's UI page opens on a double-click
        AssetPickers.register(
                ESAssetKinds.UI,
                UIResource.INSTANCE,
                ref -> Icons.WIDGET_BASIC,
                id -> UITemplate.of(RegisteredAssetDialog.body(ESAssetKinds.UI, id)));
        // The library holds a rig's file as it is; what runs is made from it when it is first asked for, its graph
        // compiled then, and kept for as long as the library holds that same tag: a rig saved again is made again.
        // A Java rig is listed as the file it would be when it runs a graph, else as a stand-in
        AssetPickers.register(
                ESAssetKinds.CONTROL_RIG,
                ControlRigResource.INSTANCE,
                CompoundTag.class,
                (ref, tag) -> ControlRigCodec.read(tag),
                definition -> {
                    ControlRigAsset asset = ControlRigAsset.of(definition);
                    return asset == null ? null : ControlRigCodec.write(asset);
                },
                ref -> ControlRigResource.INSTANCE.getIcon());
        // The library holds the editor's form, made into the runtime's on every ask, so a preview runs the edit the
        // author just made. The registry itself is asked first (GameplayAssets.REGISTRIES).
        AssetPickers.register(
                ESAssetKinds.EFFECT,
                EffectResource.INSTANCE,
                EffectDocument.class,
                (ref, document) -> document.toDef(ref),
                EffectDocument::of,
                ref -> EffectResource.INSTANCE.getIcon());
        // a Java ability is listed by its settings; its logic is a class, so it opens as a description
        AssetPickers.register(
                ESAssetKinds.ABILITY,
                AbilityResource.INSTANCE,
                CompoundTag.class,
                AbilityCodec::read,
                AbilityCodec::write,
                ref -> AbilityResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.ABILITY_SET,
                AbilitySetResource.INSTANCE,
                AbilitySetDocument.class,
                (ref, document) -> document.toDef(ref),
                AbilitySetDocument::of,
                ref -> AbilitySetResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.ATTRIBUTE_SET,
                AttributeSetResource.INSTANCE,
                AttributeSetDocument.class,
                (ref, document) -> document.toDef(ref),
                AttributeSetDocument::of,
                ref -> AttributeSetResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.COMBO_GRAPH, ComboGraphResource.INSTANCE, ref -> ComboGraphResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.CALCULATION, CalculationResource.INSTANCE, ref -> CalculationResource.INSTANCE.getIcon());
        AssetPickers.register(ESAssetKinds.SENSE, SenseResource.INSTANCE, ref -> SenseResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.STATE_TREE, StateTreeResource.INSTANCE, ref -> StateTreeResource.INSTANCE.getIcon());
        AssetPickers.register(
                ESAssetKinds.STATE_TREE_NODE,
                StateTreeGraphNodeResource.INSTANCE,
                ref -> StateTreeGraphNodeResource.INSTANCE.getIcon());
        // the sense assets are senses to name too (in a pin, a field), beside the declared ones
        AISenses.addSenseSource(() -> AssetLookup.listRefs(SenseResource.INSTANCE).stream()
                .map(Map.Entry::getKey)
                .toList());
        // a prefab is an id, not a library resource: its row searches the installed ones (PrefabRefRow); a scene too
        AssetPickers.registerRow(ESAssetKinds.PREFAB, PrefabRefRow::row);
        AssetPickers.registerRow(ESAssetKinds.SCENE, SceneRefRow::row);
        // who of the scene plays a sequence player's roles: picked from the scene being edited
        SequencePlayerComponent.installRows(SequencePlayerRows::build);
        RegisteredDescriptions.register();
        TagTableResource.addRegisteredFolder();
    }

    private static IGuiTexture materialPreview(String materialName) {
        if (materialName != null && !materialName.isEmpty()) {
            if (AssetLookup.findByRef(MaterialResource.INSTANCE, materialName) instanceof MaterialData material
                    && !material.baseColor().isEmpty()) {
                return MaterialResource.tileOf(TextureSourceResolvers.resolve(
                        material.baseColor(), MaterialParam.UnboundTexture.MISSING, MaterialDrawContext.NONE));
            }
        }
        return Icons.MATERIAL;
    }
}
