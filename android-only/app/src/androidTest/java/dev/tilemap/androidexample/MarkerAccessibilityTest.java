package dev.tilemap.androidexample;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.InputDevice;
import java.util.concurrent.atomic.AtomicInteger;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import static org.junit.Assert.*;

/** Exercises the actual Android accessibility bridge (not just Compose's unmerged semantics). */
public final class MarkerAccessibilityTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private final UiAutomation ui = runner.getUiAutomation();

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String label) {
        if (node == null) return null;
        if (label.contentEquals(String.valueOf(node.getContentDescription())) ||
                label.contentEquals(String.valueOf(node.getText()))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo match = find(node.getChild(i), label);
            if (match != null) return match;
        }
        return null;
    }

    private String dump(AccessibilityNodeInfo node) {
        if (node == null) return "";
        StringBuilder sb = new StringBuilder();
        if (node.getText() != null) sb.append(" ").append(node.getText());
        if (node.isFocused()) sb.append(" [focused ").append(node.getContentDescription()).append("]");
        for (int i = 0; i < node.getChildCount(); i++) sb.append(dump(node.getChild(i)));
        return sb.toString();
    }

    private AccessibilityNodeInfo await(String label) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        do {
            AccessibilityNodeInfo node = find(ui.getRootInActiveWindow(), label);
            if (node != null && node.isVisibleToUser()) return node;
            SystemClock.sleep(120);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Missing Android accessibility node " + label + dump(ui.getRootInActiveWindow()));
    }

    private void click(String label) {
        AccessibilityNodeInfo node = await(label);
        while (node != null && !node.isClickable()) node = node.getParent();
        assertNotNull(label, node);
        assertTrue(label, node.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        SystemClock.sleep(400);
    }

    private void focusAndPress(String label) {
        for (int i = 0; i < 24; i++) {
            runner.waitForIdleSync();
            AccessibilityNodeInfo item = await(label);
            // Accessibility event delivery and keyboard focus do not share a frame clock.
            if (item.refresh() && item.isFocused()) {
                runner.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
                return;
            }
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB);
            SystemClock.sleep(450);
        }
        fail("Tab did not reach " + label);
    }

    @Test public void tapInsideIndexedMarkerBounds() {
        Intent intent = new Intent(runner.getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        MainActivity activity = (MainActivity) runner.startActivitySync(intent);
        AtomicInteger hits = new AtomicInteger();
        try {
            runner.runOnMainSync(() -> IndexedSceneKt.showIndexedScene(activity, hits));
            AccessibilityNodeInfo target = await("Target");
            assertTrue(target.isClickable());
            Rect rect = new Rect();
            target.getBoundsInScreen(rect);
            assertFalse(rect.isEmpty());
            long start = SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(),
                        action, rect.exactCenterX(), rect.exactCenterY(), 0);
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                runner.sendPointerSync(event);
                event.recycle();
            }
            SystemClock.sleep(600);
            runner.waitForIdleSync();
            assertEquals(1, hits.get());
        } finally {
            runner.runOnMainSync(activity::finish);
        }
    }

    @Test public void markerActionsAcrossModesAndFilters() {
        Intent intent = new Intent(runner.getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        Activity activity = runner.startActivitySync(intent);
        try {
            click("Метки");
            for (String label : new String[]{"Вход", "Кафе", "Парк"}) {
                AccessibilityNodeInfo node = await(label);
                assertTrue(label, node.isClickable());
                assertTrue(label, node.isFocusable());
                Rect rect = new Rect();
                node.getBoundsInScreen(rect);
                assertFalse(label, rect.isEmpty());
            }
            click("Кафе");
            await("Кафе  ·  Нажатий 1");
            focusAndPress("Кафе");
            await("Кафе  ·  Нажатий 2");
            click("Жесты");
            click("Парк");
            await("Парк  ·  Нажатий 3");
            focusAndPress("Парк");
            await("Парк  ·  Нажатий 4");
            click("A B C");
            click("Кафе у реки");
            await("Кафе у реки  ·  Нажатий 5");
            assertNull(find(ui.getRootInActiveWindow(), "Вход"));
            assertNull(find(ui.getRootInActiveWindow(), "Парк"));
            click("C B D");
            assertNull(find(ui.getRootInActiveWindow(), "Сад"));
        } finally {
            runner.runOnMainSync(activity::finish);
        }
    }
}
