// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.app.Activity;
import android.app.Dialog;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import java.io.File;

/** Owns the Android panel for exactly one existing game activity. Main thread only. */
public final class GameDisplays implements DisplayManager.DisplayListener {
    public interface Renderer {
        boolean isRunning();
    }

    private static final String EXTRA_SESSION = "indigo.panel_session";
    private static int nextSession;
    private static GameDisplays active;

    private final int session = ++nextSession;
    private final Activity game;
    private final DisplayManager manager;
    private final Renderer renderer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final boolean dualEnabled;
    private final String preferredPanel;
    private final PartyIcons icons;
    private final TeamFeed.Listener listener = this::onTeamSnapshot;
    private boolean visible;
    private boolean closedByPlayer;
    private boolean panelFocus;
    private int hatX;
    private int hatY;
    private int reportedGameId = Display.INVALID_DISPLAY;
    private int reportedAvailableId = Display.INVALID_DISPLAY;
    private int targetId = Display.INVALID_DISPLAY;
    private int rejectedId = Display.INVALID_DISPLAY;
    private int readinessChecks;
    private int touchCount;
    private CompanionActivity companion;
    private Dialog dialog;
    private View view;

    public GameDisplays(Activity game, Intent intent, Renderer renderer, File partyRoot) {
        this.game = game;
        this.renderer = renderer;
        manager = (DisplayManager) game.getSystemService(Context.DISPLAY_SERVICE);
        dualEnabled = intent == null || intent.getBooleanExtra(DisplayRouting.EXTRA_PANEL_ENABLED, true);
        preferredPanel = intent == null ? null : intent.getStringExtra(DisplayRouting.EXTRA_PANEL_NAME);
        icons = partyRoot == null ? null : new PartyIcons(partyRoot);
    }

    public void start() {
        if (visible)
            return;
        if (active != null && active != this)
            active.stop();
        active = this;
        visible = true;
        readinessChecks = 0;
        manager.registerDisplayListener(this, handler);
        queueRefresh();
    }

    public void stop() {
        if (!visible)
            return;
        visible = false;
        handler.removeCallbacksAndMessages(null);
        manager.unregisterDisplayListener(this);
        closePanel();
        reportedGameId = Display.INVALID_DISPLAY;
        reportedAvailableId = Display.INVALID_DISPLAY;
        Log.i(DisplayRouting.TAG, "game-state resumed=false display=" + DisplayRouting.currentId(game));
        if (active == this)
            active = null;
    }

    public void queueRefresh() {
        if (!visible)
            return;
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override public void onDisplayAdded(int id) {
        rejectedId = Display.INVALID_DISPLAY;
        queueRefresh();
    }

    @Override public void onDisplayRemoved(int id) {
        if (id == rejectedId)
            rejectedId = Display.INVALID_DISPLAY;
        queueRefresh();
    }

    @Override public void onDisplayChanged(int id) {
        Display display = manager.getDisplay(id);
        if (id == rejectedId && display != null && display.getState() == Display.STATE_OFF)
            rejectedId = Display.INVALID_DISPLAY;
        queueRefresh();
    }

    public void openPanel() {
        closedByPlayer = false;
        rejectedId = Display.INVALID_DISPLAY;
        if (dualEnabled) {
            refresh();
            if (targetId != Display.INVALID_DISPLAY)
                return;
        }
        openEmbedded();
    }

    private void refresh() {
        if (!visible)
            return;
        int gameId = DisplayRouting.currentId(game);
        if (targetId != Display.INVALID_DISPLAY
                && (targetId == gameId || !DisplayRouting.isAvailable(manager.getDisplay(targetId)))) {
            closePanel();
            reportAvailable();
            Toast.makeText(game, "Panel disponible en el menú del juego", Toast.LENGTH_SHORT).show();
        }
        if (!renderer.isRunning()) {
            if (view != null)
                updateView(view, targetId == Display.INVALID_DISPLAY ? gameId : targetId);
            // SDL may not have a surface until after the first window-focus event.
            if (readinessChecks++ < 10)
                handler.postDelayed(refresh, 150);
            return;
        }
        if (gameId != reportedGameId) {
            Log.i(DisplayRouting.TAG, "game-state resumed=true display=" + gameId);
            reportedGameId = gameId;
        }
        if (!dualEnabled || closedByPlayer) {
            if (view == null)
                reportAvailable();
            return;
        }

        Display display = DisplayRouting.panelTarget(manager, gameId, preferredPanel);
        int desired = display == null ? Display.INVALID_DISPLAY : display.getDisplayId();
        if (desired != targetId) {
            closePanel();
            if (desired != Display.INVALID_DISPLAY && desired != rejectedId)
                openSecondary(display);
        }
        if (view != null)
            updateView(view, targetId == Display.INVALID_DISPLAY ? gameId : targetId);
        else if (targetId == Display.INVALID_DISPLAY)
            reportAvailable();
    }

    private void openSecondary(Display display) {
        int id = display.getDisplayId();
        targetId = id;
        if ((display.getFlags() & Display.FLAG_PRESENTATION) != 0 && tryPresentation(display))
            return;

        Intent intent = new Intent(game, CompanionActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_SESSION, session);
        if (!DisplayRouting.startOn(game, intent, id)) {
            reject(id);
            return;
        }
        // Android can accept the start but abandon it if the display disappears.
        handler.postDelayed(() -> {
            if (visible && targetId == id && companion == null && dialog == null)
                reject(id);
        }, 3000);
    }

    private boolean tryPresentation(Display display) {
        Presentation candidate = null;
        try {
            candidate = new Presentation(game, display, android.R.style.Theme_Material_NoActionBar) {
                @Override public boolean dispatchKeyEvent(KeyEvent event) {
                    return dispatchPanelKey(event) || super.dispatchKeyEvent(event);
                }

                @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
                    return dispatchPanelMotion(event) || super.dispatchGenericMotionEvent(event);
                }

                @Override public void onWindowFocusChanged(boolean focused) {
                    super.onWindowFocusChanged(focused);
                    if (!focused && dialog == this)
                        releasePanelFocus();
                }
            };
            candidate.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            Presentation shown = candidate;
            View contents = createContents(shown.getContext(), false);
            shown.setContentView(contents);
            shown.setOnDismissListener(ignored -> {
                if (dialog == shown) {
                    closePanel();
                    queueRefresh();
                }
            });
            shown.show();
            immerse(shown.getWindow());
            dialog = shown;
            setView(contents, display.getDisplayId(), "presentation");
            return true;
        } catch (WindowManager.InvalidDisplayException | WindowManager.BadTokenException
                | SecurityException error) {
            if (candidate != null && candidate.isShowing())
                candidate.dismiss();
            Log.i(DisplayRouting.TAG, "presentation-rejected display=" + display.getDisplayId()
                    + " reason=" + error.getClass().getSimpleName());
            return false;
        }
    }

    private void openEmbedded() {
        if (dialog != null && dialog.isShowing())
            return;
        Dialog embedded = new Dialog(game, android.R.style.Theme_Material_Dialog_NoActionBar) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                return dispatchPanelKey(event) || super.dispatchKeyEvent(event);
            }

            @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
                return dispatchPanelMotion(event) || super.dispatchGenericMotionEvent(event);
            }
        };
        View contents = createContents(embedded.getContext(), true);
        embedded.setContentView(contents);
        embedded.setOnDismissListener(ignored -> {
            if (dialog == embedded)
                closeFromPanel();
        });
        embedded.show();
        Window window = embedded.getWindow();
        if (window != null)
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        dialog = embedded;
        setView(contents, DisplayRouting.currentId(game), "embedded");
        setPanelFocus(contents instanceof PartyPanel);
    }

    static GameDisplays connect(CompanionActivity activity) {
        GameDisplays owner = active;
        if (owner == null || activity.getIntent().getIntExtra(EXTRA_SESSION, -1) != owner.session
                || DisplayRouting.currentId(activity) != owner.targetId)
            return null;
        return owner;
    }

    View createContents(Context context, boolean embedded) {
        if (icons == null)
            return new PanelView(context, embedded, this::closeFromPanel);
        PartyPanel party = new PartyPanel(context, embedded, this::closeFromPanel,
                () -> setPanelFocus(!panelFocus));
        party.setIconLoader(icons);
        return party;
    }

    void attach(CompanionActivity activity, View contents) {
        companion = activity;
        setView(contents, targetId, "activity");
    }

    void detach(CompanionActivity activity) {
        if (companion != activity)
            return;
        forgetView();
        companion = null;
        if (!activity.isChangingConfigurations()) {
            targetId = Display.INVALID_DISPLAY;
            queueRefresh();
        }
    }

    boolean canForwardInput(CompanionActivity activity) {
        return visible && companion == activity && renderer.isRunning() && !panelFocus;
    }

    void releasePanelFocus() {
        setPanelFocus(false);
    }

    private void setPanelFocus(boolean focused) {
        if (!(view instanceof PartyPanel) || focused == panelFocus)
            return;
        if (companion != null)
            companion.releaseForwardedInput();
        panelFocus = focused;
        hatX = hatY = 0;
        if (dialog instanceof Presentation) {
            Window window = dialog.getWindow();
            if (focused)
                window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            else
                window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        ((PartyPanel) view).setPanelFocus(focused);
    }

    public boolean dispatchPanelKey(KeyEvent event) {
        if (!panelFocus || !(view instanceof PartyPanel))
            return false;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                if (targetId == Display.INVALID_DISPLAY)
                    closeFromPanel();
                else
                    releasePanelFocus();
            }
            return true;
        }
        return ((PartyPanel) view).handlePanelKey(event) || KeyEvent.isGamepadButton(key)
                || (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER);
    }

    public boolean dispatchPanelMotion(MotionEvent event) {
        if (!panelFocus || !(view instanceof PartyPanel)
                || !event.isFromSource(InputDevice.SOURCE_JOYSTICK))
            return false;
        int x = Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_X));
        int y = Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (x != hatX && x != 0)
            dispatchPanelKey(new KeyEvent(KeyEvent.ACTION_DOWN,
                    x < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT));
        if (y != hatY && y != 0)
            dispatchPanelKey(new KeyEvent(KeyEvent.ACTION_DOWN,
                    y < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN));
        hatX = x;
        hatY = y;
        return true;
    }

    void closeFromPanel() {
        closedByPlayer = true;
        closePanel();
        reportAvailable();
    }

    private void closePanel() {
        forgetView();
        targetId = Display.INVALID_DISPLAY;
        CompanionActivity oldCompanion = companion;
        companion = null;
        if (oldCompanion != null)
            oldCompanion.finishAndRemoveTask();
        Dialog oldDialog = dialog;
        dialog = null;
        if (oldDialog != null)
            oldDialog.dismiss();
    }

    private void reject(int id) {
        rejectedId = id;
        closePanel();
        reportAvailable();
    }

    private void reportAvailable() {
        int id = DisplayRouting.currentId(game);
        if (reportedAvailableId == id)
            return;
        reportedAvailableId = id;
        Log.i(DisplayRouting.TAG, "panel-state mode=available-in-game display=" + id);
    }

    private void forgetView() {
        setPanelFocus(false);
        if (view instanceof PanelView)
            touchCount = ((PanelView) view).getTouchCount();
        if (view instanceof PartyPanel) {
            TeamFeed.removeListener(listener);
            TeamFeed.setEnabled(false);
        }
        view = null;
    }

    private void setView(View contents, int displayId, String mode) {
        view = contents;
        reportedAvailableId = Display.INVALID_DISPLAY;
        if (contents instanceof PanelView)
            ((PanelView) contents).setTouchCount(touchCount);
        if (contents instanceof PartyPanel) {
            TeamFeed.setEnabled(true);
            TeamFeed.addListener(listener);
        }
        updateView(contents, displayId);
        Log.i(DisplayRouting.TAG, "panel-state mode=" + mode + " display=" + displayId);
    }

    private void onTeamSnapshot(TeamSnapshot snapshot) {
        if (view instanceof PartyPanel)
            ((PartyPanel) view).render(snapshot, renderer.isRunning());
    }

    private void updateView(View contents, int panelId) {
        if (contents instanceof PartyPanel) {
            onTeamSnapshot(TeamFeed.latest());
            return;
        }
        Display gameDisplay = manager.getDisplay(DisplayRouting.currentId(game));
        Display panelDisplay = manager.getDisplay(panelId);
        String gameName = gameDisplay == null ? "—" : gameDisplay.getName();
        String panelName = panelDisplay == null ? "—" : panelDisplay.getName();
        ((PanelView) contents).setStatus("Juego · " + gameName + "\nPanel · " + panelName,
                renderer.isRunning());
    }

    static void immerse(Window window) {
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
}
