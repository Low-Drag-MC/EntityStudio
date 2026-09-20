package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * "Throw away every tree you have built and build them again."
 *
 * <p><b>The authoring loop's missing step.</b> A prefab is edited in the editor and saved, and
 * nothing in the world changes: {@code ESEntityRuntime.sync} rebuilds a tree only when the mount's
 * <i>reference</i> changes, which is exactly right for a running game and exactly wrong for an
 * author who just changed what that reference points at. Unmounting and mounting again is the
 * workaround this replaces, and it loses anything the tree was doing.
 *
 * <p>⚠️ <b>Sent to clients as well as run on the server, because both sides build their own tree</b>
 * (doc 17 §3'). A reload that happened only on the server would leave every client drawing the old
 * prefab, which is the half an author is looking at.
 *
 * <p>Carries nothing: "all of them" is the whole message. A per-prefab version would be a better
 * message and needs the editor to say which asset it wrote, which it does not.
 */
public record ESReloadPrefabsPayload() implements CustomPacketPayload {

    public static final ESReloadPrefabsPayload INSTANCE = new ESReloadPrefabsPayload();

    public static final Type<ESReloadPrefabsPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "reload_prefabs"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ESReloadPrefabsPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
