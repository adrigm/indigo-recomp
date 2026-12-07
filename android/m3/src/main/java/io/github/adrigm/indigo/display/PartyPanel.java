// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Read-only native party view with six fixed roster slots. */
public final class PartyPanel extends LinearLayout {
    /** Async loaders must check relativePath.equals(target.getTag()) before applying a result. */
    public interface IconLoader { void load(String relativePath, ImageView target); }

    private static final int BACKGROUND = Color.rgb(17, 23, 34);
    private static final int SURFACE = Color.rgb(32, 43, 61);
    private static final int BORDER = Color.rgb(57, 70, 90);
    private static final int TEXT = Color.rgb(240, 243, 250);
    private static final int MUTED = Color.rgb(168, 181, 201);
    private static final int ACCENT = Color.rgb(84, 198, 172);
    private static final int GOLD = Color.rgb(224, 180, 92);
    private static final int HEALTHY = Color.rgb(83, 189, 131);

    private final Runnable toggleFocus;
    private final boolean embedded;
    private final LinearLayout header;
    private final TextView subtitle;
    private final Button focusButton;
    private final LinearLayout body;
    private final LinearLayout roster;
    private final ScrollView detailScroll;
    private final LinearLayout detailCard;
    private final TextView emptyState;
    private final Slot[] slots = new Slot[6];
    private final Icon detailIcon;
    private final TextView detailName;
    private final TextView detailSpecies;
    private final TextView healthValue;
    private final HealthBar healthBar;
    private final TextView status;
    private final TextView[] types = new TextView[4];
    private final LinearLayout[] typeRows = new LinearLayout[2];
    private final TextView[] moveNames = new TextView[8];
    private final TextView[] movePp = new TextView[8];
    private final LinearLayout[] moveRows = new LinearLayout[8];
    private final TextView noMoves;
    private final TextView item;
    private final HashSet<Integer> heldKeys = new HashSet<>();
    private TeamSnapshot snapshot;
    private IconLoader iconLoader;
    private boolean connected;
    private boolean showingParty;
    private boolean panelFocus;
    private boolean detailFocus;
    private int selected;
    private String selectedId;

    public PartyPanel(Context context, boolean embedded, Runnable close, Runnable toggleFocus) {
        super(context);
        this.toggleFocus = toggleFocus;
        this.embedded = embedded;
        setOrientation(VERTICAL);
        setBackgroundColor(BACKGROUND);
        setPadding(dp(14), dp(12), dp(14), dp(12));
        setFocusable(false);
        noDefaultHighlight(this);

        header = row(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout heading = column(context);
        heading.addView(text("Equipo", 22, TEXT, true));
        subtitle = text("Esperando al juego", 11, MUTED, false);
        heading.addView(subtitle, top(3));
        header.addView(heading, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        focusButton = button("Mando: juego");
        focusButton.setEnabled(toggleFocus != null);
        focusButton.setContentDescription("Cambiar el mando entre el juego y el equipo");
        focusButton.setOnClickListener(v -> { if (this.toggleFocus != null) this.toggleFocus.run(); });
        header.addView(focusButton, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)));
        Button closeButton = button(embedded ? "Volver" : "Cerrar");
        closeButton.setEnabled(close != null);
        closeButton.setContentDescription(embedded ? "Volver al juego" : "Cerrar el panel del equipo");
        closeButton.setOnClickListener(v -> { if (close != null) close.run(); });
        LayoutParams closeParams = new LayoutParams(LayoutParams.WRAP_CONTENT, dp(44));
        closeParams.leftMargin = dp(6);
        header.addView(closeButton, closeParams);
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        body = row(context);
        LayoutParams bodyParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        bodyParams.topMargin = dp(8);
        addView(body, bodyParams);
        roster = column(context);
        roster.setFocusable(false);
        body.addView(roster, new LayoutParams(dp(166), LayoutParams.MATCH_PARENT));
        for (int index = 0; index < slots.length; index++) {
            final int slotIndex = index;
            slots[index] = new Slot(context, index);
            LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
            if (index > 0) params.topMargin = dp(4);
            roster.addView(slots[index], params);
            slots[index].setOnClickListener(v -> select(slotIndex, true));
        }

        detailScroll = new ScrollView(context);
        detailScroll.setFillViewport(true);
        detailScroll.setFocusable(false);
        detailScroll.setClipToPadding(false);
        LayoutParams detailParams = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        detailParams.leftMargin = dp(10);
        body.addView(detailScroll, detailParams);
        detailCard = column(context);
        detailCard.setPadding(dp(13), dp(13), dp(13), dp(13));
        detailCard.setBackground(shape(SURFACE, BORDER, 1));
        detailScroll.addView(detailCard, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout identity = row(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        detailIcon = new Icon(context, 23);
        identity.addView(detailIcon, new LayoutParams(dp(46), dp(46)));
        LinearLayout names = column(context);
        LayoutParams namesParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        namesParams.leftMargin = dp(10);
        identity.addView(names, namesParams);
        detailName = text("", 20, TEXT, true);
        singleLine(detailName);
        detailSpecies = text("", 12, MUTED, false);
        singleLine(detailSpecies);
        names.addView(detailName);
        names.addView(detailSpecies, top(4));
        detailCard.addView(identity);

        LinearLayout typeArea = column(context);
        for (int index = 0; index < types.length; index++) {
            if (index % 2 == 0) {
                typeRows[index / 2] = row(context);
                typeArea.addView(typeRows[index / 2], top(index == 0 ? 0 : 6));
            }
            types[index] = text("", 11, TEXT, true);
            singleLine(types[index]);
            types[index].setPadding(dp(8), dp(4), dp(8), dp(4));
            LayoutParams params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (index % 2 == 1) params.leftMargin = dp(6);
            typeRows[index / 2].addView(types[index], params);
        }
        detailCard.addView(typeArea, top(11));
        LinearLayout healthRow = row(context);
        healthRow.addView(text("PS", 12, MUTED, true), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        healthValue = text("", 14, TEXT, true);
        healthRow.addView(healthValue);
        detailCard.addView(healthRow, top(12));
        healthBar = new HealthBar(context);
        detailCard.addView(healthBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(7)));
        status = text("", 12, ACCENT, true);
        detailCard.addView(status, top(7));
        detailCard.addView(text("MOVIMIENTOS", 10, MUTED, true), top(15));
        for (int index = 0; index < moveNames.length; index++) {
            LinearLayout move = row(context);
            move.setGravity(Gravity.CENTER_VERTICAL);
            move.setMinimumHeight(dp(35));
            moveNames[index] = text("", 13, TEXT, false);
            singleLine(moveNames[index]);
            move.addView(moveNames[index], new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            movePp[index] = text("", 11, MUTED, true);
            movePp[index].setPadding(dp(8), 0, 0, 0);
            move.addView(movePp[index]);
            moveRows[index] = move;
            detailCard.addView(move);
        }
        noMoves = text("Sin movimientos", 13, MUTED, false);
        detailCard.addView(noMoves, top(6));
        detailCard.addView(text("OBJETO EQUIPADO", 10, MUTED, true), top(12));
        item = text("Sin objeto", 13, TEXT, false);
        item.setMaxLines(2);
        item.setEllipsize(TextUtils.TruncateAt.END);
        detailCard.addView(item, top(5));

        emptyState = text("Esperando al juego…", 17, MUTED, false);
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setPadding(dp(25), dp(25), dp(25), dp(25));
        emptyState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(emptyState, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        showMessage("", "Esperando…");
    }

    void setHeaderVisible(boolean visible) {
        header.setVisibility(visible ? VISIBLE : GONE);
    }

    public void setIconLoader(IconLoader loader) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setIconLoader(loader)); return; }
        iconLoader = loader;
        for (Slot slot : slots) slot.icon.setTag(null);
        detailIcon.setTag(null);
        if (showingParty) bindParty();
    }

    public void render(TeamSnapshot next, boolean connected) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> render(next, connected)); return; }
        if (next != null && snapshot != null && !Objects.equals(next.sessionId, snapshot.sessionId)) {
            selected = 0; selectedId = null; detailScroll.scrollTo(0, 0);
        }
        snapshot = next;
        this.connected = connected;
        if (!connected) { showMessage("En pausa", "Reanuda la partida."); return; }
        if (next == null) { showMessage("", "Esperando…"); return; }
        if (next.capabilities == null || !next.capabilities.contains("view_party")) {
            boolean title = "title".equals(next.scene);
            showMessage("", title ? "Abre una partida." : "Cargando…");
            return;
        }
        if (partyCount() == 0) { showMessage("", "Tu equipo está vacío."); return; }
        showingParty = true;
        body.setVisibility(VISIBLE);
        emptyState.setVisibility(GONE);
        subtitle.setText(sceneName(next.scene) + " · " + partyCount() + "/6");
        int restored = -1;
        for (int index = 0; index < 6; index++) {
            TeamSnapshot.Member member = member(index);
            if (member != null && selectedId != null && selectedId.equals(member.id)) restored = index;
        }
        if (restored >= 0) selected = restored;
        if (member(selected) == null) selected = firstMember();
        bindParty();
    }

    public void setPanelFocus(boolean focused) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setPanelFocus(focused)); return; }
        panelFocus = focused;
        if (!focused) detailFocus = false;
        focusButton.setText(focused ? "Mando: equipo" : "Mando: juego");
        focusButton.setActivated(focused);
        setFocusable(focused);
        setFocusableInTouchMode(focused);
        if (focused) requestFocus();
        updateSelectionStyle();
    }

    /** Called only by the explicit panel-input route; B returns control to the game. */
    public boolean handlePanelKey(KeyEvent event) {
        if (event == null) return false;
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) return heldKeys.remove(code) || (panelFocus && panelKey(code));
        if (!panelFocus || event.getAction() != KeyEvent.ACTION_DOWN || !panelKey(code)) return false;
        heldKeys.add(code);
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
            if (event.getRepeatCount() == 0 && toggleFocus != null) toggleFocus.run();
            return true;
        }
        if (!showingParty) return true;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { detailFocus = false; updateSelectionStyle(); }
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { detailFocus = true; updateSelectionStyle(); }
        else if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            int direction = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            if (detailFocus) detailScroll.smoothScrollBy(0, dp(42) * direction);
            else selectAdjacent(direction);
        } else if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            selectAdjacent(code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
        } else if (event.getRepeatCount() == 0) { detailFocus = !detailFocus; updateSelectionStyle(); }
        return true;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        LayoutParams params = (LayoutParams) roster.getLayoutParams();
        int wanted = Math.max(dp(112), Math.min(dp(166), Math.round((width - getPaddingLeft() - getPaddingRight()) * 0.34f)));
        if (params.width != wanted) {
            params.width = wanted;
            roster.setLayoutParams(params);
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // The fallback Dialog uses WRAP_CONTENT. Bound the height available
        // to the six slots and the detail pane.
        if (embedded && MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
            int height = Math.min(dp(420), Math.max(dp(220), getResources().getDisplayMetrics().heightPixels - dp(48)));
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) height = Math.min(height, MeasureSpec.getSize(heightSpec));
            heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void showMessage(String label, String message) {
        showingParty = false;
        subtitle.setText(label);
        body.setVisibility(GONE);
        emptyState.setVisibility(VISIBLE);
        emptyState.setText(message);
    }

    private void bindParty() {
        for (int index = 0; index < slots.length; index++) slots[index].bind(member(index));
        TeamSnapshot.Member member = member(selected);
        if (member == null) return;
        selectedId = member.id;
        String displayName = displayName(member);
        String species = fallback(member.species, member.speciesId, "Pokémon");
        detailName.setText(displayName);
        detailSpecies.setText((displayName.equalsIgnoreCase(species) ? "" : species + " · ") + "Nv. " + Math.max(0, member.level));
        bindIcon(detailIcon, member.iconPath, displayName);
        healthValue.setText(member.maxHp <= 0 ? "—" : Math.max(0, member.hp) + " / " + member.maxHp);
        healthBar.bind(member.hp, member.maxHp);
        String condition = condition(member);
        status.setText(condition);
        status.setTextColor("Sin estado".equals(condition) ? ACCENT : GOLD);
        for (int index = 0; index < types.length; index++) {
            String type = valueAt(member.types, index);
            types[index].setVisibility(type == null ? GONE : VISIBLE);
            if (type != null) { types[index].setText(type); types[index].setBackground(shape(Color.rgb(45, 59, 80), BORDER, 1)); }
        }
        for (int index = 0; index < typeRows.length; index++) {
            typeRows[index].setVisibility(types[index * 2].getVisibility() == VISIBLE || types[index * 2 + 1].getVisibility() == VISIBLE ? VISIBLE : GONE);
        }
        boolean hasMoves = false;
        for (int index = 0; index < moveNames.length; index++) {
            TeamSnapshot.Move move = member.moves != null && index < member.moves.size() ? member.moves.get(index) : null;
            moveRows[index].setVisibility(move == null ? GONE : VISIBLE);
            hasMoves |= move != null;
            moveNames[index].setText(move == null ? "Sin movimiento" : fallback(move.name, move.id, "Movimiento"));
            moveNames[index].setTextColor(move == null ? MUTED : TEXT);
            movePp[index].setText(move == null ? "—" : "PP " + Math.max(0, move.pp) + "/" + Math.max(0, move.maxPp));
            movePp[index].setTextColor(move != null && move.pp <= 0 ? GOLD : MUTED);
        }
        noMoves.setVisibility(hasMoves ? GONE : VISIBLE);
        item.setText(fallback(member.item, "Sin objeto"));
        updateSelectionStyle();
    }

    private void select(int index, boolean announce) {
        if (!showingParty || member(index) == null) return;
        boolean changed = selected != index;
        selected = index;
        bindParty();
        if (changed) detailScroll.scrollTo(0, 0);
        if (announce) slots[index].announceForAccessibility(displayName(member(index)));
    }

    private void selectAdjacent(int direction) {
        for (int index = selected + direction; index >= 0 && index < slots.length; index += direction) {
            if (member(index) != null) {
                select(index, false);
                return;
            }
        }
    }

    private void updateSelectionStyle() {
        for (int index = 0; index < slots.length; index++) {
            slots[index].setSelected(index == selected && showingParty);
            slots[index].setActivated(index == selected && showingParty && panelFocus && !detailFocus);
        }
        detailCard.setBackground(shape(SURFACE, panelFocus && detailFocus ? ACCENT : BORDER, panelFocus && detailFocus ? 2 : 1));
    }

    private TeamSnapshot.Member member(int index) {
        return snapshot != null && snapshot.party != null && index >= 0 && index < 6 && index < snapshot.party.size() ? snapshot.party.get(index) : null;
    }
    private int partyCount() { int count=0; for(int i=0;i<6;i++) if(member(i)!=null) count++; return count; }
    private int firstMember() { for(int i=0;i<6;i++) if(member(i)!=null) return i; return 0; }
    private String displayName(TeamSnapshot.Member member) { return fallback(member.name,member.species,member.speciesId,"Pokémon"); }
    private String healthText(TeamSnapshot.Member member) { return member.maxHp <= 0 ? "PS — / —" : Math.max(0,member.hp) + " / " + member.maxHp + " PS"; }
    private String valueAt(List<String> values,int index) { return values != null && index < values.size() ? clean(values.get(index)) : null; }
    private String clean(String value) { return value == null || value.trim().isEmpty() ? null : value.trim(); }
    private String fallback(String... values) { for(String value:values) if(clean(value)!=null) return clean(value); return ""; }
    private String sceneName(String scene) { if("battle".equals(scene)) return "Combate"; if("menu".equals(scene)) return "Menú"; return "En directo"; }
    private String condition(TeamSnapshot.Member member) {
        if(member.maxHp>0 && member.hp<=0) return "Debilitado";
        String value=clean(member.status);
        if(value==null) return "Sin estado";
        switch(value.toUpperCase(Locale.ROOT)) {
            case "NONE": case "NINGUNO": case "SIN ESTADO": return "Sin estado";
            case "POISON": case "TOXIC": return "Envenenado";
            case "BURN": return "Quemado";
            case "SLEEP": return "Dormido";
            case "PARALYSIS": return "Paralizado";
            case "FROZEN": case "FREEZE": return "Congelado";
            default: return value;
        }
    }
    private boolean panelKey(int code) {
        return code==KeyEvent.KEYCODE_DPAD_UP || code==KeyEvent.KEYCODE_DPAD_DOWN || code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT || code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_BUTTON_A || code==KeyEvent.KEYCODE_ENTER || code==KeyEvent.KEYCODE_BUTTON_B || code==KeyEvent.KEYCODE_ESCAPE || code==KeyEvent.KEYCODE_BACK || code==KeyEvent.KEYCODE_BUTTON_L1 || code==KeyEvent.KEYCODE_BUTTON_R1;
    }
    private void bindIcon(Icon target,String path,String label) {
        target.fallback=label.isEmpty()?"?":label.substring(0,label.offsetByCodePoints(0,1));
        String safePath=clean(path);
        String key=safePath==null?"":safePath;
        if(!key.equals(target.getTag())) {
            target.setTag(key); target.setImageDrawable(null); target.invalidate();
            if(safePath!=null && iconLoader!=null) iconLoader.load(safePath,target);
        }
    }

    private final class Slot extends LinearLayout {
        final Icon icon; final TextView name; final TextView stats; final HealthBar bar;
        Slot(Context context,int index) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(7), dp(6), dp(7), dp(6));
            setFocusable(false);
            noDefaultHighlight(this);
            StateListDrawable background=new StateListDrawable();
            background.addState(new int[]{android.R.attr.state_activated},shape(Color.rgb(39,61,74),TEXT,2));
            background.addState(new int[]{android.R.attr.state_selected},shape(Color.rgb(34,57,65),ACCENT,1));
            background.addState(new int[]{android.R.attr.state_pressed},shape(Color.rgb(48,68,82),TEXT,1));
            background.addState(new int[]{},shape(SURFACE,BORDER,1)); setBackground(background);
            icon=new Icon(context,17); addView(icon,new LayoutParams(dp(32),dp(32)));
            LinearLayout labels=column(context); LayoutParams params=new LayoutParams(0,LayoutParams.WRAP_CONTENT,1); params.leftMargin=dp(7); addView(labels,params);
            name=text("Hueco "+(index+1),13,TEXT,true); singleLine(name); labels.addView(name);
            stats=text("Vacío",10,MUTED,false); singleLine(stats); labels.addView(stats,top(3));
            bar=new HealthBar(context); LayoutParams healthParams=new LayoutParams(LayoutParams.MATCH_PARENT,dp(3)); healthParams.topMargin=dp(4); labels.addView(bar,healthParams);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
                int height = MeasureSpec.getSize(heightSpec);
                int inset = Math.min(dp(6), height / 10);
                int available = Math.max(0, height - 2 * inset);
                if (getPaddingTop() != inset) setPadding(dp(7), inset, dp(7), inset);
                int iconSize = Math.min(dp(34), available);
                LayoutParams iconParams = (LayoutParams) icon.getLayoutParams();
                iconParams.width = iconSize;
                iconParams.height = iconSize;
                int textHeight = name.getLineHeight() + stats.getLineHeight() + dp(3);
                stats.setVisibility(available >= textHeight ? VISIBLE : GONE);
                bar.setVisibility(available >= textHeight + dp(7) ? VISIBLE : GONE);
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        void bind(TeamSnapshot.Member member) {
            setEnabled(member!=null); setAlpha(member==null?0.48f:1f);
            if(member==null) { name.setText("—"); stats.setText(""); bar.bind(0,0); bindIcon(icon,null,"·"); setContentDescription("Hueco libre"); return; }
            String label=displayName(member); name.setText(label); stats.setText("Nv. "+Math.max(0,member.level)+" · "+healthText(member)); bar.bind(member.hp,member.maxHp); bindIcon(icon,member.iconPath,label);
            setContentDescription("Seleccionar a "+label+", nivel "+member.level+", "+healthText(member)+", "+condition(member));
        }
    }
    private final class Icon extends ImageView {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG); String fallback="?";
        Icon(Context context,int size) { super(context); setScaleType(ScaleType.FIT_CENTER); setPadding(dp(2),dp(2),dp(2),dp(2)); setBackground(shape(BACKGROUND,BORDER,1)); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); paint.setColor(MUTED); paint.setTextSize(dp(size)); paint.setTextAlign(Paint.Align.CENTER); }
        @Override protected void onDraw(Canvas canvas) { if(getDrawable() instanceof BitmapDrawable) ((BitmapDrawable)getDrawable()).setFilterBitmap(false); if(getDrawable()==null) canvas.drawText(fallback,getWidth()/2f,(getHeight()-paint.ascent()-paint.descent())/2f,paint); super.onDraw(canvas); }
    }
    private final class HealthBar extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG); float fraction; int color=HEALTHY;
        HealthBar(Context context) { super(context); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void bind(int hp,int maxHp) { fraction=maxHp<=0?0:Math.max(0,Math.min(1,hp/(float)maxHp)); color=fraction<=0.2f?Color.rgb(239,106,115):fraction<=0.5f?GOLD:HEALTHY; invalidate(); }
        @Override protected void onDraw(Canvas canvas) { super.onDraw(canvas); float radius=getHeight()/2f; paint.setColor(BORDER); canvas.drawRoundRect(0,0,getWidth(),getHeight(),radius,radius,paint); if(fraction>0) { paint.setColor(color); canvas.drawRoundRect(0,0,getWidth()*fraction,getHeight(),radius,radius,paint); } }
    }
    private LinearLayout row(Context context) { LinearLayout view=new LinearLayout(context); view.setOrientation(HORIZONTAL); return view; }
    private LinearLayout column(Context context) { LinearLayout view=new LinearLayout(context); view.setOrientation(VERTICAL); return view; }
    private TextView text(String value,int sp,int color,boolean bold) { TextView view=new TextView(getContext()); view.setText(value); view.setTextSize(sp); view.setTextColor(color); view.setIncludeFontPadding(false); if(bold) view.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD)); return view; }
    private void singleLine(TextView view) { view.setSingleLine(true); view.setEllipsize(TextUtils.TruncateAt.END); }
    private Button button(String label) { Button view=new Button(getContext()); view.setText(label); view.setTextSize(11); view.setAllCaps(false); view.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{MUTED,TEXT})); view.setMinWidth(dp(52)); view.setMinimumWidth(dp(52)); view.setMinHeight(0); view.setMinimumHeight(0); view.setPadding(dp(9),dp(4),dp(9),dp(4)); view.setFocusable(false); noDefaultHighlight(view); StateListDrawable background=new StateListDrawable(); background.addState(new int[]{android.R.attr.state_activated},shape(Color.rgb(39,61,74),ACCENT,2)); background.addState(new int[]{android.R.attr.state_pressed},shape(Color.rgb(48,68,82),TEXT,1)); background.addState(new int[]{},shape(SURFACE,BORDER,1)); view.setBackground(background); return view; }
    private GradientDrawable shape(int fill,int border,int stroke) { GradientDrawable drawable=new GradientDrawable(); drawable.setColor(fill); drawable.setCornerRadius(dp(6)); drawable.setStroke(dp(stroke),border); return drawable; }
    private LayoutParams top(int margin) { LayoutParams params=new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT); params.topMargin=dp(margin); return params; }
    private void noDefaultHighlight(View view) { if(Build.VERSION.SDK_INT>=26) view.setDefaultFocusHighlightEnabled(false); }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
