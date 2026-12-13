package io.github.seancheung.airplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundLifecyclePolicyTest {

    @Test
    fun initialAutoStartRunsOnceWhenEnabled() {
        val policy = ForegroundLifecyclePolicy()
        assertTrue(policy.shouldStartOnForeground(autoStart = true, isServerRunning = false))
        assertFalse(policy.shouldStartOnForeground(autoStart = true, isServerRunning = false))
    }

    @Test
    fun initialAutoStartDoesNotRunWhenDisabled() {
        val policy = ForegroundLifecyclePolicy()
        assertFalse(policy.shouldStartOnForeground(autoStart = false, isServerRunning = false))
    }

    @Test
    fun stopsOnBackgroundAndRestartsOnReturnIfPreviouslyRunning() {
        val policy = ForegroundLifecyclePolicy()
        assertTrue(policy.shouldStartOnForeground(autoStart = false, isServerRunning = false).not())

        // User started server manually, then left app (Home / another app)
        assertTrue(policy.onActivityStop(isServerRunning = true, isChangingConfigurations = false))
        assertTrue(policy.resumeOnStart)

        // Returning to foreground restarts the receiver once
        assertTrue(policy.shouldStartOnForeground(autoStart = false, isServerRunning = false))
        assertFalse(policy.resumeOnStart)
        assertFalse(policy.shouldStartOnForeground(autoStart = false, isServerRunning = false))
    }

    @Test
    fun doesNotRestartOnReturnIfStoppedBeforeBackground() {
        val policy = ForegroundLifecyclePolicy()
        assertTrue(policy.shouldStartOnForeground(autoStart = true, isServerRunning = false))

        // User manually stopped server before leaving app
        assertTrue(policy.onActivityStop(isServerRunning = false, isChangingConfigurations = false))
        assertFalse(policy.resumeOnStart)

        // Returning to foreground respects manual stop even with autoStart=true
        assertFalse(policy.shouldStartOnForeground(autoStart = true, isServerRunning = false))
    }

    @Test
    fun configChangeDoesNotStopAndResumesIfRecreated() {
        val policy = ForegroundLifecyclePolicy()
        assertFalse(policy.onActivityStop(isServerRunning = true, isChangingConfigurations = true))
        assertFalse(policy.resumeOnStart)

        // If service survived rebind while still running, no restart is needed
        policy.onConfigChangeDestroy(isServerRunning = true)
        assertFalse(policy.shouldStartOnForeground(autoStart = false, isServerRunning = true))
        assertFalse(policy.resumeOnStart)

        // If service was recreated (stopped) during config change, it restarts on rebind
        policy.onConfigChangeDestroy(isServerRunning = true)
        assertTrue(policy.shouldStartOnForeground(autoStart = false, isServerRunning = false))
    }
}
