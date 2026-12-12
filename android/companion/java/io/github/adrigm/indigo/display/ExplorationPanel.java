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
        /** The app's language changed while the panel was showing; called on the main thread. */
        void languageChanged();
    }

    public interface MapLoader {
        interface Callback {
            void loaded(Bitmap bitmap, int sourceWidth, int sourceHeight);
            void unavailable();
        }
        void load(ExplorationState.MapPosition position, Callback callback);
    }

    // Page indices; the tab bar shows them in NAVIGATION's order.
    private static final int TEAM = 0, MAP = 1, BAG = 2, BATTLE = 3, HOME = 4, MORE = 5, DEX = 6, SETTINGS = 7;
    /** The section each page asks the game for; Ajustes needs only what Inicio does. */
    private static final String[] SECTIONS = {"team", "map", "bag", "battle", "home", "more", "dex", "home"};
    /** Tab order for L2/R2 and the tab bar outside battle, as PokeDaisy lays it out. */
    private static final int[] NAVIGATION = {HOME, TEAM, DEX, MAP, BAG, MORE, SETTINGS};

    private final boolean embedded;
    private final Runnable toggleFocus;
    private final Actions actions;
    /** The language the game reported last, and when the setting was last read. */
    private String seenLanguage;
    private long languageCheckedAt;
    private int[] shownSections = NAVIGATION;
    private final StatusBar statusBar;
    private final TabBar tabBar;
    private final NoteView note;
    private final FrameLayout content;
    private final View[] pages = new View[8];
    private final TeamPage team;
    /** A party member's summary, over Equipo while it is open. */
    private final SummaryPage summary;
    /** The trainer card, over Inicio or Más while it is open. */
    private final CardPage card;
    /** The Nuzlocke challenge's rules, over Más while open. */
    private final RulesPage rules;
    private final DexPage dex;
    /** The screen open over the current tab (summary, card or rules), or null. */
    private View overlay;
    private final BattlePage battle;
    private final HomePage home;
    private final PauseMenuPage more;
    private final SettingsPage settings;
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
    private static final int FOOT = 4;
    private int insetLeft, insetRight, insetBottom;

    public ExplorationPanel(Context context, boolean embedded, Runnable close,
            Runnable toggleFocus, Actions actions) {
        super(context);
        this.embedded = embedded;
        this.toggleFocus = toggleFocus;
        this.actions = actions;
        setOrientation(VERTICAL);
        setBackgroundColor(DaisyStyle.NAVY_BOTTOM);
        setFocusable(false);
        noDefaultHighlight(this);

        // On its own screen the panel stays open: only over the game does it need a way back.
        statusBar = new StatusBar(context, toggleFocus != null, embedded && close != null,
                new StatusBar.Listener() {
                    @Override public void toggleFocus() { if (ExplorationPanel.this.toggleFocus != null) ExplorationPanel.this.toggleFocus.run(); }
                    @Override public void close() { if (close != null) close.run(); }
                });
        tabBar = new TabBar(context, section -> ExplorationPanel.this.selectTab(section, true));
        showTabs(NAVIGATION);
        addView(statusBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(28)));
        content = new FrameLayout(context);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        addView(tabBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(44)));

        team = new TeamPage(context, new TeamPage.Listener() {
            @Override public void reorder(List<String> memberIds) {
                if (canAct("reorder_party")) sendAction(() -> ExplorationPanel.this.actions.requestPartyOrder(memberIds));
                else showActionResult(Lang.t("Podrás cambiar el orden cuando vuelvas a moverte por el mapa.",
                        "You can change the order once you are back on the map."));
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
                // B at the Pokédex's first screen: back to the game, as on any other tab.
                if (ExplorationPanel.this.toggleFocus != null && panelFocus) ExplorationPanel.this.toggleFocus.run();
            }
        });
        pages[DEX] = dex;

        mapPage = new MapPage(context, new MapPage.Listener() {
            @Override public void openMap() { openOriginalMenu("map"); }
            @Override public void fly(int point) {
                if (point >= 0 && canAct("fly")) sendAction(() -> ExplorationPanel.this.actions.requestFly(point));
                else showActionResult(Lang.t("Podrás volar cuando vuelvas a moverte por el mapa.",
                        "You can fly once you are back on the map."));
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
                else showActionResult(Lang.t("Podrás usar objetos cuando vuelvas a moverte por el mapa.",
                        "You can use items once you are back on the map."));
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
        more = new PauseMenuPage(context, (entry, inGame) -> choosePauseEntry(entry, inGame));
        pages[MORE] = more;
        home = new HomePage(context, new HomePage.Listener() {
            @Override public void showMember(int slot) {
                selectTab(TEAM, true);
                openSummary(slot);
            }
            @Override public void showMap() { selectTab(MAP, true); }
            @Override public void showCard() { openCard(); }
            @Override public void choose(String id) { choosePauseEntry(id, false); }
        });
        pages[HOME] = home;
        settings = new SettingsPage(context);
        pages[SETTINGS] = settings;
        for (View page : pages)
            content.addView(page, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        for (View screen : new View[]{summary, card, rules}) {
            screen.setVisibility(GONE);
            content.addView(screen, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        note = new NoteView(context);
        content.addView(note, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(46), Gravity.BOTTOM));
        selectTab(HOME, false);
        updateActions();
    }

    /** A pause-menu entry from Más or Inicio's shortcuts: the panel's own screens, or the game's. */
    private void choosePauseEntry(String entry, boolean inGame) {
        if (PauseMenuPage.RULES.equals(entry)) openRules();
        else if (!inGame && "party".equals(entry)) selectTab(TEAM, true);
        else if (!inGame && "bag".equals(entry)) selectTab(BAG, true);
        else if (!inGame && "card".equals(entry)) openCard();
        else if (!inGame && "pokedex".equals(entry)) selectTab(DEX, true);
        else if (canAct("pause_menu")) sendAction(() -> this.actions.requestPauseMenu(entry));
        else showActionResult(Lang.t("El menú se puede usar cuando vuelvas a moverte por el mapa.",
                "The menu can be used once you are back on the map."));
    }

    /** The game's look for the pixel-drawn parts: fonts, frames, icons and menu sounds. */
    void setGameArt(GameArt art, MenuSounds sounds) {
        statusBar.setArt(art);
        tabBar.setArt(art);
        home.setArt(art);
        home.setSounds(sounds);
        more.setArt(art);
        more.setSounds(sounds);
        settings.setArt(art);
        settings.setSounds(sounds);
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
        shownSections = sections;
        String[] names = {Lang.t("EQUIPO", "TEAM"), Lang.t("MAPA", "MAP"), Lang.t("MOCHILA", "BAG"),
                Lang.t("COMBATE", "BATTLE"), TabBar.HOUSE, TabBar.GRID, "DEX", TabBar.GEAR};
        String[] labels = new String[sections.length];
        for (int i = 0; i < sections.length; i++) labels[i] = names[sections[i]];
        tabBar.setTabs(sections, labels);
    }

    /** The page's name in the status bar; null on Inicio, which shows the game's. */
    private static String title(int tab) {
        String[] titles = {Lang.t("EQUIPO", "TEAM"), Lang.t("MAPA", "MAP"), Lang.t("MOCHILA", "BAG"),
                Lang.t("COMBATE", "BATTLE"), null, Lang.t("MÁS", "MORE"), "POKÉDEX", Lang.t("AJUSTES", "SETTINGS")};
        return titles[tab];
    }

    /**
     * Follows the app's language: the game's own when it reports one, read
     * again every few seconds so a change in Ajustes reaches the panel too.
     * Returns true when the language changed.
     */
    private boolean languageChanged(String reported) {
        Lang.reportGame(reported);
        long now = android.os.SystemClock.uptimeMillis();
        if (Objects.equals(reported, seenLanguage) && now - languageCheckedAt < 3000) return false;
        seenLanguage = reported;
        languageCheckedAt = now;
        return reported != null
                ? GameSettings.setLanguage(getContext(), GameSettings.GAME_LANGUAGE, reported)
                : GameSettings.refreshLanguage(getContext());
    }

    /** Redraws the tabs, the status bar and every page after a change of language. */
    private void relabel() {
        int selected = tab;
        showTabs(shownSections);
        tabBar.setSelected(selected);
        statusBar.setTitle(title(selected));
        statusBar.redraw();
        for (View page : pages) if (page instanceof PixelView) ((PixelView) page).redraw();
        for (View page : new View[]{summary, card, rules, note}) if (page instanceof PixelView) ((PixelView) page).redraw();
    }

    /** B on the map: Inicio stands in for the pause menu, with the first entry selected. */
    public void showPauseMenu() {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(this::showPauseMenu); return; }
        if (battleMode) return;
        home.resetCursor();
        more.resetCursor();
        selectTab(HOME, true);
    }

    public void setMapLoader(MapLoader loader) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setMapLoader(loader)); return; }
        mapPage.setLoader(loader);
        home.setLoader(loader);
    }

    public void render(TeamSnapshot next, boolean connected) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> render(next, connected)); return; }
        boolean changedSession = snapshot != null && next != null && !Objects.equals(snapshot.sessionId, next.sessionId);
        boolean languageSwitched = next != null && languageChanged(next.language);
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
        if (tab == DEX) dex.render(next == null ? null : next.dex, connected);
        battle.render(next == null ? null : next.battle, next == null ? null : next.party, connected);
        boolean menuUsable = connected && next != null && next.explorationReady && next.capabilities.contains("pause_menu");
        more.render(next == null ? null : next.menu, menuUsable, connected,
                next != null && next.capabilities.contains("view_party"));
        home.render(next, connected, menuUsable);
        TrainerState trainer = home.trainer();
        if (trainer != null) statusBar.setMoney(trainer.money);
        else if (next != null && next.card != null && next.card.money != null) statusBar.setMoney(next.card.money);
        if (connected && next != null) {
            BattleState currentBattle = next.battle;
            boolean inBattle = currentBattle != null || "battle".equals(next.scene);
            if (currentBattle != null) activeBattleId = currentBattle.battleId;
            if (inBattle != battleMode) setBattleMode(inBattle);
        }
        if (tab == MAP) renderMap();
        if (tab == BAG) renderBag();
        updateActions();
        if (languageSwitched) {
            relabel();
            if (actions != null) actions.languageChanged();
        }
    }

    public void setPanelFocus(boolean focused) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setPanelFocus(focused)); return; }
        panelFocus = focused;
        statusBar.setPanelFocus(focused);
        tabBar.setPanelFocus(focused);
        pageFocus();
        setFocusable(focused);
        setFocusableInTouchMode(focused);
        if (focused) requestFocus();
    }

    public void setActionPending(boolean pending) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setActionPending(pending)); return; }
        actionPending = pending;
        battle.setActionPending(pending);
        if (pending) note.show(Lang.t("Aplicando…", "Applying…"), true);
        else if (Lang.t("Aplicando…", "Applying…").equals(note.message())) note.show(null, false);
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
        if (tab == DEX) return dex.back();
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
        if (key == KeyEvent.KEYCODE_BUTTON_L2 || key == KeyEvent.KEYCODE_BUTTON_R2
                || key == KeyEvent.KEYCODE_BUTTON_L1 || key == KeyEvent.KEYCODE_BUTTON_R1) {
            // L2 and R2 change tabs, as in PokeDaisy; L1 and R1 do too where they do not pass the controller back.
            if (battleMode) return true;
            if (event.getRepeatCount() == 0) {
                int position = 0;
                for (int i = 0; i < NAVIGATION.length; i++) if (NAVIGATION[i] == tab) position = i;
                boolean backwards = key == KeyEvent.KEYCODE_BUTTON_L1 || key == KeyEvent.KEYCODE_BUTTON_L2;
                int step = backwards ? NAVIGATION.length - 1 : 1;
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
        if (tab == DEX) return dex.handlePanelKey(event) || panelKey(key);
        if (tab == HOME) return home.handlePanelKey(event) || panelKey(key);
        if (tab == MORE) return more.handlePanelKey(event) || panelKey(key);
        if (tab == SETTINGS) return settings.handlePanelKey(event) || panelKey(key);
        if (tab == TEAM) return team.handlePanelKey(event) || panelKey(key);
        if (tab == MAP) {
            // The map takes the cross while it offers destinations; otherwise left and right change tabs.
            if (mapPage.handlePanelKey(event)) return true;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) selectTab(DEX, true);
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
        statusBar.setPixelScale(scale);
        tabBar.setPixelScale(scale);
        home.setPixelScale(scale);
        more.setPixelScale(scale);
        settings.setPixelScale(scale);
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
        LayoutParams params = (LayoutParams) statusBar.getLayoutParams();
        params.height = StatusBar.HEIGHT * scale;
        statusBar.setLayoutParams(params);
        LayoutParams tabs = (LayoutParams) tabBar.getLayoutParams();
        tabs.height = TabBar.HEIGHT * scale;
        tabBar.setLayoutParams(tabs);
    }

    private void selectTab(int next, boolean notify) {
        if (battleMode && next != BATTLE) return;
        boolean known = false;
        for (int section : NAVIGATION) known |= section == next;
        int previous = tab;
        tab = battleMode ? BATTLE : known ? next : HOME;
        // Any change of tab, a tap on the open one included, leaves the screen over it.
        closeOverlay(false);
        for (int index = 0; index < pages.length; index++) pages[index].setVisibility(index == tab ? VISIBLE : GONE);
        tabBar.setSelected(tab);
        statusBar.setTitle(title(tab));
        pageFocus();
        if (tab == MAP) renderMap();
        if (tab == BAG) renderBag();
        if (tab == DEX) {
            // The Pokédex asks the game for its own sections; it keeps its place while it stays open.
            if (previous != DEX || !notify) dex.open();
        } else if (notify && actions != null) actions.selectSection(SECTIONS[tab], currentPocket, currentPage);
        updateActions();
    }

    /** Hands the controller to the page on show, and to nothing under a screen open over it. */
    private void pageFocus() {
        boolean page = panelFocus && overlay == null;
        team.setPanelFocus(page && tab == TEAM);
        battle.setPanelFocus(panelFocus && tab == BATTLE);
        home.setPanelFocus(page && tab == HOME);
        more.setPanelFocus(page && tab == MORE);
        settings.setPanelFocus(page && tab == SETTINGS);
        bagPage.setPanelFocus(page && tab == BAG);
    }

    /** "Datos" on a party member: its summary over Equipo, filled in when the game sends it. */
    private void openSummary(int slot) {
        if (tab != TEAM || battleMode) return;
        showOverlay(summary);
        summary.open(slot);
        summary.render(null, snapshot == null ? null : snapshot.party, connected);
        if (actions != null) actions.selectSection("summary", slot, 0);
    }

    /** The trainer's box on Inicio, or the card entry in Más: the trainer card over the tab. */
    private void openCard() {
        if (tab != HOME && tab != MORE || battleMode) return;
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
            case "more": selectTab(MORE, true); break;
            case "settings": selectTab(SETTINGS, true); break;
            case "card": selectTab(HOME, true); openCard(); break;
            case "dex": selectTab(DEX, true); break;
            case "rules": selectTab(MORE, true); openRules(); break;
            default: break;
        }
    }

    /**
     * For the screenshot bench: a key pressed and released, only inside the
     * read-only screens (summary, card, Pokédex, rules). Inicio, Equipo, Mapa
     * and Bolsa take no bench keys, so the bench can never choose an action.
     */
    void benchKey(int code) {
        if ((overlay == null && tab != DEX) || !panelFocus) return;
        long now = android.os.SystemClock.uptimeMillis();
        handlePanelKey(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        handlePanelKey(new KeyEvent(now, now + 80, KeyEvent.ACTION_UP, code, 0));
    }

    /** Y on Más, or a tap on its status line: the challenge's rules over Más. */
    private void openRules() {
        if (tab != MORE || battleMode) return;
        showOverlay(rules);
        rules.open();
        rules.render(null, connected);
        if (actions != null) actions.selectSection("rules", 0, 0);
    }

    private void showOverlay(View screen) {
        overlay = screen;
        screen.setVisibility(VISIBLE);
        pages[tab].setVisibility(GONE);
        pageFocus();
    }

    /** Back to the tab; {@code notify} asks the game for the tab's own section again. */
    private void closeOverlay(boolean notify) {
        if (overlay == null) return;
        overlay.setVisibility(GONE);
        overlay = null;
        pages[tab].setVisibility(VISIBLE);
        pageFocus();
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
        if(!canAct("map".equals(menu)?"open_map":"open_bag")) { showActionResult(Lang.t("Este menú no se puede abrir ahora.", "This menu cannot be opened now.")); return; }
        sendAction(() -> actions.requestOpenGameMenu(menu, "bag".equals(menu) ? bagPage.pocket() : 0));
    }

    private void sendAction(Runnable action) {
        if (actions == null || actionPending || !ready()) return;
        try {
            action.run();
        } catch (RuntimeException failure) {
            setActionPending(false);
            showActionResult(Lang.t("No se pudo enviar la acción.", "The action could not be sent."));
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
    private boolean panelKey(int key) { return acceptKey(key)||key==KeyEvent.KEYCODE_BUTTON_B||key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE||key==KeyEvent.KEYCODE_BUTTON_X||key==KeyEvent.KEYCODE_BUTTON_Y||key==KeyEvent.KEYCODE_BUTTON_SELECT||key==KeyEvent.KEYCODE_BUTTON_L1||key==KeyEvent.KEYCODE_BUTTON_R1||key==KeyEvent.KEYCODE_BUTTON_L2||key==KeyEvent.KEYCODE_BUTTON_R2||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT; }
    private String clean(String value) { return value==null||value.trim().isEmpty()?null:value.trim(); }
    private void noDefaultHighlight(View view) { if(Build.VERSION.SDK_INT>=26)view.setDefaultFocusHighlightEnabled(false); }
    private int dp(int value) { return IndigoTheme.dp(getContext(),value); }
}
