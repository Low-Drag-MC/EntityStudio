package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class IdentityWeakCacheTest {

    @Test
    void oneValuePerObjectByIdentityNotByContent() {
        IdentityWeakCache<CompoundTag, Object> cache = new IdentityWeakCache<>();
        CompoundTag saved = new CompoundTag();
        CompoundTag sameContent = new CompoundTag();
        assertEquals(saved, sameContent);

        Object made = cache.get(saved, key -> new Object());
        assertSame(made, cache.get(saved, key -> new Object()), "made once for the object");
        assertNotSame(made, cache.get(sameContent, key -> new Object()), "an equal object is another object");
        assertNull(cache.get(new CompoundTag()));
    }

    @Test
    void nothingMadeIsNothingKept() {
        IdentityWeakCache<CompoundTag, Object> cache = new IdentityWeakCache<>();
        CompoundTag saved = new CompoundTag();
        assertNull(cache.get(saved, key -> null));
        assertEquals(0, cache.size());
    }

    @Test
    void threadsMakingAtOnceAreHandedTheSameValue() throws Exception {
        IdentityWeakCache<CompoundTag, Object> cache = new IdentityWeakCache<>();
        CompoundTag saved = new CompoundTag();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> made = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                made.add(pool.submit(() -> {
                    start.await();
                    return cache.get(saved, key -> new Object());
                }));
            }
            start.countDown();
            Object first = made.getFirst().get(10, TimeUnit.SECONDS);
            for (Future<Object> each : made) {
                assertSame(first, each.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
