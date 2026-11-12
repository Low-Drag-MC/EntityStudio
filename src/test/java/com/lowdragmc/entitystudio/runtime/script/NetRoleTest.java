package com.lowdragmc.entitystudio.runtime.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link NetRole#of}: the whole three-way rule, and which of the three has authority. */
class NetRoleTest {

    @Test
    void theServerIsTheAuthorityWhoeverSteers() {
        assertEquals(NetRole.AUTHORITY, NetRole.of(false, true));
        assertEquals(NetRole.AUTHORITY, NetRole.of(false, false));
    }

    @Test
    void aClientIsAutonomousOnlyForWhatItControls() {
        assertEquals(NetRole.AUTONOMOUS, NetRole.of(true, true));
        assertEquals(NetRole.SIMULATED, NetRole.of(true, false));
    }

    @Test
    void onlyTheAuthorityHasAuthority() {
        assertTrue(NetRole.AUTHORITY.hasAuthority());
        assertFalse(NetRole.AUTONOMOUS.hasAuthority());
        assertFalse(NetRole.SIMULATED.hasAuthority());
    }
}
