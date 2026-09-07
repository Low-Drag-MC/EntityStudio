package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A window whose behaviour is a script</b> — Unreal's Blueprint {@code UAnimNotifyState}
 * subclass; {@link ScriptNotify} with three moments. The script is entered from its
 * {@code Anim Notify State Begin / Tick / End} entries.
 */
public final class ScriptNotifyState extends ConfiguredStateNotify<Void> implements RelabelableByName {

    public static final String ID = "es:script_state";
    public static final NotifyType<ScriptNotifyState> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, ScriptNotifyState::new).build());

    @Configurable(name = "es.notify.script", tips = "es.notify.script.tips")
    @ESAssetRef(ESAssetKinds.SCRIPT_ID)
    private AssetRef script = AssetRef.EMPTY;

    @Configurable(name = "es.notify.name", tips = "es.notify.script_name.tips")
    private String name = "";

    private final ScriptNotifyRunner runner = new ScriptNotifyRunner();

    /** The only constructor: {@link NotifyType} makes one and the author fills the rows in. */
    public ScriptNotifyState() {
    }

    public String scriptRef() {
        return script.ref();
    }

    public void setScriptRef(String ref) {
        this.script = AssetRef.of(ref);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name.isEmpty() ? ScriptNotify.lastSegment(script.ref()) : name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        return relabelName(label);
    }

    @Override
    @Nullable
    public Void begin(NotifyContext ctx) {
        runner.run(ctx, script);
        return null;
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable Void state) {
        runner.run(ctx, script);
    }

    @Override
    public void end(NotifyContext ctx, @Nullable Void state) {
        runner.run(ctx, script);
    }
}
