package com.lowdragmc.entitystudio.core.debug;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>What a character mover adds to a mover's reading</b> — the questions Unreal's
 * {@code UCharacterMoverComponent} answers on top of {@code UMoverComponent} ({@code IsOnGround},
 * {@code IsAirborne}, {@code IsFalling}, {@code CanActorJump}, {@code bHandleJump} …), as the authority
 * answers them. The mover's own reading ({@link MoverDebugSnapshot}) is the section above this one.
 *
 * @param handlesJump     {@code bHandleJump}: whether the jump key makes it jump
 * @param canJump         {@code CanActorJump} right now
 * @param airJumps        jumps in the air it is given ({@code 0} = none, {@code 1} = a double jump)
 * @param airJumpsLeft    of those, how many it could still take — {@code -1} while it stands, where
 *                        the count does not apply
 * @param states          the {@code Is…} queries that are true now, by name
 * @param groundNormal    the floor's normal while it stands on one, else zero
 */
public record CharacterMoverDebugSnapshot(
        boolean handlesJump,
        boolean canJump,
        int airJumps,
        int airJumpsLeft,
        List<String> states,
        MoverDebugSnapshot.Vec groundNormal) {

    public static final StreamCodec<ByteBuf, CharacterMoverDebugSnapshot> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            CharacterMoverDebugSnapshot::handlesJump,
            ByteBufCodecs.BOOL,
            CharacterMoverDebugSnapshot::canJump,
            ByteBufCodecs.VAR_INT,
            CharacterMoverDebugSnapshot::airJumps,
            ByteBufCodecs.INT,
            CharacterMoverDebugSnapshot::airJumpsLeft,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
            CharacterMoverDebugSnapshot::states,
            MoverDebugSnapshot.Vec.STREAM_CODEC,
            CharacterMoverDebugSnapshot::groundNormal,
            CharacterMoverDebugSnapshot::new);
}
