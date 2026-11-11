package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.simulation.ServerCopies;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/** The server's half of the Inspector on the server copy (doc 63 §11.15): what is sent, and edits set on the live object. */
@GameTestHolder(EntityStudio.MODID)
public final class ServerCopyGameTest {

    private ServerCopyGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsSentIsTheObjectAsSavedWithoutItsChildren(GameTestHelper helper) {
        ESObject root = new ESObject("Root");
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setEventSchedulingMinDelay(0.75f);
        root.addComponent(mover);
        root.addChild(new ESObject("Arm"));

        CompoundTag sent = ServerCopies.copyOf(root);
        assertEq(helper, "its own name", "Root", sent.getString("name"));
        assertEq(helper, "its one component", 1, sent.getList("components", Tag.TAG_COMPOUND).size());
        assertTrue(helper, "and none of its children", sent.getList("children", Tag.TAG_COMPOUND).isEmpty());
        ESObject read = ESObject.deserialize(sent);
        assertEq(helper, "read back as the editor reads it, the same object", root.uuid(), read.uuid());
        assertTrue(helper, "with the same component, by id, and its values",
                read.componentById(mover.id()) instanceof CharacterMovementComponent copy
                        && copy.eventSchedulingMinDelay() == 0.75f);
        helper.succeed();
    }

    /**
     * ⚠️ One property set through its setter — not the component read again from the edited copy's tag, which writes the
     * field before calling a setter that then returns as nothing changed, and runs load hooks on running state (a
     * script's variables put back, an animation's bones let go).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEditSetsOnePropertyThroughItsSetterAndRunsNoLoadHook(GameTestHelper helper) {
        ESComponents.register(EditProbe.TYPE, EditProbe::new);
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            root.addComponent(new EditProbe());
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        EditProbe live = tree.root().getComponent(EditProbe.class);
        int loadedBefore = live.loadHooksRan;
        EditProbe edited = (EditProbe) ESObject.deserialize(ServerCopies.copyOf(tree.root())).componentById(live.id());
        edited.setSpeed(2.5f);

        assertTrue(helper, "set", ServerCopies.apply(tree.root(), live.id(), List.of("speed"), edited.serialize()));
        assertEq(helper, "the live one has it", 2.5f, live.speed, 1e-6f);
        assertEq(helper, "through its setter, which did its work", 1, live.setterRan);
        assertEq(helper, "and no load hook ran on it", loadedBefore, live.loadHooksRan);
        helper.succeed();
    }

    /** ⚠️ Only a field the Inspector has a row for: one a client named freely could null a component's owner. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEditNamingAFieldWithNoRowIsRefused(GameTestHelper helper) {
        ESComponents.register(EditProbe.TYPE, EditProbe::new);
        ESObject root = new ESObject("Root");
        EditProbe live = new EditProbe();
        root.addComponent(live);
        CompoundTag data = new EditProbe().serialize();
        assertTrue(helper, "not the framework's", !ServerCopies.apply(root, live.id(), List.of("owner"), data)
                && live.owner() == root);
        assertTrue(helper, "nor one of its own with no row",
                !ServerCopies.apply(root, live.id(), List.of("setterRan"), data));
        assertTrue(helper, "nor one through a field that is not sub-configurable",
                !ServerCopies.apply(root, live.id(), List.of("speed", "value"), data));
        helper.succeed();
    }

    /** A plain field, the switch (which must stop the mover, not just flip a field), the object's own properties. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEditReachesTheLiveObjectItsSwitchesDeliveredToo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent mover = MoverPrefabs.give(pig);
        ESObject owner = mover.owner();
        ESObject copy = ESObject.deserialize(ServerCopies.copyOf(owner));
        CharacterMovementComponent edited = (CharacterMovementComponent) copy.componentById(mover.id());

        edited.setEventSchedulingMinDelay(1.25f);
        ServerCopies.apply(owner, mover.id(), List.of("eventSchedulingMinDelay"), edited.serialize());
        assertEq(helper, "the live mover has the value", 1.25f, mover.eventSchedulingMinDelay(), 1e-6f);
        assertTrue(helper, "and still drives the body", DrivenEntities.isDriven(pig));

        edited.setEnabled(false);
        ServerCopies.apply(owner, mover.id(), List.of(ServerCopies.SWITCH), edited.serialize());
        assertTrue(helper, "switched off, it hands the body back", !mover.isActive() && !DrivenEntities.isDriven(pig));
        edited.setEnabled(true);
        ServerCopies.apply(owner, mover.id(), List.of(ServerCopies.SWITCH), edited.serialize());
        assertTrue(helper, "switched on, it takes it again", mover.isActive() && DrivenEntities.isDriven(pig));

        copy.setVisible(false);
        ServerCopies.apply(owner, null, List.of(ServerCopies.VISIBLE), copy.ownProperties());
        assertTrue(helper, "the object's own properties as well", !owner.isVisible());
        copy.transform().localPosition(new Vector3f(0, 2, 0));
        ServerCopies.apply(owner, null, List.of("localPosition"), copy.ownProperties());
        assertEq(helper, "and its transform", 2f, owner.transform().localPosition().y(), 1e-6f);
        helper.succeed();
    }

    /** A property with a setter that returns when the value is the field's already, and a load hook. */
    public static final class EditProbe extends ESComponent {
        static final String TYPE = "edit_probe";

        @Configurable
        float speed = 1f;
        int setterRan;
        int loadHooksRan;

        @Override
        public String type() {
            return TYPE;
        }

        @ConfigSetter(field = "speed")
        public void setSpeed(float speed) {
            if (this.speed == speed) {
                return;
            }
            this.speed = speed;
            setterRan++;
        }

        @Override
        public void afterDeserialize() {
            super.afterDeserialize();
            loadHooksRan++;
        }
    }
}
