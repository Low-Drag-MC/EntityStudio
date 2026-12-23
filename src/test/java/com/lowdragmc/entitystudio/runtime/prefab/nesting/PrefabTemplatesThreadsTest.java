package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link PrefabTemplates} asked from several threads: a preload baking ahead while the game thread spawns. */
class PrefabTemplatesThreadsTest {

    private static final ResourceLocation SLOW = id("slow");
    private static final ResourceLocation FAST = id("fast");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private final Map<ResourceLocation, CompoundTag> files = new ConcurrentHashMap<>();
    private final AtomicInteger reads = new AtomicInteger();
    /** A read of {@link #SLOW} says it has begun, then waits to be let go. */
    private volatile CountDownLatch slowBegun = new CountDownLatch(1);

    private volatile CountDownLatch slowLetGo = new CountDownLatch(0);
    private PrefabTemplates templates;
    private ExecutorService pool;

    @BeforeEach
    void library() {
        save(SLOW, "slow");
        save(FAST, "fast");
        templates = new PrefabTemplates(new PrefabTemplates.Source() {
            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                reads.incrementAndGet();
                CompoundTag file = files.get(id);
                if (id.equals(SLOW)) {
                    slowBegun.countDown();
                    await(slowLetGo);
                }
                return file == null ? null : file.copy();
            }

            @Override
            public long stamp(ResourceLocation id) {
                return files.containsKey(id) ? 1L : -1L;
            }

            @Override
            public int generation() {
                return 0;
            }
        });
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void stop() {
        slowLetGo.countDown();
        pool.shutdownNow();
    }

    private void save(ResourceLocation id, String name) {
        files.put(id, PrefabFile.toTag(new ESObject(name)));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never let go");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aBakeUnderWayHoldsUpNoOtherTemplate() throws Exception {
        slowLetGo = new CountDownLatch(1);
        Future<ESObject> slow = pool.submit(() -> templates.template(SLOW));
        await(slowBegun);

        Future<ESObject> fast = pool.submit(() -> templates.template(FAST));
        assertEquals("fast", fast.get(5, TimeUnit.SECONDS).name(), "not waiting for the slow one");
        assertTrue(!slow.isDone());

        slowLetGo.countDown();
        assertEquals("slow", slow.get(5, TimeUnit.SECONDS).name());
    }

    @Test
    void twoThreadsBakingOneTemplateAreHandedTheSameOne() throws Exception {
        slowLetGo = new CountDownLatch(1);
        slowBegun = new CountDownLatch(2);
        Future<ESObject> first = pool.submit(() -> templates.template(SLOW));
        Future<ESObject> second = pool.submit(() -> templates.template(SLOW));
        await(slowBegun);
        slowLetGo.countDown();

        ESObject kept = first.get(5, TimeUnit.SECONDS);
        assertNotNull(kept);
        assertSame(kept, second.get(5, TimeUnit.SECONDS), "one template for one version");
        assertSame(kept, templates.template(SLOW));
        assertEquals(2, reads.get(), "each read it, neither waited");
    }

    /** Saved while being baked: what that bake read may be the file as it was, so it is not kept. */
    @Test
    void aBakeAcrossAnInvalidateIsNotKept() throws Exception {
        slowLetGo = new CountDownLatch(1);
        Future<ESObject> before = pool.submit(() -> templates.template(SLOW));
        await(slowBegun);
        save(SLOW, "saved again");
        templates.invalidate(SLOW);
        slowLetGo.countDown();
        before.get(5, TimeUnit.SECONDS);

        assertEquals("saved again", templates.template(SLOW).name(), "the stamp did not move, the save is still read");
    }
}
