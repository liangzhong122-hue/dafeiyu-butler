package com.picospace.cleaner;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.health.HealthStats;
import android.os.health.SystemHealthManager;
import android.os.health.UidHealthStats;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Local-only usage time query and per-app power probe/estimate. Nothing is persisted. */
final class UsageScanner {
    static final int PERIOD_HOUR = 0;
    static final int PERIOD_DAY = 1;
    static final int PERIOD_MONTH = 2;

    /** Rough foreground power assumption used only when the system entity has no per-uid power. */
    static final double ESTIMATE_MA = 350.0d;

    static final class UsageEntry {
        String packageName;
        long foregroundMs;
        long lastUsedTime;
        double estimatedMah;
        /** System HealthStats power since boot, or negative when unavailable. */
        double systemPowerMah = -1d;
    }

    static final class UsageSnapshot {
        int period;
        long startMs;
        long endMs;
        String rangeLabel;
        boolean available;
        boolean systemPowerAvailable;
        boolean partialCoverage;
        long coverageStartMs;
        /** Selected 2-hour slot start hour (0..22, even) inside today, or -1 for the whole day. */
        int slotHour = -1;
        final ArrayList<UsageEntry> entries = new ArrayList<>();
    }

    private UsageScanner() {}

    static UsageSnapshot scanUsage(Context context, int period) {
        return scanUsage(context, period, -1);
    }

    /**
     * @param slotHour only used for {@link #PERIOD_DAY}: an even hour 0..22 selecting that 2-hour slot
     *                 of today, or negative to scan the whole day.
     */
    static UsageSnapshot scanUsage(Context context, int period, int slotHour) {
        Context appContext = context.getApplicationContext();
        long now = System.currentTimeMillis();
        UsageSnapshot snap = new UsageSnapshot();
        snap.period = period;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        if (period == PERIOD_HOUR) {
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
        } else if (period == PERIOD_MONTH) {
            cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
        } else {
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
        }
        long dayStartMs = cal.getTimeInMillis();
        if (period == PERIOD_DAY && slotHour >= 0 && slotHour <= 22 && (slotHour % 2 == 0)) {
            long slotStart = dayStartMs + slotHour * 3600000L;
            long slotEnd = slotStart + 2L * 3600000L;
            snap.slotHour = slotHour;
            snap.startMs = slotStart;
            // Future slots have no events yet; clamp so the range stays valid.
            snap.endMs = Math.max(slotStart, Math.min(now, slotEnd));
        } else {
            snap.startMs = dayStartMs;
            snap.endMs = now;
        }
        snap.rangeLabel = rangeLabel(period, snap.startMs, snap.endMs, snap.slotHour, dayStartMs, now);

        UsageStatsManager usm = null;
        try {
            usm = (UsageStatsManager) appContext.getSystemService(Context.USAGE_STATS_SERVICE);
        } catch (Throwable ignored) {}
        if (usm == null) return snap;

        Map<String, long[]> totals = new HashMap<>();
        try {
            if (period == PERIOD_HOUR) {
                // Query from the start of today so an activity resumed before this hour is still counted correctly.
                collectEvents(usm, dayStartMs, snap.startMs, snap.endMs, totals);
            } else if (period == PERIOD_DAY) {
                // Day and 2-hour slot views both start tracking from midnight so an activity already in the
                // foreground when the slot begins is counted from the slot boundary instead of being missed.
                collectEvents(usm, dayStartMs, snap.startMs, snap.endMs, totals);
            } else {
                // PICO's daily/monthly UsageStats buckets can start at boot or stats creation instead of the
                // calendar boundary. Reconstruct the calendar month from activity events instead.
                long probeFrom = Math.max(0L, snap.startMs - 45L * 24L * 3600L * 1000L);
                long earliest = collectEvents(usm, probeFrom, snap.startMs, snap.endMs, totals);
                if (earliest > snap.startMs + 10L * 60L * 1000L) {
                    snap.partialCoverage = true;
                    snap.coverageStartMs = earliest;
                    snap.rangeLabel = "本月 · " + new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(earliest))
                            + "起（系统只保留近期事件）";
                }
            }
            snap.available = true;
        } catch (Throwable ignored) {
            snap.available = false;
        }

        for (Map.Entry<String, long[]> e : totals.entrySet()) {
            long fg = e.getValue()[0];
            if (fg <= 0L) continue;
            UsageEntry entry = new UsageEntry();
            entry.packageName = e.getKey();
            entry.foregroundMs = fg;
            entry.lastUsedTime = e.getValue()[1];
            entry.estimatedMah = fg / 3600000d * ESTIMATE_MA;
            snap.entries.add(entry);
        }
        Collections.sort(snap.entries, new Comparator<UsageEntry>() {
            @Override public int compare(UsageEntry a, UsageEntry b) {
                int byTime = Long.compare(b.foregroundMs, a.foregroundMs);
                if (byTime != 0) return byTime;
                return a.packageName.compareToIgnoreCase(b.packageName);
            }
        });
        probeSystemPower(appContext, snap);
        return snap;
    }

    /** Adds foreground time overlapping [start, end] and returns the earliest event timestamp seen, or -1. */
    private static long collectEvents(UsageStatsManager usm, long queryFrom, long start, long end,
                                      Map<String, long[]> totals) {
        UsageEvents events = usm.queryEvents(queryFrom, end);
        if (events == null) return -1L;
        long earliest = Long.MAX_VALUE;
        HashMap<String, Long> activeSince = new HashMap<>();
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) break;
            int type = event.getEventType();
            String pkg = event.getPackageName();
            if (pkg == null || pkg.isEmpty()) continue;
            long rawTs = event.getTimeStamp();
            if (rawTs < earliest) earliest = rawTs;
            long ts = Math.max(start, Math.min(end, rawTs));
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                if (!activeSince.containsKey(pkg)) activeSince.put(pkg, rawTs);
                if (rawTs >= start) touchLastUsed(totals, pkg, ts);
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                    || type == UsageEvents.Event.ACTIVITY_STOPPED) {
                Long began = activeSince.remove(pkg);
                if (began != null) {
                    long segStart = Math.max(began, start);
                    long segEnd = Math.min(rawTs, end);
                    if (segEnd > segStart) addForeground(totals, pkg, segEnd - segStart);
                }
                if (rawTs >= start) touchLastUsed(totals, pkg, ts);
            }
        }
        for (Map.Entry<String, Long> active : activeSince.entrySet()) {
            long began = active.getValue();
            long segStart = Math.max(began, start);
            if (end > segStart) {
                addForeground(totals, active.getKey(), end - segStart);
                touchLastUsed(totals, active.getKey(), end);
            }
        }
        return earliest == Long.MAX_VALUE ? -1L : earliest;
    }

    private static void addForeground(Map<String, long[]> totals, String pkg, long delta) {
        if (delta <= 0L) return;
        long[] acc = totals.get(pkg);
        if (acc == null) {
            acc = new long[]{0L, 0L};
            totals.put(pkg, acc);
        }
        acc[0] = saturatedAdd(acc[0], delta);
    }

    private static void touchLastUsed(Map<String, long[]> totals, String pkg, long ts) {
        long[] acc = totals.get(pkg);
        if (acc == null) {
            acc = new long[]{0L, ts};
            totals.put(pkg, acc);
        } else if (ts > acc[1]) {
            acc[1] = ts;
        }
    }

    private static void probeSystemPower(Context context, UsageSnapshot snap) {
        if (snap.entries.isEmpty()) return;
        SystemHealthManager shm;
        try {
            shm = context.getSystemService(SystemHealthManager.class);
        } catch (Throwable error) {
            return;
        }
        if (shm == null) return;
        PackageManager pm = context.getPackageManager();
        List<UsageEntry> matched = new ArrayList<>();
        List<Integer> uids = new ArrayList<>();
        for (UsageEntry entry : snap.entries) {
            try {
                ApplicationInfo ai = pm.getApplicationInfo(entry.packageName, 0);
                matched.add(entry);
                uids.add(ai.uid);
            } catch (Throwable ignored) {}
        }
        if (matched.isEmpty()) return;
        int[] uidArray = new int[uids.size()];
        for (int i = 0; i < uidArray.length; i++) uidArray[i] = uids.get(i);
        try {
            HealthStats[] stats = shm.takeUidSnapshots(uidArray);
            if (stats == null) return;
            boolean any = false;
            for (int i = 0; i < matched.size() && i < stats.length; i++) {
                HealthStats hs = stats[i];
                if (hs == null) continue;
                long mams = readMeasurement(hs, UidHealthStats.MEASUREMENT_CPU_POWER_MAMS);
                mams = saturatedAdd(mams, readMeasurement(hs, UidHealthStats.MEASUREMENT_WIFI_POWER_MAMS));
                mams = saturatedAdd(mams, readMeasurement(hs, UidHealthStats.MEASUREMENT_MOBILE_POWER_MAMS));
                mams = saturatedAdd(mams, readMeasurement(hs, UidHealthStats.MEASUREMENT_BLUETOOTH_POWER_MAMS));
                if (mams > 0L) {
                    matched.get(i).systemPowerMah = mams / 3600000d;
                    any = true;
                }
            }
            snap.systemPowerAvailable = any;
        } catch (Throwable ignored) {}
    }

    private static long readMeasurement(HealthStats stats, int key) {
        try {
            if (!stats.hasMeasurement(key)) return 0L;
            return Math.max(0L, stats.getMeasurement(key));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long saturatedAdd(long a, long b) {
        if (b > 0L && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        return a + Math.max(0L, b);
    }

    private static String rangeLabel(int period, long startMs, long endMs, int slotHour,
                                     long dayStartMs, long now) {
        SimpleDateFormat day = new SimpleDateFormat("M月d日", Locale.CHINA);
        if (period == PERIOD_HOUR) {
            SimpleDateFormat hour = new SimpleDateFormat("HH:mm", Locale.CHINA);
            return "本小时 · " + hour.format(new Date(startMs)) + "–" + hour.format(new Date(endMs));
        }
        if (period == PERIOD_MONTH) {
            return "本月 · " + new SimpleDateFormat("yyyy年M月", Locale.CHINA).format(new Date(endMs));
        }
        if (slotHour >= 0) {
            long slotStart = dayStartMs + slotHour * 3600000L;
            long slotEnd = slotStart + 2L * 3600000L;
            SimpleDateFormat hour = new SimpleDateFormat("HH:mm", Locale.CHINA);
            String startText = hour.format(new Date(slotStart));
            String endText = slotHour == 22 ? "24:00" : hour.format(new Date(slotEnd));
            if (now < slotStart) return "今日 " + startText + "–" + endText + "（尚未开始）";
            return "今日 " + startText + "–" + endText;
        }
        return "今日 · " + day.format(new Date(endMs));
    }

    static String formatDuration(long millis) {
        if (millis <= 0L) return "0 分钟";
        long minutes = millis / 60000L;
        if (minutes < 1L) return "<1 分钟";
        long hours = minutes / 60L;
        long mins = minutes % 60L;
        if (hours > 0L) {
            return mins > 0L ? hours + " 小时 " + mins + " 分钟" : hours + " 小时";
        }
        return minutes + " 分钟";
    }

    static String formatMah(double mah) {
        if (mah <= 0d) return "0 mAh";
        if (mah < 10d) return String.format(Locale.CHINA, "%.1f mAh", mah);
        return String.format(Locale.CHINA, "%.0f mAh", mah);
    }
}
