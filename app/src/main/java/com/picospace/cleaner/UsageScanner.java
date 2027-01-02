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
    static final int PERIOD_WEEK = 3;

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
        boolean monthPartialProbe;
        long coverageStartMs;
        /**
         * Selectable range inside the period, expressed in period units (exclusive end):
         * DAY hours 0..24, WEEK days 0..7 (Monday-based), MONTH day-of-month index 0..daysInMonth.
         * Full range when rangeStartUnit == 0 and rangeEndUnit == totalUnits.
         */
        int rangeStartUnit = 0;
        int rangeEndUnit = 0;
        int totalUnits = 0;
        /**
         * Wall-clock time during which at least one app was in the foreground (union of all
         * foreground intervals). Multiple simultaneous apps are counted once, so this differs
         * from the sum of per-app usage times.
         */
        long systemUsageMs;
        final ArrayList<UsageEntry> entries = new ArrayList<>();
    }

    private UsageScanner() {}

    static UsageSnapshot scanUsage(Context context, int period) {
        return scanUsage(context, period, -1, -1);
    }

    /**
     * Scans an explicit sub-range of the current calendar period.
     *
     * @param startUnit inclusive start in period units (DAY hours, WEEK days since Monday, MONTH day index)
     * @param endUnit   exclusive end in the same units; negative or out of bounds falls back to the full period
     */
    static UsageSnapshot scanUsage(Context context, int period, int startUnit, int endUnit) {
        Context appContext = context.getApplicationContext();
        long now = System.currentTimeMillis();
        UsageSnapshot snap = new UsageSnapshot();
        snap.period = period;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        long periodStart;
        long unitMs;
        int totalUnits;
        if (period == PERIOD_HOUR) {
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            periodStart = cal.getTimeInMillis();
            unitMs = 3600000L;
            totalUnits = 1;
        } else if (period == PERIOD_DAY) {
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            periodStart = cal.getTimeInMillis();
            unitMs = 3600000L;
            totalUnits = 24;
        } else if (period == PERIOD_WEEK) {
            // Calendar week starting Monday 00:00 (Chinese convention).
            int dayOfWeek = cal.get(Calendar.DAY_OF_WEEK);
            int daysSinceMonday = dayOfWeek == Calendar.SUNDAY ? 6 : dayOfWeek - Calendar.MONDAY;
            cal.add(Calendar.DAY_OF_MONTH, -daysSinceMonday);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            periodStart = cal.getTimeInMillis();
            unitMs = 24L * 3600000L;
            totalUnits = 7;
        } else {
            cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            periodStart = cal.getTimeInMillis();
            unitMs = 24L * 3600000L;
            totalUnits = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
        }
        int start = startUnit;
        int end = endUnit;
        boolean full = start < 0 || end < 0 || end > totalUnits || start >= end;
        if (full) {
            start = 0;
            end = totalUnits;
        }
        snap.rangeStartUnit = start;
        snap.rangeEndUnit = end;
        snap.totalUnits = totalUnits;
        long rangeStart = periodStart + start * unitMs;
        long rangeEndExclusive = periodStart + end * unitMs;
        snap.startMs = rangeStart;
        snap.endMs = Math.max(rangeStart, Math.min(now, rangeEndExclusive));
        snap.monthPartialProbe = period == PERIOD_MONTH && full;
        snap.rangeLabel = rangeLabel(snap, periodStart, unitMs, totalUnits, now);

        UsageStatsManager usm = null;
        try {
            usm = (UsageStatsManager) appContext.getSystemService(Context.USAGE_STATS_SERVICE);
        } catch (Throwable ignored) {}
        if (usm == null) return snap;

        Map<String, long[]> totals = new HashMap<>();
        long[] systemAcc = new long[1];
        try {
            if (snap.monthPartialProbe) {
                // PICO's daily/monthly UsageStats buckets can start at boot or stats creation instead of the
                // calendar boundary. Reconstruct the calendar month from activity events instead.
                long probeFrom = Math.max(0L, snap.startMs - 45L * 24L * 3600L * 1000L);
                long earliest = collectEvents(usm, probeFrom, snap.startMs, snap.endMs, totals, systemAcc);
                if (earliest > snap.startMs + 10L * 60L * 1000L) {
                    snap.partialCoverage = true;
                    snap.coverageStartMs = earliest;
                    snap.rangeLabel = "本月 · " + new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(earliest))
                            + "起（系统只保留近期事件）";
                }
            } else {
                // Track from the start of the containing period so activities already in the foreground when the
                // selected range begins are counted from the range boundary instead of being missed.
                long earliest = collectEvents(usm, periodStart, snap.startMs, snap.endMs, totals, systemAcc);
                if (!full && earliest > snap.startMs + 10L * 60L * 1000L && snap.startMs < now) {
                    snap.partialCoverage = true;
                    snap.coverageStartMs = earliest;
                    snap.rangeLabel = snap.rangeLabel + "（系统只保留近期事件）";
                }
            }
            snap.available = true;
        } catch (Throwable ignored) {
            snap.available = false;
        }
        snap.systemUsageMs = systemAcc[0];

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

    /**
     * Adds foreground time overlapping [start, end], accumulates the union of all foreground
     * intervals into systemAcc, and returns the earliest event timestamp seen, or -1.
     */
    private static long collectEvents(UsageStatsManager usm, long queryFrom, long start, long end,
                                      Map<String, long[]> totals, long[] systemAcc) {
        UsageEvents events = usm.queryEvents(queryFrom, end);
        if (events == null) return -1L;
        long earliest = Long.MAX_VALUE;
        long unionStart = -1L;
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
                if (!activeSince.containsKey(pkg)) {
                    if (activeSince.isEmpty()) unionStart = rawTs;
                    activeSince.put(pkg, rawTs);
                }
                if (rawTs >= start) touchLastUsed(totals, pkg, ts);
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                    || type == UsageEvents.Event.ACTIVITY_STOPPED) {
                Long began = activeSince.remove(pkg);
                if (began != null) {
                    long segStart = Math.max(began, start);
                    long segEnd = Math.min(rawTs, end);
                    if (segEnd > segStart) addForeground(totals, pkg, segEnd - segStart);
                    if (activeSince.isEmpty() && unionStart >= 0L) {
                        long systemStart = Math.max(unionStart, start);
                        long systemEnd = Math.min(rawTs, end);
                        if (systemEnd > systemStart) {
                            systemAcc[0] = saturatedAdd(systemAcc[0], systemEnd - systemStart);
                        }
                        unionStart = -1L;
                    }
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
        if (!activeSince.isEmpty() && unionStart >= 0L) {
            long systemStart = Math.max(unionStart, start);
            if (end > systemStart) {
                systemAcc[0] = saturatedAdd(systemAcc[0], end - systemStart);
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

    private static String rangeLabel(UsageSnapshot snap, long periodStart, long unitMs, int totalUnits, long now) {
        SimpleDateFormat day = new SimpleDateFormat("M月d日", Locale.CHINA);
        SimpleDateFormat hour = new SimpleDateFormat("HH:mm", Locale.CHINA);
        boolean full = snap.rangeStartUnit == 0 && snap.rangeEndUnit == totalUnits;
        long rangeStart = periodStart + snap.rangeStartUnit * unitMs;
        long rangeEndExclusive = periodStart + snap.rangeEndUnit * unitMs;
        boolean future = rangeStart > now;
        if (snap.period == PERIOD_HOUR) {
            return "本小时 · " + hour.format(new Date(snap.startMs)) + "–" + hour.format(new Date(snap.endMs));
        }
        if (snap.period == PERIOD_DAY) {
            if (full) return "今日 · " + day.format(new Date(snap.endMs));
            String endText = snap.rangeEndUnit >= 24 ? "24:00" : String.format(Locale.CHINA, "%02d:00", snap.rangeEndUnit);
            String startText = String.format(Locale.CHINA, "%02d:00", snap.rangeStartUnit);
            return "今日 " + startText + "–" + endText + (future ? "（尚未开始）" : "");
        }
        if (snap.period == PERIOD_WEEK) {
            long lastDayMs = periodStart + (snap.rangeEndUnit - 1) * unitMs;
            String startText = day.format(new Date(rangeStart));
            String endText = day.format(new Date(Math.min(now, lastDayMs)));
            if (full) {
                return "本周 · " + (startText.equals(endText) ? endText : startText + "–" + endText);
            }
            String span = startText.equals(day.format(new Date(lastDayMs))) ? startText : startText + "–" + day.format(new Date(lastDayMs));
            return "本周 " + span + (future ? "（尚未开始）" : "");
        }
        if (snap.period == PERIOD_MONTH) {
            if (full) {
                return "本月 · " + new SimpleDateFormat("yyyy年M月", Locale.CHINA).format(new Date(snap.endMs));
            }
            long lastDayMs = periodStart + (snap.rangeEndUnit - 1) * unitMs;
            String startText = day.format(new Date(rangeStart));
            String lastText = day.format(new Date(lastDayMs));
            String span = startText.equals(lastText) ? startText : startText + "–" + lastText;
            return "本月 " + span + (future ? "（尚未开始）" : "");
        }
        return "";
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
