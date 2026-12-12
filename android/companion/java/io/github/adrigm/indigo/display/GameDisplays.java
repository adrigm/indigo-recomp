// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Dialog;
import android.app.Presentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Owns the Android panel for exactly one existing game activity. Main thread only. */
public final class GameDisplays implements DisplayManager.DisplayListener {
    public interface Renderer {
        boolean isRunning();
    }

    private static final String EXTRA_SESSION = "indigo.panel_session";
    private static int nextSession;
    private static volatile GameDisplays active;

    private final int session = ++nextSession;
    private final Activity game;
    private final DisplayManager manager;
    private final Renderer renderer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final Runnable reclaim = this::reclaimFocus;
    /** How long a lost focus may stay lost before the game takes it back, and how often it may. */
    private static final long RECLAIM_DELAY = 400, RECLAIM_WINDOW = 10_000;
    private static final int RECLAIMS = 3;
    private final boolean dualEnabled;
    private final String preferredPanel;
    private final MapArtwork mapArtwork;
    private final GameArt gameArt;
    private MenuSounds sounds;
    private final TeamFeed.Listener listener = this::onTeamSnapshot;
    private final Set<Long> panelKeys = new HashSet<>();
    /** L2 and R2 held for running, by device and key; the game asks through {@link #runHeld}. */
    private final Set<Long> runKeys = new HashSet<>();
    private static volatile boolean running;
    private boolean visible;
    /** Whether the game is Android's top resumed activity, the one the controller's keys go to. */
    private boolean topResumed = true;
    /**
     * Whether the game's activity is resumed. SDL pauses the game only when
     * it stops (multi-window), so the renderer still runs for a moment after
     * HOME; a paused activity left on purpose and is never brought back.
     */
    private boolean resumed = true;
    private long reclaimSince;
    private int reclaims;
    private boolean closedByPlayer;
    private boolean panelFocus;
    private boolean focusOnAttach;
    private int hatX;
    private int hatY;
    /** The game still holds a direction of the hat that it got before the panel took the controller. */
    private boolean gameHat;
    /** Battle in which the panel holds the controller, to give it back when the battle ends. */
    private String battleFocusId;
    /** Battle in which the player sent the controller back to the game's screen. */
    private String battleReleasedId;
    /** The last snapshot left the battle's keys to the game (see battleIdle). */
    private boolean battleWasIdle;
    private int reportedGameId = Display.INVALID_DISPLAY;
    private int reportedAvailableId = Display.INVALID_DISPLAY;
    private int targetId = Display.INVALID_DISPLAY;
    private int rejectedId = Display.INVALID_DISPLAY;
    private int readinessChecks;
    private int touchCount;
    private CompanionActivity companion;
    private Dialog dialog;
    private View view;
    private TeamSnapshot renderedSnapshot;
    /** Told when the panel opens on or leaves the other screen; see {@link #panelOnOtherScreen}. */
    private Runnable panelChanged;
    private Runnable languageChanged;
    private boolean panelElsewhere;

    public GameDisplays(Activity game, Intent intent, Renderer renderer, File partyRoot) {
        this.game = game;
        this.renderer = renderer;
        // The game runs in its own process: its side menu and panel start in
        // the language the app last settled on, before the game reports its own.
        GameSettings.refreshLanguage(game);
        followLanguage();
        manager = (DisplayManager) game.getSystemService(Context.DISPLAY_SERVICE);
        dualEnabled = intent == null || intent.getBooleanExtra(DisplayRouting.EXTRA_PANEL_ENABLED, true);
        preferredPanel = intent == null ? null : intent.getStringExtra(DisplayRouting.EXTRA_PANEL_NAME);
        mapArtwork = partyRoot == null ? null : new MapArtwork(partyRoot);
        gameArt = partyRoot == null ? null : new GameArt(partyRoot);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            game.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityResumed(Activity activity) {
                    resumed = true;
                }

                @Override public void onActivityPaused(Activity activity) {
                    resumed = false;
                    handler.removeCallbacks(reclaim);
                }

                @Override public void onActivityCreated(Activity activity, Bundle state) {}
                @Override public void onActivityStarted(Activity activity) {}
                @Override public void onActivityStopped(Activity activity) {}
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
                @Override public void onActivityDestroyed(Activity activity) {}
            });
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
        registerBench();
        queueRefresh();
    }

    /**
     * The screenshot bench (tools/bench-screens.ps1) opens each view of the
     * panel through adb. Only the diagnostic build listens, and only to
     * senders holding DUMP (adb's shell and the system), never to other apps.
     */
    static final String BENCH_ACTION = "io.github.adrigm.indigo.BENCH";
    private BroadcastReceiver bench;

    private void registerBench() {
        if (bench != null || !game.getPackageName().endsWith(".diagnostic")) return;
        bench = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                runBench(intent);
            }
        };
        IntentFilter filter = new IntentFilter(BENCH_ACTION);
        if (Build.VERSION.SDK_INT >= 33)
            game.registerReceiver(bench, filter, android.Manifest.permission.DUMP, handler, Context.RECEIVER_EXPORTED);
        else
            game.registerReceiver(bench, filter, android.Manifest.permission.DUMP, handler);
    }

    private void unregisterBench() {
        if (bench == null) return;
        try {
            game.unregisterReceiver(bench);
        } catch (IllegalArgumentException ignored) {
            // Already gone with the activity.
        }
        bench = null;
    }

    /** One bench step: "focus" (panel or game), then "view" (a page or screen), then "key" (pressed and released). */
    private void runBench(Intent intent) {
        if (!(view instanceof ExplorationPanel)) {
            Log.i(DisplayRouting.TAG, "bench no-panel");
            return;
        }
        ExplorationPanel panel = (ExplorationPanel) view;
        String focus = intent.getStringExtra("focus");
        if ("panel".equals(focus)) setPanelFocus(true);
        else if ("game".equals(focus)) setPanelFocus(false);
        String shown = intent.getStringExtra("view");
        if (shown != null) panel.bench(shown);
        String key = intent.getStringExtra("key");
        int code = key == null ? KeyEvent.KEYCODE_UNKNOWN
                : KeyEvent.keyCodeFromString(key.startsWith("KEYCODE_") ? key : "KEYCODE_" + key);
        if (code != KeyEvent.KEYCODE_UNKNOWN && panelFocus) panel.benchKey(code);
        Log.i(DisplayRouting.TAG, "bench view=" + shown + " key=" + key + " focus=" + panelFocus);
    }

    public void stop() {
        if (!visible)
            return;
        visible = false;
        handler.removeCallbacksAndMessages(null);
        manager.unregisterDisplayListener(this);
        unregisterBench();
        closePanel();
        panelKeys.clear();
        releaseRunKeys();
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
            Toast.makeText(game, Lang.t("Panel disponible en el menú del juego", "Panel available in the game's menu"),
                    Toast.LENGTH_SHORT).show();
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
        setPanelFocus(contents instanceof ExplorationPanel);
    }

    static GameDisplays connect(CompanionActivity activity) {
        GameDisplays owner = active;
        if (owner == null || activity.getIntent().getIntExtra(EXTRA_SESSION, -1) != owner.session
                || DisplayRouting.currentId(activity) != owner.targetId)
            return null;
        return owner;
    }

    View createContents(Context context, boolean embedded) {
        if (gameArt == null)
            return new PanelView(context, embedded, this::closeFromPanel);
        ExplorationPanel panel = new ExplorationPanel(context, embedded, this::closeFromPanel,
                this::togglePanelFocus, new ExplorationPanel.Actions() {
                    @Override public void selectSection(String tab, int pocket, int page) {
                        ExplorationBridge.selectSection(tab, pocket, page);
                    }

                    @Override public void requestOpenGameMenu(String menu, int pocket) {
                        if ("map".equals(menu)) runAction("open_map", Collections.emptyList());
                        if ("bag".equals(menu)) runAction("open_bag", pocket >= 1 && pocket <= 99
                                ? Collections.singletonList(Integer.toString(pocket)) : Collections.emptyList());
                    }

                    @Override public void requestUseItem(String item, String member) {
                        List<String> arguments = new ArrayList<>(2);
                        arguments.add(item);
                        if (member != null) arguments.add(member);
                        runAction("use_item", arguments);
                    }

                    @Override public void requestPartyOrder(List<String> members) {
                        // The swap needs nothing from the player, so the controller stays on the panel.
                        runAction("reorder_party", members, false);
                    }

                    @Override public void requestBattleChoice(String token) {
                        runBattleAction("battle_choose", token);
                    }

                    @Override public void requestBattleCancel() {
                        runBattleAction("battle_cancel", null);
                    }

                    @Override public void requestPauseMenu(String entry) {
                        runAction("pause_menu", Collections.singletonList(entry));
                    }

                    @Override public void requestFly(int point) {
                        runAction("fly", Collections.singletonList(Integer.toString(point)));
                    }

                    @Override public void languageChanged() {
                        followLanguage();
                        if (languageChanged != null) languageChanged.run();
                    }
                });
        panel.setMapLoader(mapArtwork);
        if (gameArt != null && sounds == null) sounds = new MenuSounds(game, gameArt.files());
        panel.setGameArt(gameArt, sounds);
        return panel;
    }

    void attach(CompanionActivity activity, View contents) {
        companion = activity;
        setView(contents, targetId, "activity");
        if (focusOnAttach) setPanelFocus(true);
        focusOnAttach = false;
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
        return visible && companion == activity && renderer.isRunning() && (!panelFocus || battleIdle());
    }

    /**
     * The panel holds the controller in battle, but the game is showing text
     * or animating: its keys go to the game, as if the panel did not have them.
     */
    private boolean battleIdle() {
        return panelFocus && view instanceof ExplorationPanel && ((ExplorationPanel) view).battleIdle();
    }

    /**
     * In battle the bottom screen takes the controller as soon as it offers a
     * choice, starting on LUCHAR, and keeps it until the battle ends: the game's
     * screen has nothing to choose. While the game shows text or animates its
     * keys still reach the game (see battleIdle). SELECT gives the controller
     * back to the game's screen for the rest of that battle.
     */
    private void followBattle(TeamSnapshot snapshot) {
        if (snapshot == null || !(view instanceof ExplorationPanel)) return;
        ExplorationPanel panel = (ExplorationPanel) view;
        if (!panel.inBattle()) {
            battleReleasedId = null;
            if (battleFocusId != null) {
                battleFocusId = null;
                setPanelFocus(false);
            }
            return;
        }
        // Keys the companion's own window forwarded to the game while it had them
        // would never see their release once a choice takes them back.
        boolean idle = battleIdle();
        if (battleWasIdle && !idle && companion != null) companion.releaseForwardedInput();
        battleWasIdle = idle;
        BattleState battle = snapshot.battle;
        if (battle == null || battle.battleId == null) return;
        if (panelFocus) {
            battleFocusId = battle.battleId;
            return;
        }
        if (battle.battleId.equals(battleReleasedId) || battle.decisionId == null || battle.options.isEmpty()
                || targetId == Display.INVALID_DISPLAY || !renderer.isRunning() || !GameSettings.battleOnPanel(game))
            return;
        battleFocusId = battle.battleId;
        setPanelFocus(true);
        panel.selectBattlePreferred();
    }

    void releasePanelFocus() {
        setPanelFocus(false);
    }

    /**
     * B on the map, asked from the game thread before the pause menu opens.
     * Returns true when the panel on the other screen takes the menu's place:
     * it then shows Inicio and takes the controller, and the game skips its
     * own menu. Otherwise the game opens the original menu as usual.
     */
    public static boolean requestPauseMenu() {
        GameDisplays owner = active;
        if (owner == null || owner.gameArt == null || !ExplorationBridge.secondaryPanelActive()
                || !GameSettings.bOpensPanel(owner.game))
            return false;
        owner.handler.post(owner::showPauseMenu);
        return true;
    }

    private void showPauseMenu() {
        if (!visible || !(view instanceof ExplorationPanel) || targetId == Display.INVALID_DISPLAY)
            return;
        ((ExplorationPanel) view).showPauseMenu();
        setPanelFocus(true);
    }

    private void togglePanelFocus() {
        if (panelFocus && targetId == Display.INVALID_DISPLAY) {
            closeFromPanel();
            return;
        }
        BattleState battle = renderedSnapshot == null ? null : renderedSnapshot.battle;
        if (battle != null && view instanceof ExplorationPanel && ((ExplorationPanel) view).inBattle())
            battleReleasedId = panelFocus ? battle.battleId : null;
        setPanelFocus(!panelFocus);
    }

    private void setPanelFocus(boolean focused) {
        if (!(view instanceof ExplorationPanel) || focused == panelFocus)
            return;
        if (companion != null)
            companion.releaseForwardedInput();
        panelFocus = focused;
        if (focused) releaseRunKeys();
        hatX = hatY = 0;
        gameHat = false;
        // The presentation stays unfocusable even while it has the controller:
        // keys reach it through the game's window, and a touch on a window that
        // cannot take focus leaves the game's screen as Android's focused display.
        // A focusable panel let a tap move that focus to the bottom screen, and
        // the game got no keys after the controller went back to it.
        ((ExplorationPanel) view).setPanelFocus(focused);
    }

    /**
     * The game's activity gained or lost Android's top resumed place. While
     * the panel is a presentation it covers the whole bottom screen, so
     * losing that place there means a tap reached another window on that
     * screen (the launcher behind the panel, as the panel opened): Android
     * then sends the controller to that screen, and neither the game nor the
     * panel gets it. The game takes its screen back, at most a few times in a
     * row so as never to fight the system.
     */
    public void topResumedChanged(boolean top) {
        topResumed = top;
        handler.removeCallbacks(reclaim);
        if (!top && resumed && visible)
            handler.postDelayed(reclaim, RECLAIM_DELAY);
    }

    private void reclaimFocus() {
        if (topResumed || !resumed || !visible || !renderer.isRunning() || !(dialog instanceof Presentation)
                || !dialog.isShowing() || targetId == Display.INVALID_DISPLAY)
            return;
        long now = SystemClock.uptimeMillis();
        if (now - reclaimSince > RECLAIM_WINDOW) {
            reclaimSince = now;
            reclaims = 0;
        }
        if (++reclaims > RECLAIMS)
            return;
        try {
            ActivityManager activities = game.getSystemService(ActivityManager.class);
            for (ActivityManager.AppTask task : activities.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                int id = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? info.taskId : info.id;
                if (id != game.getTaskId())
                    continue;
                task.moveToFront();
                Log.i(DisplayRouting.TAG, "focus-reclaimed display=" + DisplayRouting.currentId(game));
                return;
            }
        } catch (RuntimeException error) {
            Log.w(DisplayRouting.TAG, "focus-reclaim-failed reason=" + error.getClass().getSimpleName());
        }
    }

    /** Whether the map should fill a wide top screen: asked by the game about once a second. */
    public static boolean wideMap() {
        GameDisplays owner = active;
        return owner == null || GameSettings.wideMap(owner.game);
    }

    /** Whether the player holds a run button (L2 or R2) for the game: asked by the game every frame it moves. */
    public static boolean runHeld() {
        return running;
    }

    /** R1, and L1 when it is not the turbo, pass the controller to the panel and back. */
    private boolean shoulderOpensPanel(int key) {
        if (key == KeyEvent.KEYCODE_BUTTON_R1) return GameSettings.shoulderPanel(game);
        return key == KeyEvent.KEYCODE_BUTTON_L1 && !GameSettings.l1Turbo(game);
    }

    private static boolean isTrigger(int key) {
        return key == KeyEvent.KEYCODE_BUTTON_L2 || key == KeyEvent.KEYCODE_BUTTON_R2;
    }

    /**
     * L2 and R2 outside the panel: running while held, as PokeDaisy's layout
     * puts it on the lower shoulder buttons. They never reach the game.
     */
    private boolean dispatchRunKey(KeyEvent event, long identity) {
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (!runKeys.remove(identity)) return false;
            running = !runKeys.isEmpty();
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (runKeys.contains(identity)) return true;
        if (!GameSettings.triggerRun(game)) return false;
        runKeys.add(identity);
        running = true;
        return true;
    }

    private void releaseRunKeys() {
        runKeys.clear();
        running = false;
    }

    public boolean dispatchPanelKey(KeyEvent event) {
        int key = event.getKeyCode();
        long identity = ((long) event.getDeviceId() << 32) | (key & 0xffffffffL);
        if (isTrigger(key) && (runKeys.contains(identity) || !panelFocus || battleIdle()
                || !(view instanceof ExplorationPanel)))
            return dispatchRunKey(event, identity);
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (!panelKeys.remove(identity)) return false;
            if (panelFocus && view instanceof ExplorationPanel)
                ((ExplorationPanel) view).handlePanelKey(toPanelKey(event));
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (event.getRepeatCount() > 0 && !panelKeys.contains(identity)) return false;
        // L1 is Añil's turbo, its only use of L: it reaches the game even while
        // the panel holds the controller, so a battle can be sped up too.
        if (key == KeyEvent.KEYCODE_BUTTON_L1 && GameSettings.l1Turbo(game)) return false;
        if ((key == KeyEvent.KEYCODE_BUTTON_SELECT || shoulderOpensPanel(key))
                && visible && gameArt != null) {
            if (event.getRepeatCount() == 0) {
                panelKeys.add(identity);
                if (view == null) {
                    openPanel();
                    if (view != null) setPanelFocus(true);
                    else focusOnAttach = targetId != Display.INVALID_DISPLAY;
                } else {
                    togglePanelFocus();
                }
            }
            return true;
        }
        if (!panelFocus || !(view instanceof ExplorationPanel) || battleIdle())
            return panelKeys.contains(identity);
        if (dispatchFocusedKey(toPanelKey(event))) {
            panelKeys.add(identity);
            return true;
        }
        return false;
    }

    private KeyEvent toPanelKey(KeyEvent event) {
        int key = event.getKeyCode();
        if ((key != KeyEvent.KEYCODE_BUTTON_A && key != KeyEvent.KEYCODE_BUTTON_B)
                || !GameSettings.swapAB(game))
            return event;
        return new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(),
                key == KeyEvent.KEYCODE_BUTTON_A ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_A,
                event.getRepeatCount(), event.getMetaState(), event.getDeviceId(),
                event.getScanCode(), event.getFlags(), event.getSource());
    }

    private boolean dispatchFocusedKey(KeyEvent event) {
        ExplorationPanel panel = (ExplorationPanel) view;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.getRepeatCount() == 0 && !panel.back()) {
                // In battle B has nothing to undo and the controller stays here;
                // Back still reaches the game, which opens its side menu with it.
                if (panel.inBattle()) return key == KeyEvent.KEYCODE_BUTTON_B;
                if (sounds != null) sounds.play(MenuSounds.CANCEL);
                togglePanelFocus();
            }
            return true;
        }
        return panel.handlePanelKey(event) || KeyEvent.isGamepadButton(key)
                || (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER);
    }

    public boolean dispatchPanelMotion(MotionEvent event) {
        if (!panelFocus || !(view instanceof ExplorationPanel)
                || !event.isFromSource(InputDevice.SOURCE_JOYSTICK))
            return false;
        int x = Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_X));
        int y = Math.round(event.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (battleIdle()) {
            hatX = x;
            hatY = y;
            gameHat = x != 0 || y != 0;
            return false;
        }
        if (gameHat) {
            // The game got this direction before the panel took the controller: it gets its release too.
            if (x != 0 || y != 0) return true;
            gameHat = false;
            hatX = hatY = 0;
            return false;
        }
        if (x != hatX && x != 0)
            dispatchFocusedKey(new KeyEvent(KeyEvent.ACTION_DOWN,
                    x < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT));
        if (y != hatY && y != 0)
            dispatchFocusedKey(new KeyEvent(KeyEvent.ACTION_DOWN,
                    y < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN));
        hatX = x;
        hatY = y;
        return true;
    }

    private void runAction(String action, List<String> arguments) {
        runAction(action, arguments, true);
    }

    private void runBattleAction(String action, String token) {
        BattleState battle = renderedSnapshot == null ? null : renderedSnapshot.battle;
        if (battle == null || battle.decisionId == null) return;
        List<String> arguments = new ArrayList<>(5);
        arguments.add(battle.battleId);
        arguments.add(battle.decisionId);
        arguments.add(Integer.toString(battle.turn));
        arguments.add(Integer.toString(battle.actorIndex));
        BattleState.Option option = token == null ? null : battle.option(token);
        if (token != null) {
            if (option == null || !option.enabled) return;
            arguments.add(token);
        } else if (!battle.canCancel) {
            return;
        }
        runAction(action, arguments, option != null && option.delegate);
    }

    private void runAction(String action, List<String> arguments, boolean handOff) {
        if (!(view instanceof ExplorationPanel) || !renderer.isRunning()) return;
        ExplorationPanel panel = (ExplorationPanel) view;
        boolean battle = action.startsWith("battle_");
        boolean menu = "pause_menu".equals(action);
        if (ExplorationBridge.submit(action, arguments, renderedSnapshot, code -> {
            if ("started".equals(code)) {
                if (handOff && view == panel) {
                    if (targetId == Display.INVALID_DISPLAY) {
                        closeFromPanel();
                    } else {
                        // The game screen is now on top; "Aplicando…" would sit there until it closes.
                        panel.showActionResult(null);
                        releasePanelFocus();
                    }
                }
                return;
            }
            // The game already says how a menu entry went; the panel only speaks when it failed.
            // Coming back from a game screen needs no note: the panel is simply there again.
            boolean quiet = (battle && "ok".equals(code)) || ("reorder_party".equals(action) && "ok".equals(code))
                    || "opened".equals(code) || (menu && ("ok".equals(code) || "no_effect".equals(code)));
            String message = quiet ? null : resultMessage(code, action);
            if (view == panel) {
                panel.setActionPending(false);
                panel.showActionResult(message);
                // Like the original menu, Inicio stays open after a screen that returns to it.
                if (menu && "opened".equals(code) && targetId != Display.INVALID_DISPLAY) setPanelFocus(true);
            } else if (active == this && message != null && !"cancelled".equals(code)) {
                Toast.makeText(game, message, Toast.LENGTH_SHORT).show();
            }
        })) {
            panel.setActionPending(true);
        } else {
            panel.showActionResult(battle ? Lang.t("El combate cambió. Vuelve a elegir.",
                    "The battle changed. Choose again.")
                    : Lang.t("Espera a que el juego vuelva a la exploración.",
                            "Wait until the game is back on the map."));
        }
    }

    private static String resultMessage(String code, String action) {
        switch (code) {
            case "ok": return Lang.t("Acción realizada.", "Done.");
            case "opened": return Lang.t("Has vuelto de la pantalla del juego.",
                    "You are back from the game's screen.");
            case "stale": return Lang.t("La partida cambió. Vuelve a elegir la acción.",
                    "The game changed. Choose the action again.");
            case "busy": return Lang.t("Acción no disponible en este momento.", "Action not available right now.");
            case "unavailable": return Lang.t("Esta acción todavía no está disponible.",
                    "This action is not available yet.");
            case "no_effect": return "use_item".equals(action)
                    ? Lang.t("El objeto no se ha usado.",
                            "The item was not used.") : Lang.t("El orden del equipo sigue igual.",
                            "The team order is unchanged.");
            case "cancelled": return Lang.t("Acción cancelada.", "Action cancelled.");
            default: return Lang.t("El juego no pudo completar la acción.", "The game could not complete the action.");
        }
    }

    void closeFromPanel() {
        closedByPlayer = true;
        closePanel();
        reportAvailable();
    }

    private void closePanel() {
        forgetView();
        focusOnAttach = false;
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
        battleFocusId = null;
        battleWasIdle = false;
        if (view instanceof PanelView)
            touchCount = ((PanelView) view).getTouchCount();
        if (view instanceof ExplorationPanel) {
            TeamFeed.removeListener(listener);
            TeamFeed.setEnabled(false);
            ExplorationBridge.setPanelActive(false, false);
        }
        renderedSnapshot = null;
        view = null;
        setPanelElsewhere(false);
    }

    /**
     * Run on the main thread whenever the panel opens on the other screen or
     * leaves it, so the game's screen can drop the runtime's own ☰ button
     * there: the panel has the menu, and Back still opens the drawer.
     */
    public void setOnPanelChanged(Runnable listener) {
        panelChanged = listener;
    }

    /**
     * Run on the main thread after the app's language changes during the game,
     * so the game's side menu can be built again in it.
     */
    public void setOnLanguageChanged(Runnable listener) {
        languageChanged = listener;
    }

    /** The game's name in the side menu's header: Añil is Indigo in English. */
    public static String gameTitle(String title) {
        return "Pokémon Añil".equals(title) ? Lang.t("Pokémon Añil", "Pokémon Indigo") : title;
    }

    /**
     * Points the game screen's own Android texts (the runtime's side menu,
     * in English with a Spanish translation) at the app's language instead of
     * the device's.
     */
    @SuppressWarnings("deprecation")
    private void followLanguage() {
        Resources resources = game.getResources();
        Configuration configuration = new Configuration(resources.getConfiguration());
        Locale locale = new Locale(Lang.code());
        if (configuration.locale != null && locale.getLanguage().equals(configuration.locale.getLanguage())) return;
        configuration.setLocale(locale);
        resources.updateConfiguration(configuration, resources.getDisplayMetrics());
    }

    /** Whether the Indigo panel is shown on a screen other than the game's. */
    public boolean panelOnOtherScreen() {
        return panelElsewhere;
    }

    private void setPanelElsewhere(boolean value) {
        if (panelElsewhere == value) return;
        panelElsewhere = value;
        if (panelChanged != null) panelChanged.run();
    }

    private void setView(View contents, int displayId, String mode) {
        view = contents;
        reportedAvailableId = Display.INVALID_DISPLAY;
        if (contents instanceof PanelView)
            ((PanelView) contents).setTouchCount(touchCount);
        if (contents instanceof ExplorationPanel) {
            boolean elsewhere = displayId != DisplayRouting.currentId(game);
            ExplorationBridge.setPanelActive(true, elsewhere);
            TeamFeed.setEnabled(true);
            TeamFeed.addListener(listener);
            setPanelElsewhere(elsewhere);
        }
        updateView(contents, displayId);
        Log.i(DisplayRouting.TAG, "panel-state mode=" + mode + " display=" + displayId);
    }

    private void onTeamSnapshot(TeamSnapshot snapshot) {
        if (view instanceof ExplorationPanel) {
            ((ExplorationPanel) view).render(snapshot, renderer.isRunning());
            renderedSnapshot = snapshot;
            followBattle(snapshot);
        }
    }

    private void updateView(View contents, int panelId) {
        if (contents instanceof ExplorationPanel) {
            onTeamSnapshot(TeamFeed.latest());
            return;
        }
        Display gameDisplay = manager.getDisplay(DisplayRouting.currentId(game));
        Display panelDisplay = manager.getDisplay(panelId);
        String gameName = gameDisplay == null ? "—" : gameDisplay.getName();
        String panelName = panelDisplay == null ? "—" : panelDisplay.getName();
        ((PanelView) contents).setStatus(Lang.t("Juego · ", "Game · ") + gameName + "\nPanel · " + panelName,
                renderer.isRunning());
    }

    static void immerse(Window window) {
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
}
