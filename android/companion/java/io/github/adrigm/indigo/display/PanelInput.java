// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.hatkid.mkxpz.Prefs;

import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLControllerManager;

import java.util.HashMap;
import java.util.Map;

/**
 * Forwards physical controller input received by the companion to the existing SDL session.
 * Call on the Android UI thread, once from dispatchKeyEvent/onGenericMotionEvent.
 * Do not also forward the same events from a View listener or from the game's Activity.
 * This class never initializes SDL, creates an engine or changes window focus.
 */
final class PanelInput {
    private final Map<Long, KeyEvent> heldKeys = new HashMap<>();
    private final Map<Integer, MotionEvent> lastMotion = new HashMap<>();

    private static boolean engineReady() {
        if (SDLActivity.mBrokenLibraries
                || SDLActivity.mCurrentNativeState != SDLActivity.NativeState.RESUMED) {
            return false;
        }
        Context context = SDLActivity.getContext();
        if (!(context instanceof SDLActivity)) {
            return false;
        }
        Activity activity = (Activity) context;
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private static boolean hasSource(int sources, int requested) {
        return (sources & requested) == requested;
    }

    private static InputDevice physicalController(InputDevice device, int deviceId,
            int eventSource, boolean allowDpad) {
        if (device == null || deviceId < 0 || device.isVirtual()) {
            return null;
        }
        int sources = device.getSources();
        // Integrated controllers may deliver key events as SOURCE_KEYBOARD.
        if (hasSource(sources, InputDevice.SOURCE_GAMEPAD)
                || hasSource(sources, InputDevice.SOURCE_JOYSTICK)) {
            return device;
        }
        // Accept a physical, non-alphabetic D-pad; reject keyboard arrows and IME events.
        if (allowDpad && hasSource(sources, InputDevice.SOURCE_DPAD)
                && hasSource(eventSource, InputDevice.SOURCE_DPAD)
                && device.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
            return device;
        }
        return null;
    }

    private static boolean isDpad(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    private static long keyId(int deviceId, int code) {
        return ((long) deviceId << 32) | (code & 0xffffffffL);
    }

    private static KeyEvent withCode(KeyEvent event, int code) {
        return new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), code,
                event.getRepeatCount(), event.getMetaState(), event.getDeviceId(),
                event.getScanCode(), event.getFlags(), event.getSource());
    }

    boolean dispatchKey(KeyEvent event) {
        if (event == null || !engineReady()) {
            return false;
        }
        int code = event.getKeyCode();
        if ((!KeyEvent.isGamepadButton(code) && !isDpad(code))
                || physicalController(event.getDevice(), event.getDeviceId(),
                        event.getSource(), true) == null) {
            return false;
        }
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return false;
        }
        long id = keyId(event.getDeviceId(), code);
        KeyEvent held = heldKeys.get(id);
        if (action == KeyEvent.ACTION_DOWN && held != null) {
            return true; // Android repeats must not become additional controller presses.
        }
        if (action == KeyEvent.ACTION_UP && held == null) {
            return true; // Focus loss already released the game's previous input state.
        }

        int mappedCode = held == null ? code : held.getKeyCode();
        if (held == null && (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B)
                && Prefs.get(SDLActivity.getContext()).getBoolean("indigo_swap_ab", false)) {
            mappedCode = code == KeyEvent.KEYCODE_BUTTON_A
                    ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_A;
        }
        KeyEvent mapped = withCode(event, mappedCode);
        // This is the same SDL path as SDLSurface.onKey. Device ID/source stay intact.
        boolean handled = SDLActivity.handleKeyEvent(null, mappedCode, mapped, null);
        if (handled && action == KeyEvent.ACTION_DOWN) {
            heldKeys.put(id, mapped);
        } else if (action == KeyEvent.ACTION_UP) {
            heldKeys.remove(id);
        }
        return handled;
    }

    boolean dispatchMotion(MotionEvent event) {
        if (event == null || !engineReady()
                || !hasSource(event.getSource(), InputDevice.SOURCE_JOYSTICK)
                || physicalController(event.getDevice(), event.getDeviceId(),
                        event.getSource(), false) == null) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            releaseMotion(event.getDeviceId());
            return true;
        }
        if (event.getActionMasked() != MotionEvent.ACTION_MOVE) {
            return false;
        }
        boolean handled = SDLControllerManager.handleJoystickMotionEvent(event);
        if (handled) {
            MotionEvent previous = lastMotion.put(event.getDeviceId(),
                    MotionEvent.obtainNoHistory(event));
            if (previous != null) {
                previous.recycle();
            }
        }
        return handled;
    }

    private static boolean isTrigger(int axis, InputDevice device) {
        if (axis == MotionEvent.AXIS_LTRIGGER || axis == MotionEvent.AXIS_RTRIGGER
                || axis == MotionEvent.AXIS_BRAKE || axis == MotionEvent.AXIS_GAS
                || axis == MotionEvent.AXIS_THROTTLE) {
            return true;
        }
        // SDL's Android handler treats Z/RZ as triggers when a separate RX/RY stick exists.
        return (axis == MotionEvent.AXIS_Z || axis == MotionEvent.AXIS_RZ)
                && device.getMotionRange(MotionEvent.AXIS_RX) != null
                && device.getMotionRange(MotionEvent.AXIS_RY) != null;
    }

    private void releaseMotion(int deviceId) {
        MotionEvent previous = lastMotion.remove(deviceId);
        if (previous == null) {
            return;
        }
        try {
            InputDevice device = previous.getDevice();
            if (!engineReady() || device == null) {
                return;
            }
            int count = previous.getPointerCount();
            MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
            for (int i = 0; i < count; i++) {
                properties[i] = new MotionEvent.PointerProperties();
                previous.getPointerProperties(i, properties[i]);
                coords[i] = new MotionEvent.PointerCoords();
                for (InputDevice.MotionRange range : device.getMotionRanges()) {
                    if ((range.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK) == 0) {
                        continue;
                    }
                    int axis = range.getAxis();
                    float neutral;
                    if (axis == MotionEvent.AXIS_HAT_X || axis == MotionEvent.AXIS_HAT_Y) {
                        neutral = 0f;
                    } else {
                        neutral = isTrigger(axis, device) ? range.getMin()
                                : (range.getMin() + range.getMax()) * 0.5f;
                    }
                    coords[i].setAxisValue(axis, neutral);
                }
            }
            MotionEvent neutral = MotionEvent.obtain(previous.getDownTime(), SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_MOVE, count, properties, coords, previous.getMetaState(),
                    previous.getButtonState(), previous.getXPrecision(), previous.getYPrecision(),
                    deviceId, previous.getEdgeFlags(), previous.getSource(), previous.getFlags());
            try {
                SDLControllerManager.handleJoystickMotionEvent(neutral);
            } finally {
                neutral.recycle();
            }
        } finally {
            previous.recycle();
        }
    }

    /**
     * Call before leaving game-input mode, on companion focus loss/onPause, and before closing it.
     * Releases only events this companion forwarded; it does not manufacture SDL focus changes.
     */
    void releaseAll() {
        if (engineReady()) {
            for (KeyEvent down : heldKeys.values()) {
                KeyEvent up = new KeyEvent(down.getDownTime(), SystemClock.uptimeMillis(),
                        KeyEvent.ACTION_UP, down.getKeyCode(), 0, down.getMetaState(),
                        down.getDeviceId(), down.getScanCode(), down.getFlags(), down.getSource());
                SDLActivity.handleKeyEvent(null, up.getKeyCode(), up, null);
            }
        }
        heldKeys.clear();
        for (Integer deviceId : lastMotion.keySet().toArray(new Integer[0])) {
            releaseMotion(deviceId);
        }
    }
}
