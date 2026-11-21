package com.lowdragmc.entitystudio.runtime.sequence.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * Which component a property track writes to, in a body with several of a kind: on the root, on a child, two on one
 * object, a namesake further down an earlier branch.
 */
class ComponentPathTest {

    private final ESObject root = new ESObject("Body");
    private final ESObject arm = new ESObject("Arm");
    private final ESObject hand = new ESObject("Hand");
    private final ESObject head = new ESObject("Head");
    // a namesake of the root's child, under an earlier branch: what a search by name anywhere finds first
    private final ESObject deepHead = new ESObject("Head");

    private final Marker rootLamp = new Marker("lamp");
    private final Marker headLamp = new Marker("lamp");
    private final Marker headSecondLamp = new Marker("lamp");
    private final Marker deepLamp = new Marker("lamp");
    private final Marker handLamp = new Marker("lamp");

    ComponentPathTest() {
        root.addComponent(rootLamp);
        root.addChild(arm);
        arm.addChild(deepHead);
        deepHead.addComponent(deepLamp);
        arm.addChild(hand);
        hand.addComponent(handLamp);
        root.addChild(head);
        head.addComponent(new Marker("other"));
        head.addComponent(headLamp);
        head.addComponent(headSecondLamp);
    }

    @Test
    void theRootsOwnIsFoundWithNoObjectNamed() {
        assertSame(rootLamp, ComponentPath.of("lamp").in(root));
    }

    @Test
    void withNoObjectNamedTheFirstObjectThatHasOneIsTaken() {
        ESObject bare = new ESObject("Rig");
        ESObject lens = new ESObject("Lens");
        Marker camera = new Marker("camera");
        lens.addComponent(camera);
        bare.addChild(lens);
        assertSame(camera, ComponentPath.of("camera").in(bare), "the root has none: the first object down that has");
    }

    @Test
    void aChildOfTheRootIsTheChildNotANamesakeFurtherDownAnEarlierBranch() {
        assertSame(headLamp, new ComponentPath("Head", "lamp", 0).in(root));
    }

    @Test
    void theSecondOfAKindOnOneObjectIsItsOwn() {
        assertSame(headSecondLamp, new ComponentPath("Head", "lamp", 1).in(root), "counted among the kind only");
    }

    @Test
    void aPathWalksDownTheTree() {
        assertSame(handLamp, new ComponentPath("Arm/Hand", "lamp", 0).in(root));
        assertSame(deepLamp, new ComponentPath("Arm/Head", "lamp", 0).in(root));
    }

    @Test
    void aNameThatIsNoChildOfTheRootIsFoundAnywhere() {
        assertSame(handLamp, new ComponentPath("Hand", "lamp", 0).in(root), "as an attachment names a part");
    }

    @Test
    void nothingIsFoundWhereThereIsNone() {
        assertNull(new ComponentPath("Head", "lamp", 2).in(root), "only two on the head");
        assertNull(new ComponentPath("Tail", "lamp", 0).in(root), "no tail");
        assertNull(ComponentPath.of("camera").in(root), "no camera anywhere");
    }

    @Test
    void itIsSavedWithOnlyWhatIsNotTheDefault() {
        CompoundTag plain = new CompoundTag();
        ComponentPath.of("lamp").write(plain);
        assertEquals(1, plain.size(), "just the kind: " + plain);
        CompoundTag full = new CompoundTag();
        ComponentPath placed = new ComponentPath("Arm/Hand", "lamp", 2);
        placed.write(full);
        assertEquals(placed, ComponentPath.read(full));
        assertEquals(ComponentPath.of("lamp"), ComponentPath.read(plain));
    }

    static final class Marker extends ESComponent {
        private final String id;

        Marker(String id) {
            this.id = id;
        }

        @Override
        public String type() {
            return id;
        }
    }
}
