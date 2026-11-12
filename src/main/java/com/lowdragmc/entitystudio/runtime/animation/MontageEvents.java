package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.MontageFilter;
import com.lowdragmc.entitystudio.runtime.script.MontageFilterPin;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A montage player's events, as a script hears them</b> — Unreal's {@code UAnimInstance} delegates
 * ({@code OnMontageStarted}, {@code OnMontageBlendingOut}, {@code OnMontageBlendedIn}, {@code OnMontageEnded},
 * {@code AnimInstance.h:757-774}) plus three Unreal keeps off the Blueprint side.
 *
 * <p>Heard on the player of the script's own object — its animation blueprint component, else the first one
 * below it: the same player its unwired montage nodes act on.
 *
 * <p>⚠️ <b>More than Unreal hands a Blueprint</b>: {@code OnPlayMontageNotifyBegin/End} are not
 * {@code BlueprintAssignable} there (a Blueprint reaches them through {@code Play Montage}'s own pins); they are here
 * because the entries existed before this framework and graphs use them. A section changing is Unreal's own
 * {@code OnMontageSectionChanged} ({@code AnimInstance.h:776-778}).
 */
public final class MontageEvents {

    /**
     * One firing.
     *
     * @param montage    the montage, when this side still has it — what a filter by tag reads
     * @param assetRef   the library reference it was played from — the identity replication and a
     *                   {@code Play Montage} pin use, and the one two montages cannot share
     * @param notifyName the notify's name for the two notify events, else empty
     */
    public record Fired(
            @Nullable Montage montage,
            String assetRef,
            int instanceId,
            boolean interrupted,
            String section,
            boolean looped,
            String notifyName) {

        public String montageName() {
            return montage == null ? "" : montage.name();
        }
    }

    private MontageEvents() {}

    public static final ESEvent<MontagePlayer, Fired> STARTED = lifecycle(
                    "entitystudio:montage/started",
                    "es.event.montage.started",
                    "kg.node.es_on_montage_started",
                    listener -> new MontageListener() {
                        @Override
                        public void onMontageStarted(MontageInstance instance) {
                            listener.accept(of(instance, false, "", false, ""));
                        }
                    })
            .build();

    public static final ESEvent<MontagePlayer, Fired> BLENDING_OUT = lifecycle(
                    "entitystudio:montage/blending_out",
                    "es.event.montage.blending_out",
                    "kg.node.es_on_montage_blending_out",
                    listener -> new MontageListener() {
                        @Override
                        public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                            listener.accept(of(instance, interrupted, "", false, ""));
                        }
                    })
            .param("interrupted", Boolean.class, "es.event.param.interrupted", Fired::interrupted)
            .build();

    public static final ESEvent<MontagePlayer, Fired> BLENDED_IN = lifecycle(
                    "entitystudio:montage/blended_in",
                    "es.event.montage.blended_in",
                    "kg.node.es_on_montage_blended_in",
                    listener -> new MontageListener() {
                        @Override
                        public void onMontageBlendedIn(MontageInstance instance) {
                            listener.accept(of(instance, false, "", false, ""));
                        }
                    })
            .build();

    public static final ESEvent<MontagePlayer, Fired> ENDED = lifecycle(
                    "entitystudio:montage/ended",
                    "es.event.montage.ended",
                    "kg.node.es_on_montage_ended",
                    listener -> new MontageListener() {
                        @Override
                        public void onMontageEnded(
                                Montage montage, String assetRef, int instanceId, boolean interrupted) {
                            listener.accept(new Fired(montage, assetRef, instanceId, interrupted, "", false, ""));
                        }
                    })
            .param("interrupted", Boolean.class, "es.event.param.interrupted", Fired::interrupted)
            .build();

    public static final ESEvent<MontagePlayer, Fired> SECTION_CHANGED = lifecycle(
                    "entitystudio:montage/section_changed",
                    "es.event.montage.section_changed",
                    "kg.node.es_on_montage_section_changed",
                    listener -> new MontageListener() {
                        @Override
                        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
                            listener.accept(of(instance, false, section, looped, ""));
                        }
                    })
            .param("section", String.class, "es.event.param.section", Fired::section)
            .param("looped", Boolean.class, "es.event.param.looped", Fired::looped)
            .build();

    public static final ESEvent<MontagePlayer, Fired> NOTIFY_BEGIN = notify(
            "entitystudio:montage/notify_begin",
            "es.event.montage.notify_begin",
            "kg.node.es_on_montage_notify_begin",
            (player, listener) -> new MontageListener() {
                @Override
                public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                    listener.accept(ofNotify(player, instanceId, notifyName));
                }
            });

    public static final ESEvent<MontagePlayer, Fired> NOTIFY_END = notify(
            "entitystudio:montage/notify_end",
            "es.event.montage.notify_end",
            "kg.node.es_on_montage_notify_end",
            (player, listener) -> new MontageListener() {
                @Override
                public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                    listener.accept(ofNotify(player, instanceId, notifyName));
                }
            });

    private static Fired of(
            MontageInstance instance, boolean interrupted, String section, boolean looped, String notify) {
        return new Fired(
                instance.montage(), instance.assetRef(), instance.instanceId(), interrupted, section, looped, notify);
    }

    /**
     * The instance a notify came from, so an entry can be limited to one montage as well as to one notify name.
     *
     * <p>⚠️ Null would mean the delivery does not know its montage, under which every filter but "any" refuses
     * and the entry does not run — the shape of a damage window that opens and never closes. A window closed
     * <i>by its montage ending</i> still finds its instance: every delivery reachable from a test does
     * (asserted in {@code aWindowClosedByTheMontageEndingStillReachesItsEntry}).
     */
    private static Fired ofNotify(MontagePlayer player, int instanceId, String notifyName) {
        MontageInstance instance = player.instance(instanceId);
        return new Fired(
                instance == null ? null : instance.montage(),
                instance == null ? "" : instance.assetRef(),
                instanceId,
                false,
                "",
                false,
                notifyName);
    }

    /** The montages of an object: its own animation blueprint component's, else the first one's below it. */
    @Nullable
    public static MontagePlayer playerOn(@Nullable ESObject object) {
        AnimationBlueprintComponent component =
                object == null ? null : object.getComponentInChildren(AnimationBlueprintComponent.class);
        return component == null ? null : component.montages();
    }

    private static ESEvent.Builder<MontagePlayer, Fired> base(
            String id,
            String label,
            String docs,
            BiFunction<MontagePlayer, Consumer<? super Fired>, MontageListener> adapter) {
        return ESEvent.builder(id, label, MontagePlayer.class, Fired.class)
                .docs(docs)
                .category("es.event.category.montage")
                .providedBy("es.event.provider.montage_player")
                .subscriber((player, listener) -> {
                    MontageListener adapted = adapter.apply(player, listener);
                    player.addListener(adapted);
                    return () -> player.removeListener(adapted);
                })
                .locator(ESEventLocators.single(MontageEvents::playerOn, "es.event.locator.montage_player"))
                .param("montage", String.class, "es.event.param.montage", Fired::montageName)
                .param("montageRef", String.class, "es.event.param.montage_ref", Fired::assetRef)
                .param("instanceId", Integer.class, "es.event.param.instance_id", Fired::instanceId);
    }

    /** The five lifecycle events: filtered by which montage — one asset, one tag, one name, or any. */
    private static ESEvent.Builder<MontagePlayer, Fired> lifecycle(
            String id, String label, String docs, Function<Consumer<? super Fired>, MontageListener> adapter) {
        return base(id, label, docs, (player, listener) -> adapter.apply(listener))
                .filter(
                        "filter",
                        "es.node.option.montage_filter",
                        MontageFilterPin.TYPE,
                        (filter, fired) -> MontageFilter.accepts(filter, fired.montage(), fired.assetRef()));
    }

    /** The two notify events: filtered by the notify's <b>name</b> and by which montage it is on. */
    private static ESEvent<MontagePlayer, Fired> notify(
            String id,
            String label,
            String docs,
            BiFunction<MontagePlayer, Consumer<? super Fired>, MontageListener> adapter) {
        return base(id, label, docs, adapter)
                .filter(
                        "notify",
                        "es.node.option.notify_name",
                        TypeHandles.STRING,
                        (name, fired) -> name.equals(fired.notifyName()))
                .filter(
                        "montage",
                        "es.node.option.montage_filter",
                        MontageFilterPin.TYPE,
                        (filter, fired) -> MontageFilter.accepts(filter, fired.montage(), fired.assetRef()))
                .param("name", String.class, "es.event.param.notify_name", Fired::notifyName)
                .build();
    }
}
