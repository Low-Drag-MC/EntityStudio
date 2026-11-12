package com.lowdragmc.entitystudio.runtime.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link TagWindowNotify}: registered as a window, its tag and count round-trip through the
 * codec, the bar shows the tag, and begin/end hold and release it on the body's ability system.
 */
class TagWindowNotifyTest {

    private static final GameplayTag UNCANCELABLE = GameplayTag.of("state.uncancelable");

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
        RuntimeNotifyTypes.bootstrap();
    }

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    private static NotifyContext deliveryOn(Object host, NotifyEvent event, NotifyPhase phase) {
        NotifyEnvironment env = new NotifyEnvironment();
        NotifyRef ref = new NotifyRef(event, "montage", "Heavy", 1f, event.time(), false, 3);
        return new NotifyContext(
                new NotifyFire(ref, phase, event.duration(), 0f, phase == NotifyPhase.END, 7), host, null, null, env);
    }

    @Test
    void registeredAsAWindowOnClipsAndMontages() {
        assertSame(TagWindowNotify.TYPE, NotifyTypes.byId(TagWindowNotify.ID));
        assertTrue(TagWindowNotify.TYPE.create() instanceof TagWindowNotify);
        assertTrue(TagWindowNotify.TYPE.canBePlaced(NotifySource.CLIP));
        assertTrue(TagWindowNotify.TYPE.canBePlaced(NotifySource.MONTAGE));
        assertTrue(NotifyEvent.state(1, 0f, 0.3f, 0, new TagWindowNotify(UNCANCELABLE))
                .isState());
    }

    @Test
    void theTagAndCountRoundTripThroughTheCodec() {
        TagWindowNotify notify = new TagWindowNotify(UNCANCELABLE);
        notify.setCount(3);
        NotifyEvent back =
                NotifyCodec.read(NotifyCodec.write(NotifyEvent.state(2, 0.1f, 0.4f, 1, notify)), NotifySource.MONTAGE);
        assertEquals(TagWindowNotify.TYPE, back.type());
        TagWindowNotify read = (TagWindowNotify) back.instance();
        assertSame(UNCANCELABLE, read.tag());
        assertEquals(3, read.count());
        assertEquals("state.uncancelable", back.label());
    }

    @Test
    void theBarIsTheTagAndTypingOnItSetsTheTag() {
        TagWindowNotify notify = new TagWindowNotify();
        assertEquals("", notify.label());
        assertTrue(notify.canRelabel());
        assertTrue(notify.relabel("Combo.Window"));
        assertSame(GameplayTag.of("combo.window"), notify.tag());
        assertFalse(notify.relabel("not a tag"), "refused, and the tag kept");
        assertSame(GameplayTag.of("combo.window"), notify.tag());
        assertFalse(notify.relabel("combo.window"), "the same tag is no change");
        notify.setCount(0);
        assertEquals(1, notify.count(), "at least once");
        notify.setTag(null);
        assertTrue(notify.tag().isNone());
    }

    @Test
    void beginHoldsTheTagAndEndLetsGoOnTheSameComponent() {
        ESObject body = new ESObject("body");
        AbilitySystemComponent system = body.addComponent(new AbilitySystemComponent());
        ESObject hand = new ESObject("hand");
        body.addChild(hand);
        TagWindowNotify notify = new TagWindowNotify(UNCANCELABLE);
        notify.setCount(2);
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.3f, 0, notify);

        AbilitySystemComponent held = notify.begin(deliveryOn(hand, event, NotifyPhase.BEGIN));
        assertSame(system, held, "found up the tree from the animated object");
        assertEquals(2, system.tagCount(UNCANCELABLE));
        assertTrue(system.localTags().hasTagExact(UNCANCELABLE), "local: this copy played the window");
        assertTrue(system.replicatedTags().isEmpty());

        notify.end(deliveryOn(hand, event, NotifyPhase.END), held);
        assertFalse(system.hasTag(UNCANCELABLE));
    }

    @Test
    void aBodyWithNoAbilitySystemHoldsNothingAndEndIsHarmless() {
        ESObject body = new ESObject("body");
        TagWindowNotify notify = new TagWindowNotify(UNCANCELABLE);
        NotifyEvent event = NotifyEvent.state(1, 0f, 0.3f, 0, notify);
        assertNull(notify.begin(deliveryOn(body, event, NotifyPhase.BEGIN)));
        notify.end(deliveryOn(body, event, NotifyPhase.END), null);
        // and a host that is not an object at all — an editor preview with no tree
        assertNull(notify.begin(deliveryOn(new Object(), event, NotifyPhase.BEGIN)));
    }

    @Test
    void anEmptyTagIsNotHeld() {
        ESObject body = new ESObject("body");
        AbilitySystemComponent system = body.addComponent(new AbilitySystemComponent());
        TagWindowNotify notify = new TagWindowNotify();
        assertNull(notify.begin(deliveryOn(body, NotifyEvent.state(1, 0f, 0.3f, 0, notify), NotifyPhase.BEGIN)));
        assertTrue(system.localTags().isEmpty());
    }
}
