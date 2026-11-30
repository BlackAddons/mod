package org.blackaddons.cheat.actions

import org.blackaddons.api.actions.StepType

internal class ActionStepSilentRotation(
    private val begin: () -> Unit,
    private val finish: () -> Unit,
    private val discard: () -> Unit,
    private val silentAlignEnabled: () -> Boolean,
    private val snapVisualAfterAlign: () -> Boolean,
    private val smoothReset: () -> Unit = discard,
    private val isSmoothResetEnabled: () -> Boolean = { false },
    private val alignRunning: () -> Boolean = { false },
) {
    private var active = false
    private var activeStepType: StepType<*>? = null
    private var pendingStep: Pair<StepType<*>?, Boolean>? = null

    /** Called before each step with its [type], and with null once the steps are over. */
    fun onStepChanged(type: StepType<*>?, noRotateUntilNextStep: Boolean) {
        pendingStep = null
        val shouldRemainSilent = when (type) {
            AlignStep -> silentAlignEnabled()
            null -> false
            else -> noRotateUntilNextStep
        }
        if (!shouldRemainSilent && active && activeStepType === AlignStep && alignRunning()) {
            pendingStep = type to noRotateUntilNextStep
            return
        }
        if (shouldRemainSilent != active) {
            if (shouldRemainSilent) {
                begin()
            } else if (activeStepType === AlignStep && !snapVisualAfterAlign()) {
                if (isSmoothResetEnabled()) {
                    smoothReset()
                } else {
                    discard()
                }
            } else {
                finish()
            }
            active = shouldRemainSilent
        }
        activeStepType = type?.takeIf { shouldRemainSilent }
    }

    /** Called every tick Align isn't running, so a step change it held back lands once it's done. */
    fun onAlignFinished() {
        val (type, noRotate) = pendingStep ?: return
        onStepChanged(type, noRotate)
    }
}
