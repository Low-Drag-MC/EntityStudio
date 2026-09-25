package com.lowdragmc.entitystudio.runtime.prefab;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⚠️ <b>Every question a resolver can be asked has to reach the resolver.</b>
 *
 * <p>{@code PrefabAssets.guard} wraps the installed resolver so a blank reference never reaches it,
 * and it does that by enumerating the interface's methods. A method it forgets falls through to
 * {@link PrefabAssets.Resolver}'s default, which answers {@code null} — so the installed resolver is
 * never asked, and the caller sees an asset that does not exist.
 *
 * <p><b>That failure has no symptom of its own.</b> "This asset is not here" is a state the whole
 * design tolerates quietly and on purpose: a prefab may reference something this side does not have,
 * and the right answer is to degrade rather than throw. So a forgotten forward looks exactly like a
 * missing file. It happened to {@code script(String)}: the graph loaded, the runner ran, the
 * component contributed nothing, and three end-to-end tests failed with "the body did not move".
 *
 * <p>This is the mechanical check that would have said so in one line.
 */
class PrefabAssetsGuardTest {

    /**
     * The guarded wrapper must override every method the interface declares.
     *
     * <p>Reflection over the wrapper's class rather than a hand-kept list, because a hand-kept list
     * is the same thing that was forgotten in the first place.
     */
    @Test
    void theGuardForwardsEveryQuestion() {
        PrefabAssets.Resolver guarded = guardedInstance();
        Class<?> wrapper = guarded.getClass();

        List<String> missing = new ArrayList<>();
        for (Method declared : PrefabAssets.Resolver.class.getDeclaredMethods()) {
            if (declared.isSynthetic() || Modifier.isStatic(declared.getModifiers())
                    || DERIVED.contains(declared.getName())) {
                continue;
            }
            try {
                Method override = wrapper.getDeclaredMethod(declared.getName(),
                        declared.getParameterTypes());
                assertTrue(override.getDeclaringClass() == wrapper,
                        declared.getName() + " is not overridden by the guard itself");
            } catch (NoSuchMethodException e) {
                missing.add(declared.getName());
            }
        }

        assertTrue(missing.isEmpty(),
                "PrefabAssets.guard does not forward: " + missing + " — a resolver installed by "
                        + "anything will never be asked these, and the caller will see an asset "
                        + "that does not exist rather than an error");
    }

    /**
     * Methods whose default answers by calling another method on the interface, so leaving them
     * unforwarded is correct — the call still reaches the installed resolver through the one they
     * delegate to.
     *
     * <p>⚠️ <b>Not a waiver.</b> Everything on this list is checked by
     * {@link #aDerivedMethodStillReachesTheResolver}, which calls it through the guard and looks at
     * what the resolver was asked. An entry that stops delegating turns that test red, so the list
     * cannot quietly become a place to put things that are simply forgotten.
     */
    private static final List<String> DERIVED = List.of("instantiate");

    @Test
    void aDerivedMethodStillReachesTheResolver() {
        PrefabAssets.Resolver original = PrefabAssets.server();
        try {
            Recorder recorder = new Recorder();
            PrefabAssets.installServer(recorder);

            PrefabAssets.server().instantiate(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("estest", "x"));
            assertEquals(List.of("prefabTemplate"), recorder.asked,
                    "instantiate is exempt from forwarding only because it delegates");
        } finally {
            PrefabAssets.installServer(original);
        }
    }

    /**
     * And the forwarding actually forwards — to <b>its own</b> counterpart, rather than being an
     * override that returns null or one that was copy-pasted onto the neighbouring method.
     *
     * <p>⚠️ Driven by reflection over every {@code (String) -> T} method the interface declares,
     * not by a list. A hand-written list is the same thing that was forgotten in the first place,
     * and it had already drifted: it named three of the nine lookups, so six of them could have been
     * forwarded to the wrong asset kind and nothing here would have said so.
     */
    @Test
    void everyGuardedLookupIsAskedForANonBlankReference() {
        PrefabAssets.Resolver original = PrefabAssets.server();
        try {
            Recorder recorder = new Recorder();
            PrefabAssets.installServer(recorder);
            PrefabAssets.Resolver guarded = PrefabAssets.server();

            List<String> expected = new ArrayList<>();
            for (Method declared : PrefabAssets.Resolver.class.getDeclaredMethods()) {
                if (declared.isSynthetic() || Modifier.isStatic(declared.getModifiers())
                        || DERIVED.contains(declared.getName())
                        || declared.getParameterCount() != 1
                        || declared.getParameterTypes()[0] != String.class) {
                    continue;
                }
                expected.add(declared.getName());
                try {
                    declared.invoke(guarded, "estest:something");
                } catch (Exception e) {
                    throw new AssertionError("guarded." + declared.getName() + " threw", e);
                }
            }
            // sorted, because getDeclaredMethods has no defined order and the point is the SET
            expected.sort(null);
            List<String> asked = new ArrayList<>(recorder.asked);
            asked.sort(null);
            assertEquals(expected, asked,
                    "every string-keyed lookup must reach the resolver as itself");

            // ⚠️ And the blank guard over EVERY lookup, driven by the same reflection. It used to
            // be checked for `script` alone, so the other eight could have been handing "" straight
            // to the installed resolver — a library lookup for the empty string from every
            // component with an unfilled slot, every frame, which is the thing the guard is for.
            recorder.asked.clear();
            for (Method declared : PrefabAssets.Resolver.class.getDeclaredMethods()) {
                if (declared.isSynthetic() || Modifier.isStatic(declared.getModifiers())
                        || DERIVED.contains(declared.getName())
                        || declared.getParameterCount() != 1
                        || declared.getParameterTypes()[0] != String.class) {
                    continue;
                }
                try {
                    declared.invoke(guarded, "");
                } catch (Exception e) {
                    throw new AssertionError("guarded." + declared.getName() + "(\"\") threw", e);
                }
            }
            assertTrue(recorder.asked.isEmpty(),
                    "a blank reference is not a lookup, and these were passed on anyway: " + recorder.asked);
        } finally {
            PrefabAssets.installServer(original);
        }
    }

    /** The wrapper the installer produced, reached the only way a caller can. */
    private static PrefabAssets.Resolver guardedInstance() {
        PrefabAssets.Resolver original = PrefabAssets.server();
        try {
            PrefabAssets.installServer(new Recorder());
            return PrefabAssets.server();
        } finally {
            PrefabAssets.installServer(original);
        }
    }

    /**
     * Answers nothing, and writes down what it was asked.
     *
     * <p>⚠️ It has to override <b>every</b> lookup, including the ones the interface gives a
     * {@code default}. An unoverridden default runs instead of this and records nothing, so the
     * sweep above would report the guard as not forwarding a method it forwards perfectly well —
     * which is how {@code displayName} first showed up as a failure.
     */
    private static final class Recorder implements PrefabAssets.Resolver {

        private final List<String> asked = new ArrayList<>();

        @Override
        public String displayName(String ref) {
            asked.add("displayName");
            return ref;
        }

        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
            asked.add("mesh");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
            asked.add("material");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
            asked.add("clip");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
            asked.add("effect");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
            asked.add("ability");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
            asked.add("attributeSet");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
            asked.add("targetingPreset");
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag calculation(String ref) {
            asked.add("calculation");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
            asked.add("skeleton");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
            asked.add("blendSpace");
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintIr(String ref) {
            asked.add("blueprintIr");
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag blueprintEventGraph(String ref) {
            asked.add("blueprintEventGraph");
            return null;
        }

        /**
         * ⚠️ Overridden even though the interface gives it a {@code default}. That default is what
         * spares seventeen stub resolvers a method that answers null; this recorder is the one
         * place it must NOT be inherited, because inheriting it is indistinguishable from the
         * wrapper never forwarding the call — which is the whole thing this class measures.
         */
        @Override
        public net.minecraft.nbt.ListTag blueprintExposedVariables(String ref) {
            asked.add("blueprintExposedVariables");
            return null;
        }

        @Override
        public com.lowdragmc.lowdraglib2.gui.ui.UITemplate uiTemplate(String ref) {
            asked.add("uiTemplate");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.input.InputActionDef inputAction(String ref) {
            asked.add("inputAction");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.runtime.input.InputContextDef inputContext(String ref) {
            asked.add("inputContext");
            return null;
        }

        @Override
        public net.minecraft.nbt.CompoundTag script(String ref) {
            asked.add("script");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
            asked.add("montage");
            return null;
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph moveGraph(String ref) {
            asked.add("moveGraph");
            return null;
        }

        @Override
        public ESObject prefabTemplate(net.minecraft.resources.ResourceLocation ref) {
            asked.add("prefabTemplate");
            return null;
        }
    }
}
