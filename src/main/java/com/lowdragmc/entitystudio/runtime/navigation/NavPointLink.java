package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>One simple link of a {@code nav_link}</b> — Unreal's {@code FNavigationLink}, a {@code PointLinks} entry (doc 60
 * §3.2): its two ends where the component's object is, and what {@link NavLink} says of the rest. Mutable — the Inspector
 * edits it in place — and saved as its fields ({@link #CODEC}).
 */
public final class NavPointLink {

    public static final Codec<NavPointLink> CODEC = CompoundTag.CODEC.xmap(NavPointLink::read, NavPointLink::write);
    public static final StreamCodec<ByteBuf, NavPointLink> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(NavPointLink::read, NavPointLink::write);

    /** Where the left end is, blocks, in the object's space — Unreal's {@code Left}, a metre from the right. */
    @Configurable(name = "es.nav_link.left", tips = "es.nav_link.left.tips")
    @ConfigNumber(
            range = {-256f, 256f},
            wheel = 0.5f)
    public final Vector3f left = new Vector3f(-0.5f, 0f, 0f);

    @Configurable(name = "es.nav_link.right", tips = "es.nav_link.right.tips")
    @ConfigNumber(
            range = {-256f, 256f},
            wheel = 0.5f)
    public final Vector3f right = new Vector3f(0.5f, 0f, 0f);

    @Configurable(name = "es.nav_link.direction", tips = "es.nav_link.direction.tips")
    public NavLink.Direction direction = NavLink.Direction.BOTH_WAYS;

    @Configurable(name = "es.nav_link.snap_radius", tips = "es.nav_link.snap_radius.tips")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.1f)
    public float snapRadius = NavLink.SNAP_RADIUS;

    @Configurable(name = "es.nav_link.use_snap_height", tips = "es.nav_link.use_snap_height.tips")
    public boolean useSnapHeight;

    @Configurable(name = "es.nav_link.snap_height", tips = "es.nav_link.snap_height.tips")
    @ConfigNumber(
            range = {0f, 16f},
            wheel = 0.1f)
    public float snapHeight = NavLink.SNAP_HEIGHT;

    @Configurable(name = "es.nav_link.left_project_height", tips = "es.nav_link.left_project_height.tips")
    @ConfigNumber(
            range = {0f, 64f},
            wheel = 0.5f)
    public float leftProjectHeight;

    @Configurable(name = "es.nav_link.max_fall_down_length", tips = "es.nav_link.max_fall_down_length.tips")
    @ConfigNumber(
            range = {0f, 64f},
            wheel = 0.5f)
    public float maxFallDownLength = NavLink.MAX_FALL_DOWN;

    @Configurable(name = "es.nav_link.area_class", tips = "es.nav_link.area_class.tips")
    public NavAreaName areaClass = NavAreaName.of(NavAreas.DEFAULT);

    @Configurable(name = "es.nav_link.snap_to_cheapest_area", tips = "es.nav_link.snap_to_cheapest_area.tips")
    public boolean snapToCheapestArea = true;

    /** Something to know it by in the Inspector — Unreal's {@code Description}. */
    @Configurable(name = "es.nav_link.description", tips = "es.nav_link.description.tips")
    public String description = "";

    /**
     * The link it is, its ends through {@code toLevel} (the object's matrix measured from {@code origin}) — null when it
     * names an area nobody registered.
     */
    @Nullable
    public NavLink toLink(Matrix4f toLevel, double originX, double originY, double originZ) {
        NavArea area = areaOf(areaClass);
        if (area == null) {
            return null;
        }
        Vector3f l = toLevel.transformPosition(left, new Vector3f());
        Vector3f r = toLevel.transformPosition(right, new Vector3f());
        return NavLink.between(originX + l.x, originY + l.y, originZ + l.z, originX + r.x, originY + r.y, originZ + r.z)
                .direction(direction)
                .snapRadius(snapRadius)
                .snapHeight(snapHeight, useSnapHeight)
                .leftProjectHeight(leftProjectHeight)
                .maxFallDownLength(maxFallDownLength)
                .snapToCheapestArea(snapToCheapestArea)
                .area(area)
                .build();
    }

    /** The area {@code name} names — a kind of move too, as Unreal's link takes any area class; null for none. */
    @Nullable
    static NavArea areaOf(NavAreaName name) {
        return name.isBlank() ? null : NavAreas.byId(name.id());
    }

    public NavPointLink copy() {
        return read(write(this));
    }

    public static CompoundTag write(NavPointLink link) {
        return PersistedParser.serializeNBT(link, ESRegistries.lookup());
    }

    public static NavPointLink read(CompoundTag tag) {
        NavPointLink link = new NavPointLink();
        PersistedParser.deserializeNBT(tag, link, ESRegistries.lookup());
        return link;
    }
}
