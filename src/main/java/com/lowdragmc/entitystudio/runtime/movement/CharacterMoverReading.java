package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.debug.CharacterMoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Vec;
import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What the server reads off a character mover</b>, on top of {@link MoverReading} — which still
 * reads it, being registered for {@link MovementComponent}: a character mover's panel is the mover's
 * section and then this one, the way Unity shows a component whose editor extends another's.
 */
public final class CharacterMoverReading
        implements ComponentReading<CharacterMovementComponent, CharacterMoverDebugSnapshot> {

    public static final CharacterMoverReading INSTANCE = new CharacterMoverReading();

    private CharacterMoverReading() {
    }

    @Override
    public String id() {
        return "es:character_mover";
    }

    @Override
    public Class<CharacterMovementComponent> target() {
        return CharacterMovementComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, CharacterMoverDebugSnapshot> codec() {
        return CharacterMoverDebugSnapshot.STREAM_CODEC;
    }

    @Override
    public CharacterMoverDebugSnapshot read(CharacterMovementComponent mover) {
        List<String> states = new ArrayList<>();
        // Unreal's Is… queries, in the order its header declares them
        if (mover.isOnGround()) {
            states.add("on ground");
        }
        if (mover.isAirborne()) {
            states.add("airborne");
        }
        if (mover.isFalling()) {
            states.add("falling");
        }
        if (mover.isSwimming()) {
            states.add("swimming");
        }
        if (mover.isFlying()) {
            states.add("flying");
        }
        if (mover.isGliding()) {
            states.add("gliding");
        }
        if (mover.isClimbing()) {
            states.add("climbing");
        }
        if (mover.isCrouching()) {
            states.add("crouching");
        }
        if (mover.isSprinting()) {
            states.add("sprinting");
        }
        // ⚠️ "Left" is what the body could still do: a running multi-jump's own count; in the air with
        // none running, nothing — Unreal's move ends itself on the last jump it gives
        // (FLayeredMove_MultiJump: JumpsInAirRemaining <= 0 → done), so a spent body has no move to ask
        MultiJumpMove multiJump = mover.state().layered.findActive(MultiJumpMove.class);
        int left;
        if (multiJump != null && !multiJump.isFinished()) {
            // queued and not yet run: its count is set on its first slice
            left = multiJump.jumpsInAirRemaining < 0 ? multiJump.maximumInAirJumps : multiJump.jumpsInAirRemaining;
        } else {
            left = mover.maximumInAirJumps() > 0 && mover.isAirborne() ? 0 : -1;
        }
        Vec normal = mover.isGrounded() ? Vec.of(mover.groundNormal(new Vector3f())) : new Vec(0f, 0f, 0f);
        return new CharacterMoverDebugSnapshot(mover.handlesJump(), mover.canActorJump(),
                mover.maximumInAirJumps(), left, states, normal);
    }
}
