package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link LivePhotonFx}: the handles of one tree, pruned when dead, found again by who started them,
 * and all stopped when the tree is destroyed. The handles here have no FX behind them — what
 * "alive" and "stop" mean is supplied — because a particle engine is exactly what JUnit has not got.
 */
class LivePhotonFxTest {

    /** A handle whose life this test controls. */
    private static final class Fake {
        boolean alive = true;
        final List<Boolean> stops = new ArrayList<>();
        final PhotonFxInstance handle;

        Fake(PhotonFxSource source) {
            handle = new PhotonFxInstance(source, () -> alive, force -> {
                stops.add(force);
                alive = false;
            });
        }
    }

    private static PrefabInstance tree() {
        return PrefabInstance.in(ESAssets.NONE).editor(true).adopt(new ESObject("Root"));
    }

    private static PhotonFxSource.Notify swing() {
        return new PhotonFxSource.Notify("attack", 3, 0, "Swing");
    }

    @Test
    void oneRegistryPerTree() {
        PrefabInstance a = tree();
        PrefabInstance b = tree();
        assertNull(LivePhotonFx.existing(a), "nothing until something registers");
        assertSame(LivePhotonFx.of(a), LivePhotonFx.of(a));
        assertNotSame(LivePhotonFx.of(a), LivePhotonFx.of(b));
        assertSame(LivePhotonFx.of(a), LivePhotonFx.existing(a));
    }

    @Test
    void aDeadHandleIsGoneByTheNextQuestion() {
        LivePhotonFx effects = LivePhotonFx.of(tree());
        Fake first = new Fake(swing());
        Fake second = new Fake(swing());
        effects.register(first.handle);
        effects.register(second.handle);
        assertEquals(2, effects.size());
        first.alive = false; // its runtime finished, or the level wiped the particles
        assertEquals(List.of(second.handle), effects.all());
        assertEquals(1, effects.size());
    }

    @Test
    void foundAgainByTheNotifysLabelAndByTheComponent() {
        LivePhotonFx effects = LivePhotonFx.of(tree());
        ESComponent component = new MeshRendererComponent();
        Fake windowOne = new Fake(swing());
        Fake windowTwo = new Fake(new PhotonFxSource.Notify("attack", 3, 1, "Swing"));
        Fake other = new Fake(new PhotonFxSource.Notify("attack", 4, 0, "Dust"));
        Fake owned = new Fake(new PhotonFxSource.Component(component));
        for (Fake fake : List.of(windowOne, windowTwo, other, owned)) {
            effects.register(fake.handle);
        }
        assertEquals(
                List.of(windowOne.handle, windowTwo.handle),
                effects.ofNotify("Swing"),
                "every playing effect that notify started, oldest first");
        assertEquals(List.of(other.handle), effects.ofNotify("Dust"));
        assertTrue(effects.ofNotify("Nothing").isEmpty());
        assertSame(owned.handle, effects.ofComponent(component));
        assertNull(effects.ofComponent(new MeshRendererComponent()), "another component owns nothing here");
    }

    @Test
    void stopAllStopsEveryOneTheWayItWasAsked() {
        LivePhotonFx effects = LivePhotonFx.of(tree());
        Fake a = new Fake(swing());
        Fake b = new Fake(new PhotonFxSource.Script("dust"));
        effects.register(a.handle);
        effects.register(b.handle);
        effects.stopAll(false);
        assertEquals(List.of(false), a.stops, "asked to drain, not to drop");
        assertEquals(List.of(false), b.stops);
        assertEquals(0, effects.size(), "and nothing is left once they have stopped");
    }

    @Test
    void destroyingTheTreeDropsEveryEffectAndForgetsTheRegistry() {
        PrefabInstance tree = tree();
        LivePhotonFx effects = LivePhotonFx.of(tree);
        Fake a = new Fake(swing());
        effects.register(a.handle);
        tree.destroy();
        assertEquals(List.of(true), a.stops, "dropped at once: there is no body left to drain from");
        assertNull(LivePhotonFx.existing(tree), "the registry went with the tree");
    }

    /**
     * ⚠️ <b>{@code destroy()} is the only release.</b> The map used to be a {@code WeakHashMap} and
     * the class said a tree dropped without {@code destroy()} took its list with it — which was
     * false, because a registered handle reaches its anchor's object and so its own key, and a weak
     * map cannot collect a key its value points at. It is a plain map now, so this is the whole of
     * the release and it has to hold even for a registry that never held anything.
     */
    @Test
    void anEmptyRegistryIsReleasedByTheTreesEndToo() {
        PrefabInstance tree = tree();
        assertNotNull(LivePhotonFx.of(tree), "asking made one");
        assertNotNull(LivePhotonFx.existing(tree));
        tree.destroy();
        assertNull(LivePhotonFx.existing(tree), "and the tree's end took it, with nothing in it");
    }
}
