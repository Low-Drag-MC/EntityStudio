package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>What a project writes to put its own numbers beside the character ones</b> — the extension
 * {@code CharacterMovementSettings} exists to allow, written the way its javadoc says to.
 *
 * <p>Test-only, and shared by the core and the runtime tests because the claim spans both: the
 * collection has to find it by its base, and a real mover has to install, save and load it.
 */
public final class ExtendedSettings {

    private ExtendedSettings() {
    }

    /** One extra number, and the one rule a subclass has to follow in {@link #copyFrom}. */
    public static class Grappling extends CharacterMovementSettings {

        public static final MovementSettingsType<Grappling> TYPE =
                MovementSettingsTypes.register("test:grappling", Grappling.class, Grappling::new);

        @Configurable(name = "test.grapple_range")
        public float grappleRange = 12f;

        @Override
        public MovementSettingsType<?> type() {
            return TYPE;
        }

        @Override
        public void copyFrom(MovementSettings other) {
            super.copyFrom(other);
            if (other instanceof Grappling grappling) {
                grappleRange = grappling.grappleRange;
            }
        }
    }

    /**
     * A second, unrelated extension of the same bundle — what another mod would write. A mover
     * cannot carry both as its one character bundle.
     */
    public static class Rival extends CharacterMovementSettings {

        public static final MovementSettingsType<Rival> TYPE =
                MovementSettingsTypes.register("test:rival", Rival.class, Rival::new);

        @Override
        public MovementSettingsType<?> type() {
            return TYPE;
        }
    }

    /** A subclass of {@link Grappling} nobody registered — only ever made by a lying factory. */
    public static class Unregistered extends Grappling {
    }
}
