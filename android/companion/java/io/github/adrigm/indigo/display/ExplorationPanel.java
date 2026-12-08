// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Native companion pages. All mutations are requests delegated to the game thread. */
public final class ExplorationPanel extends LinearLayout {
    public interface Actions {
        void selectSection(String tab, int pocket, int page);
        void requestOpenGameMenu(String menu);
        void requestUseItem(String itemId, String targetMemberId);
        void requestPartyOrder(List<String> memberIds);
        void requestBattleChoice(String token);
        void requestBattleCancel();
        void requestPauseMenu(String entry);
    }

    public interface MapLoader {
        interface Callback {
            void loaded(Bitmap bitmap, int sourceWidth, int sourceHeight);
            void unavailable();
        }
        void load(ExplorationState.MapPosition position, Callback callback);
    }

    private static final int BACKGROUND = IndigoTheme.BACKGROUND;
    private static final int SURFACE = IndigoTheme.SURFACE;
    private static final int BORDER = IndigoTheme.BORDER;
    private static final int TEXT = IndigoTheme.TEXT;
    private static final int MUTED = IndigoTheme.MUTED;
    private static final int ACCENT = IndigoTheme.RED;
    private static final int SELECTED = IndigoTheme.SELECTED;
    // Page indices. HOME is drawn first in the header; the others keep their old positions.
    private static final int TEAM = 0, MAP = 1, BAG = 2, BATTLE = 3, HOME = 4;
    private static final String[] SECTIONS = {"team", "map", "bag", "battle", "home"};
    /** Tab order for L/R and the header, outside battle. */
    private static final int[] NAVIGATION = {HOME, TEAM, MAP, BAG};
    private static final int ITEMS = 0, FILTERS = 1, DETAILS = 2, PAGES = 3;

    private final boolean embedded;
    private final Runnable toggleFocus;
    private final Actions actions;
    private static final String[] TAB_NAMES = {"Equipo", "Mapa", "Bolsa", "Combate", "Inicio"};
    private final TabStrip tabStrip;
    private final TextView feedback;
    private final FrameLayout content;
    private final View[] pages = new View[5];
    private final PartyPanel party;
    private final BattlePanel battle;
    private final PauseMenuPage home;
    private final ScrollView mapScroll;
    private final RegionalMapView regionalMap;
    private final TextView mapArea;
    private final TextView mapRegion;
    private final TextView mapStatus;
    private final Button mapOpen;
    private final LinearLayout pocketStrip;
    private final HorizontalScrollView pocketScroll;
    private final List<Button> pocketButtons = new ArrayList<>();
    private final List<PocketChoice> pocketChoices = new ArrayList<>();
    private final ListView bagList;
    private final ItemAdapter itemAdapter = new ItemAdapter();
    private final ArrayList<ExplorationState.Item> items = new ArrayList<>();
    private final TextView bagEmpty;
    private final TextView itemName;
    private final TextView itemQuantity;
    private final TextView itemDescription;
    private final ScrollView descriptionScroll;
    private final Button useButton;
    private final Button bagOpen;
    private final Button previousPage;
    private final Button nextPage;
    private final TextView pageNumber;
    private final LinearLayout pageControls;
    private final LinearLayout itemDetails;
    private final LinearLayout promptOverlay;
    private final TextView promptTitle;
    private final LinearLayout promptBody;
    private final ScrollView promptScroll;
    private final Button promptConfirm;
    private final Button promptCancel;
    private final HashSet<Integer> heldKeys = new HashSet<>();
    private final ArrayList<TeamSnapshot.Member> orderedParty = new ArrayList<>();
    private TeamSnapshot snapshot;
    private boolean connected;
    private boolean panelFocus;
    private boolean actionPending;
    private int tab;
    private int selectedItem;
    private String selectedItemId;
    private int bagZone = ITEMS;
    private int pocketCursor;
    private int pageCursor;
    private int currentPocket;
    private int currentPage;
    private int currentPageCount = 1;
    private MapLoader mapLoader;
    private String mapKey;
    private long mapGeneration;
    private boolean mapLoading;
    private Runnable promptAction;
    private boolean confirmSelected = true;
    private boolean ordering;
    private int orderCursor;
    private String activeBattleId;
    private int beforeBattleTab;
    private boolean battleMode;
    private GameArt art;
    private MenuSounds sounds;
    private int pixelScale;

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

        tabStrip = new TabStrip(context, embedded ? "Volver" : "Cerrar", toggleFocus != null, close != null,
                new TabStrip.Listener() {
                    @Override public void selectTab(int section) { ExplorationPanel.this.selectTab(section, true); }
                    @Override public void toggleFocus() { if (ExplorationPanel.this.toggleFocus != null) ExplorationPanel.this.toggleFocus.run(); }
                    @Override public void close() { if (close != null) close.run(); }
                });
        showTabs(NAVIGATION);
        addView(tabStrip, new LayoutParams(LayoutParams.MATCH_PARENT, dp(46)));
        content = new FrameLayout(context);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout teamPage = column();
        party = new PartyPanel(context, embedded, close, toggleFocus);
        party.setHeaderVisible(false);
        teamPage.addView(party, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        pages[TEAM] = teamPage;

        mapScroll = new ScrollView(context);
        mapScroll.setFillViewport(true);
        mapScroll.setFocusable(false);
        LinearLayout mapPage = column();
        mapPage.setPadding(dp(10), dp(9), dp(10), dp(9));
        mapArea = text("Mapa regional", 19, TEXT, true);
        mapPage.addView(mapArea);
        mapRegion = text("Esperando ubicación…", 12, MUTED, false);
        mapPage.addView(mapRegion, full(4));
        regionalMap = new RegionalMapView(context);
        mapPage.addView(regionalMap, new LayoutParams(LayoutParams.MATCH_PARENT, dp(218)));
        mapStatus = text("Esperando al juego…", 12, MUTED, false);
        mapPage.addView(mapStatus, full(6));
        mapOpen = button("Abrir mapa", false);
        mapOpen.setOnClickListener(v -> openOriginalMenu("map"));
        mapPage.addView(mapOpen, full(10));
        mapScroll.addView(mapPage, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        pages[MAP] = mapScroll;

        LinearLayout bagPage = column();
        pocketScroll = new HorizontalScrollView(context);
        pocketScroll.setHorizontalScrollBarEnabled(false);
        pocketScroll.setFocusable(false);
        pocketStrip = row();
        pocketScroll.addView(pocketStrip, new HorizontalScrollView.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        bagPage.addView(pocketScroll, new LayoutParams(LayoutParams.MATCH_PARENT, dp(39)));
        LinearLayout bagBody = row();
        LayoutParams bagBodyParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        bagBodyParams.topMargin = dp(7);
        bagPage.addView(bagBody, bagBodyParams);
        FrameLayout itemListFrame = new FrameLayout(context);
        bagBody.addView(itemListFrame, new LayoutParams(0, LayoutParams.MATCH_PARENT, 0.46f));
        bagList = new ListView(context);
        bagList.setDividerHeight(dp(4));
        bagList.setFocusable(false);
        bagList.setAdapter(itemAdapter);
        bagList.setOnItemClickListener((parent, view, position, id) -> selectItem(position));
        itemListFrame.addView(bagList, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        bagEmpty = text("Cargando…", 14, MUTED, false);
        bagEmpty.setGravity(Gravity.CENTER);
        bagEmpty.setPadding(dp(10), dp(10), dp(10), dp(10));
        itemListFrame.addView(bagEmpty, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        itemDetails = column();
        itemDetails.setPadding(dp(12), dp(11), dp(12), dp(11));
        itemDetails.setBackground(shape(SURFACE, BORDER, 1));
        LayoutParams detailsParams = new LayoutParams(0, LayoutParams.MATCH_PARENT, 0.54f);
        detailsParams.leftMargin = dp(8);
        bagBody.addView(itemDetails, detailsParams);
        itemName = text("", 17, TEXT, true);
        itemName.setMaxLines(2);
        itemName.setEllipsize(TextUtils.TruncateAt.END);
        itemDetails.addView(itemName);
        itemQuantity = text("", 12, ACCENT, true);
        itemDetails.addView(itemQuantity, full(5));
        descriptionScroll = new ScrollView(context);
        descriptionScroll.setFocusable(false);
        itemDescription = text("", 13, MUTED, false);
        descriptionScroll.addView(itemDescription);
        LayoutParams descriptionParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        descriptionParams.topMargin = dp(10);
        itemDetails.addView(descriptionScroll, descriptionParams);
        useButton = button("Usar", true);
        useButton.setOnClickListener(v -> confirmUseItem());
        itemDetails.addView(useButton, full(8));
        bagOpen = button("Abrir bolsa", false);
        bagOpen.setOnClickListener(v -> openOriginalMenu("bag"));
        itemDetails.addView(bagOpen, full(6));

        pageControls = row();
        pageControls.setGravity(Gravity.CENTER_VERTICAL);
        previousPage = button("← Anterior", false);
        previousPage.setOnClickListener(v -> requestPage(-1));
        nextPage = button("Siguiente →", false);
        nextPage.setOnClickListener(v -> requestPage(1));
        pageNumber = text("", 12, MUTED, true);
        pageNumber.setGravity(Gravity.CENTER);
        pageControls.addView(previousPage, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)));
        pageControls.addView(pageNumber, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        pageControls.addView(nextPage, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)));
        bagPage.addView(pageControls, full(7));
        pages[BAG] = bagPage;
        battle = new BattlePanel(context, new BattlePanel.Actions() {
            @Override public void requestBattleChoice(String token) {
                if (ExplorationPanel.this.actions != null && !actionPending) ExplorationPanel.this.actions.requestBattleChoice(token);
            }
            @Override public void requestBattleCancel() {
                if (ExplorationPanel.this.actions != null && !actionPending) ExplorationPanel.this.actions.requestBattleCancel();
            }
        });
        pages[BATTLE] = battle;
        home = new PauseMenuPage(context, entry -> {
            if (canAct("pause_menu")) sendAction(() -> this.actions.requestPauseMenu(entry));
            else showActionResult("El menú se puede usar cuando vuelvas a moverte por el mapa.");
        });
        pages[HOME] = home;
        for (View page : pages) {
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
            // Pages not yet drawn in game pixels keep the margin the panel used to give them.
            if (!(page instanceof PixelView)) params.setMargins(dp(12), dp(8), dp(12), dp(4));
            content.addView(page, params);
        }

        promptOverlay = column();
        promptOverlay.setPadding(dp(15), dp(13), dp(15), dp(13));
        promptOverlay.setBackground(shape(SURFACE, TEXT, 2));
        promptOverlay.setClickable(true);
        FrameLayout.LayoutParams promptParams = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        promptParams.setMargins(dp(10), dp(8), dp(10), dp(8));
        content.addView(promptOverlay, promptParams);
        promptTitle = text("Confirmar", 19, TEXT, true);
        promptOverlay.addView(promptTitle);
        promptScroll = new ScrollView(context);
        promptScroll.setFocusable(false);
        promptBody = column();
        promptScroll.addView(promptBody);
        LayoutParams promptBodyParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        promptBodyParams.topMargin = dp(10);
        promptOverlay.addView(promptScroll, promptBodyParams);
        LinearLayout promptButtons = row();
        promptConfirm = button("Confirmar", true);
        promptConfirm.setOnClickListener(v -> confirmPrompt());
        promptCancel = button("Cancelar", false);
        promptCancel.setOnClickListener(v -> dismissPrompt());
        promptButtons.addView(promptConfirm, new LayoutParams(0, dp(42), 1));
        LayoutParams cancelParams = new LayoutParams(0, dp(42), 1);
        cancelParams.leftMargin = dp(8);
        promptButtons.addView(promptCancel, cancelParams);
        promptOverlay.addView(promptButtons, full(10));
        promptOverlay.setVisibility(GONE);

        feedback = text("", 12, MUTED, false);
        feedback.setMaxLines(2);
        feedback.setEllipsize(TextUtils.TruncateAt.END);
        feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(GONE);
        LayoutParams feedbackParams = full(6);
        feedbackParams.setMargins(dp(12), dp(4), dp(12), dp(8));
        addView(feedback, feedbackParams);
        selectTab(HOME, false);
        updateActions();
    }

    public void setIconLoader(PartyPanel.IconLoader loader) { party.setIconLoader(loader); }

    /** The game's look for the pixel-drawn parts: fonts, frames, icons and menu sounds. */
    void setGameArt(GameArt art, MenuSounds sounds) {
        tabStrip.setArt(art);
        home.setArt(art);
        home.setSounds(sounds);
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
        dismissPrompt();
        home.resetCursor();
        selectTab(HOME, true);
    }

    public void setMapLoader(MapLoader loader) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setMapLoader(loader)); return; }
        mapLoader = loader;
        mapKey = null;
        mapGeneration++;
        if (tab == MAP) renderMap();
    }

    public void render(TeamSnapshot next, boolean connected) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> render(next, connected)); return; }
        boolean changedSession = snapshot != null && next != null && !Objects.equals(snapshot.sessionId, next.sessionId);
        snapshot = next;
        this.connected = connected;
        if (changedSession) { dismissPrompt(); selectedItemId = null; mapKey = null; mapGeneration++; }
        if ((!connected || !ready()) && promptOverlay.getVisibility() == VISIBLE) dismissPrompt();
        if (next != null) {
            if (art != null) art.setMenuSkin(next.menuSkin);
            if (sounds != null && next.seVolume >= 0) sounds.setGameVolume(next.seVolume);
        }
        party.render(next, connected);
        battle.render(next == null ? null : next.battle, connected);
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
        party.setPanelFocus(focused && tab == TEAM);
        battle.setPanelFocus(focused && tab == BATTLE);
        home.setPanelFocus(focused && tab == HOME);
        setFocusable(focused);
        setFocusableInTouchMode(focused);
        if (focused && tab != TEAM) requestFocus();
        updateNavigationStyle();
    }

    public void setActionPending(boolean pending) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setActionPending(pending)); return; }
        actionPending = pending;
        battle.setActionPending(pending);
        if (pending) showActionResult("Aplicando…");
        updateActions();
    }

    public void showActionResult(String localizedMessage) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> showActionResult(localizedMessage)); return; }
        String value = clean(localizedMessage);
        feedback.setText(value == null ? "" : value);
        feedback.setVisibility(value == null ? GONE : VISIBLE);
    }

    /** Returns true only if there was an inline prompt to dismiss. */
    public boolean dismissPrompt() {
        if (promptOverlay.getVisibility() != VISIBLE) return false;
        promptOverlay.setVisibility(GONE);
        promptAction = null;
        ordering = false;
        orderedParty.clear();
        updateNavigationStyle();
        return true;
    }

    public boolean handleBattleCancel() {
        return tab == BATTLE && battle.handleBattleCancel();
    }

    public boolean handlePanelKey(KeyEvent event) {
        if (event == null) return false;
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean childHandled = party.handlePanelKey(event);
            boolean battleHandled = battle.handlePanelKey(event);
            return heldKeys.remove(key) || childHandled || battleHandled || (panelFocus && panelKey(key));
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
            if (event.getRepeatCount() == 0 && !dismissPrompt() && !handleBattleCancel() && toggleFocus != null) toggleFocus.run();
            return true;
        }
        if (promptOverlay.getVisibility() == VISIBLE) { handlePromptKey(event); return true; }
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
        if (tab == HOME) return home.handlePanelKey(event) || panelKey(key);
        if (key == KeyEvent.KEYCODE_BUTTON_X) {
            if (event.getRepeatCount() == 0) { if (tab == TEAM) openPartyOrder(); else openOriginalMenu(tab == MAP ? "map" : "bag"); }
            return true;
        }
        if (tab == TEAM) return party.handlePanelKey(event) || panelKey(key);
        if (tab == MAP) {
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) mapScroll.smoothScrollBy(0, dp(45) * (key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1));
            else if (key == KeyEvent.KEYCODE_DPAD_LEFT) selectTab(TEAM, true);
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) selectTab(BAG, true);
            else if (acceptKey(key) && event.getRepeatCount() == 0) openOriginalMenu("map");
        } else handleBagKey(event);
        return true;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (embedded && MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
            int height = Math.min(dp(440), Math.max(dp(240), getResources().getDisplayMetrics().heightPixels - dp(36)));
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) height = Math.min(height, MeasureSpec.getSize(heightSpec));
            heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        }
        applyPixelScale(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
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
        LayoutParams params = (LayoutParams) tabStrip.getLayoutParams();
        params.height = TabStrip.HEIGHT * scale;
        tabStrip.setLayoutParams(params);
    }

    private void selectTab(int next, boolean notify) {
        if (battleMode && next != BATTLE) return;
        dismissPrompt();
        tab = battleMode ? BATTLE : (next == HOME || next == TEAM || next == MAP || next == BAG ? next : HOME);
        for (int index = 0; index < pages.length; index++) pages[index].setVisibility(index == tab ? VISIBLE : GONE);
        tabStrip.setSelected(tab);
        party.setPanelFocus(panelFocus && tab == TEAM);
        battle.setPanelFocus(panelFocus && tab == BATTLE);
        home.setPanelFocus(panelFocus && tab == HOME);
        if (tab == MAP) renderMap();
        if (tab == BAG) renderBag();
        if (notify && actions != null) actions.selectSection(SECTIONS[tab], currentPocket, currentPage);
        updateActions();
        updateNavigationStyle();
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
        ExplorationState.MapPosition position = snapshot == null ? null : snapshot.map;
        if (!connected || position == null) {
            mapArea.setText("");
            mapRegion.setText(!connected ? "En pausa" : "");
            mapStatus.setText(!connected ? "Reanuda la partida." : "Abre una partida.");
            regionalMap.setVisibility(GONE);
            return;
        }
        mapArea.setText(fallback(position.area, "Ubicación actual"));
        mapRegion.setText(fallback(position.region, ""));
        regionalMap.setPin(position.iconX, position.iconY);
        if (clean(position.imagePath) == null) {
            mapGeneration++;
            mapKey = null;
            regionalMap.setImage(null, 0, 0);
            regionalMap.setVisibility(GONE);
            mapStatus.setText(position.mapUnlocked
                    ? "Mapa no disponible en esta zona."
                    : "Necesitas el mapa o la Pokégear.");
            return;
        }
        regionalMap.setVisibility(VISIBLE);
        String key = mapIdentity(position);
        if (!key.equals(mapKey)) {
            mapKey = key;
            final long generation = ++mapGeneration;
            regionalMap.setImage(null,0,0);
            mapLoading = true;
            mapStatus.setText("Cargando mapa…");
            if (mapLoader == null) { mapLoading = false; mapStatus.setText("Mapa aún no disponible."); return; }
            mapLoader.load(position, new MapLoader.Callback() {
                @Override public void loaded(Bitmap bitmap, int width, int height) {
                    post(() -> {
                        if (generation != mapGeneration) return;
                        mapLoading = false;
                        regionalMap.setImage(bitmap,width,height);
                        updateMapStatus();
                    });
                }
                @Override public void unavailable() {
                    post(() -> { if (generation == mapGeneration) { mapLoading=false; regionalMap.setImage(null,0,0); updateMapStatus(); } });
                }
            });
        } else updateMapStatus();
    }

    private void updateMapStatus() {
        mapStatus.setText(mapLoading ? "Cargando…" : !regionalMap.hasImage() ? "Mapa no disponible." : regionalMap.hasPosition() ? "" : "Sin posición regional.");
    }

    private String mapIdentity(ExplorationState.MapPosition position) {
        StringBuilder key = new StringBuilder(position.imagePath).append('|').append(position.regionId);
        if (position.overlays != null) for (ExplorationState.Overlay overlay : position.overlays) key.append('|').append(overlay.imagePath).append(':').append(overlay.x).append(':').append(overlay.y);
        return key.toString();
    }

    private void renderBag() {
        ExplorationState.Bag bag = snapshot == null ? null : snapshot.bag;
        String oldId = selectedItemId;
        items.clear();
        if (connected && bag != null) {
            currentPocket=bag.pocket; currentPage=bag.page; currentPageCount=bag.pageCount;
            items.addAll(bag.items);
            rebuildPockets(bag);
        }
        selectedItem = 0;
        for (int index=0; index<items.size(); index++) if (Objects.equals(items.get(index).id,oldId)) selectedItem=index;
        selectedItemId=items.isEmpty()?null:items.get(selectedItem).id;
        bagEmpty.setText(!connected ? "En pausa" : bag == null ? "Cargando…" : "Sin objetos");
        bagEmpty.setVisibility(items.isEmpty()?VISIBLE:GONE);
        bagList.setVisibility(items.isEmpty()?GONE:VISIBLE);
        itemAdapter.notifyDataSetChanged();
        pageNumber.setText((currentPage+1)+" / "+Math.max(1,currentPageCount));
        bindItemDetail();
        updateNavigationStyle();
    }

    private void rebuildPockets(ExplorationState.Bag bag) {
        StringBuilder signature=new StringBuilder();
        for(ExplorationState.Pocket pocket:bag.pockets) signature.append(pocket.id).append(':').append(pocket.name).append('|');
        if (!signature.toString().equals(pocketStrip.getTag())) {
            pocketStrip.setTag(signature.toString()); pocketStrip.removeAllViews(); pocketButtons.clear(); pocketChoices.clear();
            pocketChoices.add(new PocketChoice(0,"Todo"));
            for(ExplorationState.Pocket pocket:bag.pockets) pocketChoices.add(new PocketChoice(pocket.id,pocket.name));
            for(int index=0;index<pocketChoices.size();index++) {
                final int choice=index;
                Button button=button(pocketChoices.get(index).name,false);
                button.setOnClickListener(v -> requestPocket(choice));
                LayoutParams params=new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT); params.rightMargin=dp(5);
                pocketStrip.addView(button,params); pocketButtons.add(button);
            }
        }
        for(int index=0;index<pocketChoices.size();index++) if(pocketChoices.get(index).id==bag.pocket) pocketCursor=index;
    }

    private void selectItem(int position) {
        if(position<0||position>=items.size()) return;
        selectedItem=position; selectedItemId=items.get(position).id; bagZone=ITEMS;
        itemAdapter.notifyDataSetChanged(); bindItemDetail(); updateNavigationStyle();
        bagList.smoothScrollToPosition(position);
        descriptionScroll.scrollTo(0,0);
    }

    private void bindItemDetail() {
        ExplorationState.Item item=selectedBagItem();
        itemName.setText(item==null?"":item.name);
        itemQuantity.setText(item==null?"":"× "+item.quantity);
        itemDescription.setText(item==null?"":item.description);
        useButton.setText(item!=null&&!item.usable?"No disponible":"Usar");
        updateActions();
    }

    private void requestPocket(int choice) {
        if(actions==null||choice<0||choice>=pocketChoices.size()||!connected) return;
        pocketCursor=choice; bagZone=FILTERS; updateNavigationStyle();
        actions.selectSection("bag",pocketChoices.get(choice).id,0);
    }

    private void requestPage(int direction) {
        int next=currentPage+direction;
        if(actions==null||!connected||next<0||next>=currentPageCount) return;
        actions.selectSection("bag",currentPocket,next);
    }

    private void handleBagKey(KeyEvent event) {
        int key=event.getKeyCode();
        if(bagZone==FILTERS) {
            if(key==KeyEvent.KEYCODE_DPAD_LEFT) pocketCursor=Math.max(0,pocketCursor-1);
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT) pocketCursor=Math.min(pocketChoices.size()-1,pocketCursor+1);
            else if(key==KeyEvent.KEYCODE_DPAD_DOWN) bagZone=ITEMS;
            else if(acceptKey(key)&&event.getRepeatCount()==0) requestPocket(pocketCursor);
            if(pocketCursor>=0&&pocketCursor<pocketButtons.size()) pocketButtons.get(pocketCursor).requestRectangleOnScreen(new android.graphics.Rect(0,0,pocketButtons.get(pocketCursor).getWidth(),pocketButtons.get(pocketCursor).getHeight()),false);
        } else if(bagZone==DETAILS) {
            if(key==KeyEvent.KEYCODE_DPAD_LEFT) bagZone=ITEMS;
            else if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN) descriptionScroll.smoothScrollBy(0,dp(40)*(key==KeyEvent.KEYCODE_DPAD_UP?-1:1));
            else if(acceptKey(key)&&event.getRepeatCount()==0) confirmUseItem();
        } else if(bagZone==PAGES) {
            if(key==KeyEvent.KEYCODE_DPAD_LEFT) pageCursor=0;
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT) pageCursor=1;
            else if(key==KeyEvent.KEYCODE_DPAD_UP) bagZone=ITEMS;
            else if(key==KeyEvent.KEYCODE_DPAD_DOWN) bagZone=DETAILS;
            else if(acceptKey(key)&&event.getRepeatCount()==0) requestPage(pageCursor==0?-1:1);
        } else {
            if(key==KeyEvent.KEYCODE_DPAD_UP) { if(selectedItem>0) selectItem(selectedItem-1); else bagZone=FILTERS; }
            else if(key==KeyEvent.KEYCODE_DPAD_DOWN) { if(selectedItem<items.size()-1) selectItem(selectedItem+1); else bagZone=PAGES; }
            else if(key==KeyEvent.KEYCODE_DPAD_LEFT) bagZone=FILTERS;
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT) bagZone=DETAILS;
            else if(acceptKey(key)&&event.getRepeatCount()==0) confirmUseItem();
        }
        updateNavigationStyle();
    }

    private void confirmUseItem() {
        ExplorationState.Item item=selectedBagItem();
        if(!canUse(item)) { showActionResult("Este objeto no se puede usar ahora."); return; }
        final String itemId=item.id;
        showPrompt("Usar objeto", "¿Quieres usar «" + item.name + "»?\n\nDisponibles: " + item.quantity, () -> {
            ExplorationState.Item current = selectedBagItem();
            if (current != null && itemId.equals(current.id) && canUse(current)) {
                sendAction(() -> actions.requestUseItem(itemId, null));
            } else {
                showActionResult("La bolsa cambió. Vuelve a elegir el objeto.");
            }
        });
    }

    private void openOriginalMenu(String menu) {
        if(!canAct("map".equals(menu)?"open_map":"open_bag")) { showActionResult("Este menú no se puede abrir ahora."); return; }
        sendAction(() -> actions.requestOpenGameMenu(menu));
    }

    private void openPartyOrder() {
        if(!canAct("reorder_party")||snapshot.party.size()<2) { showActionResult("No se puede cambiar el orden ahora."); return; }
        orderedParty.clear(); orderedParty.addAll(snapshot.party); orderCursor=0;
        ordering=true; promptAction=() -> {
            if(!canAct("reorder_party")) return;
            ArrayList<String> ids=new ArrayList<>();
            for(TeamSnapshot.Member member:orderedParty) ids.add(member.id);
            sendAction(() -> actions.requestPartyOrder(Collections.unmodifiableList(ids)));
        };
        promptTitle.setText("Ordenar equipo"); promptConfirm.setText("Aplicar orden");
        confirmSelected=true; promptOverlay.setVisibility(VISIBLE);
        rebuildOrderPrompt(); updatePromptStyle(); updateActions();
    }

    private void rebuildOrderPrompt() {
        promptBody.removeAllViews();
        for(int index=0;index<orderedParty.size();index++) {
            final int slot=index;
            Button label=button((index+1)+". "+orderedParty.get(index).name,false);
            label.setActivated(index==orderCursor);
            label.setOnClickListener(v -> { orderCursor=slot; rebuildOrderPrompt(); });
            promptBody.addView(label,full(5));
        }
        LinearLayout moveButtons=row();
        Button moveUp=button("↑ Subir",false);
        moveUp.setEnabled(orderCursor>0);
        moveUp.setOnClickListener(v -> moveOrderedMember(-1));
        Button moveDown=button("Bajar ↓",false);
        moveDown.setEnabled(orderCursor+1<orderedParty.size());
        moveDown.setOnClickListener(v -> moveOrderedMember(1));
        moveButtons.addView(moveUp,new LayoutParams(0,dp(40),1));
        LayoutParams downParams=new LayoutParams(0,dp(40),1); downParams.leftMargin=dp(7);
        moveButtons.addView(moveDown,downParams);
        promptBody.addView(moveButtons,full(8));
        if(orderCursor<promptBody.getChildCount()) promptBody.getChildAt(orderCursor).requestRectangleOnScreen(new android.graphics.Rect(0,0,promptBody.getChildAt(orderCursor).getWidth(),promptBody.getChildAt(orderCursor).getHeight()),false);
    }

    private void showPrompt(String title,String message,Runnable action) {
        ordering=false; promptAction=action; confirmSelected=true;
        promptTitle.setText(title); promptBody.removeAllViews(); promptBody.addView(text(message,15,TEXT,false));
        promptConfirm.setText("Confirmar"); promptOverlay.setVisibility(VISIBLE); promptScroll.scrollTo(0,0); updatePromptStyle(); updateActions();
    }

    private void moveOrderedMember(int direction) {
        int next=orderCursor+direction;
        if(next>=0&&next<orderedParty.size()) { Collections.swap(orderedParty,orderCursor,next); orderCursor=next; rebuildOrderPrompt(); }
    }

    private void handlePromptKey(KeyEvent event) {
        int key=event.getKeyCode();
        if(ordering) {
            if(key==KeyEvent.KEYCODE_DPAD_UP) orderCursor=Math.max(0,orderCursor-1);
            else if(key==KeyEvent.KEYCODE_DPAD_DOWN) orderCursor=Math.min(orderedParty.size()-1,orderCursor+1);
            else if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT) {
                int next=orderCursor+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                if(next>=0&&next<orderedParty.size()) { Collections.swap(orderedParty,orderCursor,next); orderCursor=next; }
            } else if(acceptKey(key)&&event.getRepeatCount()==0) { confirmPrompt(); return; }
            rebuildOrderPrompt();
        } else {
            if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_UP) confirmSelected=true;
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT||key==KeyEvent.KEYCODE_DPAD_DOWN) confirmSelected=false;
            else if(acceptKey(key)&&event.getRepeatCount()==0) { if(confirmSelected) confirmPrompt(); else dismissPrompt(); }
            updatePromptStyle();
        }
    }

    private void confirmPrompt() {
        if(actionPending||!ready()||promptAction==null) return;
        Runnable action=promptAction;
        // Reorder callbacks read the private draft, so run before clearing it.
        action.run(); dismissPrompt();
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
    private boolean canUse(ExplorationState.Item item) { return canAct("use_item")&&item!=null&&item.quantity>0&&item.usable; }
    private ExplorationState.Item selectedBagItem() { return selectedItem>=0&&selectedItem<items.size()?items.get(selectedItem):null; }

    private void updateActions() {
        mapOpen.setEnabled(canAct("open_map")); bagOpen.setEnabled(canAct("open_bag")); useButton.setEnabled(canUse(selectedBagItem()));
        previousPage.setEnabled(connected&&actions!=null&&currentPage>0);
        nextPage.setEnabled(connected&&actions!=null&&currentPage+1<currentPageCount);
        promptConfirm.setEnabled(ready()&&!actionPending&&promptAction!=null);
    }

    private void updateNavigationStyle() {
        for(int index=0;index<pocketButtons.size();index++) { Button button=pocketButtons.get(index); button.setSelected(pocketChoices.get(index).id==currentPocket); button.setActivated(panelFocus&&tab==BAG&&bagZone==FILTERS&&index==pocketCursor); }
        itemDetails.setBackground(shape(SURFACE,panelFocus&&tab==BAG&&bagZone==DETAILS?ACCENT:BORDER,panelFocus&&tab==BAG&&bagZone==DETAILS?2:1));
        previousPage.setActivated(panelFocus&&tab==BAG&&bagZone==PAGES&&pageCursor==0);
        nextPage.setActivated(panelFocus&&tab==BAG&&bagZone==PAGES&&pageCursor==1);
        itemAdapter.notifyDataSetChanged();
        updatePromptStyle();
    }

    private void updatePromptStyle() { promptConfirm.setActivated(panelFocus&&confirmSelected); promptCancel.setActivated(panelFocus&&!confirmSelected); }
    private boolean acceptKey(int key) { return key==KeyEvent.KEYCODE_BUTTON_A||key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER; }
    private boolean panelKey(int key) { return acceptKey(key)||key==KeyEvent.KEYCODE_BUTTON_B||key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE||key==KeyEvent.KEYCODE_BUTTON_X||key==KeyEvent.KEYCODE_BUTTON_SELECT||key==KeyEvent.KEYCODE_BUTTON_L1||key==KeyEvent.KEYCODE_BUTTON_R1||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT; }
    private String clean(String value) { return value==null||value.trim().isEmpty()?null:value.trim(); }
    private String fallback(String value,String other) { return clean(value)==null?other:value; }
    private LinearLayout row() { LinearLayout view=new LinearLayout(getContext()); view.setOrientation(HORIZONTAL); return view; }
    private LinearLayout column() { LinearLayout view=new LinearLayout(getContext()); view.setOrientation(VERTICAL); return view; }
    private TextView text(String value,int sp,int color,boolean bold) { return IndigoTheme.text(getContext(),value,sp,color,bold); }
    private LayoutParams full(int margin) { LayoutParams params=new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT); params.topMargin=dp(margin); return params; }
    private GradientDrawable shape(int fill,int border,int stroke) { return IndigoTheme.shape(getContext(),fill,border,stroke); }
    private Button button(String label, boolean primary) {
        Button view = new Button(getContext());
        view.setText(label);
        view.setTextSize(12);
        view.setAllCaps(false);
        int[] disabled = {-android.R.attr.state_enabled};
        view.setTextColor(new ColorStateList(new int[][]{disabled, {}},
                new int[]{MUTED, primary ? BACKGROUND : TEXT}));
        view.setMinHeight(0);
        view.setMinimumHeight(0);
        view.setMinWidth(dp(48));
        view.setMinimumWidth(dp(48));
        view.setPadding(dp(9), dp(7), dp(9), dp(7));
        view.setFocusable(false);
        noDefaultHighlight(view);
        StateListDrawable background = new StateListDrawable();
        background.addState(disabled, shape(IndigoTheme.DISABLED, BORDER, 1));
        background.addState(new int[]{android.R.attr.state_pressed},
                shape(primary ? IndigoTheme.RED_PRESSED : SELECTED, TEXT, 2));
        background.addState(new int[]{android.R.attr.state_activated},
                shape(primary ? ACCENT : SELECTED, TEXT, 2));
        background.addState(new int[]{android.R.attr.state_selected},
                shape(SELECTED, ACCENT, 2));
        background.addState(new int[]{}, shape(primary ? ACCENT : SURFACE, primary ? ACCENT : BORDER, 1));
        view.setBackground(background);
        return view;
    }
    private void noDefaultHighlight(View view) { if(Build.VERSION.SDK_INT>=26)view.setDefaultFocusHighlightEnabled(false); }
    private int dp(int value) { return IndigoTheme.dp(getContext(),value); }

    private static final class PocketChoice {
        final int id; final String name;
        PocketChoice(int id,String name) { this.id=id; this.name=name; }
    }

    private final class ItemAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position,View convertView,ViewGroup parent) {
            LinearLayout view;
            if(convertView instanceof LinearLayout) view=(LinearLayout)convertView;
            else {
                view=row(); view.setGravity(Gravity.CENTER_VERTICAL); view.setPadding(dp(10),dp(12),dp(10),dp(12)); view.setMinimumHeight(dp(50));
                TextView name=text("",14,TEXT,true); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); view.addView(name,new LayoutParams(0,LayoutParams.WRAP_CONTENT,1));
                TextView quantity=text("",12,ACCENT,true); quantity.setPadding(dp(6),0,0,0); view.addView(quantity);
            }
            ExplorationState.Item item=items.get(position);
            ((TextView)view.getChildAt(0)).setText(item.name); ((TextView)view.getChildAt(1)).setText("×"+item.quantity);
            boolean selected=position==selectedItem;
            view.setBackground(shape(selected?Color.rgb(54,48,66):SURFACE,selected?ACCENT:BORDER,selected&&panelFocus&&bagZone==ITEMS?2:1));
            view.setContentDescription(item.name+", cantidad "+item.quantity);
            return view;
        }
    }
}
