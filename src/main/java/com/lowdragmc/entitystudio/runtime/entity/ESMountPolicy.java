package com.lowdragmc.entitystudio.runtime.entity;

/**
 * How much of the host entity an {@link ESMount} takes over.
 *
 * <p>EntityStudio is an <b>enhancement</b> framework, not a replacement one: the common case is
 * hanging something extra on a vanilla mob, and only some cases want the entity's own presentation
 * or behaviour to step aside. Saying which, per mount, is what keeps "add a pair of wings to a pig"
 * from being the same kind of change as "this boss is drawn entirely by us".
 */
public enum ESMountPolicy {

    /**
     * Draw this prefab in addition to whatever the entity already is. Nothing about the host
     * changes — its model, its AI, its collision box are all still vanilla's.
     */
    ADDITIVE,

    /**
     * As {@link #ADDITIVE}, and the prefab's components may also drive the host's state (a movement
     * component being the case this exists for). Presentation is still shared.
     */
    MODIFY,

    /**
     * Draw this prefab <i>instead of</i> the entity's own model.
     *
     * <p>Suppressing a vanilla renderer takes its whole layer stack with it — name tag, armour,
     * elytra, the red damage flash — so this is the heaviest of the three and the one that has to
     * be asked for explicitly.
     */
    REPLACE_RENDER;

    /**
     * Whether the components on this mount may move the host entity, as opposed to only reading it.
     *
     * <p>This is the switch that decides whether a movement component on an attached prefab
     * <b>drives</b> the entity or merely <b>observes</b> it, and it is the honest place for it:
     * {@link #ADDITIVE} says in as many words that nothing about the host changes, and the other two
     * are the ones somebody opted into. A pair of wings on a pig reads the pig; a boss's own prefab
     * moves the boss.
     *
     * <p>Not a fourth enum constant and not a per-component flag. Which prefab is in charge is a
     * property of <i>how it was attached</i>, so it belongs to the attachment — and putting it on
     * the component would mean the same prefab drives or observes depending on nothing visible.
     */
    public boolean drivesHost() {
        return this != ADDITIVE;
    }
}
