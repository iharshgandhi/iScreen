package io.github.seancheung.airplayer

/**
 * Pure-Kotlin state machine governing foreground-only receiver lifecycle.
 *
 * - On initial service connection, starts the server if [autoStart] is enabled.
 * - On activity stop (excluding configuration changes), records whether the server was running
 *   and instructs the caller to stop and free all receiver resources.
 * - On returning to the foreground, restarts the server only if it was previously running
 *   before stop (or before a config-change recreation).
 */
class ForegroundLifecyclePolicy {
    var resumeOnStart: Boolean = false
        private set
    private var initialAutoStartHandled: Boolean = false

    /** Returns true if the server should be started when the activity is started and bound. */
    fun shouldStartOnForeground(autoStart: Boolean, isServerRunning: Boolean): Boolean {
        if (resumeOnStart) {
            resumeOnStart = false
            return !isServerRunning
        }
        if (!initialAutoStartHandled) {
            initialAutoStartHandled = true
            return autoStart && !isServerRunning
        }
        return false
    }

    /**
     * Called when the activity stops. Returns true if the caller should stop the server and
     * release all receiver resources.
     */
    fun onActivityStop(isServerRunning: Boolean, isChangingConfigurations: Boolean): Boolean {
        if (isChangingConfigurations) {
            return false
        }
        resumeOnStart = isServerRunning
        return true
    }

    /** Called during config-change destruction so a recreated activity/service resumes if needed. */
    fun onConfigChangeDestroy(isServerRunning: Boolean) {
        if (isServerRunning) {
            resumeOnStart = true
        }
    }
}
