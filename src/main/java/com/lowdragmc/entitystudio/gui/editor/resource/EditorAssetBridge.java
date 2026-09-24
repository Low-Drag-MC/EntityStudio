package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.configurator.ComponentRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.configurator.ObjectRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.runtime.asset.MoveGraphCache;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.client.render.TextureSources;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Teaches the runtime how to find assets and how to draw an asset-reference row — the one place
 * where "the library" is allowed to be the editor's library (design doc 17 §3).
 *
 * <p>Both directions are inversions: {@link PrefabAssets} and {@link InspectorFields} declare what
 * a component needs, and this installs the editor's answer. Nothing under {@code client/prefab} or
 * {@code runtime/prefab} names {@code AssetLookup}, so the same components run headless — the
 * reason D2 reversed the component registry, applied to the two remaining upward references.
 */
public final class EditorAssetBridge {

    private static boolean installed;

    private EditorAssetBridge() {
    }

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        PrefabAssets.installClient(new LibraryResolver());
        registerPickers();
        InspectorFields.install(new EditorFields());
    }

    // ---- asset resolution ----

    private static final class LibraryResolver implements PrefabAssets.Resolver {

        /** Parsed prefab trees, this side's own — see {@link PrefabLoader.Cache}. */
        private final PrefabLoader.Cache prefabs = new PrefabLoader.Cache();

        /** Compiled movement graphs, this side's own — see {@link MoveGraphCache}. */
        private final MoveGraphCache moveGraphs = new MoveGraphCache();

        /**
         * <b>Builds the library if nothing has yet, before answering anything.</b>
         *
         * <p>{@code SourceCache.init} is what attaches the cache providers and the prefab provider,
         * and its only caller was {@code SourceModelResource.buildBuiltin} — which runs when that
         * resource's lazy instance is first touched, which happens when the <b>editor</b> opens its
         * Resources panel. So a client that never opened the editor had a resolver installed and a
         * library with nothing in it: {@code /es mount} was accepted, the server built the tree from
         * the file, and the client resolved nothing and drew nothing.
         *
         * <p>Reported as "it only works after I open the editor", which is a sentence about a
         * workflow and was a missing initialisation. Here rather than at client setup because it is
         * where the need actually is — an install-time call would build five resource instances on
         * every client, including ones that never see an EntityStudio entity — and because
         * {@code init} is idempotent and a boolean after the first call.
         */
        private static void ensureLibrary() {
            SourceCache.init();
        }

        @Nullable
        @Override
        public Mesh mesh(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(MeshResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(MaterialResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(SkeletonResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(BlendSpaceResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public Montage montage(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(MontageResource.INSTANCE, ref);
        }

        /**
         * ⚠️ Built from the document each time rather than cached: the editor's copy of an effect is
         * the one an author is editing, so a preview has to see the edit they just made. The server
         * caches by file timestamp instead, because nobody is typing into its copy.
         */
        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
            ensureLibrary();
            var document = AssetLookup.findByRef(EffectResource.INSTANCE, ref);
            return document == null ? null : document.toDef(ref);
        }

        /**
         * The same, for abilities — read out of the asset's stored tag, so an ability activated in
         * the editor runs the graph the author has just saved.
         */
        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
            ensureLibrary();
            CompoundTag stored = AssetLookup.findByRef(AbilityResource.INSTANCE, ref);
            return stored == null ? null
                    : com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.read(ref, stored);
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
            ensureLibrary();
            var document = AssetLookup.findByRef(AttributeSetResource.INSTANCE, ref);
            return document == null ? null : document.toDef(ref);
        }

        /**
         * A damage formula's graph, as stored.
         *
         * <p>⚠️ Returned as the asset's own tag rather than a copy, which is what lets whoever runs
         * it notice an edit by identity — see {@code PrefabAssets.Resolver#calculation}.
         */
        @Nullable
        @Override
        public CompoundTag calculation(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(CalculationResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            ensureLibrary();
            CompoundTag asset = AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, ref);
            return asset != null && asset.get(AnimationBlueprintResource.IR_TAG) instanceof CompoundTag ir
                    ? ir : null;
        }

        /**
         * ⚠️ Compiled through a cache keyed on the asset tag, so re-saving a graph in the editor
         * recompiles it and everything still running the old one keeps the old one until it ends —
         * see {@code MoveGraphCache}.
         */
        @Nullable
        @Override
        public CompiledMoveGraph moveGraph(String ref) {
            ensureLibrary();
            return moveGraphs.get(ref, AssetLookup.findByRef(MoveGraphResource.INSTANCE, ref));
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            ensureLibrary();
            CompoundTag asset = AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, ref);
            return asset != null && asset.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag event
                    ? event : null;
        }

        @Nullable
        @Override
        public net.minecraft.nbt.ListTag blueprintExposedVariables(String ref) {
            ensureLibrary();
            CompoundTag asset = AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, ref);
            return asset != null
                    && asset.get(AnimationBlueprintResource.EXPOSED_TAG)
                            instanceof net.minecraft.nbt.ListTag exposed
                    ? exposed : null;
        }

        @Nullable
        @Override
        public InputActionDef inputAction(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(InputActionResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(TargetingPresetResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public InputContextDef inputContext(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(InputContextResource.INSTANCE, ref);
        }

        @Nullable
        @Override
        public CompoundTag script(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(ScriptResource.INSTANCE, ref);
        }

        /**
         * A user interface, from LDLib2's own library.
         *
         * <p>⚠️ {@code findByRef} hands back <b>the library's instance</b> rather than a copy, which
         * is what {@code PrefabAssets.Resolver#uiTemplate} requires and what lets {@code WorldUIs}
         * tell "the author re-saved this" from "same asset, another frame" by identity alone.
         */
        @Nullable
        @Override
        public com.lowdragmc.lowdraglib2.gui.ui.UITemplate uiTemplate(String ref) {
            ensureLibrary();
            return AssetLookup.findByRef(
                    com.lowdragmc.lowdraglib2.editor.resource.UIResource.INSTANCE, ref);
        }

        /**
         * The shared template of a prefab.
         *
         * <p>Parsed once and re-read only when the file's timestamp moves: instantiating an entity
         * must not mean reading and deserializing a file, and a crowd of a thousand must not mean
         * reading it a thousand times.
         */
        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            // NOT through the resource panel any more: a prefab is a file named by an id, the same
            // way a model or a texture is, and PrefabLoader owns that mapping for the editor, the
            // client and the server alike. Going through the panel meant the editor's browser was
            // the only thing that could find a prefab — which is why a client that had never opened
            // the editor resolved nothing at all, and why this no longer needs ensureLibrary().
            return prefabs.template(ref);
        }

        /** The same files, for an Apply to write back into — see {@link PrefabLoader.Cache#write}. */
        @Override
        public PrefabUtility.Library prefabLibrary() {
            return prefabs;
        }

        @Override
        public String displayName(String ref) {
            ensureLibrary();
            return AssetLookup.displayName(ref);
        }
    }

    // ---- inspector rows ----

    private static final class EditorFields implements InspectorFields.Factory {
        @Override
        public Configurator assetRef(String name, ESAssetKind kind,
                                     Supplier<String> getter, Consumer<String> setter) {
            return AssetPickers.row(name, kind, getter, setter);
        }

        @Override
        public Configurator objectRef(String name, Supplier<ESObjectRef> getter,
                                      Consumer<ESObject> setter, Supplier<ESObject> root) {
            return new ObjectRefConfigurator(name, () -> getter.get().resolve(root.get()), setter, "None");
        }

        @Override
        public Configurator componentRef(String name, Supplier<ESComponentRef> getter,
                                         Consumer<ESComponent> setter, Supplier<ESObject> root) {
            return new ComponentRefConfigurator(name, () -> getter.get().resolve(root.get()), setter, "None");
        }

        @Override
        public Configurator gameplayTag(String name, Supplier<String> getter, Consumer<String> setter) {
            return new com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator(
                    name, getter, setter, false);
        }

        @Override
        public Configurator tagContainer(String name, Supplier<String> getter, Consumer<String> setter) {
            return new com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator(
                    name, getter, setter, false);
        }

        @Override
        public Configurator tagQuery(String name, Supplier<String> getter, Consumer<String> setter) {
            return new com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagQueryConfigurator(
                    name, getter, setter, false);
        }
    }

    /**
     * The built-in kinds' pickers. An add-on registers its own the same way, after registering the
     * kind with {@code ESAssetKinds.register} on both sides.
     */
    private static void registerPickers() {
        AssetPickers.register(ESAssetKinds.MESH, MeshResource.INSTANCE, Mesh.class, ref -> Icons.MESH);
        AssetPickers.register(ESAssetKinds.MATERIAL, MaterialResource.INSTANCE, MaterialData.class,
                EditorAssetBridge::materialPreview);
        AssetPickers.register(ESAssetKinds.CLIP, ClipResource.INSTANCE, Clip.class, ref -> Icons.FILE);
        AssetPickers.register(ESAssetKinds.SKELETON, SkeletonResource.INSTANCE, Skeleton.class, ref -> Icons.FILE);
        AssetPickers.register(ESAssetKinds.BLUEPRINT, AnimationBlueprintResource.INSTANCE, CompoundTag.class, ref -> Icons.NODE);
        // ⚠️ and its own row on top: a blueprint may be one registered in Java, which has no file
        // in the library to browse to — see BlueprintRefConfigurator
        AssetPickers.registerRow(ESAssetKinds.BLUEPRINT,
                com.lowdragmc.entitystudio.gui.editor.configurator.BlueprintRefConfigurator::new);
        AssetPickers.register(ESAssetKinds.BLEND_SPACE, BlendSpaceResource.INSTANCE, BlendSpace.class, ref -> Icons.FILE);
        AssetPickers.register(ESAssetKinds.INPUT_ACTION, InputActionResource.INSTANCE, InputActionDef.class,
                ref -> Icons.LEFT_CLICK);
        AssetPickers.register(ESAssetKinds.INPUT_CONTEXT, InputContextResource.INSTANCE, InputContextDef.class,
                ref -> Icons.WIDGET_SETTING);
        AssetPickers.register(ESAssetKinds.TARGETING_PRESET, TargetingPresetResource.INSTANCE,
                com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset.class, ref -> Icons.FILTER);
        AssetPickers.register(ESAssetKinds.SCRIPT, ScriptResource.INSTANCE, CompoundTag.class, ref -> Icons.NODE);
        AssetPickers.register(ESAssetKinds.MONTAGE, MontageResource.INSTANCE,
                Montage.class, ref -> Icons.FILE);
        AssetPickers.register(ESAssetKinds.MOVE_GRAPH, MoveGraphResource.INSTANCE,
                CompoundTag.class, ref -> Icons.NODE);
        // and its own row on top: Unreal's shipped moves are Java, with no file to browse to — see
        // MoveGraphRefConfigurator
        AssetPickers.registerRow(ESAssetKinds.MOVE_GRAPH,
                com.lowdragmc.entitystudio.gui.editor.configurator.MoveGraphRefConfigurator::new);
        // LDLib2's own resource, browsed from our Inspector like any other — see ESAssetKinds.UI
        AssetPickers.register(ESAssetKinds.UI,
                com.lowdragmc.lowdraglib2.editor.resource.UIResource.INSTANCE,
                com.lowdragmc.lowdraglib2.gui.ui.UITemplate.class, ref -> Icons.WIDGET_BASIC);
        // ⚠️ and its own row on top, as for blueprints: a UI may be one built in Java
        // (WorldUIProviders), which has no file in the library to browse to — see UIRefConfigurator
        AssetPickers.registerRow(ESAssetKinds.UI,
                com.lowdragmc.entitystudio.gui.editor.configurator.UIRefConfigurator::new);
        // ⚠️⚠️ These three arrive by TWO routes — registered from Java, or authored as an asset —
        // and for one round that meant they could not use the library picker at all: a browser shows
        // files, so a registered effect would have been unpickable. They were search rows instead,
        // which reached both halves and gave up everything else the row does — the icon, the drag
        // from the Resources panel, the double-click to open. The fix was the other way round:
        // the registry's entries are BUILT-INS of the same library now (each Resource's
        // buildBuiltin), so there is one library, one widget, and both routes in it.
        AssetPickers.register(ESAssetKinds.EFFECT, EffectResource.INSTANCE,
                com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument.class, ref -> Icons.FILE);
        AssetPickers.register(ESAssetKinds.ABILITY, AbilityResource.INSTANCE, CompoundTag.class,
                ref -> Icons.NODE);
        AssetPickers.register(ESAssetKinds.ATTRIBUTE_SET, AttributeSetResource.INSTANCE,
                com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument.class,
                ref -> Icons.FILE);
        // ⚠️ CompoundTag, for the same reason as an ability: a calculation IS a graph.
        AssetPickers.register(ESAssetKinds.CALCULATION, CalculationResource.INSTANCE, CompoundTag.class,
                ref -> Icons.NODE);
    }

    private static IGuiTexture materialPreview(String materialName) {
        if (materialName != null && !materialName.isEmpty()) {
            MaterialData material = AssetLookup.findByRef(MaterialResource.INSTANCE, materialName);
            if (material != null && !material.baseColor().isEmpty()) {
                return SpriteTexture.of(TextureSources.resolve(material.baseColor(), null, null));
            }
        }
        return Icons.MATERIAL;
    }
}
