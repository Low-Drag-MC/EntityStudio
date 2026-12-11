package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESShaders;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;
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
 * missing — is caught by age: a section is worked out afresh once both {@link #MIN_AGE_FRAMES} frames and
 * {@link #MIN_AGE_NANOS} have passed since it was kept (each spread up to twice that, so few frames take many), and at
 * the latest after {@link #MAX_AGE_NANOS}. Frames alone had a level at two hundred frames a second work a twentieth of
 * its sections out afresh every frame, a quarter of what drawing them cost under a shader pack (doc 79 §6.16); time
 * alone would work them out more often at a low frame rate. The second also keeps a released texture drawn lately in
 * the texture cache's eyes ({@code ESTextureCache}).
 *
 * <p>Kept on the renderer itself ({@link MeshRendererBase#drawCache}), with its mesh's buffers ({@link #buffers}): a
 * table keyed by renderer, looked up by every section in every frame, cost as much as a fifth of what it saved (doc 79
 * §6.12). Unreal's cached commands hang off the primitive's scene info in the same way.
 *
 * <p>Off with {@link ESClientConfig#materialCache}: every section is worked out every frame, and the buffers are looked
 * up. Render thread.
 */
public final class MaterialPassCache {

    /** The fewest frames a section's passes are kept before they are worked out again. */
    private static final int MIN_AGE_FRAMES = 16;

    /** The shortest a section's passes are kept before they are worked out again. */
    private static final long MIN_AGE_NANOS = 250_000_000L;

    /** The longest a section's passes are kept, however few frames that is. */
    private static final long MAX_AGE_NANOS = 1_000_000_000L;

    /**
     * How many steps the sections' ages in time are spread over, from the shortest to twice that: a few milliseconds
     * apart, so at any frame rate each frame takes about as many as the next.
     */
    private static final int TIME_STEPS = 64;

    private static final class Kept {
        @Nullable
        private final Material slot;

        private final List<Material> overlays;
        private final List<DrawMaterial> passes;
        /** The frame from which it may be worked out again. */
        private final int oldFrom;
        /** When it may be worked out again, on the frame's clock ({@link #frameNanos}). */
        private final long oldAt;
        /** When it was kept. */
        private final long keptAt;

        private Kept(
                @Nullable Material slot,
                List<Material> overlays,
                List<DrawMaterial> passes,
                int oldFrom,
                long oldAt,
                long keptAt) {
            this.slot = slot;
            this.overlays = overlays;
            this.passes = passes;
            this.oldFrom = oldFrom;
            this.oldAt = oldAt;
            this.keptAt = keptAt;
        }
    }

    /**
     * One renderer's kept sections, two per section: with its overlays, and without (a shadow pass, out of reach). And
     * the buffers its mesh was drawn from last.
     */
    private static final class Entry {
        private Kept[] sections = new Kept[0];
        private long materialRevision;
        private int shaderEpoch;
        private int parameterVersion;
        /** {@link #generation} when this was made: one from before {@link #releaseAll} is empty. */
        private final int generation = MaterialPassCache.generation;

        /**
         * Weakly: a renderer given another mesh and not drawn since would keep the old one, and so its buffers
         * ({@code MeshRenderCache} lets them go with the mesh), after its asset is unloaded.
         */
        private WeakReference<Mesh> buffersOf = NO_MESH;

        @Nullable
        private MeshRenderData buffers;
    }

    private static final WeakReference<Mesh> NO_MESH = new WeakReference<>(null);

    /** Bumped by {@link #releaseAll}: what every renderer keeps is thrown away when it is next drawn. */
    private static int generation;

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
        List<DrawMaterial> kept = find(renderer, section, withOverlays, slot, overlays);
        if (kept == null) {
            workedOutThisFrame++;
        } else {
            keptThisFrame++;
        }
        return kept;
    }

    /** {@link #get} without counting it: whether a draw from what a still tree kept may be made ({@code MeshDrawing}). */
    @Nullable
    static List<DrawMaterial> find(
            MeshRendererBase renderer,
            int section,
            boolean withOverlays,
            @Nullable Material slot,
            List<Material> overlays) {
        int frame = count();
        if (!ESClientConfig.materialCache() || !renderer.parameterValuesSteady()) {
            return null;
        }
        Entry entry = entry(renderer);
        int index = section * 2 + (withOverlays ? 0 : 1);
        Kept kept = index < entry.sections.length ? entry.sections[index] : null;
        if (kept == null
                || kept.slot != slot
                || kept.overlays != overlays
                || frame - kept.oldFrom >= 0 && frameNanos - kept.oldAt >= 0
                || frameNanos - kept.keptAt > MAX_AGE_NANOS) {
            return null;
        }
        return kept.passes;
    }

    /** Counts {@code sections} drawn from what they kept without {@link #get} being asked for each. */
    static void countKept(int sections) {
        count();
        keptThisFrame += sections;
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
        Entry entry = entry(renderer);
        int index = section * 2 + (withOverlays ? 0 : 1);
        if (index >= entry.sections.length) {
            Kept[] grown = new Kept[Math.max(index + 1, entry.sections.length * 2)];
            System.arraycopy(entry.sections, 0, grown, 0, entry.sections.length);
            entry.sections = grown;
        }
        // spread over the ages, so the sections kept in one frame are not all worked out again in the same one
        int mix = System.identityHashCode(renderer) + index * 7;
        int oldFrom = frame + MIN_AGE_FRAMES + Math.floorMod(mix, MIN_AGE_FRAMES);
        long oldAt = frameNanos + MIN_AGE_NANOS + Math.floorMod(mix, TIME_STEPS) * (MIN_AGE_NANOS / TIME_STEPS);
        entry.sections[index] = new Kept(slot, overlays, List.copyOf(passes), oldFrom, oldAt, frameNanos);
    }

    /**
     * The buffers {@code mesh} is drawn from ({@link MeshRenderCache#get}), as they were found for this renderer last,
     * while they are open and it still draws that mesh: the lookup by mesh was a twentieth of a level's render thread.
     */
    @Nullable
    static MeshRenderData buffers(MeshRendererBase renderer, Mesh mesh) {
        if (!ESClientConfig.materialCache()) {
            return MeshRenderCache.get(mesh);
        }
        Entry entry = entry(renderer);
        MeshRenderData kept = entry.buffers;
        if (kept != null && entry.buffersOf.get() == mesh && !kept.isClosed() && ESShaders.isAvailable()) {
            return kept;
        }
        MeshRenderData found = MeshRenderCache.get(mesh);
        entry.buffersOf = found == null ? NO_MESH : new WeakReference<>(mesh);
        entry.buffers = found;
        return found;
    }

    /** The renderer's entry, emptied when something every one of its sections is worked out from has changed. */
    private static Entry entry(MeshRendererBase renderer) {
        Entry entry = renderer.drawCache() instanceof Entry held && held.generation == generation ? held : null;
        long revision = MeshRendererBase.materialRevision();
        int epoch = ShaderPrograms.epoch();
        int version = renderer.materialParameterVersion();
        if (entry == null) {
            entry = new Entry();
            renderer.setDrawCache(entry);
        } else if (entry.materialRevision == revision
                && entry.shaderEpoch == epoch
                && entry.parameterVersion == version) {
            return entry;
        } else {
            Arrays.fill(entry.sections, null);
        }
        entry.materialRevision = revision;
        entry.shaderEpoch = epoch;
        entry.parameterVersion = version;
        return entry;
    }

    private static int count() {
        // the frames drawn with no level loaded count too: what is drawn then would otherwise wait out the second's cap
        int frame = ESFrameDriver.drawnFrame();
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
        if (!(renderer.drawCache() instanceof Entry entry)
                || entry.generation != generation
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

    /**
     * Drops everything kept: leaving the world, or a re-import. Each renderer lets go of its own when it is next drawn,
     * and with itself; nothing kept is answered again before that, and nothing older than a second ever is.
     */
    public static void releaseAll() {
        generation++;
    }
}
