package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.photon.client.fx.IEffectExecutor;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The chains that hold one body to the ground, for one effect. Round the legs of a body that stands upright, each way
 * made fast to the ground; over the back of one that is longer than high, from one side of it to the other. They lie
 * tight against it however it moves, and one that has been dragged too far from where it was made fast snaps and is shot
 * anew. Where there is no ground they only go round the body.
 */
final class BodyChains {

    private static final Vector3fc UP = new Vector3f(0f, 1f, 0f);

    /** Ticks a chain takes to be there from end to end, and what goes round after what holds it. */
    private static final float GROWN_IN = 5f;

    private static final float LATER = 3f;
    /** Ticks before anything is shot again, or taken not to come back. */
    private static final int PATIENCE = 10;
    /** Ticks before ground is looked for again where there was none, on a body that stays where it is. */
    private static final int LOOK_AGAIN = 40;
    /** The most straps over one body: a very long one has them further apart. */
    private static final int MOST_STRAPS = 8;
    /** Times as wide as along most of it a body is where it has wings. */
    private static final float WINGS = 2.2f;

    // what follows is in blocks, on a body things are drawn round at their own size

    private static final float OFF = 0.05f;
    /** Half as wide as what of a body a strap lies on. */
    private static final float HALF_WIDTH = 0.14f;

    private static final float APART = 1.05f;
    private static final float REACH_DOWN = 1.5f;
    private static final float FROM_HEIGHT = 0.5f;
    private static final float SAG = 0.05f;
    /** How far off the body any of it is. */
    private static final float BEYOND = 1.5f;
    /** How far a body may get before its chains snap at once: it was teleported, and they would be drawn all that way. */
    private static final float TORN = 3f;

    @Nullable
    private Level level;

    @Nullable
    private Entity entity;

    private BodySurface surface = BoxSurface.SOMEBODY;
    private Vec3 origin = Vec3.ZERO;
    private float size = 1f;
    private final Vector3f facing = new Vector3f();
    private final Vector3f right = new Vector3f();

    private final Extent extent = new Extent();
    private final Cut cut = new Cut();

    private final List<Hold> holds = new ArrayList<>();
    private boolean lying;
    private float builtLength;
    private int builtAt;

    private final List<TileParticle> loose = new ArrayList<>();

    private int moment = BodySurfaces.NEVER;
    /** The effect's own, at the rate it plays: none or any number of them may go by in one moment. */
    private int ticks;

    @Nullable
    private ParticleEmitter clock;

    private int clockAt;

    private int laidAt;
    private final Drawer links = new Drawer();
    private final Drawer stakes = new Drawer();
    /** Nothing was drawn in the last tick, so there is no way anything went since. */
    private boolean anew = true;

    private boolean hidden;
    private int unseenAt = BodySurfaces.NEVER;
    private boolean ended;

    @Nullable
    private List<TileParticle> adopting;

    private Vector3f base = new Vector3f();
    private Matrix4f into = new Matrix4f();
    private final Quaternionf turnInto = new Quaternionf();

    private final Vector3f point = new Vector3f();
    private final Vector3f angles = new Vector3f();
    private final Vector3f way = new Vector3f();
    private final Quaternionf turn = new Quaternionf();
    private final Vector2f met = new Vector2f();

    private BodyChains() {}

    static BodyChains of(PhotonFxExecutor executor) {
        return executor.keep(BodyChains.class, BodyChains::new);
    }

    /** Those on somebody the size of a player, for where an effect is looked at on nobody. */
    static BodyChains onSomebody() {
        BodyChains chains = new BodyChains();
        chains.lay(null);
        chains.ticks = 1000;
        return chains;
    }

    private static final class Extent implements Edges {
        private final Vector3f forth = new Vector3f();
        float back;
        float front;
        float low;
        float high;
        boolean any;

        void of(BodySurface surface, Vector3f facing) {
            forth.set(facing);
            back = low = Float.POSITIVE_INFINITY;
            front = high = Float.NEGATIVE_INFINITY;
            surface.edges(this);
            any = high > low;
        }

        @Override
        public void edge(float ax, float ay, float az, float bx, float by, float bz) {
            float a = forth.x * ax + forth.y * ay + forth.z * az;
            float b = forth.x * bx + forth.y * by + forth.z * bz;
            if (!Float.isFinite(a + b + ay + by)) {
                return;
            }
            back = Math.min(back, Math.min(a, b));
            front = Math.max(front, Math.max(a, b));
            low = Math.min(low, Math.min(ay, by));
            high = Math.max(high, Math.max(ay, by));
        }

        float length() {
            return front - back;
        }

        float height() {
            return high - low;
        }
    }

    // ---- where they lie

    /** One thing the body is held by: its chains, and the stakes they are made fast with. */
    private abstract class Hold {
        final List<Rope> ropes = new ArrayList<>();
        final Stake[] stakes;
        /** From each stake to what is held, as it was made fast. */
        private final Vec3[] shotFrom;

        /** How far the body may go from there to any side, in blocks on one of a player's size. */
        private final float slack;

        private int triedAt = ticks;
        private Vec3 triedFrom = origin;

        Hold(int stakes, float slack) {
            this.stakes = new Stake[stakes];
            this.shotFrom = new Vec3[stakes];
            this.slack = slack;
        }

        void shoot(Stake[] found) {}

        /** Where in the level what of the body it holds is. */
        Vec3 held() {
            return origin;
        }

        /** Whether the {@code i}th stake is one it has use for on the body as it is. */
        boolean needs(int i) {
            return true;
        }

        /** Whether the body has gone too far from where it was as this was made fast. */
        boolean isOff() {
            return hasMoved(slack * size, reach());
        }

        private boolean hasMoved(float aside, float up) {
            for (int i = 0; i < stakes.length; i++) {
                if (stakes[i] == null) {
                    continue;
                }
                Vec3 moved = held().subtract(stakes[i].at()).subtract(shotFrom[i]);
                if (moved.horizontalDistance() > aside || Math.abs(moved.y) > up) {
                    return true;
                }
            }
            return false;
        }

        abstract void lay();

        final void begin() {
            shoot(stakes);
            shotAnew();
        }

        void shotAnew() {
            ropes.forEach(rope -> rope.shotAt = ticks);
            for (int i = 0; i < stakes.length; i++) {
                shotFrom[i] = stakes[i] == null ? null : held().subtract(stakes[i].at());
            }
        }

        final void tend() {
            if (stakes.length == 0 || ticks - triedAt < PATIENCE && !hasMoved(TORN * size, TORN * size)) {
                return;
            }
            boolean off = isOff();
            boolean missing = false;
            for (int i = 0; i < stakes.length; i++) {
                missing |= stakes[i] == null && needs(i);
                off |= stakes[i] != null && !stakes[i].holds(level);
            }
            boolean worthALook =
                    ticks - triedAt >= LOOK_AGAIN || triedFrom.distanceToSqr(origin) > Mth.square(0.3 * size);
            if (!off && !(missing && worthALook)) {
                return;
            }
            triedAt = ticks;
            triedFrom = origin;
            Stake[] found = new Stake[stakes.length];
            shoot(found);
            for (int i = 0; i < stakes.length && !off; i++) {
                off = stakes[i] == null && found[i] != null;
            }
            if (off) {
                letGo();
                System.arraycopy(found, 0, stakes, 0, stakes.length);
                shotAnew();
            }
        }

        final void letGo() {
            for (Rope rope : ropes) {
                rope.links.forEach(BodyChains.this::launch);
                rope.links.clear();
            }
            for (Stake stake : stakes) {
                if (stake != null && stake.particle != null) {
                    launch(stake.particle);
                    stake.particle = null;
                }
            }
        }
    }

    /** One that goes round the body, {@code share} of its height up, a little askew. */
    private final class Ring extends Hold {
        private final float share;
        private final float askew;
        private final float turned;
        final TightLine line = new TightLine();
        private final Rope rope = new Rope(true);

        Ring(float share, float askew, float turned) {
            super(0, 0f);
            this.share = share;
            this.askew = askew;
            this.turned = turned;
            ropes.add(rope);
        }

        @Override
        void lay() {
            float up = extent.low + share * extent.height();
            float thick = 0.05f * extent.height() + 0.1f * size;
            surface.edges(cut.begin(UP, up - thick, up + thick, right, facing));
            line.take(cut).round((OFF + 0.01f) * size, 0f, 1f);
            rope.begin(true, UP);
            for (int i = 0; i < line.size(); i++) {
                to(rope, line.x(i), line.y(i));
            }
            rope.startAt(line.startShare());
        }

        private void to(Rope rope, float x, float y) {
            rope.to(right.x * x + facing.x * y, height(x, y), right.z * x + facing.z * y);
        }

        /** How high it is where it is this far to the body's right and before it. */
        float height(float x, float y) {
            float around = (float) Mth.atan2(y - line.middle().y, x - line.middle().x);
            return extent.low + share * extent.height() + Mth.sin(around + turned) * askew * size;
        }
    }

    /** One from the ground to a {@link Ring}. */
    private final class Leash extends Hold {
        private static final float LONG = 0.58f;

        private final Ring ring;
        /** The way it was shot in, in the level. */
        private final Vector3f shot = new Vector3f();

        private final Rope rope = new Rope(false);

        /** @param turned how far round to the right of where the body faces it goes, in radians */
        Leash(Ring ring, float turned) {
            super(1, 0.6f);
            this.ring = ring;
            shot.set(facing).mul(Mth.cos(turned)).fma(Mth.sin(turned), right);
            ropes.add(rope);
        }

        /** The place {@code toward} which the ring is met, and how far it is from the middle of the ring. */
        private float met(Vector3f toward) {
            ring.line.met(toward.dot(right), toward.dot(facing), met);
            float far = met.distance(ring.line.middle());
            point.set(right).mul(met.x).fma(met.y, facing);
            point.y = ring.height(met.x, met.y);
            return far;
        }

        @Override
        Vec3 held() {
            Vector2f middle = ring.line.middle();
            return origin.add(
                    right.x * middle.x + facing.x * middle.y, extent.low, right.z * middle.x + facing.z * middle.y);
        }

        @Override
        void shoot(Stake[] found) {
            if (ring.line.isEmpty()) {
                return;
            }
            float far = met(shot) + LONG * size;
            found[0] = stake(held(), new Vec3(shot.x * far, 0, shot.z * far), extent.height());
        }

        private final Vector3f shotNow = new Vector3f();

        @Override
        void lay() {
            rope.clear();
            if (stakes[0] == null || ring.line.isEmpty()) {
                return;
            }
            Vec3 toStake = stakes[0].at().subtract(held());
            shotNow.set((float) toStake.x, 0f, (float) toStake.z);
            if (shotNow.lengthSquared() > 1e-8f) {
                shotNow.normalize();
            } else {
                shotNow.set(shot);
            }
            met(shotNow);
            rope.hang(fromOrigin(stakes[0], way), point, SAG * size);
        }
    }

    /**
     * One over the body's back, from one side of it to the other. Where the body has something spread out to its sides
     * there, wings, that is held down on its own.
     */
    private final class Strap extends Hold {
        private static final int LEFT = 0;
        private static final int RIGHT = 1;
        private static final int LEFT_TIP = 2;
        private static final int RIGHT_TIP = 3;

        /** How far along where the body faces it is. */
        private final float along;

        private final float beside;
        private final float slant;
        /** How far the body may turn under it, in degrees. */
        private final float mostTurned;

        private float shotTurned;

        private boolean winged;
        private float middle;
        /** Half as wide as what it goes over. */
        private float core;

        private final TightLine line = new TightLine();
        private final Rope over = new Rope(true);
        private final Rope[] sides = {new Rope(false), new Rope(false)};
        private final Vector3f across = new Vector3f();
        private final Vector3f axis = new Vector3f();

        Strap(int number, float along) {
            super(4, 0.35f);
            this.along = along;
            this.beside = 0.3f + 0.12f * (number % 2);
            this.slant = ((number * 0.37f) % 1f - 0.5f) * 0.25f;
            this.mostTurned = 25f + number * 5f;
            ropes.add(over);
            ropes.add(sides[LEFT]);
            ropes.add(sides[RIGHT]);
        }

        /** Finds how wide the body is there: all of it, wings and whatever else it has spread out. */
        void measure() {
            surface.edges(cutAcross());
            Vector2f left = cut.furthest(false);
            Vector2f right = cut.furthest(true);
            middle = cut.size() == 0 ? 0f : (left.x + right.x) / 2f;
            core = cut.size() == 0 ? 0f : (right.x - left.x) / 2f;
        }

        /** Takes the body it goes over to be no more than {@code core} to either side of {@code middle}. */
        void leaveOut(float middle, float core) {
            this.middle = middle;
            this.core = core;
            winged = true;
        }

        private Cut cutAcross() {
            return cut.begin(facing, along - HALF_WIDTH * size, along + HALF_WIDTH * size, right, UP);
        }

        /** Leaves out of {@link #cut} the wings, where the body's middle is {@code middle} across. */
        private void withoutWings(float middle) {
            if (winged) {
                float half = core + 0.1f * size;
                cut.within(middle - half, middle + half);
            }
        }

        @Override
        boolean needs(int i) {
            return winged || i <= RIGHT;
        }

        @Override
        void shoot(Stake[] found) {
            cutAcross();
            withoutWings(middle);
            surface.edges(cut);
            if (cut.size() == 0) {
                return;
            }
            float top = extent.low;
            for (int i = 0; i < cut.size(); i++) {
                top = Math.max(top, cut.along(i));
            }
            float out = core + beside * size + 0.12f * (top - extent.low);
            found[LEFT] = stake(middle - out, -slant * out, top);
            found[RIGHT] = stake(middle + out, slant * out, top);
            if (winged) {
                found[LEFT_TIP] = stake(cut.furthest(false).x - 0.35f * size, 0f, top);
                found[RIGHT_TIP] = stake(cut.furthest(true).x + 0.35f * size, 0f, top);
            }
        }

        @Nullable
        private Stake stake(float toRight, float forth, float top) {
            float aside = toRight - middle;
            return BodyChains.this.stake(
                    held(),
                    new Vec3(right.x * aside + facing.x * forth, 0, right.z * aside + facing.z * forth),
                    top - extent.low);
        }

        @Override
        Vec3 held() {
            return origin.add(right.x * middle + facing.x * along, extent.low, right.z * middle + facing.z * along);
        }

        @Override
        void shotAnew() {
            super.shotAnew();
            shotTurned = turned();
        }

        @Override
        boolean isOff() {
            return super.isOff() || Math.abs(Mth.wrapDegrees(turned() - shotTurned)) > mostTurned;
        }

        /** How far it is turned from straight across the body, in degrees. */
        private float turned() {
            if (stakes[LEFT] == null || stakes[RIGHT] == null) {
                return 0f;
            }
            Vec3 between = stakes[RIGHT].at().subtract(stakes[LEFT].at());
            double forth = between.x * facing.x + between.z * facing.z;
            return (float) (Mth.atan2(forth, between.x * right.x + between.z * right.z) * Mth.RAD_TO_DEG);
        }

        @Override
        void lay() {
            over.clear();
            sides[LEFT].clear();
            sides[RIGHT].clear();
            if (stakes[LEFT] != null && stakes[RIGHT] != null) {
                layOver(fromOrigin(stakes[LEFT], point), fromOrigin(stakes[RIGHT], way));
            } else {
                layRound();
            }
        }

        private void layOver(Vector3f a, Vector3f b) {
            across.set(b.x - a.x, 0f, b.z - a.z);
            // both may be at the foot of what the body is wedged in
            if (across.lengthSquared() > 1e-6f) {
                across.normalize();
            } else {
                across.set(right);
            }
            axis.set(across.z, 0f, -across.x);
            float at = axis.dot(a);
            float from = across.dot(a);
            float to = across.dot(b);
            cut.begin(axis, at - HALF_WIDTH * size, at + HALF_WIDTH * size, across, UP);
            withoutWings(middle * right.dot(across) + along * facing.dot(across));
            surface.edges(cut);
            if (cut.size() > 0) {
                line.take(cut).over(OFF * size, from, a.y, to, b.y);
                over.lay(line, false, across, UP, axis, at);
            }
            // uses what a and b are in, so not before
            if (winged) {
                layTip(LEFT, stakes[LEFT_TIP], at);
                layTip(RIGHT, stakes[RIGHT_TIP], at);
            }
        }

        private void layTip(int side, @Nullable Stake stake, float at) {
            Vector2f tip = cut.furthest(side == RIGHT);
            if (stake != null && Float.isFinite(tip.x)) {
                point.set(axis).mul(at).fma(tip.x, across);
                point.y = tip.y;
                sides[side].hang(fromOrigin(stake, way), point, SAG * size);
            }
        }

        private void layRound() {
            cutAcross();
            withoutWings(middle);
            surface.edges(cut);
            across.set(right);
            axis.set(facing);
            for (int i = LEFT; i <= RIGHT; i++) {
                layTip(i, stakes[i] != null ? stakes[i] : stakes[i + LEFT_TIP], along);
            }
            if (cut.size() > 0) {
                line.take(cut).round(OFF * size, 0f, 1f);
                over.lay(line, true, across, UP, axis, along);
                over.startAt(line.startShare());
            }
        }
    }

    private float reach() {
        return Math.max(REACH_DOWN, 1.2f * size);
    }

    /** How high over the ground a body {@code high} there is looked from for ground to its sides. */
    private float fromHeight(float high) {
        return Math.min(FROM_HEIGHT * size, 0.4f * Math.max(high, 0.1f));
    }

    /** One {@code aside} of {@code foot}, which is under what of the body goes {@code high} up from there. */
    @Nullable
    private Stake stake(Vec3 foot, Vec3 aside, float high) {
        if (level == null) {
            return Stake.onFloor(new Vec3(foot.x + aside.x, origin.y, foot.z + aside.z));
        }
        return Stake.shoot(level, entity, foot, aside, high, fromHeight(high), reach());
    }

    private Vector3f fromOrigin(Stake stake, Vector3f dest) {
        Vec3 at = stake.at();
        return dest.set((float) (at.x - origin.x), (float) (at.y - origin.y), (float) (at.z - origin.z));
    }

    private void lay(@Nullable IEffectExecutor executor) {
        surface = executor == null ? BoxSurface.SOMEBODY : BodySurfaces.of(executor);
        origin = surface.origin();
        entity = executor == null ? null : executor.owner();
        // an editor's preview has a floor, and nothing under it to be asked about
        level = surface != BoxSurface.SOMEBODY && executor != null && BodySurfaces.isInLevel(executor)
                ? executor.getLevel()
                : null;
        size = BodySurfaces.sizeOf(surface);
        BodySurfaces.facing(executor, 1f, facing);
        facing.cross(UP, right);
        extent.of(surface, facing);
        if (!extent.any) {
            // a body given another mesh may have no pose for a tick
            if (ticks - laidAt > PATIENCE) {
                holds.forEach(hold -> hold.ropes.forEach(Rope::clear));
            }
            return;
        }
        laidAt = ticks;
        if (!isAsBuilt()) {
            build();
        }
        for (Hold hold : holds) {
            hold.tend();
            hold.lay();
        }
    }

    /** Whether the body still has the shape it was chained by: it has not lain down, nor grown much longer. */
    private boolean isAsBuilt() {
        if (holds.isEmpty()) {
            return false;
        }
        if (ticks - builtAt < 2 * PATIENCE) {
            return true;
        }
        float slender = extent.height() / Math.max(1e-3f, extent.length());
        return lying ? slender < 1.2f && Math.abs(extent.length() - builtLength) < 0.35f * builtLength : slender > 0.8f;
    }

    private void build() {
        holds.forEach(Hold::letGo);
        holds.clear();
        lying = extent.height() <= extent.length();
        builtLength = extent.length();
        builtAt = ticks;
        if (lying) {
            int straps = Mth.clamp(Math.round(builtLength / (APART * size)), 2, MOST_STRAPS);
            Strap[] made = new Strap[straps];
            for (int i = 0; i < straps; i++) {
                made[i] = new Strap(i, extent.back + builtLength * (i + 0.6f) / (straps + 0.2f));
                made[i].measure();
            }
            findWings(made);
            for (Strap strap : made) {
                add(strap);
            }
            return;
        }
        Ring[] rings = {new Ring(0.17f, 0.14f, 0.4f), new Ring(0.28f, -0.125f, 2.4f)};
        for (Ring ring : rings) {
            add(ring);
            ring.rope.shotAt = ticks + LATER;
            ring.lay();
        }
        for (int i = 0; i < 4; i++) {
            add(new Leash(rings[i & 1], 0.55f + i * Mth.HALF_PI));
        }
    }

    /** Where the body is very much wider than along most of it, it has wings, however they are held just now. */
    private static void findWings(Strap[] straps) {
        float[] cores = new float[straps.length];
        for (int i = 0; i < straps.length; i++) {
            cores[i] = straps[i].core;
        }
        Arrays.sort(cores);
        float widest = WINGS * cores[(cores.length - 1) / 2];
        float core = 0f;
        float middle = 0f;
        int without = 0;
        for (Strap strap : straps) {
            if (strap.core <= widest) {
                core = Math.max(core, strap.core);
                middle += strap.middle;
                without++;
            }
        }
        for (Strap strap : straps) {
            if (strap.core > widest) {
                strap.leaveOut(middle / without, core);
            }
        }
    }

    private void add(Hold hold) {
        holds.add(hold);
        hold.begin();
    }

    // ---- what is seen of them

    /** Called each tick for each emitter that has to do with them, before it gives off anything. */
    void tick(ParticleEmitter emitter, IEffectExecutor executor, BodyChainsShape.Part part) {
        boolean live = BodySurfaces.isLive(executor);
        if (live) {
            SurfaceAmount.count(emitter);
        }
        passTime(emitter);
        Drawer drawer =
                switch (part) {
                    case LINKS -> links;
                    case STAKES -> stakes;
                    case ALONG -> null;
                };
        if (drawer != null && drawer.is(emitter) && drawer.startsOver()) {
            removeLinks();
            removeStakes();
            holds.clear();
            loose.clear();
        }
        boolean over = links.hasEnded() || stakes.hasEnded();
        if (over && !ended) {
            holds.forEach(Hold::letGo);
            holds.clear();
        }
        ended = over;
        if (moment == BodySurfaces.moment()) {
            return;
        }
        moment = BodySurfaces.moment();
        if (ended) {
            return;
        }
        anew |= hidden;
        hidden = live && isHidden(executor);
        if (hidden) {
            removeLinks();
            removeStakes();
        } else {
            lay(executor);
        }
    }

    private void passTime(ParticleEmitter emitter) {
        boolean stands = clock == null
                || clock.getAge() == 0 && emitter.getAge() > 0
                || clock.hasEnded() && (!emitter.hasEnded() || clock.getParticleAmount() == 0);
        if (stands) {
            clock = emitter;
            clockAt = emitter.getAge();
        }
        if (clock == emitter) {
            ticks += Math.max(0, emitter.getAge() - clockAt);
            clockAt = emitter.getAge();
            spin();
        }
    }

    private boolean isHidden(IEffectExecutor executor) {
        // or too far away for a link to be made out
        if (BodySurfaces.isOutOfSight(executor, BEYOND * size)
                || SurfaceAmount.near(entity, surface.knownArea()) < 0.5f) {
            unseenAt = BodySurfaces.now();
            return true;
        }
        // until a body come back into view is drawn, no more than its box is known, which they would be built anew for
        return hidden && BodySurfaces.now() - unseenAt < DrawnSurface.DRAWN_TICKS && !BodySurfaces.isReady(executor);
    }

    private void removeLinks() {
        for (Hold hold : holds) {
            for (Rope rope : hold.ropes) {
                rope.links.forEach(link -> link.setRemoved(true));
                rope.links.clear();
            }
        }
    }

    private void removeStakes() {
        for (Hold hold : holds) {
            for (Stake stake : hold.stakes) {
                if (stake != null && stake.particle != null) {
                    stake.particle.setRemoved(true);
                    stake.particle = null;
                }
            }
        }
    }

    /** The emitter that draws one part of them: the first to. */
    private static final class Drawer {
        @Nullable
        private ParticleEmitter emitter;
        /** How many times its own size it drew what it has given off so far, which stays that large. */
        private float scale;

        private int age;

        boolean is(ParticleEmitter emitter) {
            if (this.emitter == null) {
                this.emitter = emitter;
            }
            return this.emitter == emitter;
        }

        boolean hasEnded() {
            return emitter != null && emitter.hasEnded();
        }

        /** Whether it has been started again since it was last asked, by a timeline: what it had given off is gone. */
        boolean startsOver() {
            int was = age;
            age = emitter.getAge();
            return age < was;
        }

        boolean hasBegun() {
            return emitter.getAge() > 0;
        }

        /** Whether what it gives off from now on is seen to be larger or smaller than what it has so far. */
        boolean isResized() {
            float was = scale;
            float now = Math.max(1e-3f, emitter.getEffectiveEmitterScale().x);
            if (Math.abs(now - was) <= 0.05f * was) {
                return false;
            }
            scale = now;
            return true;
        }
    }

    /**
     * @param spacing blocks from one link to the next, where they are drawn at their own size
     * @param twist   how far each is turned about the chain against the next, in radians
     */
    void drawLinks(ParticleEmitter emitter, float spacing, float twist) {
        if (hidden || ended || !links.is(emitter) || !links.hasBegun()) {
            return;
        }
        if (links.isResized()) {
            removeLinks();
        }
        enter(emitter);
        for (int h = 0; h < holds.size(); h++) {
            for (Rope rope : holds.get(h).ropes) {
                rope.links.removeIf(link -> !link.isAlive());
                float grown = Mth.clamp((ticks - rope.shotAt) / GROWN_IN, 0f, 1f);
                int count = rope.isEmpty() ? 0 : rope.count(spacing * links.scale);
                int shown = Math.round(grown * count);
                while (rope.links.size() > shown) {
                    rope.links.removeLast().setRemoved(true);
                }
                int before = rope.links.size();
                adopt(emitter, rope.links, shown - before);
                float tug = tug(rope, h);
                for (int i = 0; i < rope.links.size(); i++) {
                    rope.link(i, count, twist, point, turn);
                    put(rope.links.get(i), point.fma(tug, right), turn, anew || i >= before);
                }
            }
        }
        anew = false;
    }

    void drawStakes(ParticleEmitter emitter) {
        if (hidden || ended || !stakes.is(emitter) || !stakes.hasBegun()) {
            return;
        }
        if (stakes.isResized()) {
            removeStakes();
        }
        enter(emitter);
        List<TileParticle> made = new ArrayList<>(1);
        for (Hold hold : holds) {
            for (Stake stake : hold.stakes) {
                if (stake == null) {
                    continue;
                }
                boolean isNew = stake.particle == null || !stake.particle.isAlive();
                if (isNew) {
                    made.clear();
                    adopt(emitter, made, 1);
                    stake.particle = made.isEmpty() ? null : made.getFirst();
                }
                if (stake.particle != null) {
                    stand(stake, turn);
                    put(stake.particle, fromOrigin(stake, point), turn, isNew);
                }
            }
        }
    }

    /** Upright on the ground {@code stake} is in, turned to its body. */
    private void stand(Stake stake, Quaternionf turn) {
        Vector3f up = stake.up(new Vector3f());
        fromOrigin(stake, way).negate();
        way.y = 0f;
        way.fma(-way.dot(up), up);
        if (way.lengthSquared() > 1e-8f) {
            turn.identity().lookAlong(way, up).conjugate().rotateY(Mth.PI);
        } else {
            turn.rotationTo(UP.x(), UP.y(), UP.z(), up.x, up.y, up.z);
        }
    }

    /** What every place measured from the body's origin is moved by to be in the effect's space. */
    private Vector3f base(ParticleEmitter emitter) {
        if (surface == BoxSurface.SOMEBODY) {
            return new Vector3f(emitter.fxPosition());
        }
        Vec3 from = BodyShape.originOf(surface, emitter.config, emitter);
        return new Vector3f((float) (from.x - emitter.fxOriginX()), (float) (from.y - emitter.fxOriginY()), (float)
                (from.z - emitter.fxOriginZ()));
    }

    /** What is {@link #put} from now on is {@code emitter}'s, whose particles may be in a space of their own. */
    private void enter(ParticleEmitter emitter) {
        base = base(emitter);
        into = emitter.getFxToSim();
        emitter.getSimSpaceRotation().conjugate(turnInto);
    }

    /** Now and then the body strains at one, at the {@code hold}th another time than at the next. */
    private float tug(Rope rope, int hold) {
        int since = (int) (ticks - rope.shotAt + hold * 7) % 23;
        return since < 5 && ticks - rope.shotAt > 2 * GROWN_IN ? (since % 2 == 0 ? 0.012f : -0.012f) * size : 0f;
    }

    /** Has {@code emitter} give off {@code count} more, if it may have that many, for {@code into}. */
    private void adopt(ParticleEmitter emitter, List<TileParticle> into, int count) {
        int room = emitter.runtime().maxParticles.get() - emitter.getParticleAmount();
        if (count <= 0 || room <= 0) {
            return;
        }
        adopting = into;
        emitter.emit(Math.min(count, room));
        adopting = null;
    }

    /** Takes {@code particle} as the one asked for; false when none was. */
    boolean take(TileParticle particle) {
        return adopting != null && adopting.add(particle);
    }

    /** Both are written over. */
    private void put(TileParticle particle, Vector3f place, Quaternionf turn, boolean isNew) {
        into.transformPosition(place.add(base));
        particle.setRawSimPos(place, false);
        particle.setInternalVelocity(way.zero());
        turnInto.mul(turn, turn).getEulerAnglesYXZ(angles);
        if (!isNew) {
            particle.getRealRotation(1f, way);
            // the short way round from how it was turned
            angles.set(nearest(angles.x, way.x), nearest(angles.y, way.y), nearest(angles.z, way.z));
        }
        particle.setRotation(angles);
        if (isNew) {
            particle.syncOrigin();
        }
    }

    static float nearest(float angle, float to) {
        return to + Mth.wrapDegrees((angle - to) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
    }

    private void launch(TileParticle particle) {
        if (!particle.isAlive() || !(particle.getEmitter() instanceof ParticleEmitter emitter)) {
            return;
        }
        // one that lives until it is removed would never stop falling
        if (particle.getLifetime() <= 0f) {
            particle.setRemoved(true);
            return;
        }
        RandomSource random = particle.getRandomSource();
        way.set(random.nextFloat() - 0.5f, 0f, random.nextFloat() - 0.5f).mul(0.06f * size);
        particle.getRawSimPos(1f, point);
        emitter.getSimToFx().transformPosition(point).sub(base(emitter));
        point.y = 0f;
        if (point.lengthSquared() > 1e-6f) {
            way.add(point.normalize().mul(0.045f * size * (0.6f + 0.8f * random.nextFloat())));
        }
        way.y = 0.07f * size * (0.5f + random.nextFloat());
        particle.setInternalVelocity(emitter.getFxToSim().transformDirection(way));
        particle.markRingDisplaced(false);
        loose.add(particle);
    }

    private void spin() {
        loose.removeIf(particle -> !particle.isAlive());
        for (TileParticle particle : loose) {
            particle.getRealRotation(1f, angles);
            angles.add(
                    particle.getMemRandom("spin_x") - 0.5f,
                    particle.getMemRandom("spin_y") - 0.5f,
                    particle.getMemRandom("spin_z") - 0.5f);
            particle.setRotation(angles);
        }
    }

    // ---- places on them

    /**
     * Any place along any of them.
     *
     * @param point set to it, measured from the origin of {@link #surface()}
     * @param out   set to the way out of the body there, level
     * @return false when there are none, or none is seen
     */
    boolean sample(RandomSource random, Vector3f point, Vector3f out) {
        if (hidden) {
            return false;
        }
        float all = 0f;
        for (Hold hold : holds) {
            for (Rope rope : hold.ropes) {
                all += rope.isEmpty() ? 0f : rope.length();
            }
        }
        float far = random.nextFloat() * all;
        for (Hold hold : holds) {
            for (Rope rope : hold.ropes) {
                if (rope.isEmpty()) {
                    continue;
                }
                if (far <= rope.length()) {
                    rope.at(far, point);
                    out.set(point.x, 0f, point.z);
                    if (out.lengthSquared() > 1e-8f) {
                        out.normalize();
                    } else {
                        out.set(facing);
                    }
                    return true;
                }
                far -= rope.length();
            }
        }
        return false;
    }

    BodySurface surface() {
        return surface;
    }

    /** Where the {@code index}th link of all of them is and how it is turned, in degrees; false when there are fewer. */
    boolean link(int index, float spacing, float twist, Vector3f point, Vector3f degrees) {
        for (Hold hold : holds) {
            for (Rope rope : hold.ropes) {
                int count = rope.isEmpty() ? 0 : rope.fitting(spacing * size);
                if (index < count) {
                    rope.link(index, count, twist, point, turn);
                    turn.getEulerAnglesYXZ(degrees).mul(Mth.RAD_TO_DEG);
                    return true;
                }
                index -= count;
            }
        }
        return false;
    }

    boolean stake(int index, Vector3f point, Vector3f degrees) {
        for (Hold hold : holds) {
            for (Stake stake : hold.stakes) {
                if (stake != null && index-- == 0) {
                    stand(stake, turn);
                    turn.getEulerAnglesYXZ(degrees).mul(Mth.RAD_TO_DEG);
                    fromOrigin(stake, point);
                    return true;
                }
            }
        }
        return false;
    }
}
