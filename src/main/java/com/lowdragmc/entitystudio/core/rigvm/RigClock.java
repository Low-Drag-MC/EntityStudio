package com.lowdragmc.entitystudio.core.rigvm;

/**
 * What a program whose nodes ask about time has to be run in: the context handed to {@link RigVm#run} is one of
 * these, and a node that eases, counts down or integrates asks it how long the frame is.
 *
 * @implNote The delta time and absolute time of Unreal's {@code FRigVMExecuteContext}.
 */
public interface RigClock {

    /** How long this frame is, in seconds. */
    float deltaTime();

    /** How long the instance being run has been running, in seconds. */
    float absoluteTime();
}
