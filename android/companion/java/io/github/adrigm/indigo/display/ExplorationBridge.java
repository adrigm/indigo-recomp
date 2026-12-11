// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/** One command at a time between the panel and the Ruby game thread. */
final class ExplorationBridge {
    interface Listener {
        void onProgress(String code);
    }

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._-]{1,128}");
    private static final Pattern RESPONSE = Pattern.compile(
            "[1-9][0-9]{0,18}\\|(started|ok|busy|stale|invalid|unavailable|no_effect|opened|cancelled|error)");
    private static final long QUEUE_TIMEOUT_MS = 2500;
    private static final byte[] EMPTY = {};
    private static final byte[] OK = {'o', 'k'};
    private static boolean panelActive;
    private static boolean secondaryPanel;
    private static String selection = ":home:0:0";
    /** The Pokédex list's filter (Menus.filter_of), sent after the selection; empty for none. */
    private static String dexFilter = "";
    private static final Pattern DEX_FILTER = Pattern.compile("f[aoun](?:t[0-9]{1,2})?(?:l[a-z])?");
    private static long commandId;
    private static Request request;

    private ExplorationBridge() {}

    static synchronized void setPanelActive(boolean active, boolean secondary) {
        panelActive = active;
        secondaryPanel = active && secondary;
        if (!active && request != null && !request.started) {
            finish(request, "cancelled");
        }
        selection = ":home:0:0";
        dexFilter = "";
    }

    /**
     * The section the panel shows, which the game samples for it. The
     * Pokédex's list and entries may carry the list's filter after a colon:
     * "dex:fo".
     */
    static synchronized void selectSection(String tab, int pocket, int page) {
        if (tab == null || pocket < 0 || pocket > 64 || page < 0 || page > 9999) return;
        String filter = "";
        int colon = tab.indexOf(':');
        if (colon >= 0) {
            filter = tab.substring(colon + 1);
            tab = tab.substring(0, colon);
            if (!("dex".equals(tab) || "dexentry".equals(tab)) || !DEX_FILTER.matcher(filter).matches()) return;
            if ("fa".equals(filter)) filter = "";
        }
        if ("home".equals(tab) || "more".equals(tab) || "team".equals(tab) || "map".equals(tab) || "bag".equals(tab)
                || "battle".equals(tab) || "summary".equals(tab) || "card".equals(tab) || "dex".equals(tab)
                || "dexentry".equals(tab) || "rules".equals(tab)) {
            selection = ":" + tab + ":" + pocket + ":" + page;
            dexFilter = filter;
        }
    }

    /** True while the panel is open on a screen of its own, where it can stand in for the pause menu. */
    static synchronized boolean secondaryPanelActive() {
        return panelActive && secondaryPanel;
    }

    static synchronized String selection() {
        return selection + (secondaryPanel ? ":1" : ":0") + (dexFilter.isEmpty() ? "" : ":" + dexFilter);
    }

    static synchronized boolean submit(String action, List<String> arguments, TeamSnapshot snapshot,
            Listener listener) {
        if (request != null && snapshot != null && !snapshot.sessionId.equals(request.session))
            finish(request, "cancelled");
        if (!panelActive || !TeamFeed.enabled() || request != null || snapshot == null
                || snapshot != TeamFeed.latest() || !validArguments(action, arguments)
                || !TOKEN.matcher(snapshot.sessionId).matches())
            return false;
        if (action.startsWith("battle_")) {
            BattleState battle = snapshot.battle;
            if (battle == null || battle.decisionId == null) return false;
            if ("battle_cancel".equals(action)) {
                if (!battle.canCancel) return false;
            } else {
                BattleState.Option option = battle.option(arguments.get(4));
                if (option == null || !option.enabled) return false;
            }
        } else if (!snapshot.explorationReady || !snapshot.capabilities.contains(action)) {
            return false;
        } else if ("pause_menu".equals(action)
                && (snapshot.menu == null || snapshot.menu.find(arguments.get(0)) == null)) {
            return false;
        } else if ("fly".equals(action) && !offersFlight(snapshot, arguments.get(0))) {
            return false;
        }
        long id = ++commandId;
        String header = id + "|" + snapshot.sessionId + "|" + snapshot.revision + "|" + action;
        String wire = arguments.isEmpty() ? header : header + "|" + String.join("|", arguments);
        Request next = new Request(id, TeamFeed.epoch(), snapshot.sessionId, wire, listener);
        request = next;
        UI.postDelayed(() -> expire(next), QUEUE_TIMEOUT_MS);
        return true;
    }

    private static boolean offersFlight(TeamSnapshot snapshot, String point) {
        if (snapshot.map == null) return false;
        for (ExplorationState.FlyPoint offered : snapshot.map.fly)
            if (Integer.toString(offered.id).equals(point)) return true;
        return false;
    }

    private static boolean validArguments(String action, List<String> arguments) {
        switch (action) {
            case "open_map":
                return arguments.isEmpty();
            case "open_bag":
                // Optionally the pocket to open it on.
                if (arguments.isEmpty()) return true;
                return arguments.size() == 1 && arguments.get(0) != null && arguments.get(0).matches("[1-9][0-9]?");
            case "reorder_party":
                if (arguments.size() < 2 || arguments.size() > 6) return false;
                break;
            case "use_item":
                if (arguments.isEmpty() || arguments.size() > 2) return false;
                break;
            case "pause_menu":
                if (arguments.size() != 1) return false;
                break;
            case "fly":
                // The Town Map point the map section offered.
                return arguments.size() == 1 && arguments.get(0) != null && arguments.get(0).matches("[0-9]{1,4}");
            case "battle_choose":
                if (arguments.size() != 5) return false;
                break;
            case "battle_cancel":
                if (arguments.size() != 4) return false;
                break;
            default:
                return false;
        }
        for (String token : arguments) {
            if (token == null || !TOKEN.matcher(token).matches()) return false;
        }
        return true;
    }

    /** The engine obtains a command once. A later started acknowledgement grants execution. */
    static synchronized byte[] take() {
        if (request == null || request.taken) return EMPTY;
        if (!isCurrent(request)) {
            finish(request, "cancelled");
            return EMPTY;
        }
        request.taken = true;
        return request.wire;
    }

    static synchronized byte[] respond(byte[] data) {
        if (request == null || !request.taken || data == null || data.length > 40) return EMPTY;
        String message = new String(data, StandardCharsets.US_ASCII);
        if (!RESPONSE.matcher(message).matches()) return EMPTY;
        int separator = message.indexOf('|');
        if (!Long.toString(request.id).equals(message.substring(0, separator))) return EMPTY;
        String code = message.substring(separator + 1);
        if ("started".equals(code)) {
            if (request.started || !isCurrent(request)) return EMPTY;
            request.started = true;
            notify(request, code);
        } else {
            finish(request, code);
        }
        return OK;
    }

    private static boolean isCurrent(Request candidate) {
        TeamSnapshot latest = TeamFeed.latest();
        return panelActive && TeamFeed.enabled() && candidate.epoch == TeamFeed.epoch()
                && latest != null && candidate.session.equals(latest.sessionId)
                && SystemClock.uptimeMillis() < candidate.expiresAt;
    }

    private static synchronized void expire(Request candidate) {
        if (candidate == request && !candidate.started) finish(candidate, "busy");
    }

    private static void finish(Request candidate, String code) {
        request = null;
        notify(candidate, code);
    }

    private static void notify(Request candidate, String code) {
        UI.post(() -> candidate.listener.onProgress(code));
    }

    private static final class Request {
        final long id;
        final long epoch;
        final String session;
        final byte[] wire;
        final Listener listener;
        final long expiresAt = SystemClock.uptimeMillis() + QUEUE_TIMEOUT_MS;
        boolean taken;
        boolean started;

        Request(long id, long epoch, String session, String wire, Listener listener) {
            this.id = id;
            this.epoch = epoch;
            this.session = session;
            this.wire = wire.getBytes(StandardCharsets.US_ASCII);
            this.listener = listener;
        }
    }
}
