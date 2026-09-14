package com.lowdragmc.entitystudio.runtime.tags;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The table as a message: what the server sends on login, and what a client does with it. */
class GameplayTagNetworkTest {

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    @Test
    void thePayloadCarriesTheTableInOrderWithItsDigest() {
        GameplayTags.define("state.dead");
        GameplayTags.define("ability.attack");
        GameplayTags.buildNetTable();
        GameplayTagNetwork.TablePayload sent = GameplayTagNetwork.current();
        assertEquals(List.of("ability", "ability.attack", "state", "state.dead"), sent.names());
        assertEquals(GameplayTags.netDigest(), sent.digest());

        RegistryFriendlyByteBuf buf = buffer();
        GameplayTagNetwork.TablePayload.STREAM_CODEC.encode(buf, sent);
        GameplayTagNetwork.TablePayload received = GameplayTagNetwork.TablePayload.STREAM_CODEC.decode(buf);
        assertEquals(sent, received);
        assertEquals(GameplayTagNetwork.TablePayload.TYPE, received.type());
    }

    @Test
    void aClientTakesTheServersTableAsItsOwn() {
        GameplayTags.define("state.dead");
        GameplayTags.define("ability.attack");
        int serverDigest = GameplayTags.buildNetTable();
        GameplayTagNetwork.TablePayload sent = GameplayTagNetwork.current();

        // the client: nothing declared, a tag of its own
        GameplayTags.resetForTests();
        GameplayTag mine = GameplayTag.of("client.only");
        GameplayTagNetwork.apply(sent);

        assertEquals(serverDigest, GameplayTags.netDigest(), "the same names in the same order");
        assertEquals(1, GameplayTag.of("ability.attack").netIndex());
        assertEquals(3, GameplayTag.of("state.dead").netIndex());
        assertTrue(GameplayTag.of("state.dead").isRegistered(), "the client can now pick it");
        assertEquals(-1, mine.netIndex());
    }

    @Test
    void aMismatchedDigestIsAppliedAllTheSame() {
        // a table whose digest was computed by another build: the names are still the truth
        GameplayTagNetwork.apply(new GameplayTagNetwork.TablePayload(List.of("a", "b"), 12345));
        assertEquals(0, GameplayTag.of("a").netIndex());
        assertEquals(1, GameplayTag.of("b").netIndex());
        assertNotEquals(12345, GameplayTags.netDigest());
    }

    @Test
    void anAbsurdLengthIsRefusedBeforeItAllocates() {
        RegistryFriendlyByteBuf buf = buffer();
        buf.writeVarInt(GameplayTagNetwork.TablePayload.MAX_TAGS + 1);
        assertThrows(IllegalArgumentException.class,
                () -> GameplayTagNetwork.TablePayload.STREAM_CODEC.decode(buf));
    }
}
