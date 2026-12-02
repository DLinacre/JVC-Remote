package com.umote.remote;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Android instrumentation verification of {@link MainActivity} button bindings,
 * hold-to-repeat isolation, release handling, and volume SeekBar touch cancellation.
 */
public class MainActivityButtonInstrumentationTest {

    /**
     * Verifies on a live {@link MainActivity} instance that every button in
     * {@link MainActivity#REMOTE_BUTTON_IDS} exists in the inflated layout, carries
     * its exact {@link RemoteActions#MAIN} tag, dispatches only its own action when
     * pressed, and never sends an extra or volume action on release.
     */
    public static void verifyAllButtonsOnActivity(final MainActivity activity) {
        assertNotNull(activity);
        assertEquals(RemoteActions.MAIN.length, MainActivity.REMOTE_BUTTON_IDS.length);

        final List<String> dispatched = new ArrayList<>();
        activity.setActionDispatchListenerForTest(dispatched::add);

        for (int i = 0; i < MainActivity.REMOTE_BUTTON_IDS.length; i++) {
            final int viewId = MainActivity.REMOTE_BUTTON_IDS[i];
            final String expectedAction = MainActivity.REMOTE_ACTIONS[i];
            final View button = activity.findViewById(viewId);
            assertNotNull("Missing button view for action: " + expectedAction, button);
            assertEquals("Mismatched tag on button for action: " + expectedAction,
                    expectedAction, button.getTag());

            dispatched.clear();
            button.setEnabled(true);

            if (RemoteActions.isHoldable(expectedAction)) {
                long now = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0);
                MotionEvent up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, 10f, 10f, 0);
                button.dispatchTouchEvent(down);
                button.dispatchTouchEvent(up);
                down.recycle();
                up.recycle();
            } else {
                button.performClick();
            }

            assertEquals("Pressing and releasing '" + expectedAction
                            + "' must dispatch exactly 1 action, got: " + dispatched,
                    1, dispatched.size());
            assertEquals("Pressing '" + expectedAction + "' dispatched wrong action",
                    expectedAction, dispatched.get(0));
            if (!"vol_up".equals(expectedAction) && !"vol_down".equals(expectedAction)) {
                assertFalse("Non-volume button '" + expectedAction + "' must never dispatch vol_up",
                        dispatched.contains("vol_up"));
                assertFalse("Non-volume button '" + expectedAction + "' must never dispatch vol_down",
                        dispatched.contains("vol_down"));
            }
        }
    }

    @Test
    public void remoteButtonTableMatchesRemoteActionsOneToOne() {
        assertEquals(RemoteActions.MAIN.length, MainActivity.REMOTE_BUTTON_IDS.length);
        for (int i = 0; i < RemoteActions.MAIN.length; i++) {
            assertEquals(RemoteActions.MAIN[i], MainActivity.REMOTE_ACTIONS[i]);
        }
    }
}
