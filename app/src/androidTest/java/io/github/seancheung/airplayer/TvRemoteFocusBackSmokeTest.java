package io.github.seancheung.airplayer;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Platform JUnit3 instrumentation smoke test for Android TV / Fire TV remote focus and Back handling.
 * Uses only Android system APIs and UiAutomation (no external test dependencies).
 */
public class TvRemoteFocusBackSmokeTest extends InstrumentationTestCase {

    private static final String MAIN_ACTIVITY_CLASS = "io.github.seancheung.airplayer.MainActivity";
    private static final long LAUNCH_TIMEOUT_MS = 15_000L;
    private static final long UI_TIMEOUT_MS = 10_000L;
    private static final long POLL_INTERVAL_MS = 250L;

    private static final String[] DISCLOSURE_KEYWORDS = {
            "disclosure",
            "privacy",
            "local network",
            "before you start",
            "first-run",
            "first run",
            "acknowledge",
            "consent"
    };

    private static final String[] ENABLE_BUTTON_KEYWORDS = {
            "enable",
            "accept",
            "agree",
            "i understand",
            "continue",
            "allow",
            "get started"
    };

    private static final String[] SETTINGS_SCREEN_MARKERS = {
            "appearance",
            "credits",
            "display",
            "advanced"
    };

    private Activity launchedActivity;
    private String targetPackage;
    private UiAutomation uiAutomation;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        Instrumentation instrumentation = getInstrumentation();
        targetPackage = instrumentation.getTargetContext().getPackageName();
        uiAutomation = instrumentation.getUiAutomation();
        enableInteractiveWindows(uiAutomation);

        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.setClassName(targetPackage, MAIN_ACTIVITY_CLASS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

        Instrumentation.ActivityMonitor monitor =
                new Instrumentation.ActivityMonitor(MAIN_ACTIVITY_CLASS, null, false);
        instrumentation.addMonitor(monitor);
        try {
            instrumentation.getTargetContext().startActivity(intent);
            launchedActivity = monitor.waitForActivityWithTimeout(LAUNCH_TIMEOUT_MS);
        } finally {
            instrumentation.removeMonitor(monitor);
        }
        assertNotNull("Timed out launching " + MAIN_ACTIVITY_CLASS, launchedActivity);
        assertTrue("App window did not become visible for " + targetPackage,
                waitForPackageVisible(UI_TIMEOUT_MS));
    }

    @Override
    protected void tearDown() throws Exception {
        if (launchedActivity != null) {
            final Activity activity = launchedActivity;
            launchedActivity = null;
            try {
                getInstrumentation().runOnMainSync(() -> {
                    if (!activity.isFinishing()) {
                        activity.finish();
                    }
                });
            } catch (Throwable ignored) {
                // Activity may already be torn down by the system.
            }
        }
        super.tearDown();
    }

    public void testRemoteFocusAndBackSmoke() throws Exception {
        // Wait for either the first-run disclosure or the Home screen controls to finish rendering.
        assertTrue("Neither first-run disclosure nor Home controls rendered within timeout",
                waitUntil(() -> {
                    List<NodeSnapshot> nodes = snapshotTargetNodes();
                    return isDisclosureVisible(nodes) || hasSettingsButton(nodes);
                }, UI_TIMEOUT_MS));

        // 1. Detect and exercise first-run disclosure + enable button if present.
        List<NodeSnapshot> initialNodes = snapshotTargetNodes();
        if (isDisclosureVisible(initialNodes)) {
            NodeSnapshot enableButton = findDisclosureEnableButton(initialNodes);
            assertNotNull("First-run disclosure visible, but no enable/accept button was found",
                    enableButton);

            NodeSnapshot focusedEnable = focusNodeWithDpad(
                    this::isEnableButtonCandidate,
                    new int[]{
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_DPAD_LEFT
                    }
            );
            assertNotNull("Could not reach first-run enable button via D-pad remote keys",
                    focusedEnable);

            sendKey(KeyEvent.KEYCODE_DPAD_CENTER, InputDevice.SOURCE_DPAD);
            assertTrue("First-run disclosure did not dismiss after activating enable button",
                    waitUntil(() -> {
                        List<NodeSnapshot> nodes = snapshotTargetNodes();
                        return !nodes.isEmpty() && !isDisclosureVisible(nodes);
                    }, UI_TIMEOUT_MS));
        }

        // 2. Verify remote D-pad focus stays inside the app and can move between Home controls.
        assertTrue("App is not visible before Home focus check", isPackageVisible());
        Set<String> seenFocus = new HashSet<>();
        recordFocused(seenFocus);

        int[] focusProbeKeys = {
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT
        };
        for (int keyCode : focusProbeKeys) {
            sendKey(keyCode, InputDevice.SOURCE_DPAD);
            SystemClock.sleep(200L);
            assertTrue("D-pad key " + keyCode + " moved focus out of " + targetPackage,
                    isPackageVisible());
            recordFocused(seenFocus);
        }
        assertFalse("Expected at least one focused node during D-pad traversal",
                seenFocus.isEmpty());

        // 3. Navigate to Settings with D-pad, open it, and verify Back returns to Home.
        NodeSnapshot focusedSettings = focusNodeWithDpad(
                this::isSettingsButtonCandidate,
                new int[]{
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN
                }
        );
        assertNotNull("Could not focus Settings control via D-pad remote keys", focusedSettings);

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER, InputDevice.SOURCE_DPAD);
        assertTrue("Settings screen did not appear after pressing DPAD_CENTER",
                waitUntil(() -> isSettingsScreenVisible(snapshotTargetNodes()), UI_TIMEOUT_MS));

        sendKey(KeyEvent.KEYCODE_BACK, InputDevice.SOURCE_KEYBOARD);
        assertTrue("Back did not return from Settings to the app Home screen",
                waitUntil(() -> {
                    List<NodeSnapshot> nodes = snapshotTargetNodes();
                    return !nodes.isEmpty() && !isSettingsScreenVisible(nodes);
                }, UI_TIMEOUT_MS));
    }

    private void enableInteractiveWindows(UiAutomation automation) {
        if (automation == null) return;
        try {
            AccessibilityServiceInfo info = automation.getServiceInfo();
            if (info != null) {
                info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                automation.setServiceInfo(info);
            }
        } catch (Throwable ignored) {
            // Fall back to getRootInActiveWindow() on restricted environments.
        }
    }

    private boolean waitForPackageVisible(long timeoutMs) {
        return waitUntil(this::isPackageVisible, timeoutMs);
    }

    private boolean waitUntil(Condition condition, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition.evaluate()) {
                return true;
            }
            SystemClock.sleep(POLL_INTERVAL_MS);
        }
        return condition.evaluate();
    }

    private boolean isPackageVisible() {
        return !snapshotTargetNodes().isEmpty();
    }

    private void recordFocused(Set<String> seenFocus) {
        NodeSnapshot focused = findFocusedNode(snapshotTargetNodes());
        if (focused != null) {
            seenFocus.add(focused.focusKey());
        }
    }

    private NodeSnapshot focusNodeWithDpad(NodeMatcher matcher, int[] keySequence) {
        NodeSnapshot current = findFocusedNode(snapshotTargetNodes());
        if (current != null && matcher.matches(current)) {
            return current;
        }
        for (int keyCode : keySequence) {
            sendKey(keyCode, InputDevice.SOURCE_DPAD);
            SystemClock.sleep(250L);
            current = findFocusedNode(snapshotTargetNodes());
            if (current != null && matcher.matches(current)) {
                return current;
            }
        }
        return null;
    }

    private void sendKey(int keyCode, int source) {
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source);
        KeyEvent up = new KeyEvent(now, now + 40L, KeyEvent.ACTION_UP, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source);
        boolean downOk = uiAutomation.injectInputEvent(down, true);
        SystemClock.sleep(40L);
        boolean upOk = uiAutomation.injectInputEvent(up, true);
        assertTrue("Failed to inject keyCode=" + keyCode, downOk && upOk);
    }

    private List<NodeSnapshot> snapshotTargetNodes() {
        List<NodeSnapshot> results = new ArrayList<>();
        List<AccessibilityWindowInfo> windows = uiAutomation.getWindows();
        if (windows != null && !windows.isEmpty()) {
            // Inspect active/focused windows first so dialog overlays precede background windows.
            for (AccessibilityWindowInfo window : windows) {
                if (window.isActive() || window.isFocused()) {
                    collectWindowNodes(window.getRoot(), results);
                }
            }
            for (AccessibilityWindowInfo window : windows) {
                if (!window.isActive() && !window.isFocused()) {
                    collectWindowNodes(window.getRoot(), results);
                }
            }
        }
        if (results.isEmpty()) {
            collectWindowNodes(uiAutomation.getRootInActiveWindow(), results);
        }
        return results;
    }

    private void collectWindowNodes(AccessibilityNodeInfo root, List<NodeSnapshot> out) {
        if (root == null) return;
        CharSequence rootPkg = root.getPackageName();
        if (rootPkg == null || !targetPackage.contentEquals(rootPkg)) {
            safeRecycle(root);
            return;
        }
        Deque<DepthNode> stack = new ArrayDeque<>();
        stack.push(new DepthNode(root, 0));
        while (!stack.isEmpty()) {
            DepthNode entry = stack.pop();
            AccessibilityNodeInfo node = entry.node;
            try {
                if (node.isVisibleToUser()) {
                    Rect bounds = new Rect();
                    node.getBoundsInScreen(bounds);
                    out.add(new NodeSnapshot(
                            safeText(node.getText()),
                            safeText(node.getContentDescription()),
                            safeText(node.getClassName()),
                            bounds.toShortString(),
                            node.isClickable(),
                            node.isFocusable(),
                            node.isFocused() || node.isAccessibilityFocused(),
                            node.isEnabled(),
                            entry.depth
                    ));
                }
                int count = node.getChildCount();
                for (int i = count - 1; i >= 0; i--) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) {
                        stack.push(new DepthNode(child, entry.depth + 1));
                    }
                }
            } finally {
                safeRecycle(node);
            }
        }
    }

    private NodeSnapshot findFocusedNode(List<NodeSnapshot> nodes) {
        NodeSnapshot best = null;
        for (NodeSnapshot node : nodes) {
            if (!node.focused) continue;
            if (best == null || node.focusPriority() > best.focusPriority()) {
                best = node;
            }
        }
        return best;
    }

    private boolean isDisclosureVisible(List<NodeSnapshot> nodes) {
        if (isSettingsScreenVisible(nodes)) {
            return false;
        }
        boolean hasDisclosureText = false;
        boolean hasEnableControl = false;
        for (NodeSnapshot node : nodes) {
            String combined = node.combinedLabelLower();
            if (!hasDisclosureText && containsAny(combined, DISCLOSURE_KEYWORDS)) {
                hasDisclosureText = true;
            }
            if (!hasEnableControl && isEnableButtonCandidate(node)) {
                hasEnableControl = true;
            }
            if (hasDisclosureText && hasEnableControl) {
                return true;
            }
        }
        return false;
    }

    private NodeSnapshot findDisclosureEnableButton(List<NodeSnapshot> nodes) {
        for (NodeSnapshot node : nodes) {
            if (isEnableButtonCandidate(node)) {
                return node;
            }
        }
        return null;
    }

    private boolean isEnableButtonCandidate(NodeSnapshot node) {
        if (!node.enabled) return false;
        if (!node.clickable && !node.focusable) return false;
        return containsAny(node.combinedLabelLower(), ENABLE_BUTTON_KEYWORDS);
    }

    private boolean hasSettingsButton(List<NodeSnapshot> nodes) {
        for (NodeSnapshot node : nodes) {
            if (isSettingsButtonCandidate(node)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSettingsButtonCandidate(NodeSnapshot node) {
        if (!node.enabled) return false;
        if (!node.clickable && !node.focusable) return false;
        String label = node.combinedLabelLower();
        return label.equals("settings") || label.contains("settings");
    }

    private boolean isSettingsScreenVisible(List<NodeSnapshot> nodes) {
        int matches = 0;
        for (NodeSnapshot node : nodes) {
            String label = node.combinedLabelLower();
            for (String marker : SETTINGS_SCREEN_MARKERS) {
                if (label.equals(marker)) {
                    matches++;
                    if (matches >= 2) {
                        return true;
                    }
                    break;
                }
            }
        }
        return false;
    }

    private static boolean containsAny(String haystack, String[] needles) {
        if (haystack.isEmpty()) return false;
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String safeText(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    @SuppressWarnings("deprecation")
    private static void safeRecycle(AccessibilityNodeInfo node) {
        try {
            node.recycle();
        } catch (Throwable ignored) {
            // No-op on newer Android versions.
        }
    }

    private interface Condition {
        boolean evaluate();
    }

    private interface NodeMatcher {
        boolean matches(NodeSnapshot node);
    }

    private static final class DepthNode {
        final AccessibilityNodeInfo node;
        final int depth;

        DepthNode(AccessibilityNodeInfo node, int depth) {
            this.node = node;
            this.depth = depth;
        }
    }

    private static final class NodeSnapshot {
        final String text;
        final String contentDescription;
        final String className;
        final String bounds;
        final boolean clickable;
        final boolean focusable;
        final boolean focused;
        final boolean enabled;
        final int depth;

        NodeSnapshot(String text, String contentDescription, String className, String bounds,
                     boolean clickable, boolean focusable, boolean focused,
                     boolean enabled, int depth) {
            this.text = text;
            this.contentDescription = contentDescription;
            this.className = className;
            this.bounds = bounds;
            this.clickable = clickable;
            this.focusable = focusable;
            this.focused = focused;
            this.enabled = enabled;
            this.depth = depth;
        }

        String combinedLabelLower() {
            return (text + " " + contentDescription).trim().toLowerCase(Locale.US);
        }

        String focusKey() {
            return className + "|" + text + "|" + contentDescription + "|" + bounds;
        }

        int focusPriority() {
            int score = depth;
            if (!text.isEmpty() || !contentDescription.isEmpty()) score += 1000;
            if (clickable) score += 100;
            return score;
        }
    }
}
