package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A prefab's Pre-mounts (doc 76 §9.20): what holds of them, and that they are kept with the prefab. */
@GameTestHolder(EntityStudio.MODID)
public final class PreMountsGameTest {

    private static final ResourceLocation SELF = ResourceLocation.fromNamespaceAndPath("estest", "pm_weapon");
    private static final ResourceLocation BODY = ResourceLocation.fromNamespaceAndPath("estest", "pm_body");
    private static final ResourceLocation HAT = ResourceLocation.fromNamespaceAndPath("estest", "pm_hat");
    private static final Set<ResourceLocation> THERE = Set.of(SELF, BODY, HAT);

    private PreMountsGameTest() {}

    private static PreMounts.Plan resolve(List<PreMount> mounts, String own) {
        return PreMounts.resolve(SELF, mounts, own, THERE::contains);
    }

    /** What holds goes on in its order, then the prefab itself under its own id; worn as each says. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatHoldsGoesOnInOrderThenThePrefab(GameTestHelper helper) {
        PreMounts.Plan plan = resolve(
                List.of(
                        new PreMount(ESMount.BODY, BODY.toString(), ESMountFlags.SKIN),
                        new PreMount("head", HAT.toString(), ESMountFlags.ADDITIVE)),
                "mainhand");
        assertEq(
                helper,
                "⭐ the body, then the hat",
                List.of(
                        new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN),
                        new ESMount("head", HAT, ESMountFlags.ADDITIVE)),
                plan.first());
        assertEq(helper, "⭐ the prefab on its own id", "mainhand", plan.ownId());
        assertEq(helper, "nothing left out", List.of(), plan.issues());
        assertEq(
                helper,
                "no own id: the simulation's",
                Simulations.MOUNT_ID,
                resolve(List.of(), "").ownId());
        helper.succeed();
    }

    /** Each that does not hold is left out with why, the rest still go on; an own id that is not one falls back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatDoesNotHoldIsLeftOutAndSaysWhy(GameTestHelper helper) {
        PreMounts.Plan plan = resolve(
                List.of(
                        new PreMount("a", "", ESMountFlags.SKIN),
                        new PreMount("b", "estest:pm_nobody", ESMountFlags.SKIN),
                        new PreMount("c", "not a location!", ESMountFlags.SKIN),
                        new PreMount("d", SELF.toString(), ESMountFlags.SKIN),
                        new PreMount("", BODY.toString(), ESMountFlags.SKIN),
                        new PreMount(" padded", BODY.toString(), ESMountFlags.SKIN),
                        new PreMount(ESMount.BODY, BODY.toString(), ESMountFlags.SKIN),
                        new PreMount(ESMount.BODY, HAT.toString(), ESMountFlags.ADDITIVE),
                        new PreMount("mainhand", HAT.toString(), ESMountFlags.ADDITIVE)),
                "mainhand");
        assertEq(
                helper,
                "⭐ only the first body goes on",
                List.of(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN)),
                plan.first());
        assertEq(
                helper,
                "⭐ each of the rest, in order, with why",
                List.of(
                        new PreMounts.Issue(0, PreMounts.Problem.NO_PREFAB, ""),
                        new PreMounts.Issue(1, PreMounts.Problem.MISSING_PREFAB, "estest:pm_nobody"),
                        new PreMounts.Issue(2, PreMounts.Problem.MISSING_PREFAB, "not a location!"),
                        new PreMounts.Issue(3, PreMounts.Problem.ITSELF, SELF.toString()),
                        new PreMounts.Issue(4, PreMounts.Problem.BAD_ID, ""),
                        new PreMounts.Issue(5, PreMounts.Problem.BAD_ID, " padded"),
                        new PreMounts.Issue(7, PreMounts.Problem.SAME_ID, ESMount.BODY),
                        new PreMounts.Issue(8, PreMounts.Problem.SAME_ID, "mainhand")),
                plan.issues());

        PreMounts.Plan badOwn = resolve(List.of(new PreMount("x", BODY.toString(), 0)), " ");
        assertEq(helper, "a blank own id is the simulation's, and said nothing of", List.of(), badOwn.issues());
        PreMounts.Plan padded = resolve(List.of(), "hand ");
        assertEq(helper, "⭐ an own id that is not one falls back", Simulations.MOUNT_ID, padded.ownId());
        assertEq(
                helper,
                "and says so",
                List.of(new PreMounts.Issue(PreMounts.OWN, PreMounts.Problem.BAD_ID, "hand ")),
                padded.issues());
        PreMounts.Plan taken = resolve(List.of(new PreMount(Simulations.MOUNT_ID, BODY.toString(), 0)), "");
        assertEq(
                helper,
                "one on the simulation's own id, the prefab's when it names none, is left out",
                PreMounts.Problem.SAME_ID,
                taken.issues().getFirst().problem());
        helper.succeed();
    }

    /** What was left out reaches the client with the simulation's start, to be told over the editor. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatWasLeftOutIsSentWithTheStart(GameTestHelper helper) {
        List<PreMounts.Issue> issues = List.of(
                new PreMounts.Issue(PreMounts.OWN, PreMounts.Problem.BAD_ID, "hand "),
                new PreMounts.Issue(2, PreMounts.Problem.MISSING_PREFAB, "estest:pm_nobody"));
        SimulationPayloads.State sent = new SimulationPayloads.State(
                true, SELF, SimulationMode.PLACE_PROP, SimulationStage.FLAT, Optional.empty(), "", "", issues);
        ByteBuf buffer = Unpooled.buffer();
        try {
            SimulationPayloads.State.STREAM_CODEC.encode(buffer, sent);
            assertEq(helper, "⭐ read back as sent", sent, SimulationPayloads.State.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        helper.succeed();
    }

    /** Kept on the root as typed — what does not hold too — through a copy and the prefab file; nothing when unset. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theyAreKeptWithThePrefab(GameTestHelper helper) {
        ESObject root = new ESObject("Weapon");
        List<PreMount> mounts = List.of(
                new PreMount(ESMount.BODY, BODY.toString(), ESMountFlags.SKIN),
                new PreMount("", "estest:pm_nobody", ESMountFlags.CONTROL | ESMountFlags.FIT_HOST));
        root.setPreMounts(mounts);
        root.setPreMountedAs("mainhand");

        CompoundTag own = root.ownProperties();
        CompoundTag saved = own.getCompound(PreMount.KEY);
        assertEq(
                helper,
                "⭐ flags saved by name, as a mount's are",
                ESMountFlags.toNames(ESMountFlags.SKIN).size(),
                saved.getList("mounts", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .getList("flags", Tag.TAG_STRING)
                        .size());
        assertEq(
                helper,
                "⭐ the own id under the same key: a variant overrides them as one",
                "mainhand",
                saved.getString("as"));
        ESObject copy = root.copy();
        assertEq(helper, "⭐ a copy keeps them, the one that does not hold too", mounts, copy.preMounts());
        assertEq(helper, "and the own id", "mainhand", copy.preMountedAs());
        ESObject read = PrefabFile.fromTag(PrefabFile.toTag(root));
        assertEq(helper, "⭐ the file keeps them", mounts, read.preMounts());
        assertEq(helper, "and the own id", "mainhand", read.preMountedAs());

        ESObject alone = new ESObject("Alone");
        alone.setPreMountedAs("offhand");
        assertEq(
                helper,
                "an own id alone is kept",
                "offhand",
                PrefabFile.fromTag(PrefabFile.toTag(alone)).preMountedAs());

        ESObject plain = new ESObject("Plain");
        CompoundTag none = plain.ownProperties();
        assertTrue(helper, "unset, nothing is written", !none.contains(PreMount.KEY));
        root.applyOwnProperties(none);
        assertEq(helper, "⭐ applied, an undo to none clears them", List.of(), root.preMounts());
        assertEq(helper, "and the own id", "", root.preMountedAs());
        helper.succeed();
    }
}
