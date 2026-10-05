package com.lowdragmc.entitystudio.core.navigation;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The area, capability and filter registries</b> (doc 50 §5.10): numbering, what a filter makes of an area, and
 * what a body needs whatever the filter. The areas and capabilities this registers are under {@code entitystudio_test:}
 * and live for the rest of the run — a few, nothing like the limits, which {@link NavRegistryLimitsTest} fills in a
 * class loader of its own.
 */
class NavAreasTest {

    private static final NavCapability FLY = NavCapabilities.register("entitystudio_test:fly");
    /** Twice the time, for a body that flies. */
    private static final NavArea SKY = NavAreas.register(NavArea.builder("entitystudio_test:sky").cost(2f)
            .priority(85).requires(FLY));
    /** Flags 2, not the built-in 1. */
    private static final NavArea ODD = NavAreas.register(NavArea.builder("entitystudio_test:odd").flags(2));
    /** Flags 0: nobody, whatever a filter says — Unreal's {@code NavArea_Null}. */
    private static final NavArea SHUT = NavAreas.register(NavArea.builder("entitystudio_test:shut").flags(0));

    @Test
    void theBuiltInAreasAreNumberedFirstAndAlwaysTheSame() {
        NavArea[] builtIn = {NavAreas.DEFAULT, NavAreas.WATER, NavAreas.LAVA, NavAreas.DAMAGE_FIRE,
                NavAreas.DANGER_FIRE, NavAreas.DAMAGE_OTHER, NavAreas.DANGER_OTHER, NavAreas.POWDER_SNOW,
                NavAreas.STICKY_HONEY, NavAreas.COBWEB, NavAreas.CAUTIOUS, NavAreas.WATER_BORDER, NavAreas.RAIL,
                NavAreas.TRAPDOOR, NavAreas.JUMP, NavAreas.DROP, NavAreas.CLIMB, NavAreas.SWIM, NavAreas.DOOR,
                NavAreas.GATE, NavAreas.DOORWAY, NavAreas.UNDERWATER};
        for (int i = 0; i < builtIn.length; i++) {
            assertEquals(i, builtIn[i].index(), builtIn[i].id());
            assertSame(builtIn[i], NavAreas.byIndex(i));
            assertSame(builtIn[i], NavAreas.byId(builtIn[i].id()));
            assertEquals(i >= NavAreas.JUMP.index(), builtIn[i].isMove(), "ground first, then the moves: " + builtIn[i]);
        }
        assertTrue(SKY.index() >= builtIn.length, "an add-on's after them");
        assertSame(NavAreas.DEFAULT, NavAreas.byIndex(-1));
        assertSame(NavAreas.DEFAULT, NavAreas.byIndex(NavAreas.count()), "a number nobody has is ordinary ground");
        assertEquals(NavAreas.count(), NavAreas.all().size());
        assertEquals("entitystudio:water", NavAreas.WATER.id());
    }

    @Test
    void theMovesNeedWhatVanillaAsks() {
        assertEquals(NavCapabilities.bits(NavCapabilities.CLIMB), NavAreas.CLIMB.requires());
        assertEquals(NavCapabilities.bits(NavCapabilities.SWIM), NavAreas.SWIM.requires());
        assertEquals(NavCapabilities.bits(NavCapabilities.OPEN_DOORS, NavCapabilities.PASS_DOORS),
                NavAreas.DOOR.requires(), "vanilla's canOpenDoors needs canPassDoors");
        assertEquals(NavCapabilities.bits(NavCapabilities.OPEN_GATES), NavAreas.GATE.requires());
        assertEquals(NavCapabilities.bits(NavCapabilities.PASS_DOORS), NavAreas.DOORWAY.requires());
        assertEquals(NavCapabilities.bits(NavCapabilities.WALK_UNDERWATER), NavAreas.UNDERWATER.requires());
        assertEquals(0, NavAreas.JUMP.requires(), "a jump needs no capability: a body that cannot has no jump height");
        assertEquals(0, NavAreas.DROP.requires());
    }

    @Test
    void theDefaultGroundLosesToAnyOther() {
        for (NavArea area : NavAreas.all()) {
            if (area != NavAreas.DEFAULT) {
                assertTrue(area.priority() > NavAreas.DEFAULT.priority(), area.id());
            }
        }
        assertTrue(NavAreas.LAVA.priority() > NavAreas.WATER.priority());
    }

    @Test
    void registeringAnIdTwiceGivesBackTheFirst() {
        NavArea again = NavAreas.register(NavArea.builder("entitystudio_test:sky").cost(99f));
        assertSame(SKY, again);
        assertEquals(2f, again.defaultCost());
        assertSame(FLY, NavCapabilities.register("entitystudio_test:fly"));
    }

    @Test
    void anIdThatCannotNameATagIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> NavAreas.register(NavArea.builder("Not An Id")));
        assertThrows(IllegalArgumentException.class, () -> NavAreas.register(NavArea.builder("no_namespace")));
        assertNull(NavAreas.byId("Not An Id"));
    }

    @Test
    void aBuildersNumbersAreKeptInRange() {
        // a move, so that ground costing nothing does not become what every other test's estimate assumes
        NavArea odd = NavAreas.register(NavArea.builder("entitystudio_test:clamped").cost(-3f).entering(-5f)
                .color(0x7F123456).move());
        assertEquals(0f, odd.defaultCost());
        assertEquals(0f, odd.enteringCost());
        assertEquals(0x123456, odd.color());
        assertEquals(NavArea.WALKABLE, odd.flags(), "Unreal's default AreaFlags of 1");
        NavArea unknown = NavAreas.register(NavArea.builder("entitystudio_test:unknown_cost").cost(Float.NaN));
        assertEquals(Float.POSITIVE_INFINITY, unknown.defaultCost(), "a cost nobody can read keeps everyone off");
    }

    @Test
    void aFiltersCostIsItsOverrideOrTheAreasOwn() {
        NavQueryFilter defaults = NavQueryFilter.defaults();
        assertEquals(9f, defaults.cost(NavAreas.WATER));
        assertEquals(1f, defaults.cost(NavAreas.DEFAULT));
        assertTrue(defaults.cost(NavAreas.LAVA) < 0f, "an infinite cost not overridden: nobody");
        assertTrue(defaults.excludes(NavAreas.LAVA));

        NavQueryFilter fireproof = defaults.toBuilder().cost(NavAreas.LAVA, 3f).cost(NavAreas.WATER, 0.5f).build();
        assertEquals(3f, fireproof.cost(NavAreas.LAVA));
        assertEquals(0.5f, fireproof.cost(NavAreas.WATER), "under 1 is kept, where Unreal clamps an override to 1");
        assertEquals(9f, defaults.cost(NavAreas.WATER), "the filter it was made from is untouched");
        assertEquals(9f, fireproof.toBuilder().cost(NavAreas.WATER, Float.NaN).build().cost(NavAreas.WATER),
                "NaN takes the override away");
        assertEquals(0f, defaults.toBuilder().cost(NavAreas.WATER, -2f).build().cost(NavAreas.WATER));

        NavQueryFilter dry = defaults.toBuilder().exclude(NavAreas.WATER).build();
        assertTrue(dry.excludes(NavAreas.WATER));
        assertEquals(2f, dry.toBuilder().cost(NavAreas.WATER, 2f).build().cost(NavAreas.WATER),
                "a cost given after an exclusion lets it in again");

        assertEquals(0f, defaults.entering(NavAreas.SWIM));
        assertEquals(20f, defaults.toBuilder().entering(NavAreas.SWIM, 20f).build().entering(NavAreas.SWIM));
        assertEquals(0f, defaults.toBuilder().entering(NavAreas.SWIM, -4f).build().entering(NavAreas.SWIM));
        // Unreal's passFilter: an entering cost of DT_UNWALKABLE_POLY_COST keeps out, as a cost of it does
        NavQueryFilter sealed = defaults.toBuilder().entering(NavAreas.WATER, Float.POSITIVE_INFINITY).build();
        assertTrue(sealed.cost(NavAreas.WATER) < 0f, "an infinite entering cost: nobody");
        assertEquals(9f, sealed.toBuilder().entering(NavAreas.WATER, Float.NaN).build().cost(NavAreas.WATER),
                "NaN takes the override away");
        NavArea moat = NavAreas.register(NavArea.builder("entitystudio_test:moat").entering(Float.POSITIVE_INFINITY));
        assertTrue(defaults.cost(moat) < 0f, "an area's own infinite entering cost keeps everyone out");
        assertEquals(1f, defaults.toBuilder().entering(moat, 5f).build().cost(moat), "unless a filter says otherwise");
    }

    @Test
    void flagsPassAFilterAsUnrealsDo() {
        NavQueryFilter defaults = NavQueryFilter.defaults();
        assertEquals(1f, defaults.cost(ODD), "every flag is included by default");
        NavQueryFilter onlyOne = defaults.toBuilder().includeFlags(1).build();
        assertTrue(onlyOne.cost(ODD) < 0f, "flags 2, not included");
        assertEquals(1f, onlyOne.cost(NavAreas.DEFAULT));
        NavQueryFilter noTwo = defaults.toBuilder().excludeFlags(2).build();
        assertTrue(noTwo.cost(ODD) < 0f, "flags 2, excluded");
        assertEquals(9f, noTwo.cost(NavAreas.WATER));
        assertTrue(defaults.toBuilder().cost(SHUT, 1f).build().cost(SHUT) < 0f,
                "flags 0 is nobody's, whatever cost a filter gives it");
    }

    @Test
    void whatAnAreaNeedsIsHardWhateverTheFilter() {
        NavQueryFilter defaults = NavQueryFilter.defaults();
        NavQueryFilter free = defaults.toBuilder().cost(SKY, 1f).build();
        NavAgent walker = NavAgent.HUMANOID;
        assertTrue(free.costFor(walker, SKY.index()) < 0f, "a body that cannot fly never goes there");
        assertFalse(free.allows(walker, SKY));
        NavAgent flier = walker.withCapabilities(walker.capabilities() | NavCapabilities.bits(FLY));
        assertEquals(2f, defaults.costFor(flier, SKY.index()));
        assertEquals(1f, free.costFor(flier, SKY.index()));
        assertFalse(defaults.toBuilder().exclude(SKY).build().allows(flier, SKY), "and the filter may keep it out");

        assertFalse(defaults.allows(walker.withCapabilities(NavCapabilities.OPEN_DOORS), NavAreas.DOOR),
                "opening a door it cannot pass through is no way through it");
        assertTrue(defaults.allows(walker, NavAreas.DOOR));
        assertTrue(defaults.allows(walker.withCapabilities(0), NavAreas.DEFAULT), "ground needs nothing");
    }

    // ---- in a search ----

    /** A field with a strip of sky-floored ground across it at x = 5: the only way from x = 0 to x = 10. */
    private static NavTestWorld skyStrip() {
        return new NavTestWorld().ground().fill(5, 0, -8, 5, 0, 40, NavBlockInfo.withArea(NavTestWorld.STONE,
                SKY.index()));
    }

    private static NavPathfinder.Result across(NavTestWorld world, NavAgent agent, NavQueryFilter filter) {
        return new NavPathfinder().find(world, NavPathQuery.of(agent, 0.5, 1.0, 0.5, 10.5, 1.0, 0.5)
                .withFilter(filter));
    }

    private static long cellAt(NavTestWorld world, int x, int y, int z) {
        NavSection section = world.section(x >> 4, y >> 4, z >> 4);
        int found = section.find(x & 15, y & 15, z & 15);
        return found < 0 ? 0L : section.cell(found);
    }

    @Test
    void aBlocksOwnAreaIsWhereABodyStandsOnIt() {
        NavTestWorld world = skyStrip();
        assertEquals(SKY.index(), NavCell.area(cellAt(world, 5, 1, 3)), "on the strip");
        assertEquals(NavAreas.DEFAULT.index(), NavCell.area(cellAt(world, 4, 1, 3)), "beside it");
        // under water: the sky's priority is above the water's, the odd area's below it
        world.set(5, 1, 3, NavTestWorld.WATER);
        assertEquals(SKY.index(), NavCell.area(cellAt(world, 5, 1, 3)), "the higher priority of the two");
        world.set(6, 0, 3, NavBlockInfo.withArea(NavTestWorld.STONE, ODD.index())).set(6, 1, 3, NavTestWorld.WATER);
        assertEquals(NavAreas.WATER.index(), NavCell.area(cellAt(world, 6, 1, 3)), "water over the odd one");
        // away from the water, whose border would be above it too
        world.set(9, 0, 3, NavBlockInfo.withArea(NavTestWorld.STONE, ODD.index()));
        assertEquals(ODD.index(), NavCell.area(cellAt(world, 9, 1, 3)),
                "and the odd one over plain ground, its priority of 0 above the default's");
    }

    @Test
    void aBodyThatCannotDoWhatTheGroundNeedsNeverCrossesIt() {
        NavTestWorld world = skyStrip();
        NavQueryFilter defaults = NavQueryFilter.defaults();
        NavQueryFilter free = defaults.toBuilder().cost(SKY, 1f).build();
        assertEquals(NavPathfinder.Status.PARTIAL, across(world, NavAgent.HUMANOID, free).status(),
                "a body that cannot fly stays this side, even with a filter that makes it free");
        NavAgent flier = NavAgent.HUMANOID.withCapabilities(NavAgent.HUMANOID.capabilities()
                | NavCapabilities.bits(FLY));
        NavPathfinder.Result flown = across(world, flier, defaults);
        assertEquals(NavPathfinder.Status.SUCCESS, flown.status(), "one that flies crosses");
        NavPathfinder.Result cheap = across(world, flier, free);
        assertEquals(NavPathfinder.Status.SUCCESS, cheap.status());
        float block = 20f / flier.walkSpeed();
        assertEquals(block, flown.path().cost() - cheap.path().cost(), 1.0E-3f,
                "a block at twice the time, against one at the time");
        assertEquals(NavPathfinder.Status.PARTIAL,
                across(world, flier, defaults.toBuilder().exclude(SKY).build()).status(),
                "and a filter that excludes it keeps even a flier out");
    }

    @Test
    void theEstimateAssumesTheCheapestGround() {
        NavQueryFilter defaults = NavQueryFilter.defaults();
        assertEquals(1f, defaults.cheapestGround());
        assertEquals(0.25f, defaults.toBuilder().cost(NavAreas.RAIL, 0.25f).build().cheapestGround());
        assertEquals(1f, defaults.toBuilder().cost(NavAreas.JUMP, 0.1f).build().cheapestGround(),
                "a move is not ground: what it saves is the search's own to allow for");
        assertEquals(1f, defaults.toBuilder().cost(NavAreas.RAIL, 0.25f).exclude(NavAreas.RAIL).build()
                .cheapestGround(), "nor is ground nobody goes onto");
    }

    @Test
    void capabilitiesAreBitsInRegistrationOrder() {
        NavCapability[] builtIn = {NavCapabilities.OPEN_DOORS, NavCapabilities.OPEN_GATES, NavCapabilities.PASS_DOORS,
                NavCapabilities.SWIM, NavCapabilities.CLIMB, NavCapabilities.WALK_UNDERWATER};
        for (int i = 0; i < builtIn.length; i++) {
            assertEquals(i, builtIn[i].bit(), builtIn[i].id());
            assertSame(builtIn[i], NavCapabilities.byId(builtIn[i].id()));
        }
        assertTrue(FLY.bit() >= builtIn.length);
        assertEquals(1 | 1 << 4, NavCapabilities.bits(NavCapabilities.OPEN_DOORS, NavCapabilities.CLIMB));
        assertEquals("es.nav_capability.entitystudio.swim", NavCapabilities.SWIM.langKey());

        NavAgent humanoid = NavAgent.HUMANOID;
        assertTrue(humanoid.can(NavCapabilities.SWIM) && humanoid.can(NavCapabilities.OPEN_GATES)
                && !humanoid.can(NavCapabilities.WALK_UNDERWATER) && !humanoid.can(FLY));
        assertFalse(humanoid.without(NavCapabilities.SWIM).can(NavCapabilities.SWIM));
        assertTrue(humanoid.without(NavCapabilities.SWIM).can(NavCapabilities.CLIMB), "and nothing else taken");
        assertEquals(NavCapabilities.bits(FLY), humanoid.withCapabilities(FLY).capabilities());
        assertTrue(humanoid.canAll(NavAreas.DOOR.requires()));
        assertFalse(humanoid.canAll(SKY.requires()));
    }

    @Test
    void aCapabilitySetKeepsWhatNobodyRegistered() {
        NavCapabilitySet set = NavCapabilitySet.ofIds(List.of("entitystudio:swim", "othermod:wings"));
        assertEquals(NavCapabilities.bits(NavCapabilities.SWIM), set.bits(), "an unknown id gives nothing");
        assertTrue(set.hasId("othermod:wings") && set.has(NavCapabilities.SWIM));
        set.set(FLY, true).set(NavCapabilities.SWIM, false);
        assertEquals(NavCapabilities.bits(FLY), set.bits());
        assertEquals(List.of(FLY.id(), "othermod:wings"), set.ids(), "the registered by bit, then the rest by name");

        assertEquals(set, NavCapabilitySet.parse(set.write()));
        JsonElement json = NavCapabilitySet.CODEC.encodeStart(JsonOps.INSTANCE, set).getOrThrow();
        assertEquals(set, NavCapabilitySet.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());

        NavCapabilitySet copy = set.copy();
        copy.set(FLY, false);
        assertTrue(set.has(FLY), "a copy is its own");
        assertEquals(NavCapabilitySet.parse(" entitystudio:climb ,, entitystudio:swim"),
                NavCapabilitySet.of(NavCapabilities.SWIM, NavCapabilities.CLIMB), "order and blanks do not matter");
        NavCapabilitySet retick = NavCapabilitySet.of(NavCapabilities.PASS_DOORS, NavCapabilities.SWIM,
                NavCapabilities.CLIMB);
        retick.set(NavCapabilities.SWIM, false).set(NavCapabilities.SWIM, true);
        assertEquals(NavCapabilitySet.of(NavCapabilities.PASS_DOORS, NavCapabilities.SWIM, NavCapabilities.CLIMB)
                .ids(), retick.ids(), "unticked and ticked again, it is saved as it was: no override on an instance");
    }

    @Test
    void aCapabilityIdIsANamespacedOne() {
        assertThrows(IllegalArgumentException.class, () -> NavCapabilities.register("Wings"));
        assertThrows(IllegalArgumentException.class, () -> NavCapabilities.register("a:b,c"),
                "a comma would split it where the set travels as text");
        assertNull(NavCapabilities.byId("Wings"));
    }
}
