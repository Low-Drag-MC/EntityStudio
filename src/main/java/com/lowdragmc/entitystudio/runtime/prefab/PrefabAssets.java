package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * How a prefab tree finds the assets it references — installed from above, never reached for from
 * below, and <b>never the same answer on both sides</b>.
 *
 * <p>The library lives in {@code gui/editor/resource} and the things that need it live below, so a
 * component that called {@code AssetLookup} directly would make every renderer depend on the editor.
 * That is the same inversion {@link ESComponents} applies to the component registry, for the same
 * reason: the layer that owns the data must not have to know the layer that indexes it.
 *
 * <p><b>Two resolvers, not one.</b> A single-player world is one process running both an integrated
 * server and its client, and they must not answer the same question the same way: the client has the
 * whole library, the server deliberately has a subset (no meshes, no materials). A single static
 * resolver cannot express that, which is why there is no way to ask this class for an asset without
 * saying which side is asking. Callers reach a resolver through the tree they are in
 * ({@link PrefabInstance#assets()}), so the answer travels with the tree — exactly the argument
 * {@link PrefabInstance} already makes about the editor's play gate.
 *
 * <p>Unresolved is not an error — a prefab may reference an asset this side does not have, and the
 * right answer is to degrade (bind pose, no mesh) rather than to throw.
 */
public final class PrefabAssets {

    /**
     * Answers questions about assets for one side.
     *
     * <p>Implementations may assume a non-blank reference: {@link #of} filters those out, because
     * "this slot is unassigned" is not a lookup and every implementation would otherwise repeat the
     * same guard.
     */
    public interface Resolver {
        @Nullable
        Mesh mesh(String ref);

        @Nullable
        MaterialData material(String ref);

        @Nullable
        Clip clip(String ref);

        @Nullable
        Skeleton skeleton(String ref);

        @Nullable
        BlendSpace blendSpace(String ref);

        /**
         * The compiled-IR segment of a blueprint asset — never the editor document.
         *
         * <p>The identity of the returned tag changes when the asset is re-saved, which is what
         * lets a component notice an edit without diffing anything.
         */
        @Nullable
        CompoundTag blueprintIr(String ref);

        /**
         * The Event Graph segment of a blueprint asset — a KilaGraph blueprint's graph model.
         *
         * <p>Separate from {@link #blueprintIr} because it is a different <i>kind</i> of thing: the
         * IR is EntityStudio's own compiled form of the pose graph, while this is a graph model that
         * KilaGraph's interpreter walks. Keeping them apart is also what stops a world entity from
         * silently running no Event Graph at all — the failure mode when one asset segment quietly
         * fails to reach the runtime is nothing happening, with nothing to see.
         */
        @Nullable
        CompoundTag blueprintEventGraph(String ref);

        /**
         * The <b>exposed variables</b> segment of a blueprint asset — what a component may override
         * on its instance, projected from the blackboard (see {@code ExposedVariables}).
         *
         * <p>Its own segment, and not read out of the other two, because it is wanted at a time
         * neither is usable: an Inspector drawing a component's rows has no graph instance to read
         * a parameter table off and no reason to deserialise a whole Event Graph.
         *
         * <p>⚠️ A {@code default} of null, unlike its siblings, and the reason is worth stating
         * because the obvious objection is right: a silent default is how a resolver that forgot
         * looks. What makes it safe here is that {@code PrefabAssetsGuardTest} does not take the
         * interface's word for it — it drives every string-keyed lookup through the guarded wrapper
         * and asserts each one <i>arrives</i>, so the forwarding this actually protects is checked
         * by reflection rather than by anyone remembering. The alternative was seventeen stub
         * resolvers, almost all of them tests, each hand-given a method that answers null.
         */
        @Nullable
        default ListTag blueprintExposedVariables(String ref) {
            return null;
        }

        /**
         * The shared template tree of a prefab. Callers copy it; they never mutate it.
         *
         * <p><b>A {@link ResourceLocation} while everything above is still a
         * string</b>, and the inconsistency is deliberate rather than half-finished: a prefab is
         * named from outside — by a mount on an entity, by a command, over the network — so its name
         * is part of a contract other things have to be able to write down. The rest are named from
         * <i>inside</i> a prefab by the importer that produced them, and their turn comes with the
         * layout question that goes with it ({@code cache/<uuid>/mesh_0} has no obvious id yet).
         */
        @Nullable
        ESObject prefabTemplate(ResourceLocation ref);

        /**
         * The same prefabs as files that can be written back — what an Apply writes into and what
         * dropping one prefab into another reads (doc 42 §6). Null where there is nothing to write
         * to: a server, a test's library of trees.
         */
        @Nullable
        default com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility.Library prefabLibrary() {
            return null;
        }

        /**
         * An input action asset, as its stored tag — {@code InputCodecs.readAction} decodes it.
         *
         * <p><b>A {@code default} returning null, unlike every asset type above it, and the
         * asymmetry is the point.</b> The others are abstract so that adding one forces every
         * resolver to decide what it answers; an input asset is different because "nothing" is the
         * <i>correct</i> answer almost everywhere. Only the machine with a keyboard evaluates input,
         * so a dedicated server, a headless fixture and a proxy client all genuinely have no
         * business resolving one, and making each of them write a null would be eight copies of a
         * decision that has one answer.
         *
         * <p>⚠️ <b>The same identity rule {@link #script} states, and it is load-bearing here in a
         * way that is easy to miss.</b> {@code ESInputRuntime} re-reads an asset when the object it
         * is handed is a different one, and rebuilds the action's runtime when it does — timers and
         * all. A resolver that returned a fresh copy per call would therefore restart every hold on
         * every tick, so no hold would ever complete and "hold C to go prone" would simply never
         * fire, with nothing logged and every asset perfectly correct on disk.
         */
        @Nullable
        default InputActionDef inputAction(String ref) {
            return null;
        }

        /** An input context asset. Same identity rule — see {@link #inputAction}. */
        @Nullable
        default InputContextDef inputContext(String ref) {
            return null;
        }

        /**
         * A prefab script's graph model, as its stored tag.
         *
         * <p>⚠️ <b>The identity of the returned tag changes when the asset is re-saved</b>, which is
         * how a component notices an edit without diffing anything — the same property
         * {@link #blueprintIr} relies on, and the reason a resolver must not hand back a fresh copy
         * per call.
         *
         * <p>A {@code default} for the reason {@link #inputAction} gives: a script only ever runs on
         * the machine that produces input, so answering nothing is right nearly everywhere.
         */
        @Nullable
        default CompoundTag script(String ref) {
            return null;
        }

        /**
         * A montage (doc 24 §4.1), by reference. A {@code default} because the server plays
         * montages only from P5 on, and until then answers nothing, like {@link #clip}.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
            return null;
        }

        /**
         * A compiled movement graph, by reference — what an authored layered move runs.
         *
         * <p>⚠️ The <b>compiled</b> form, not the document: it is rebuilt from the asset's IR when
         * the asset loads and shared by every body running it, the way Unreal's
         * {@code ULayeredMoveLogic} is one object behind many activations. An implementation that
         * compiled per call would compile once per mover per tick.
         *
         * <p>A {@code default} for the reason {@link #script} gives: most hosts have no library at
         * all, and a move whose graph resolves to nothing contributes nothing and ends — which is
         * the right answer for a server that does not ship the asset, not an error.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph moveGraph(String ref) {
            return null;
        }

        /**
         * A user interface description — LDLib2's {@code UITemplate}, by reference.
         *
         * <p>A {@code default} for the reason {@link #inputAction} gives, and this is the clearest
         * case of it in the whole interface: a UI is drawn by the machine that has a screen and by
         * nothing else, so "nothing" is the correct answer on a dedicated server rather than a gap
         * in it.
         *
         * <p>⚠️ <b>Same identity rule as {@link #script}</b>: the object handed back must be the
         * same one until the asset is re-saved. {@code WorldUIs} rebuilds a live UI when it is
         * given a different template object, so a resolver that returned a fresh copy per call
         * would tear the interface down and stand it back up every frame — losing focus, animation
         * and any state an element holds, while looking almost right.
         */
        @Nullable
        default com.lowdragmc.lowdraglib2.gui.ui.UITemplate uiTemplate(String ref) {
            return null;
        }

        /**
         * A gameplay effect (doc 33 §4.3), by reference — the noun damage, a buff, a cooldown and
         * the cost of an ability are all spelled as.
         *
         * <p>⚠️ Resolved <b>on demand and cached by reference</b>, never by walking the library:
         * the one time this project read a whole asset kind eagerly it cost eleven seconds on the
         * render thread at the first reference. The effect's id is the reference that named it.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
            return null;
        }

        /**
         * A gameplay ability (doc 33 §4.4), by reference — something a body is granted and can then
         * be asked to do. On demand and cached, for the reason {@link #effect} gives.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
            return null;
        }

        /**
         * A damage formula's graph (doc 33 §4.3), by reference — an {@code es_calculation}, which is
         * what an effect row's calculation names when it is not one of the built-in ones.
         *
         * <p>⚠️ The <b>graph</b> rather than a decoded execution, and returned by identity like
         * {@link #script}: whoever runs it keeps a runner built from this tag, and "the author
         * saved" is noticed by the tag being a different instance. Handing back a fresh copy per
         * call would rebuild the runner on every hit.
         */
        @Nullable
        default CompoundTag calculation(String ref) {
            return null;
        }

        /**
         * A group of attributes (doc 33 §4.2), by reference — the authored half of the two routes
         * a set can come from; the other is {@code AttributeSets.define} from Java.
         */
        @Nullable
        default com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
            return null;
        }

        /**
         * A targeting preset (doc 41 §10.6), by reference — Unreal's {@code UTargetingPreset}. ⚠️ One object is
         * shared by every search made with it, so nothing may change what this answers.
         */
        @Nullable
        default com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
            return null;
        }

        /** Human-readable form of a reference, for labels. The raw reference is a fine fallback. */
        default String displayName(String ref) {
            return ref;
        }

        /**
         * A fresh copy of the named prefab, so it has its own mutable state.
         *
         * <p>⚠️ {@link BuiltInPrefabs} first, and it <b>shadows</b> a file of the same id: an id the
         * engine builds in code is one it relies on, so a file that happened to take the name would
         * break the engine rather than override it. Answered here, in the one default both sides
         * share, rather than in each {@link #prefabTemplate} — there is no side on which a built-in
         * should be missing.
         */
        @Nullable
        default ESObject instantiate(ResourceLocation ref) {
            ESObject builtIn = BuiltInPrefabs.instantiate(ref);
            if (builtIn != null) {
                return builtIn;
            }
            ESObject template = prefabTemplate(ref);
            return template == null ? null : template.copy();
        }
    }

    /** Answers nothing — a host with no library, and the resolver of an unplaced tree. */
    public static final Resolver NONE = new Resolver() {
        @Nullable
        @Override
        public Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            return null;
        }
    };

    private static Resolver client = NONE;
    private static Resolver server = NONE;

    private PrefabAssets() {
    }

    /** The client's library — the editor's, in practice. */
    public static void installClient(@Nullable Resolver resolver) {
        client = resolver == null ? NONE : guard(resolver);
    }

    /** The server's, which is deliberately a subset. */
    public static void installServer(@Nullable Resolver resolver) {
        server = resolver == null ? NONE : guard(resolver);
    }

    public static Resolver client() {
        return client;
    }

    public static Resolver server() {
        return server;
    }

    /**
     * The resolver for one side.
     *
     * <p>The only way to get one, and it takes the side as an argument, because every caller knows
     * which side it is on and the ones that did not were the bug this replaced.
     */
    public static Resolver of(boolean clientSide) {
        return clientSide ? client : server;
    }

    /**
     * Wraps a resolver so a blank reference never reaches it.
     *
     * <p>An unassigned material slot is an empty string, not a missing asset, and asking the library
     * for {@code ""} is at best a wasted lookup and at worst a match on an unnamed provider.
     *
     * <p>Applied once at install, not per lookup: {@code resolve()} runs per component per frame,
     * and a wrapper allocated there would be garbage at exactly the rate the renderer draws.
     *
     * <p>⚠️⚠️ <b>It enumerates every method, and forgetting one is silent.</b> A method left out
     * falls through to whatever {@link Resolver} declares as a default — {@code null} — so the
     * installed resolver is <b>never asked</b>, and what the caller sees is an asset that does not
     * exist. That is indistinguishable from a genuinely missing asset, which is a state the whole
     * class is built to tolerate quietly. It has happened once, to {@link Resolver#script}, and cost
     * an afternoon: the graph deserialised, the runner ran, the component contributed nothing.
     * {@code PrefabAssetsGuardTest} now compares this wrapper against the interface by reflection,
     * so the next omission is a red test rather than a character that will not move.
     */
    private static Resolver guard(Resolver inner) {
        return new Resolver() {
            @Nullable
            @Override
            public Mesh mesh(String ref) {
                return isBlank(ref) ? null : inner.mesh(ref);
            }

            @Nullable
            @Override
            public MaterialData material(String ref) {
                return isBlank(ref) ? null : inner.material(ref);
            }

            @Nullable
            @Override
            public Clip clip(String ref) {
                return isBlank(ref) ? null : inner.clip(ref);
            }

            @Nullable
            @Override
            public Skeleton skeleton(String ref) {
                return isBlank(ref) ? null : inner.skeleton(ref);
            }

            @Nullable
            @Override
            public BlendSpace blendSpace(String ref) {
                return isBlank(ref) ? null : inner.blendSpace(ref);
            }

            @Nullable
            @Override
            public CompoundTag blueprintIr(String ref) {
                return isBlank(ref) ? null : inner.blueprintIr(ref);
            }

            @Nullable
            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return isBlank(ref) ? null : inner.blueprintEventGraph(ref);
            }

            @Nullable
            @Override
            public ListTag blueprintExposedVariables(String ref) {
                return isBlank(ref) ? null : inner.blueprintExposedVariables(ref);
            }

            @Nullable
            @Override
            public InputActionDef inputAction(String ref) {
                return isBlank(ref) ? null : inner.inputAction(ref);
            }

            @Nullable
            @Override
            public InputContextDef inputContext(String ref) {
                return isBlank(ref) ? null : inner.inputContext(ref);
            }

            @Nullable
            @Override
            public CompoundTag script(String ref) {
                return isBlank(ref) ? null : inner.script(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
                return isBlank(ref) ? null : inner.effect(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
                return isBlank(ref) ? null : inner.ability(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
                return isBlank(ref) ? null : inner.attributeSet(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
                return isBlank(ref) ? null : inner.targetingPreset(ref);
            }

            @Nullable
            @Override
            public CompoundTag calculation(String ref) {
                return isBlank(ref) ? null : inner.calculation(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
                return isBlank(ref) ? null : inner.montage(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph moveGraph(String ref) {
                return isBlank(ref) ? null : inner.moveGraph(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.lowdraglib2.gui.ui.UITemplate uiTemplate(String ref) {
                return isBlank(ref) ? null : inner.uiTemplate(ref);
            }

            @Nullable
            @Override
            public ESObject prefabTemplate(ResourceLocation ref) {
                // no blank filter: a ResourceLocation has no empty value, which is one of the
                // reasons for having made it one
                return ref == null ? null : inner.prefabTemplate(ref);
            }

            @Nullable
            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility.Library prefabLibrary() {
                return inner.prefabLibrary();
            }

            @Override
            public String displayName(String ref) {
                return isBlank(ref) ? "" : inner.displayName(ref);
            }
        };
    }

    private static boolean isBlank(@Nullable String ref) {
        return ref == null || ref.isEmpty();
    }
}
