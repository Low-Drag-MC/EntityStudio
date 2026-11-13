package com.lowdragmc.entitystudio.core.statetree;

/**
 * One frame's active states, root first — Unreal's {@code FStateTreeActiveStates}: at most {@link #MAX_STATES} handles
 * with the id each was entered under.
 */
public final class StateTreeActiveStates {

    /**
     * Unreal's {@code MaxStates}: per frame, so a run with linked frames can hold more; it also caps a tree's depth (the
     * compiler refuses a deeper one).
     */
    public static final int MAX_STATES = 8;

    private final int[] states = new int[MAX_STATES];
    private final int[] stateIds = new int[MAX_STATES];
    private int num;

    /** False when full. */
    public boolean push(int handle, int stateId) {
        if (num >= MAX_STATES) {
            return false;
        }
        states[num] = handle;
        stateIds[num] = stateId;
        num++;
        return true;
    }

    public void pop() {
        if (num > 0) {
            num--;
        }
    }

    public void reset() {
        num = 0;
    }

    public int num() {
        return num;
    }

    public boolean isEmpty() {
        return num == 0;
    }

    public int get(int index) {
        return states[index];
    }

    public int stateId(int index) {
        return stateIds[index];
    }

    /** The last handle, or {@link StateTreeStateHandle#INVALID}. */
    public int last() {
        return num > 0 ? states[num - 1] : StateTreeStateHandle.INVALID;
    }

    public int indexOfReverse(int handle) {
        for (int i = num - 1; i >= 0; i--) {
            if (states[i] == handle) {
                return i;
            }
        }
        return -1;
    }

    public int indexOfReverseId(int stateId) {
        for (int i = num - 1; i >= 0; i--) {
            if (stateIds[i] == stateId) {
                return i;
            }
        }
        return -1;
    }

    public boolean contains(int handle) {
        return indexOfReverse(handle) >= 0;
    }

    public boolean containsId(int stateId) {
        return indexOfReverseId(stateId) >= 0;
    }

    /** The id a handle is active under, or 0. */
    public int findStateId(int handle) {
        int index = indexOfReverse(handle);
        return index >= 0 ? stateIds[index] : 0;
    }

    /** The handle active under an id, or {@link StateTreeStateHandle#INVALID}. */
    public int findHandle(int stateId) {
        int index = indexOfReverseId(stateId);
        return index >= 0 ? states[index] : StateTreeStateHandle.INVALID;
    }
}
