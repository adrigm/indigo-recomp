// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded, latest-only Ruby-to-Android feed. Contains no game commands or mutable Ruby objects. */
public final class TeamFeed {
    public interface Listener {
        /** Called on the Android UI thread. Null means disabled or waiting for fresh state. */
        void onTeamSnapshot(TeamSnapshot snapshot);
    }

    private static final Object LOCK = new Object();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ExecutorService PARSER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "indigo-party-parser");
        thread.setDaemon(true);
        return thread;
    });
    private static final Set<Listener> LISTENERS = new LinkedHashSet<>();
    private static final ArrayDeque<String> RETIRED_SESSIONS = new ArrayDeque<>();
    private static final int MAX_RETIRED_SESSIONS = 32;

    private static volatile boolean enabled;
    private static volatile long epoch;
    private static volatile TeamSnapshot latest;
    private static String sessionId;
    private static long revision;
    private static Payload pending;
    private static boolean parserScheduled;
    private static Delivery uiPending;
    private static boolean uiScheduled;

    private TeamFeed() { }

    public static boolean enabled() {
        return enabled;
    }

    /** Changes whenever the UI disables/re-enables the feed, even between Ruby polling ticks. */
    public static long epoch() {
        return epoch;
    }

    public static TeamSnapshot latest() {
        return latest;
    }

    /** UI-thread operation. Re-enabling requires a newly submitted, increasing Ruby revision. */
    public static void setEnabled(boolean value) {
        requireUiThread();
        List<Listener> listeners;
        long generation;
        synchronized (LOCK) {
            if (enabled == value) {
                return;
            }
            enabled = value;
            generation = ++epoch;
            latest = null;
            pending = null;
            uiPending = null;
            listeners = new ArrayList<>(LISTENERS);
        }
        notifyListeners(listeners, null, generation);
    }

    /**
     * JNI fast path: bounds-check, copy at most 16 KiB, replace one pending value, return.
     * "ok" acknowledges queue acceptance; parsing/session validation happens asynchronously.
     */
    public static String offer(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > TeamSnapshot.MAX_BYTES) {
            return "retry";
        }
        synchronized (LOCK) {
            if (!enabled) {
                return "retry";
            }
            pending = new Payload(epoch, Arrays.copyOf(bytes, bytes.length));
            if (!parserScheduled) {
                parserScheduled = true;
                PARSER.execute(TeamFeed::drain);
            }
        }
        return "ok";
    }

    public static void addListener(Listener listener) {
        requireUiThread();
        if (listener == null) {
            throw new IllegalArgumentException("Party listener must not be null");
        }
        TeamSnapshot snapshot;
        long generation;
        synchronized (LOCK) {
            if (!LISTENERS.add(listener)) {
                return;
            }
            snapshot = enabled ? latest : null;
            generation = epoch;
        }
        notifyListeners(java.util.Collections.singletonList(listener), snapshot, generation);
    }

    public static void removeListener(Listener listener) {
        requireUiThread();
        synchronized (LOCK) {
            LISTENERS.remove(listener);
        }
    }

    private static void drain() {
        while (true) {
            Payload payload;
            synchronized (LOCK) {
                payload = pending;
                pending = null;
                if (payload == null) {
                    parserScheduled = false;
                    return;
                }
            }
            TeamSnapshot snapshot;
            try {
                snapshot = TeamSnapshot.parse(payload.bytes);
            } catch (IllegalArgumentException error) {
                // Never log party data, nicknames, item names or the JSON body.
                Log.w("IndigoTeam", "Discarded malformed party snapshot");
                continue;
            }
            synchronized (LOCK) {
                if (!enabled || payload.epoch != epoch || !acceptCursor(snapshot)) {
                    continue;
                }
                latest = snapshot;
                uiPending = new Delivery(payload.epoch, snapshot);
                if (!uiScheduled) {
                    uiScheduled = true;
                    UI.post(TeamFeed::deliver);
                }
            }
        }
    }

    /** Caller holds LOCK. The cursor survives disable without retaining any party data. */
    private static boolean acceptCursor(TeamSnapshot snapshot) {
        if (snapshot.sessionId.equals(sessionId)) {
            if (snapshot.revision <= revision) {
                return false;
            }
        } else {
            if (RETIRED_SESSIONS.contains(snapshot.sessionId)) {
                return false;
            }
            if (sessionId != null) {
                RETIRED_SESSIONS.addLast(sessionId);
                while (RETIRED_SESSIONS.size() > MAX_RETIRED_SESSIONS) {
                    RETIRED_SESSIONS.removeFirst();
                }
            }
            sessionId = snapshot.sessionId;
        }
        revision = snapshot.revision;
        return true;
    }

    private static void deliver() {
        Delivery delivery;
        List<Listener> listeners;
        synchronized (LOCK) {
            delivery = uiPending;
            uiPending = null;
            uiScheduled = false;
            if (delivery == null || !enabled || delivery.epoch != epoch) {
                return;
            }
            listeners = new ArrayList<>(LISTENERS);
        }
        notifyListeners(listeners, delivery.snapshot, delivery.epoch);
    }

    private static void notifyListeners(List<Listener> listeners, TeamSnapshot snapshot,
            long generation) {
        for (Listener listener : listeners) {
            synchronized (LOCK) {
                if (generation != epoch || !LISTENERS.contains(listener)
                        || (snapshot != null && (!enabled || snapshot != latest))) {
                    continue;
                }
            }
            try {
                listener.onTeamSnapshot(snapshot);
            } catch (RuntimeException error) {
                Log.e("IndigoTeam", "Party listener failed: " + error.getClass().getSimpleName());
            }
        }
    }

    private static void requireUiThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException("Party subscriptions and enable state belong to the UI thread");
        }
    }

    private static final class Payload {
        final long epoch;
        final byte[] bytes;
        Payload(long epoch, byte[] bytes) {
            this.epoch = epoch;
            this.bytes = bytes;
        }
    }

    private static final class Delivery {
        final long epoch;
        final TeamSnapshot snapshot;
        Delivery(long epoch, TeamSnapshot snapshot) {
            this.epoch = epoch;
            this.snapshot = snapshot;
        }
    }
}
