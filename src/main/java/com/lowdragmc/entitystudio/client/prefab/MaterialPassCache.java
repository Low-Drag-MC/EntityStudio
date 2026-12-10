package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Each section's passes, kept between frames while nothing they are worked out from changes (doc 79 §6.9): working
 * them out — every texture parameter looked up by name and resolved, a batch key hashed — was a quarter of the render
 * thread in a level of two thousand sections, every frame, for the same answer. Unreal keeps a static primitive's mesh
 * draw commands from when it enters the scene ({@code FPrimitiveSceneInfo::CacheMeshDrawCommands}) and builds them
 * again when its material is set ({@code UMeshComponent::SetMaterial} marks its render state dirty).
 *
 * <p>Kept only when every part of the answer is the same for every draw and every body: the slot's material and its
 * overlays of {@linkplain MaterialPassProviders#fixed fixed} kinds, every texture of a {@linkplain DrawMaterial#fixed
 * fixed} source, and no parameter value moving between ticks. A skin, an armor slot, a World UI panel are worked out
 * every frame as before. What is kept is thrown away when the slot's material or overlays are other objects, a material
 * is saved ({@link MeshRendererBase#materialRevision}), a value is set on the renderer, or programs are rebuilt (a
 * resource reload, a shader registered again: {@link ShaderPrograms#epoch}). Whatever else may change an answer — a
 * shader graph saved again, which its library notices only when asked; a texture file written after it was first
 * missing — is caught by age: every section is worked out afresh at least every {@link #MAX_AGE} frames and every
 * {@link #MAX_AGE_NANOS}, the sections spread over the frames so no frame takes them all. That also keeps a released
 * texture drawn lately in the texture cache's eyes ({@code ESTextureCache}), however few frames a second are drawn.
 *
 * <p>Off with {@link ESClientConfig#materialCache}: every section is worked out every frame. Render thread.
 */
public final class MaterialPassCache {

    /** The most frames a section's passes are kept before they are worked out again. */
    static final int MAX_AGE = 30;

    /** The longest a section's passes are kept, at a few frames a second. */
    private static final long MAX_AGE_NANOS = 1_000_000_000L;

    /** Frames a renderer's entry survives without being drawn. */
    private static final int KEEP_FRAMES = 60;

    private static final class Kept {
        @Nullable
        private final Material slot;

        private final List<Material> overlays;
        private final List<DrawMaterial> passes;
        private final int expires;
        private final long keptAt;

        private Kept(
                @Nullable Material slot, List<Material> overlays, List<DrawMaterial> passes, int expires, long keptAt) {
            this.slot = slot;
            this.overlays = overlays;
            this.passes = passes;
            this.expires = expires;
            this.keptAt = keptAt;
        }
    }

    /** One renderer's kept sections, two per section: with its overlays, and without (a shadow pass, out of reach). */
    private static final class Entry {
        private Kept[] sections = new Kept[0];
        private long materialRevision;
        private int shaderEpoch;
        private int parameterVersion;
        private int usedInFrame;
    }

    private static final Map<MeshRendererBase, Entry> ENTRIES = new IdentityHashMap<>();
    private static int sweptInFrame;

    private static int countedFrame = Integer.MIN_VALUE;
    /** When the frame being counted was first asked about: what a kept section's age is measured against. */
    private static long frameNanos;

    private static int keptThisFrame, workedOutThisFrame, keptLastFrame, workedOutLastFrame;

    private MaterialPassCache() {}

    /**
     * The section's passes as kept from an earlier frame, or null when they are to be worked out ({@link #keep} them
     * after).
     *
     * @param slot     the material its slot holds now
     * @param overlays the overlays drawn over it now, the list the renderer hands out
     */
    @Nullable
    static List<DrawMaterial> get(
            MeshRendererBase renderer,
            int section,
            boolean withOverlays,
            @Nullable Material slot,
            List<Material> overlays) {
        int frame = count();
        if (!ESClientConfig.materialCache() || !renderer.parameterValuesSteady()) {
            workedOutThisFrame++;
            return null;
        }
        Entry entry = entry(renderer, frame);
        int index = section * 2 + (withOverlays ? 0 : 1);
        Kept kept = index < entry.sections.length ? entry.sections[index] : null;
        if (kept == null
                || kept.slot != slot
                || kept.overlays != overlays
                || frame - kept.expires >= 0
                || frameNanos - kept.keptAt > MAX_AGE_NANOS) {
            workedOutThisFrame++;
            return null;
        }
        keptThisFrame++;
        return kept.passes;
    }

    /** Keeps what {@link #get} said to work out, when every part of it is the same for every draw. */
    static void keep(
            MeshRendererBase renderer,
            int section,
            boolean withOverlays,
            @Nullable Material slot,
            List<Material> overlays,
            List<DrawMaterial> passes) {
        if (!ESClientConfig.materialCache()
                || !renderer.parameterValuesSteady()
                || slot != null && !MaterialPassProviders.fixed(slot)) {
            return;
        }
        if (withOverlays) {
            for (int i = 0; i < overlays.size(); i++) {
                if (!MaterialPassProviders.fixed(overlays.get(i))) {
                    return;
                }
            }
        }
        for (int i = 0; i < passes.size(); i++) {
            if (!passes.get(i).fixed()) {
                return;
            }
        }
        int frame = count();
        Entry entry = entry(renderer, frame);
        int index = section * 2 + (withOverlays ? 0 : 1);
        if (index >= entry.sections.length) {
            Kept[] grown = new Kept[Math.max(index + 1, entry.sections.length * 2)];
            System.arraycopy(entry.sections, 0, grown, 0, entry.sections.length);
            entry.sections = grown;
        }
        // spread over the frames, so the sections kept in one frame are not all worked out again in the same one
        int spread = Math.floorMod(System.identityHashCode(renderer) + index * 7, MAX_AGE);
        entry.sections[index] =
                new Kept(slot, overlays, List.copyOf(passes), frame + MAX_AGE / 2 + spread / 2 + 1, frameNanos);
    }

    /** The renderer's entry, emptied when something every one of its sections is worked out from has changed. */
    private static Entry entry(MeshRendererBase renderer, int frame) {
        Entry entry = ENTRIES.get(renderer);
        long revision = MeshRendererBase.materialRevision();
        int epoch = ShaderPrograms.epoch();
        int version = renderer.materialParameterVersion();
        if (entry == null) {
            entry = new Entry();
            ENTRIES.put(renderer, entry);
        } else if (entry.materialRevision == revision
                && entry.shaderEpoch == epoch
                && entry.parameterVersion == version) {
            entry.usedInFrame = frame;
            return entry;
        } else {
            Arrays.fill(entry.sections, null);
        }
        entry.materialRevision = revision;
        entry.shaderEpoch = epoch;
        entry.parameterVersion = version;
        entry.usedInFrame = frame;
        return entry;
    }

    private static int count() {
        int frame = ESFrameDriver.frame();
        if (frame != countedFrame) {
            keptLastFrame = countedFrame == frame - 1 ? keptThisFrame : 0;
            workedOutLastFrame = countedFrame == frame - 1 ? workedOutThisFrame : 0;
            keptThisFrame = 0;
            workedOutThisFrame = 0;
            countedFrame = frame;
            frameNanos = System.nanoTime();
        }
        return frame;
    }

    /**
     * The passes kept for a section drawn with its overlays, as the next frame would find them; null when none are, or
     * what they were worked out from has changed since.
     */
    @Nullable
    public static List<DrawMaterial> kept(MeshRendererBase renderer, int section) {
        Entry entry = ENTRIES.get(renderer);
        if (entry == null
                || entry.materialRevision != MeshRendererBase.materialRevision()
                || entry.shaderEpoch != ShaderPrograms.epoch()
                || entry.parameterVersion != renderer.materialParameterVersion()
                || section * 2 >= entry.sections.length) {
            return null;
        }
        Kept kept = entry.sections[section * 2];
        return kept == null ? null : kept.passes;
    }

    /** Sections whose passes were kept from an earlier frame, the frame before this one. */
    public static int keptLastFrame() {
        count();
        return keptLastFrame;
    }

    /** Sections whose passes were worked out, the frame before this one. */
    public static int workedOutLastFrame() {
        count();
        return workedOutLastFrame;
    }

    /** Drops the entries of renderers not drawn lately. Render thread, once a frame. */
    public static void sweep() {
        int frame = ESFrameDriver.frame();
        if (frame - sweptInFrame < KEEP_FRAMES) {
            return;
        }
        sweptInFrame = frame;
        ENTRIES.values().removeIf(entry -> frame - entry.usedInFrame > KEEP_FRAMES);
    }

    /** Drops everything kept: leaving the world, or a re-import. */
    public static void releaseAll() {
        ENTRIES.clear();
    }
}
