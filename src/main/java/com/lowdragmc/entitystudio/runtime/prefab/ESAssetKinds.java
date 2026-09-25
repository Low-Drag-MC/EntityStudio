package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>The kinds of library asset a reference can point into — an open set.</b>
 *
 * <p>Used to be an enum on {@code InspectorFields}, which an add-on could not extend: a mod adding
 * its own resource type had no way to get a picker row, a typed variable or an annotation for it.
 * Now a kind is registered by id, here, and everything downstream — the annotation
 * ({@link ESAssetRef}), the Inspector row ({@link InspectorFields#assetRef}), the graph type handle
 * and the blackboard variable type ({@code EsAssetTypeHandles}) — is looked up by that id. The
 * editor registers a picker per id on the client ({@code EditorAssetBridge}); a kind with no picker
 * still degrades to a plain text row, as every reference did before there was an editor.
 *
 * <p>The built-in kinds are constants so code can name them, and their ids are constants so an
 * annotation can (an annotation takes a compile-time constant, which is why the annotation carries
 * the id rather than the kind). Add-ons call {@link #register} from their own initialisation and
 * keep the returned kind.
 *
 * <h2>What a new kind has to touch</h2>
 *
 * <ul>
 *   <li>{@link #register}{@code (id)} — <b>on both sides</b>, from initialisation that runs on the
 *       server too; a kind registered only on the client makes a reference the server cannot type.</li>
 *   <li>{@code AssetPickers.register(kind, resource, valueClass, preview)} — <b>client only</b>, so
 *       the Inspector row and the graph pin get a picker instead of a text box.</li>
 *   <li>An {@code es.asset.kind.<id>} lang key ({@link ESAssetKind#nameKey()}) — the kind's own name,
 *       for wherever a kind is named rather than a value of it. ⚠️ <b>Not</b> the label of a pin or an
 *       Inspector row: those are named by the port and by the variable, and the inline picker is
 *       deliberately unlabelled (see {@code EsAssetTypeHandles#of}).</li>
 *   <li>A {@code <KIND>_ID} constant is <b>optional</b>: it is only needed to put
 *       {@code @}{@link ESAssetRef} on one of the add-on's own fields, because an annotation takes a
 *       compile-time constant.</li>
 * </ul>
 *
 * <p>⚠️ <b>And then nothing resolves it.</b> {@code PrefabAssets.Resolver} is a closed interface —
 * one method per built-in kind — so a new kind can be referenced, typed, picked and saved, and the
 * asset behind the reference still cannot be loaded until that interface grows a method and both
 * implementations grow with it. That is the real limit of the open set, and it is deliberate: the
 * resolver is the boundary a dedicated server is allowed to reach across, and widening it is a
 * decision, not a registration.
 *
 * <p>⚠️ A kind that is not registered by the time the Inspector builds a row falls back to the
 * <b>mesh</b> picker ({@code AssetRefAccessor}) rather than to nothing — an editable row pointed at
 * the wrong library, which is easier to notice than a component that cannot be edited at all.
 */
public final class ESAssetKinds {

    private static final Map<String, ESAssetKind> KINDS = new LinkedHashMap<>();

    public static final String MESH_ID = "mesh";
    public static final String MATERIAL_ID = "material";
    public static final String CLIP_ID = "clip";
    public static final String SKELETON_ID = "skeleton";
    public static final String BLUEPRINT_ID = "blueprint";
    public static final String BLEND_SPACE_ID = "blend_space";
    public static final String INPUT_ACTION_ID = "input_action";
    public static final String INPUT_CONTEXT_ID = "input_context";
    public static final String SCRIPT_ID = "script";
    public static final String MONTAGE_ID = "montage";
    public static final String MOVE_GRAPH_ID = "move_graph";
    public static final String UI_ID = "ui";
    public static final String EFFECT_ID = "effect";
    public static final String ABILITY_ID = "ability";
    public static final String ATTRIBUTE_SET_ID = "attribute_set";
    public static final String CALCULATION_ID = "calculation";
    public static final String TARGETING_PRESET_ID = "targeting_preset";

    public static final ESAssetKind MESH = register(MESH_ID);
    public static final ESAssetKind MATERIAL = register(MATERIAL_ID);
    public static final ESAssetKind CLIP = register(CLIP_ID);
    public static final ESAssetKind SKELETON = register(SKELETON_ID);
    public static final ESAssetKind BLUEPRINT = register(BLUEPRINT_ID);
    public static final ESAssetKind BLEND_SPACE = register(BLEND_SPACE_ID);
    /** An input action — see {@code InputActionResource}. */
    public static final ESAssetKind INPUT_ACTION = register(INPUT_ACTION_ID);
    /** A set of key bindings — see {@code InputContextResource}. */
    public static final ESAssetKind INPUT_CONTEXT = register(INPUT_CONTEXT_ID);
    /** A prefab script graph — see {@code ScriptResource}. */
    public static final ESAssetKind SCRIPT = register(SCRIPT_ID);
    /** A montage (doc 24 §4.1) — see {@code MontageResource}. */
    public static final ESAssetKind MONTAGE = register(MONTAGE_ID);
    /** An authored layered move — see {@code MoveGraphResource}. */
    public static final ESAssetKind MOVE_GRAPH = register(MOVE_GRAPH_ID);
    /**
     * A user interface — <b>LDLib2's own {@code UIResource}, not one of ours</b>.
     *
     * <p>A {@code UITemplate} is already a browsable, serialisable, network-codec'd description of
     * an element tree with its stylesheets, and LDLib2 ships the designer that authors one. Wrapping
     * it in an EntityStudio asset type would have bought nothing but a second name for it. The kind
     * exists here because a <i>reference</i> to one needs a kind — that is what gives the Inspector
     * its picker and the graph its pin.
     */
    public static final ESAssetKind UI = register(UI_ID);
    /** A gameplay effect (doc 33 §4.3) — see {@code EffectResource}. */
    public static final ESAssetKind EFFECT = register(EFFECT_ID);
    /** A gameplay ability (doc 33 §4.4) — see {@code AbilityResource}. */
    public static final ESAssetKind ABILITY = register(ABILITY_ID);
    /** A group of attributes (doc 33 §4.2) — see {@code AttributeSetResource}. */
    public static final ESAssetKind ATTRIBUTE_SET = register(ATTRIBUTE_SET_ID);
    /** A damage formula as a graph (doc 33 §4.3) — see {@code CalculationResource}. */
    public static final ESAssetKind CALCULATION = register(CALCULATION_ID);
    /** A targeting preset — Unreal's {@code UTargetingPreset}; see {@code TargetingPresetResource}. */
    public static final ESAssetKind TARGETING_PRESET = register(TARGETING_PRESET_ID);

    private ESAssetKinds() {
    }

    /**
     * Registers a kind, or returns the one already registered under the id — so two mods naming
     * the same id share it rather than fight over it, and a constant re-run by a class reload is
     * harmless.
     */
    public static synchronized ESAssetKind register(String id) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("an asset kind needs an id");
        }
        return KINDS.computeIfAbsent(id, ESAssetKind::new);
    }

    /** The kind registered under the id, or null — an annotation naming a kind nobody registered. */
    @Nullable
    public static synchronized ESAssetKind byId(@Nullable String id) {
        return id == null ? null : KINDS.get(id);
    }

    /** Every kind, in registration order. */
    public static synchronized Collection<ESAssetKind> all() {
        return Collections.unmodifiableList(new ArrayList<>(KINDS.values()));
    }
}
