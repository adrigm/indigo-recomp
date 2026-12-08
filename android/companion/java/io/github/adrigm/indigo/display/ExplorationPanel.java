// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Native companion pages. All mutations are requests delegated to the game thread. */
public final class ExplorationPanel extends LinearLayout {
    public interface Actions {
        void selectSection(String tab, int pocket, int page);
        /** Opens the game's own map ("map") or Bag ("bag", on {@code pocket} when it is 1 or more). */
        void requestOpenGameMenu(String menu, int pocket);
        void requestUseItem(String itemId, String targetMemberId);
        void requestPartyOrder(List<String> memberIds);
        void requestBattleChoice(String token);
        void requestBattleCancel();
        void requestPauseMenu(String entry);
        /** Fly with the Pokérider to the Town Map point the map section offered. */
        void requestFly(int point);
    }

    public interface MapLoader {
        interface Callback {
            void loaded(Bitmap bitmap, int sourceWidth, int sourceHeight);
            void unavailable();
        }
        void load(ExplorationState.MapPosition position, Callback callback);
    }

    // Page indices. HOME is drawn first in the header; the others keep their old positions.
    private static final int TEAM = 0, MAP = 1, BAG = 2, BATTLE = 3, HOME = 4;
    private static final String[] SECTIONS = {"team", "map", "bag", "battle", "home"};
    /** Tab order for L/R and the header, outside battle. */
    private static final int[] NAVIGATION = {HOME, TEAM, MAP, BAG};

    private final boolean embedded;
    private final Runnable toggleFocus;
    private final Actions actions;
    private static final String[] TAB_NAMES = {"Equipo", "Mapa", "Bolsa", "Combate", "Inicio"};
    private final TabStrip tabStrip;
    private final NoteView note;
    private final FrameLayout content;
    private final View[] pages = new View[5];
    private final TeamPage team;
    /** A party member's summary, over Equipo while it is open. */
    private final SummaryPage summary;
    /** The trainer card and the Pokédex, over Inicio while one is open. */
    private final CardPage card;
    /** The Nuzlocke challenge's rules, over Inicio while open. */
    private final RulesPage rules;
    private final DexPage dex;
    /** The screen open over the current tab (summary, card or Pokédex), or null. */
    private View overlay;
    private final BattlePage battle;
    private final PauseMenuPage home;
    private final MapPage mapPage;
    private final BagPage bagPage;
    private final HashSet<Integer> heldKeys = new HashSet<>();
    private TeamSnapshot snapshot;
    private boolean connected;
    private boolean panelFocus;
    private boolean actionPending;
    private int tab;
    private int currentPocket = 1;
    private int currentPage;
    private String activeBattleId;
    private int beforeBattleTab;
    private boolean battleMode;
    private GameArt art;
    private MenuSounds sounds;
    private int pixelScale;
    /** Game pixels kept free under the panel on its own screen, for the gesture bar. */
    private static final int FOOT = 18;
    private int insetLeft, insetRight, insetBottom;

    public ExplorationPanel(Context context, boolean embedded, Runnable close,
            Runnable toggleFocus, Actions actions) {
        super(context);
        this.embedded = embedded;
        this.toggleFocus = toggleFocus;
        this.actions = actions;
        setOrientation(VERTICAL);
        setBackgroundColor(PanelStyle.BACKGROUND_DARK);
        setFocusable(false);
        noDefaultHighlight(this);

        // On its own screen the panel stays open: only over the game does it need a way back.
        tabStrip = new TabStrip(context, "Volver", toggleFocus != null, embedded && close != null,
                new TabStrip.Listener() {
                    @Override public void selectTab(int section) { ExplorationPanel.this.selectTab(section, true); }
                    @Override public void toggleFocus() { if (ExplorationPanel.this.toggleFocus != null) ExplorationPanel.this.toggleFocus.run(); }
                    @Override public void close() { if (close != null) close.run(); }
                });
        showTabs(NAVIGATION);
        addView(tabStrip, new LayoutParams(LayoutParams.MATCH_PARENT, dp(46)));
        content = new FrameLayout(context);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        team = new TeamPage(context, new TeamPage.Listener() {
            @Override public void reorder(List<String> memberIds) {
                if (canAct("reorder_party")) sendAction(() -> ExplorationPanel.this.actions.requestPartyOrder(memberIds));
                else showActionResult("Podrás cambiar el orden cuando vuelvas a moverte por el mapa.");
            }
            @Override public void reorderRefused(String reason) {
                showActionResult(reason);
            }
            @Override public void showSummary(int slot) {
                openSummary(slot);
            }
        });
        pages[TEAM] = team;
        summary = new SummaryPage(context, new SummaryPage.Listener() {
            @Override public void showMember(int slot) {
                if (ExplorationPanel.this.actions != null) ExplorationPanel.this.actions.selectSection("summary", slot, 0);
            }
            @Override public void close() {
                closeOverlay(true);
            }
        });
        card = new CardPage(context, () -> closeOverlay(true));
        rules = new RulesPage(context, () -> closeOverlay(true));
        dex = new DexPage(context, new DexPage.Listener() {
            @Override public void show(String section, int pocket, int page) {
                if (ExplorationPanel.this.actions != null) ExplorationPanel.this.actions.selectSection(section, pocket, page);
            }
            @Override public void close() {
                closeOverlay(true);
            }
        });

        mapPage = new MapPage(context, new MapPage.Listener() {
            @Override public void openMap() { openOriginalMenu("map"); }
            @Override public void fly(int point) {
                if (point >= 0 && canAct("fly")) sendAction(() -> ExplorationPanel.this.actions.requestFly(point));
                else showActionResult("Podrás volar cuando vuelvas a moverte por el mapa.");
            }
        });
        pages[MAP] = mapPage;

        bagPage = new BagPage(context, new BagPage.Listener() {
            @Override public void showPocket(int pocket, int page) {
                currentPocket = pocket;
                currentPage = page;
                if (ExplorationPanel.this.actions != null && connected)
                    ExplorationPanel.this.actions.selectSection("bag", pocket, page);
            }
            @Override public void useItem(String itemId) {
                if (canAct("use_item")) sendAction(() -> ExplorationPanel.this.actions.requestUseItem(itemId, null));
                else showActionResult("Podrás usar objetos cuando vuelvas a moverte por el mapa.");
            }
            @Override public void refused(String reason) {
                showActionResult(reason);
            }
            @Override public void close() {
                if (ExplorationPanel.this.toggleFocus != null) ExplorationPanel.this.toggleFocus.run();
            }
        });
        pages[BAG] = bagPage;
        battle = new BattlePage(context, new BattlePage.Actions() {
            @Override public void requestBattleChoice(String token) {
                if (ExplorationPanel.this.actions != null && !actionPending) ExplorationPanel.this.actions.requestBattleChoice(token);
            }
            @Override public void requestBattleCancel() {
                if (ExplorationPanel.this.actions != null && !actionPending) ExplorationPanel.this.actions.requestBattleCancel();
            }
        });
        pages[BATTLE] = battle;
        home = new PauseMenuPage(context, (entry, inGame) -> {
            if (PauseMenuPage.RULES.equals(entry)) openRules();
            else if (!inGame && "party".equals(entry)) selectTab(TEAM, true);
            else if (!inGame && "bag".equals(entry)) selectTab(BAG, true);
            else if (!inGame && "card".equals(entry)) openCard();
            else if (!inGame && "pokedex".equals(entry)) openDex();
            else if (canAct("pause_menu")) sendAction(() -> this.actions.requestPauseMenu(entry));
            else showActionResult("El menú se puede usar cuando vuelvas a moverte por el mapa.");
        });
        pages[HOME] = home;
        for (View page : pages)
            content.addView(page, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        for (View screen : new View[]{summary, card, dex, rules}) {
            screen.setVisibility(GONE);
            content.addView(screen, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        note = new NoteView(context);
        content.addView(note, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(46), Gravity.BOTTOM));
        selectTab(HOME, false);
        updateActions();
    }

    /** The game's look for the pixel-drawn parts: fonts, frames, icons and menu sounds. */
    void setGameArt(GameArt art, MenuSounds sounds) {
        tabStrip.setArt(art);
        home.setArt(art);
        home.setSounds(sounds);
        team.setArt(art);
        team.setSounds(sounds);
        summary.setArt(art);
        summary.setSounds(sounds);
        card.setArt(art);
        card.setSounds(sounds);
        rules.setArt(art);
        rules.setSounds(sounds);
        dex.setArt(art);
        dex.setSounds(sounds);
        mapPage.setArt(art);
        mapPage.setSounds(sounds);
        bagPage.setArt(art);
        bagPage.setSounds(sounds);
        note.setArt(art);
        battle.setArt(art);
        battle.setSounds(sounds);
        this.art = art;
        this.sounds = sounds;
    }

    private void showTabs(int[] sections) {
        String[] labels = new String[sections.length];
        for (int i = 0; i < sections.length; i++) labels[i] = TAB_NAMES[sections[i]];
        tabStrip.setTabs(sections, labels);
    }

    /** B on the map: Inicio stands in for the pause menu, with the first entry selected. */
    public void showPauseMenu() {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(this::showPauseMenu); return; }
        if (battleMode) return;
        home.resetCursor();
        selectTab(HOME, true);
    }

    public void setMapLoader(MapLoader loader) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setMapLoader(loader)); return; }
        mapPage.setLoader(loader);
    }

    public void render(TeamSnapshot next, boolean connected) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> render(next, connected)); return; }
        boolean changedSession = snapshot != null && next != null && !Objects.equals(snapshot.sessionId, next.sessionId);
        snapshot = next;
        this.connected = connected;
        if (next != null) {
            if (art != null) art.setMenuSkin(next.menuSkin);
            if (sounds != null && next.seVolume >= 0) sounds.setGameVolume(next.seVolume);
        }
        team.render(next, connected);
        if (overlay == summary) summary.render(next == null ? null : next.summary, next == null ? null : next.party, connected);
        else if (overlay == card) card.render(next == null ? null : next.card, connected);
        else if (overlay == rules) rules.render(next == null ? null : next.challenge, connected);
        else if (overlay == dex) dex.render(next == null ? null : next.dex, connected);
        battle.render(next == null ? null : next.battle, next == null ? null : next.party, connected);
        home.render(next == null ? null : next.menu,
                connected && next != null && next.explorationReady && next.capabilities.contains("pause_menu"), connected,
                next != null && next.capabilities.contains("view_party"));
        if (connected && next != null) {
            BattleState currentBattle = next.battle;
            boolean inBattle = currentBattle != null || "battle".equals(next.scene);
            if (currentBattle != null) activeBattleId = currentBattle.battleId;
            if (inBattle != battleMode) setBattleMode(inBattle);
        }
        if (tab == MAP) renderMap();
        if (tab == BAG) renderBag();
        updateActions();
    }

    public void setPanelFocus(boolean focused) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setPanelFocus(focused)); return; }
        panelFocus = focused;
        tabStrip.setPanelFocus(focused);
        team.setPanelFocus(focused && tab == TEAM && overlay == null);
        battle.setPanelFocus(focused && tab == BATTLE);
        home.setPanelFocus(focused && tab == HOME && overlay == null);
        bagPage.setPanelFocus(focused && tab == BAG);
        setFocusable(focused);
        setFocusableInTouchMode(focused);
        if (focused) requestFocus();
    }

    public void setActionPending(boolean pending) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setActionPending(pending)); return; }
        actionPending = pending;
        battle.setActionPending(pending);
        if (pending) note.show("Aplicando…", true);
        else if ("Aplicando…".equals(note.message())) note.show(null, false);
        updateActions();
    }

    public void showActionResult(String localizedMessage) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> showActionResult(localizedMessage)); return; }
        String value = clean(localizedMessage);
        note.show(value, false);
    }

    /** B inside the panel: closes what the page has open. Returns false when nothing was. */
    public boolean back() {
        if (overlay == summary) return summary.back();
        if (overlay == card) return card.back();
        if (overlay == rules) return rules.back();
        if (overlay == dex) return dex.back();
        if (tab == TEAM && team.back()) return true;
        if (tab == BAG && bagPage.cancel()) return true;
        if (tab == MAP && mapPage.cancel()) return true;
        return handleBattleCancel();
    }

    public boolean handleBattleCancel() {
        return tab == BATTLE && battle.handleBattleCancel();
    }

    /** A battle is on: the panel shows only its battle page. */
    public boolean inBattle() {
        return battleMode;
    }

    /**
     * In battle with nothing to choose and nothing on its way to the game:
     * the game is showing text or animating, so its keys belong to the game.
     */
    public boolean battleIdle() {
        return battleMode && !actionPending && battle.idle();
    }

    /** The panel took the controller by itself: the battle page starts on its preferred choice. */
    public void selectBattlePreferred() {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(this::selectBattlePreferred); return; }
        if (tab == BATTLE) battle.selectPreferred();
    }

    public boolean handlePanelKey(KeyEvent event) {
        if (event == null) return false;
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean battleHandled = battle.handlePanelKey(event);
            return heldKeys.remove(key) || battleHandled || (panelFocus && panelKey(key));
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (key == KeyEvent.KEYCODE_BUTTON_SELECT) {
            heldKeys.add(key);
            if (event.getRepeatCount() == 0 && toggleFocus != null) toggleFocus.run();
            return true;
        }
        if (!panelFocus || !panelKey(key)) return false;
        heldKeys.add(key);
        if (key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE) {
            // In battle the controller stays here: the game has nothing to choose up there.
            if (event.getRepeatCount() == 0 && !back() && !battleMode && toggleFocus != null) toggleFocus.run();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_L1 || key == KeyEvent.KEYCODE_BUTTON_R1) {
            if (battleMode) return true;
            if (event.getRepeatCount() == 0) {
                int position = 0;
                for (int i = 0; i < NAVIGATION.length; i++) if (NAVIGATION[i] == tab) position = i;
                int step = key == KeyEvent.KEYCODE_BUTTON_L1 ? NAVIGATION.length - 1 : 1;
                selectTab(NAVIGATION[(position + step) % NAVIGATION.length], true);
                if (sounds != null) sounds.play(MenuSounds.CURSOR);
            }
            return true;
        }
        if (tab == BATTLE) return battle.handlePanelKey(event) || panelKey(key);
        // An open overlay sits over its tab, so it takes the keys first.
        if (overlay == summary) return summary.handlePanelKey(event) || panelKey(key);
        if (overlay == card) return card.handlePanelKey(event) || panelKey(key);
        if (overlay == rules) return rules.handlePanelKey(event) || panelKey(key);
        if (overlay == dex) return dex.handlePanelKey(event) || panelKey(key);
        if (tab == HOME) return home.handlePanelKey(event) || panelKey(key);
        if (tab == TEAM) return team.handlePanelKey(event) || panelKey(key);
        if (tab == MAP) {
            // The map takes the cross while it offers destinations; otherwise left and right change tabs.
            if (mapPage.handlePanelKey(event)) return true;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) selectTab(TEAM, true);
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) selectTab(BAG, true);
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_X) {
            if (event.getRepeatCount() == 0) openOriginalMenu("bag");
            return true;
        }
        bagPage.handlePanelKey(event);
        return true;
    }

    /**
     * On its own screen the panel keeps clear of the navigation bar even when
     * it is hidden: the window there cannot take focus, so Android may draw
     * the gesture bar over the panel's foot at any time. The Thor reports no
     * inset for it (its handle sits about 33 px above the bottom edge), so the
     * foot also keeps {@link #FOOT} game pixels free whatever the insets say.
     */
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (embedded) return super.onApplyWindowInsets(insets);
        int left, right, bottom;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout());
            left = bars.left;
            right = bars.right;
            bottom = bars.bottom;
        } else {
            left = insets.getStableInsetLeft();
            right = insets.getStableInsetRight();
            bottom = insets.getStableInsetBottom();
        }
        if (insetLeft != left || insetRight != right || insetBottom != bottom) {
            insetLeft = left;
            insetRight = right;
            insetBottom = bottom;
            requestLayout();
        }
        return insets;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (embedded && MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
            int height = Math.min(dp(440), Math.max(dp(240), getResources().getDisplayMetrics().heightPixels - dp(36)));
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) height = Math.min(height, MeasureSpec.getSize(heightSpec));
            heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        }
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        if (!embedded) {
            int inner = width - insetLeft - insetRight;
            int foot = Math.max(insetBottom, FOOT * PixelView.scaleFor(inner, height - insetBottom));
            if (getPaddingLeft() != insetLeft || getPaddingRight() != insetRight || getPaddingBottom() != foot)
                setPadding(insetLeft, 0, insetRight, foot);
        }
        applyPixelScale(width - getPaddingLeft() - getPaddingRight(),
                height - getPaddingTop() - getPaddingBottom());
        super.onMeasure(widthSpec, heightSpec);
    }

    /**
     * One whole factor for every pixel-drawn part, from the panel's size: x2
     * on the Thor's bottom screen (1240x1080 becomes 620x540 game pixels).
     */
    private void applyPixelScale(int width, int height) {
        if (width <= 0 || height <= 0) return;
        int scale = PixelView.scaleFor(width, height);
        if (scale == pixelScale) return;
        pixelScale = scale;
        tabStrip.setPixelScale(scale);
        home.setPixelScale(scale);
        team.setPixelScale(scale);
        summary.setPixelScale(scale);
        card.setPixelScale(scale);
        rules.setPixelScale(scale);
        dex.setPixelScale(scale);
        mapPage.setPixelScale(scale);
        note.setPixelScale(scale);
        battle.setPixelScale(scale);
        bagPage.setPixelScale(scale);
        FrameLayout.LayoutParams noteParams = (FrameLayout.LayoutParams) note.getLayoutParams();
        noteParams.height = NoteView.HEIGHT * scale;
        note.setLayoutParams(noteParams);
        LayoutParams params = (LayoutParams) tabStrip.getLayoutParams();
        params.height = TabStrip.HEIGHT * scale;
        tabStrip.setLayoutParams(params);
    }

    private void selectTab(int next, boolean notify) {
        if (battleMode && next != BATTLE) return;
        tab = battleMode ? BATTLE : (next == HOME || next == TEAM || next == MAP || next == BAG ? next : HOME);
        // Any change of tab, a tap on the open one included, leaves the screen over it.
        closeOverlay(false);
        for (int index = 0; index < pages.length; index++) pages[index].setVisibility(index == tab ? VISIBLE : GONE);
        tabStrip.setSelected(tab);
        team.setPanelFocus(panelFocus && tab == TEAM);
        battle.setPanelFocus(panelFocus && tab == BATTLE);
        home.setPanelFocus(panelFocus && tab == HOME);
        bagPage.setPanelFocus(panelFocus && tab == BAG);
        if (tab == MAP) renderMap();
        if (tab == BAG) renderBag();
        if (notify && actions != null) actions.selectSection(SECTIONS[tab], currentPocket, currentPage);
        updateActions();
    }

    /** "Datos" on a party member: its summary over Equipo, filled in when the game sends it. */
    private void openSummary(int slot) {
        if (tab != TEAM || battleMode) return;
        showOverlay(summary);
        summary.open(slot);
        summary.render(null, snapshot == null ? null : snapshot.party, connected);
        if (actions != null) actions.selectSection("summary", slot, 0);
    }

    /** Inicio's card entry: the trainer card over Inicio. */
    private void openCard() {
        if (tab != HOME || battleMode) return;
        showOverlay(card);
        card.open();
        card.render(null, connected);
        if (actions != null) actions.selectSection("card", 0, 0);
    }

    /**
     * For the screenshot bench: shows a page ("home", "team", "map", "bag")
     * or a screen over one ("summary:N", "card", "dex", "rules") as the
     * player would open it. Nothing here changes the game.
     */
    void bench(String name) {
        if (battleMode || name == null) return;
        String[] parts = name.split(":", 2);
        switch (parts[0]) {
            case "home": selectTab(HOME, true); break;
            case "team": selectTab(TEAM, true); break;
            case "map": selectTab(MAP, true); break;
            case "bag": selectTab(BAG, true); break;
            case "summary": {
                int slot = 0;
                try { if (parts.length > 1) slot = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
                selectTab(TEAM, true);
                if (snapshot != null && slot >= 0 && slot < snapshot.party.size()) openSummary(slot);
                break;
            }
            case "card": selectTab(HOME, true); openCard(); break;
            case "dex": selectTab(HOME, true); openDex(); break;
            case "rules": selectTab(HOME, true); openRules(); break;
            default: break;
        }
    }

    /**
     * For the screenshot bench: a key pressed and released, only inside the
     * read-only screens (summary, card, Pokédex, rules). Inicio, Equipo, Mapa
     * and Bolsa take no bench keys, so the bench can never choose an action.
     */
    void benchKey(int code) {
        if (overlay == null || !panelFocus) return;
        long now = android.os.SystemClock.uptimeMillis();
        handlePanelKey(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        handlePanelKey(new KeyEvent(now, now + 80, KeyEvent.ACTION_UP, code, 0));
    }

    /** Y on Inicio, or a tap on its status line: the challenge's rules over Inicio. */
    private void openRules() {
        if (tab != HOME || battleMode) return;
        showOverlay(rules);
        rules.open();
        rules.render(null, connected);
        if (actions != null) actions.selectSection("rules", 0, 0);
    }

    /** Inicio's Pokédex entry: the Pokédex over Inicio; it asks the game for what it shows. */
    private void openDex() {
        if (tab != HOME || battleMode) return;
        showOverlay(dex);
        dex.open();
    }

    private void showOverlay(View screen) {
        overlay = screen;
        screen.setVisibility(VISIBLE);
        pages[tab].setVisibility(GONE);
        team.setPanelFocus(false);
        home.setPanelFocus(false);
    }

    /** Back to the tab; {@code notify} asks the game for the tab's own section again. */
    private void closeOverlay(boolean notify) {
        if (overlay == null) return;
        overlay.setVisibility(GONE);
        overlay = null;
        pages[tab].setVisibility(VISIBLE);
        team.setPanelFocus(panelFocus && tab == TEAM);
        home.setPanelFocus(panelFocus && tab == HOME);
        if (notify && actions != null) actions.selectSection(SECTIONS[tab], currentPocket, currentPage);
    }

    private void setBattleMode(boolean enabled) {
        if (enabled == battleMode) return;
        if (enabled) beforeBattleTab = tab != BATTLE ? tab : HOME;
        battleMode = enabled;
        showTabs(enabled ? new int[]{BATTLE} : NAVIGATION);
        if (enabled) selectTab(BATTLE, false);
        else {
            activeBattleId = null;
            selectTab(beforeBattleTab, true);
        }
    }

    private void renderMap() {
        mapPage.render(snapshot == null ? null : snapshot.map, connected);
    }

    private void renderBag() {
        bagPage.render(snapshot == null ? null : snapshot.bag, snapshot == null ? null : snapshot.party, connected);
        currentPocket = bagPage.pocket();
        currentPage = bagPage.page();
    }

    private void openOriginalMenu(String menu) {
        if(!canAct("map".equals(menu)?"open_map":"open_bag")) { showActionResult("Este menú no se puede abrir ahora."); return; }
        sendAction(() -> actions.requestOpenGameMenu(menu, "bag".equals(menu) ? bagPage.pocket() : 0));
    }

    private void sendAction(Runnable action) {
        if (actions == null || actionPending || !ready()) return;
        try {
            action.run();
        } catch (RuntimeException failure) {
            setActionPending(false);
            showActionResult("No se pudo enviar la acción.");
        }
    }

    private boolean ready() { return connected&&snapshot!=null&&snapshot.explorationReady; }
    private boolean canAct(String capability) { return ready()&&!actionPending&&actions!=null&&snapshot.capabilities.contains(capability); }
    private void updateActions() {
        mapPage.setCanOpen(canAct("open_map"));
        mapPage.setCanFly(canAct("fly"));
        bagPage.setCanUse(canAct("use_item"));
        team.setCanReorder(canAct("reorder_party") && snapshot.party.size() > 1);
    }

    private boolean acceptKey(int key) { return key==KeyEvent.KEYCODE_BUTTON_A||key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER; }
    private boolean panelKey(int key) { return acceptKey(key)||key==KeyEvent.KEYCODE_BUTTON_B||key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE||key==KeyEvent.KEYCODE_BUTTON_X||key==KeyEvent.KEYCODE_BUTTON_Y||key==KeyEvent.KEYCODE_BUTTON_SELECT||key==KeyEvent.KEYCODE_BUTTON_L1||key==KeyEvent.KEYCODE_BUTTON_R1||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT; }
    private String clean(String value) { return value==null||value.trim().isEmpty()?null:value.trim(); }
    private void noDefaultHighlight(View view) { if(Build.VERSION.SDK_INT>=26)view.setDefaultFocusHighlightEnabled(false); }
    private int dp(int value) { return IndigoTheme.dp(getContext(),value); }
}
