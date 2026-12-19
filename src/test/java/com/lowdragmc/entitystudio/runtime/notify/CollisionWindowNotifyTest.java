package com.lowdragmc.entitystudio.runtime.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link CollisionWindowNotify}: registered as a window, what it lights round-trips through the codec,
 * the bar shows the object, and begin / end borrow and give back exactly the volumes the two settings
 * name — counted, so two windows over one shield cannot switch each other off.
 */
class CollisionWindowNotifyTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
        CollisionProfiles.bootstrap();
    }

    private static NotifyContext deliveryOn(Object host, NotifyEvent event, NotifyPhase phase) {
        NotifyEnvironment env = new NotifyEnvironment();
        NotifyRef ref = new NotifyRef(event, "montage", "Guard", 1f, event.time(), false, 3);
        return new NotifyContext(
                new NotifyFire(ref, phase, event.duration(), 0f, phase == NotifyPhase.END, 7), host, null, null, env);
    }

    /** A guard: a shield on its own object, switched off until something lights it, and a blade on the hand. */
    private record Guard(ESObject root, ColliderComponent shield, ColliderComponent blade) {}

    private static Guard guard() {
        ESObject root = new ESObject("Guard");
        ESObject shieldObject = new ESObject("Shield");
        root.addChild(shieldObject);
        ColliderComponent shield = ColliderComponent.shield(EsShape.box(0.5f, 0.6f, 0.1f));
        shield.setCollisionEnabled(false);
        shieldObject.addComponent(shield);
        ESObject hand = new ESObject("Hand");
        root.addChild(hand);
        ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(0.4f));
        hand.addComponent(blade);
        PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        return new Guard(root, shield, blade);
    }

    @Test
    void registeredAsAWindowOnClipsAndMontages() {
        assertSame(CollisionWindowNotify.TYPE, NotifyTypes.byId(CollisionWindowNotify.ID));
        assertTrue(CollisionWindowNotify.TYPE.create() instanceof CollisionWindowNotify);
        assertTrue(CollisionWindowNotify.TYPE.canBePlaced(NotifySource.CLIP));
        assertTrue(CollisionWindowNotify.TYPE.canBePlaced(NotifySource.MONTAGE));
        assertTrue(NotifyEvent.state(1, 0f, 0.3f, 0, new CollisionWindowNotify("Shield"))
                .isState());
    }

    @Test
    void whatItLightsRoundTripsThroughTheCodec() {
        CollisionWindowNotify notify = new CollisionWindowNotify("Shield");
        assertEquals(AttackNotify.VolumeScope.THIS_PREFAB, notify.scope(), "its own prefab, as before the switch");
        notify.setObjectTypes(CollisionChannels.HURT_ID, CollisionChannels.TRIGGER_ID);
        notify.setScope(AttackNotify.VolumeScope.WORN);
        NotifyEvent back =
                NotifyCodec.read(NotifyCodec.write(NotifyEvent.state(2, 0.1f, 0.4f, 1, notify)), NotifySource.MONTAGE);
        assertEquals(CollisionWindowNotify.TYPE, back.type());
        CollisionWindowNotify read = (CollisionWindowNotify) back.instance();
        assertEquals("Shield", read.under());
        assertEquals(List.of(CollisionChannels.HURT_ID, CollisionChannels.TRIGGER_ID), read.objectTypes());
        assertEquals(AttackNotify.VolumeScope.WORN, read.scope());
        assertEquals("Shield", back.label());
    }

    /** A window saved before it could name what is worn has no scope written: its own prefab, as it then was. */
    @Test
    void aWindowSavedBeforeTheScopeReadsAsItsOwnPrefab() {
        CollisionWindowNotify notify = new CollisionWindowNotify("Shield");
        notify.setObjectTypes(CollisionChannels.HURT_ID);
        notify.setScope(AttackNotify.VolumeScope.WORN);
        CompoundTag saved = NotifyCodec.write(NotifyEvent.state(2, 0.1f, 0.4f, 1, notify));
        assertEquals(1, removeEverywhere(saved, "scope"), "the scope is written once, and only there");

        CollisionWindowNotify read = (CollisionWindowNotify)
                NotifyCodec.read(saved, NotifySource.MONTAGE).instance();

        assertEquals("Shield", read.under());
        assertEquals(List.of(CollisionChannels.HURT_ID), read.objectTypes(), "the rest of it read too");
        assertEquals(AttackNotify.VolumeScope.THIS_PREFAB, read.scope());
    }

    private static int removeEverywhere(CompoundTag tag, String key) {
        int removed = 0;
        if (tag.contains(key)) {
            tag.remove(key);
            removed++;
        }
        for (String name : tag.getAllKeys()) {
            if (tag.get(name) instanceof CompoundTag inner) {
                removed += removeEverywhere(inner, key);
            }
        }
        return removed;
    }

    @Test
    void theBarIsTheObjectAndTypingOnItNamesIt() {
        CollisionWindowNotify notify = new CollisionWindowNotify();
        assertEquals("", notify.label());
        assertTrue(notify.canRelabel());
        assertTrue(notify.relabel(" Shield "));
        assertEquals("Shield", notify.under());
        assertFalse(notify.relabel("Shield"), "the same object is no change");
    }

    @Test
    void aWindowLightsTheVolumesUnderItsObjectAndGivesThemBack() {
        Guard guard = guard();
        CollisionWindowNotify notify = new CollisionWindowNotify("Shield");
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.5f, 0, notify);
        assertFalse(guard.shield().isCollisionEnabled(), "dark before the window");

        List<CollisionLease> held = notify.begin(deliveryOn(guard.root(), event, NotifyPhase.BEGIN));

        assertTrue(guard.shield().isCollisionEnabled(), "lit for the window");
        assertFalse(guard.blade().isCollisionEnabled(), "a volume under another object is left alone");
        notify.end(deliveryOn(guard.root(), event, NotifyPhase.END), held);
        assertFalse(guard.shield().isCollisionEnabled(), "and dark again after it");
        assertEquals(0, guard.shield().leaseCount(), "nothing is still borrowed");
    }

    /** The reason it borrows rather than switches: a guard blending into another guard. */
    @Test
    void twoWindowsOverOneShieldCannotSwitchEachOtherOff() {
        Guard guard = guard();
        CollisionWindowNotify first = new CollisionWindowNotify("Shield");
        CollisionWindowNotify second = new CollisionWindowNotify("Shield");
        NotifyEvent a = NotifyEvent.state(1, 0f, 0.5f, 0, first);
        NotifyEvent b = NotifyEvent.state(2, 0.3f, 0.5f, 0, second);

        List<CollisionLease> heldA = first.begin(deliveryOn(guard.root(), a, NotifyPhase.BEGIN));
        List<CollisionLease> heldB = second.begin(deliveryOn(guard.root(), b, NotifyPhase.BEGIN));
        first.end(deliveryOn(guard.root(), a, NotifyPhase.END), heldA);

        assertTrue(guard.shield().isCollisionEnabled(), "the first to end leaves it on for the second");
        second.end(deliveryOn(guard.root(), b, NotifyPhase.END), heldB);
        assertFalse(guard.shield().isCollisionEnabled());
    }

    @Test
    void onlyTheObjectTypesItNames() {
        Guard guard = guard();
        CollisionWindowNotify notify = new CollisionWindowNotify("");
        notify.setObjectTypes(CollisionChannels.ATTACK_ID);
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.5f, 0, notify);

        List<CollisionLease> held = notify.begin(deliveryOn(guard.root(), event, NotifyPhase.BEGIN));

        assertTrue(guard.blade().isCollisionEnabled(), "the whole prefab's attack volumes");
        assertFalse(guard.shield().isCollisionEnabled(), "and not the shield, which is a hurt volume");
        notify.end(deliveryOn(guard.root(), event, NotifyPhase.END), held);
        assertFalse(guard.blade().isCollisionEnabled());
    }

    @Test
    void anObjectNothingIsCalledLightsNothingAndEndIsHarmless() {
        Guard guard = guard();
        CollisionWindowNotify notify = new CollisionWindowNotify("Buckler");
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.5f, 0, notify);
        assertNull(
                notify.begin(deliveryOn(guard.root(), event, NotifyPhase.BEGIN)),
                "a name nothing answers to is not the whole prefab");
        assertFalse(guard.shield().isCollisionEnabled());
        notify.end(deliveryOn(guard.root(), event, NotifyPhase.END), null);
        // and a host that is not an object at all
        assertNull(notify.begin(deliveryOn(new Object(), event, NotifyPhase.BEGIN)));
    }
}
