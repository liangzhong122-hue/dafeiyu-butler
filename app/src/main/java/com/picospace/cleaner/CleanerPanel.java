package com.picospace.cleaner;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.StatFs;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reusable view embedded in the PICO Spatial window. */
public final class CleanerPanel extends LinearLayout {
    private final Activity host;
    private boolean released;
    private static final String APP_VERSION = "v" + BuildConfig.VERSION_NAME;
    private static final int TAB_OVERVIEW = 0;
    private static final int TAB_APPS = 1;
    private static final int TAB_FILES_START = 2;
    private static final int TAB_COUNT = 5;

    private static final String[] FILE_TITLES = {"安装包文件", "视频文件", "其他大文件"};
    private static final String[] FILE_SUBTITLES = {
            "共享存储中的 .apk、.apks 与 .xapk，按体积从大到小排列",
            "共享存储中的视频文件，按体积从大到小排列",
            "不小于 50 MiB 的非安装包、非视频文件，按体积从大到小排列"
    };
    private static final String[] FILE_UNITS = {"个安装包", "个视频", "个大文件"};

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService executor;
    private FrameLayout content;
    private TextView headerStatus;
    private TextView refreshButton;
    private final NavItem[] navItems = new NavItem[TAB_COUNT];
    private final FilePage[] filePages = new FilePage[3];
    private final Set<String> selectedApkPaths = new LinkedHashSet<>();
    private final Set<String> selectedVideoPaths = new LinkedHashSet<>();
    private final Set<String> selectedOtherPaths = new LinkedHashSet<>();
    private int currentTab = TAB_OVERVIEW;

    private boolean usageGranted;
    private boolean allFilesGranted;
    private boolean appsLoading;
    private boolean appsLoaded;
    private boolean scanningFiles;
    private boolean showSystemApps;
    private static final int SORT_TOTAL = 0;
    private static final int SORT_INSTALL = 1;
    private static final int SORT_DATA = 2;
    private static final int SORT_CACHE = 3;
    private static final int SORT_NAME = 4;
    private static final String[] APP_SORT_LABELS = {
            "总占用（高→低）", "安装包（大→小）", "应用数据（大→小）", "缓存（大→小）", "应用名称（A→Z）"
    };
    private static final String[] APP_SORT_SHORT = {"总占用", "安装包", "应用数据", "缓存", "名称"};
    private int appSortMode = SORT_TOTAL;
    private ArrayList<AppStat> allApps = new ArrayList<>();
    private ScanResult scanResult;
    private int fileScanGeneration;
    private boolean uiBuilt;
    private int layoutWidthDp = 1280;
    private int layoutHeightDp = 800;
    private int layoutSignature = -1;
    private boolean splitInspector;
    private boolean compactChrome;
    private int listColumns = 1;
    private boolean resizeCheckPending;
    private String focusedAppPackage;
    private final String[] focusedFilePaths = new String[3];
    private AppsUi appsUi;

    private static final class NavItem {
        LinearLayout row;
        View dot;
        TextView label;
        TextView badge;
        int accent;
        int count = -1;
    }

    private static final class FilePage {
        int kind;
        LinearLayout root;
        LinearLayout permissionBanner;
        TextView summary;
        TextView empty;
        TextView selectedLabel;
        TextView selectAllButton;
        TextView deleteButton;
        LinearLayout actionBar;
        GridView grid;
        FilesAdapter adapter;
        TextView insType;
        TextView insTitle;
        TextView insSubtitle;
        TextView insBadge;
        TextView insSize;
        TextView insModified;
        TextView insBytes;
        LinearLayout insPackageBlock;
        TextView insPackage;
        TextView insPath;
        TextView insNote;
        TextView insDelete;
    }

    private static final class MetricViews {
        TextView value;
        TextView share;
        ProgressBar bar;
    }

    private static final class AppsUi {
        GridView grid;
        AppsAdapter adapter;
        TextView sortButton;
        ImageView insIcon;
        TextView insName;
        TextView insKind;
        TextView insPackage;
        TextView insTotal;
        MetricViews insInstall;
        MetricViews insData;
        MetricViews insCache;
        TextView insNotice;
        TextView insAction;
    }

    private static final class RankEntry {
        String name;
        String detail;
        String glyph;
        long size;
        int accent;
        int background;
        Runnable action;
    }

    public CleanerPanel(Activity host) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        setBackgroundColor(UiKit.BG);
        executor = Executors.newFixedThreadPool(2);
        host.setContentView(this);
        android.util.DisplayMetrics metrics = host.getResources().getDisplayMetrics();
        configureLayout(metrics.widthPixels, metrics.heightPixels, metrics.density);
        buildUi();
        uiBuilt = true;
        showTab(TAB_OVERVIEW);
        syncPermissionsAndScan();
    }

    public void onHostResume() {
        if (uiBuilt && isActive()) syncPermissionsAndScan();
    }

    public void rebuildForHost() {
        if (!uiBuilt || !isActive()) return;
        // PICO can resize or rescale a spatial window without recreating the activity.
        // Recompute tiers from the window itself, not from the unchanged panel alone.
        android.util.DisplayMetrics metrics = host.getResources().getDisplayMetrics();
        int width = getWidth() > 0 ? getWidth() : metrics.widthPixels;
        int height = getHeight() > 0 ? getHeight() : metrics.heightPixels;
        configureLayout(width, height, metrics.density);
        rebuildTree();
    }

    public void dispose() {
        released = true;
        uiBuilt = false;
        fileScanGeneration++;
        mainHandler.removeCallbacksAndMessages(null);
        if (executor != null) executor.shutdownNow();
    }

    private boolean isActive() {
        return uiBuilt && !released && host != null && !host.isFinishing() && !host.isDestroyed();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!uiBuilt || released || resizeCheckPending || w <= 0 || h <= 0) return;
        resizeCheckPending = true;
        mainHandler.post(new Runnable() {
            @Override public void run() {
                resizeCheckPending = false;
                if (!isActive() || getWidth() <= 0 || getHeight() <= 0) return;
                float density = getResources().getDisplayMetrics().density;
                int previous = layoutSignature;
                configureLayout(getWidth(), getHeight(), density);
                if (layoutSignature != previous) rebuildTree();
            }
        });
    }

    private void configureLayout(int widthPx, int heightPx, float density) {
        if (widthPx <= 0 || heightPx <= 0 || density <= 0f) return;
        layoutWidthDp = Math.max(1, Math.round(widthPx / density));
        layoutHeightDp = Math.max(1, Math.round(heightPx / density));
        splitInspector = layoutWidthDp >= 980;
        compactChrome = layoutWidthDp < 1120 || layoutHeightDp < 700;
        int sidebarDp = compactChrome ? 172 : 188;
        int contentDp = Math.max(1, layoutWidthDp - sidebarDp - 1);
        int listDp = contentDp;
        if (splitInspector) {
            int usable = Math.max(1, contentDp - 12);
            listDp = Math.round(usable * 0.58f);
        }
        listColumns = 1;
        if (splitInspector && listDp >= 1350) listColumns = 3;
        else if (splitInspector && listDp >= 780) listColumns = 2;
        layoutSignature = (splitInspector ? 4 : 0) + (compactChrome ? 2 : 0) + listColumns;
    }

    private void rebuildTree() {
        buildUi();
        updateHeader();
        updateNavCounts();
        showTab(currentTab);
    }

    private void buildUi() {
        appsUi = null;
        removeAllViews();
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(host, compactChrome ? 64 : 76)));

        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setBackgroundColor(UiKit.BG);
        body.addView(buildSidebar(), new LinearLayout.LayoutParams(
                UiKit.dp(host, compactChrome ? 172 : 188), LinearLayout.LayoutParams.MATCH_PARENT));
        View divider = new View(host);
        divider.setBackgroundColor(UiKit.STROKE);
        body.addView(divider, new LinearLayout.LayoutParams(UiKit.dp(host, 1), LinearLayout.LayoutParams.MATCH_PARENT));
        content = new FrameLayout(host);
        content.setBackgroundColor(UiKit.BG);
        body.addView(content, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        addView(root, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        for (int kind = StorageScanner.KIND_APK; kind <= StorageScanner.KIND_OTHER; kind++) {
            filePages[kind - 1] = buildFilePage(kind);
        }
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.rgb(11, 23, 40));
        header.setPadding(UiKit.dp(host, compactChrome ? 15 : 20), UiKit.dp(host, 6),
                UiKit.dp(host, compactChrome ? 15 : 20), UiKit.dp(host, 6));

        View mark = new View(host);
        mark.setBackground(UiKit.rounded(UiKit.ACCENT, 3, host));
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(UiKit.dp(host, 4), UiKit.dp(host, compactChrome ? 28 : 32));
        markLp.rightMargin = UiKit.dp(host, 12);
        header.addView(mark, markLp);

        LinearLayout titles = new LinearLayout(host);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = UiKit.text(host, "PICO 空间清理", compactChrome ? 22 : 23, UiKit.TEXT, true);
        titles.addView(title);
        headerStatus = UiKit.text(host, "正在读取内部存储…", compactChrome ? 11.5f : 12.5f, UiKit.SECONDARY, false);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = UiKit.dp(host, 3);
        titles.addView(headerStatus, statusLp);
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        if (layoutWidthDp >= 960) {
            TextView privacy = UiKit.badge(host, "纯本地扫描", UiKit.ACCENT, UiKit.GREEN_BG);
            privacy.setTextSize(compactChrome ? 11.5f : 12.5f);
            privacy.setPadding(UiKit.dp(host, 11), UiKit.dp(host, 5), UiKit.dp(host, 11), UiKit.dp(host, 5));
            LinearLayout.LayoutParams privacyLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            privacyLp.rightMargin = UiKit.dp(host, 10);
            header.addView(privacy, privacyLp);
        }

        refreshButton = UiKit.button(host, "重新扫描", UiKit.ACCENT, Color.rgb(4, 34, 31));
        refreshButton.setTextSize(compactChrome ? 13 : 14);
        refreshButton.setMinWidth(UiKit.dp(host, compactChrome ? 102 : 112));
        refreshButton.setMinHeight(UiKit.dp(host, compactChrome ? 34 : 38));
        refreshButton.setPadding(UiKit.dp(host, compactChrome ? 12 : 16), UiKit.dp(host, 5),
                UiKit.dp(host, compactChrome ? 12 : 16), UiKit.dp(host, 5));
        refreshButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onRefreshClicked(); }
        });
        header.addView(refreshButton);
        return header;
    }

    private View buildSidebar() {
        ScrollView scroll = new ScrollView(host);
        scroll.setBackgroundColor(UiKit.SIDEBAR);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout side = new LinearLayout(host);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackgroundColor(UiKit.SIDEBAR);
        side.setPadding(UiKit.dp(host, compactChrome ? 13 : 15), UiKit.dp(host, compactChrome ? 9 : 11),
                UiKit.dp(host, compactChrome ? 13 : 15), UiKit.dp(host, 8));
        scroll.addView(side, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        TextView eyebrow = UiKit.medium(host, "SPACE EXPLORER", 10.5f, UiKit.ACCENT);
        eyebrow.setLetterSpacing(0.11f);
        side.addView(eyebrow);
        TextView name = UiKit.text(host, "存储管理", compactChrome ? 20 : 21, UiKit.TEXT, true);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = UiKit.dp(host, 2);
        side.addView(name, nameLp);
        TextView device = UiKit.text(host, "PICO Space Pro · 本机", 11.5f, UiKit.SECONDARY, false);
        LinearLayout.LayoutParams deviceLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        deviceLp.topMargin = UiKit.dp(host, 2);
        side.addView(device, deviceLp);

        int[] accents = {UiKit.ACCENT, UiKit.BLUE, UiKit.ORANGE, UiKit.PURPLE, UiKit.RED};
        String[] labels = {"存储总览", "应用占用", "安装包", "视频文件", "其他大文件"};
        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            final NavItem item = new NavItem();
            item.accent = accents[i];
            LinearLayout row = UiKit.row(host);
            row.setPadding(UiKit.dp(host, 9), UiKit.dp(host, compactChrome ? 6 : 7), UiKit.dp(host, 8), UiKit.dp(host, compactChrome ? 6 : 7));
            row.setClickable(true);
            row.setFocusable(true);
            View dot = new View(host);
            dot.setBackground(UiKit.rounded(item.accent, 4, host));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiKit.dp(host, 4), UiKit.dp(host, 20));
            dotLp.rightMargin = UiKit.dp(host, 10);
            row.addView(dot, dotLp);
            TextView label = UiKit.medium(host, labels[i], compactChrome ? 15 : 15.5f, UiKit.SECONDARY);
            row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView badge = UiKit.medium(host, "", 11.5f, item.accent);
            badge.setGravity(Gravity.CENTER);
            row.addView(badge);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { showTab(index); }
            });
            item.row = row;
            item.dot = dot;
            item.label = label;
            item.badge = badge;
            navItems[i] = item;
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = UiKit.dp(host, i == 0 ? (compactChrome ? 8 : 10) : 3);
            side.addView(row, rowLp);
        }

        TextView version = UiKit.text(host, APP_VERSION + "  ·  PICO Spatial", 11, UiKit.MUTED, false);
        version.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams versionLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        versionLp.topMargin = UiKit.dp(host, 8);
        side.addView(version, versionLp);
        return scroll;
    }

    private void showTab(int index) {
        if (index < 0 || index >= TAB_COUNT || content == null) return;
        if (index != TAB_APPS) appsUi = null;
        View page;
        if (index == TAB_OVERVIEW) page = createOverviewPage();
        else if (index == TAB_APPS) page = createAppsPage();
        else page = filePages[index - TAB_FILES_START].root;
        content.removeAllViews();
        content.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        currentTab = index;
        updateNavStyles();
        if (index >= TAB_FILES_START) updateFilePage(index - TAB_FILES_START + 1);
    }

    private void updateNavStyles() {
        for (int i = 0; i < TAB_COUNT; i++) {
            NavItem item = navItems[i];
            if (item == null) continue;
            boolean selected = i == currentTab;
            item.row.setBackground(UiKit.ripple(UiKit.alpha(item.accent, selected ? 31 : 0), 16, host));
            item.dot.setAlpha(selected ? 1f : 0.48f);
            item.label.setTextColor(selected ? UiKit.TEXT : UiKit.SECONDARY);
            item.label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            item.badge.setTextColor(UiKit.alpha(item.accent, selected ? 255 : 190));
            if (item.count < 0) item.badge.setVisibility(View.GONE);
            else {
                item.badge.setVisibility(View.VISIBLE);
                item.badge.setText(String.valueOf(item.count));
            }
        }
    }

    private void updateNavCounts() {
        if (navItems[TAB_APPS] == null) return;
        navItems[TAB_APPS].count = usageGranted && appsLoaded ? countVisibleApps() : -1;
        for (int k = 0; k < 3; k++) {
            NavItem item = navItems[TAB_FILES_START + k];
            if (item != null) item.count = allFilesGranted && scanResult != null ? scanResult.listFor(k + 1).size() : -1;
        }
        updateNavStyles();
    }

    private int countVisibleApps() {
        if (showSystemApps) return allApps.size();
        int count = 0;
        for (AppStat stat : allApps) if (stat.userApp) count++;
        return count;
    }

    private long sumApps(List<AppStat> apps) {
        long sum = 0;
        for (AppStat app : apps) sum += app.totalBytes;
        return sum;
    }

    private long sumFiles() {
        if (scanResult == null) return 0;
        return scanResult.totalBytes(StorageScanner.KIND_APK)
                + scanResult.totalBytes(StorageScanner.KIND_VIDEO)
                + scanResult.totalBytes(StorageScanner.KIND_OTHER);
    }

    private boolean isBusy() {
        return appsLoading || scanningFiles;
    }

    private void updateHeader() {
        if (headerStatus == null) return;
        try {
            StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            long total = stat.getTotalBytes();
            long avail = stat.getAvailableBytes();
            long used = Math.max(0, total - avail);
            headerStatus.setText("内部存储  ·  已用 " + StorageScanner.formatBytes(used)
                    + " / " + StorageScanner.formatBytes(total));
        } catch (Throwable error) {
            headerStatus.setText("内部存储统计暂不可用");
        }
        refreshButton.setText(isBusy() ? "扫描中…" : "重新扫描");
        refreshButton.setAlpha(isBusy() ? 0.62f : 1f);
    }

    private LinearLayout permissionBanner(boolean filesPermission) {
        final int accent = filesPermission ? UiKit.ORANGE : UiKit.BLUE;
        final int fill = filesPermission ? UiKit.ORANGE_BG : UiKit.BLUE_BG;
        LinearLayout card = UiKit.row(host);
        card.setBackground(UiKit.outlined(fill, UiKit.alpha(accent, 115), 19, 1, host));
        card.setPadding(UiKit.dp(host, 18), UiKit.dp(host, 16), UiKit.dp(host, 16), UiKit.dp(host, 16));
        TextView mark = UiKit.medium(host, filesPermission ? "!" : "i", 19, accent);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(UiKit.rounded(UiKit.alpha(accent, 48), 22, host));
        card.addView(mark, new LinearLayout.LayoutParams(UiKit.dp(host, 38), UiKit.dp(host, 38)));

        LinearLayout words = new LinearLayout(host);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = UiKit.medium(host, filesPermission ? "开启文件访问，扫描安装包与视频" : "开启应用占用统计权限", 16, accent);
        words.addView(title);
        TextView description = UiKit.text(host,
                filesPermission
                        ? "用于查看共享存储中的安装包、视频和大文件；删除前会再次确认。"
                        : "用于读取每个应用的安装包、数据与缓存大小；实际缓存清理会打开系统应用信息页。",
                13.5f, UiKit.TEXT, false);
        description.setAlpha(0.78f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = UiKit.dp(host, 6);
        words.addView(description, descLp);
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        wordsLp.leftMargin = UiKit.dp(host, 14);
        wordsLp.rightMargin = UiKit.dp(host, 18);
        card.addView(words, wordsLp);

        TextView go = UiKit.button(host, "去授权", accent, Color.rgb(6, 29, 36));
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (filesPermission) openAllFilesSettings(); else openUsageSettings();
            }
        });
        card.addView(go);
        return card;
    }

    private TextView bigButton(String text, int fill, int color, int accent) {
        return UiKit.button(host, text, fill, color);
    }

    private View createOverviewPage() {
        ScrollView scroll = new ScrollView(host);
        scroll.setBackgroundColor(UiKit.BG);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(UiKit.dp(host, 28), UiKit.dp(host, 24), UiKit.dp(host, 28), UiKit.dp(host, 28));

        LinearLayout titleRow = UiKit.row(host);
        LinearLayout titleWords = new LinearLayout(host);
        titleWords.setOrientation(LinearLayout.VERTICAL);
        titleWords.addView(UiKit.text(host, "存储总览", 28, UiKit.TEXT, true));
        TextView intro = UiKit.text(host, "分清应用、安装包和媒体文件，再决定清理什么。", 14.5f, UiKit.SECONDARY, false);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        introLp.topMargin = UiKit.dp(host, 8);
        titleWords.addView(intro, introLp);
        titleRow.addView(titleWords, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (isBusy()) {
            titleRow.addView(UiKit.badge(host, "正在扫描", UiKit.ORANGE, UiKit.ORANGE_BG));
        }
        column.addView(titleRow);
        column.addView(buildHeroCard(), margins(matchWrap(), 0, 20, 0, 0));

        if (!usageGranted) column.addView(permissionBanner(false), margins(matchWrap(), 0, 14, 0, 0));
        if (!allFilesGranted) column.addView(permissionBanner(true), margins(matchWrap(), 0, 14, 0, 0));

        TextView metricsTitle = UiKit.text(host, "占用构成", 19, UiKit.TEXT, true);
        column.addView(metricsTitle, margins(wrapWrap(), 0, 25, 0, 0));

        LinearLayout rowApps = UiKit.row(host);
        View cardApps = metricCard("应用占用", appsValue(), appsDetail(), "应", UiKit.BLUE, UiKit.BLUE_BG,
                new Runnable() { @Override public void run() { showTab(TAB_APPS); } });
        rowApps.addView(cardApps, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 0, 0, 8, 0));
        View cardApk = metricCard("安装包文件", fileValue(StorageScanner.KIND_APK), fileDetail(StorageScanner.KIND_APK), "包", UiKit.ORANGE, UiKit.ORANGE_BG,
                new Runnable() { @Override public void run() { showTab(TAB_FILES_START); } });
        rowApps.addView(cardApk, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 8, 0, 0, 0));
        column.addView(rowApps, margins(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT), 0, 13, 0, 0));

        LinearLayout rowFiles = UiKit.row(host);
        View cardVideo = metricCard("视频文件", fileValue(StorageScanner.KIND_VIDEO), fileDetail(StorageScanner.KIND_VIDEO), "影", UiKit.PURPLE, UiKit.PURPLE_BG,
                new Runnable() { @Override public void run() { showTab(TAB_FILES_START + 1); } });
        rowFiles.addView(cardVideo, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 0, 0, 8, 0));
        View cardOther = metricCard("其他大文件", fileValue(StorageScanner.KIND_OTHER), fileDetail(StorageScanner.KIND_OTHER), "大", UiKit.RED, UiKit.RED_BG,
                new Runnable() { @Override public void run() { showTab(TAB_FILES_START + 2); } });
        rowFiles.addView(cardOther, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 8, 0, 0, 0));
        column.addView(rowFiles, margins(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT), 0, 12, 0, 0));

        LinearLayout section = UiKit.row(host);
        TextView topTitle = UiKit.text(host, "占用大户", 19, UiKit.TEXT, true);
        section.addView(topTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (appsLoaded || scanResult != null) {
            section.addView(UiKit.text(host, "点按一项查看详情", 13.5f, UiKit.SECONDARY, false));
        }
        column.addView(section, margins(matchWrap(), 0, 25, 0, 0));

        ArrayList<RankEntry> ranking = buildRanking();
        if (ranking.isEmpty()) {
            LinearLayout state = new LinearLayout(host);
            state.setBackground(UiKit.outlined(UiKit.CARD, UiKit.STROKE, 18, 1, host));
            state.setPadding(UiKit.dp(host, 22), UiKit.dp(host, 24), UiKit.dp(host, 22), UiKit.dp(host, 24));
            TextView msg = UiKit.text(host, isBusy() ? "正在分析，占用排行稍后出现…" :
                    (usageGranted || allFilesGranted ? "暂未发现可显示的占用项" : "授予权限后会自动扫描，无需手动运行命令"), 15.5f, UiKit.SECONDARY, false);
            msg.setGravity(Gravity.CENTER);
            state.addView(msg);
            column.addView(state, margins(matchWrap(), 0, 12, 0, 0));
        } else {
            for (RankEntry entry : ranking) {
                column.addView(buildRankRow(entry), margins(matchWrap(), 0, 10, 0, 0));
            }
        }

        TextView note = UiKit.text(host,
                "统计口径：应用来自系统 StorageStats；文件来自共享存储扫描，不含 Android/data 与 Android/obb。条形图以系统已用空间为总量，未识别部分保留为灰色；各项数值以卡片和对应栏目为准。",
                12.5f, UiKit.MUTED, false);
        note.setLineSpacing(0, 1.22f);
        column.addView(note, margins(matchWrap(), 2, 20, 2, 0));
        scroll.addView(column, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private View buildHeroCard() {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.outlined(Color.rgb(16, 44, 57), Color.rgb(34, 82, 92), 24, 1, host));
        card.setPadding(UiKit.dp(host, 26), UiKit.dp(host, 22), UiKit.dp(host, 26), UiKit.dp(host, 21));
        long total = 0, avail = 0, used = 0;
        try {
            StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            total = stat.getTotalBytes();
            avail = stat.getAvailableBytes();
            used = Math.max(0, total - avail);
        } catch (Throwable ignored) {}
        int percent = total > 0 ? (int) Math.round(used * 100.0 / total) : 0;

        LinearLayout top = UiKit.row(host);
        LinearLayout left = new LinearLayout(host);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView label = UiKit.medium(host, "内部存储 · 已用空间", 15, UiKit.ACCENT);
        left.addView(label);
        TextView big = UiKit.text(host, StorageScanner.formatBytes(used), 40, UiKit.TEXT, true);
        LinearLayout.LayoutParams bigLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bigLp.topMargin = UiKit.dp(host, 7);
        left.addView(big, bigLp);
        TextView totalLabel = UiKit.text(host, "总容量 " + StorageScanner.formatBytes(total), 14, UiKit.SECONDARY, false);
        LinearLayout.LayoutParams totalLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        totalLp.topMargin = UiKit.dp(host, 8);
        left.addView(totalLabel, totalLp);
        top.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout right = new LinearLayout(host);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView freeLabel = UiKit.medium(host, "当前可用", 14.5f, UiKit.SECONDARY);
        freeLabel.setGravity(Gravity.END);
        right.addView(freeLabel);
        TextView free = UiKit.text(host, StorageScanner.formatBytes(avail), 30, UiKit.ACCENT, true);
        free.setGravity(Gravity.END);
        LinearLayout.LayoutParams freeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        freeLp.topMargin = UiKit.dp(host, 8);
        right.addView(free, freeLp);
        TextView usedPct = UiKit.text(host, "已使用 " + percent + "%", 14, UiKit.SECONDARY, false);
        usedPct.setGravity(Gravity.END);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pctLp.topMargin = UiKit.dp(host, 8);
        right.addView(usedPct, pctLp);
        top.addView(right);
        card.addView(top);

        final int remainderColor = Color.rgb(75, 101, 125);
        final int[] segmentColors = {UiKit.BLUE, UiKit.ORANGE, UiKit.PURPLE, UiKit.RED, remainderColor};
        final long[] raw = {
                appsLoaded ? sumApps(allApps) : 0,
                scannedBytes(StorageScanner.KIND_APK),
                scannedBytes(StorageScanner.KIND_VIDEO),
                scannedBytes(StorageScanner.KIND_OTHER)
        };
        long known = 0;
        for (long part : raw) known = saturatedAdd(known, part);
        double scale = known > used && known > 0 ? (double) used / known : 1d;
        long[] plotted = new long[5];
        long coloredTotal = 0;
        for (int i = 0; i < raw.length; i++) {
            plotted[i] = scale == 1d ? raw[i] : (long) Math.floor(raw[i] * scale);
            coloredTotal = saturatedAdd(coloredTotal, plotted[i]);
            if (coloredTotal >= used) { coloredTotal = used; }
        }
        plotted[4] = Math.max(0, used - coloredTotal);
        StorageOverviewBar bar = new StorageOverviewBar(host);
        bar.setData(total, used, plotted, segmentColors);
        bar.setContentDescription(overviewDescription(used, plotted));
        card.addView(bar, margins(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(host, 26)), 0, 18, 0, 0));
        card.addView(buildStorageLegend(plotted, used, segmentColors), margins(matchWrap(), 0, 14, 0, 0));

        LinearLayout footer = UiKit.row(host);
        footer.addView(UiKit.text(host, "按已用空间占比绘制 · 灰色为未细分", 12.5f, UiKit.SECONDARY, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView formula = UiKit.text(host, "已用 = 总容量 − 当前可用", 12.5f, UiKit.MUTED, false);
        formula.setGravity(Gravity.END);
        footer.addView(formula);
        card.addView(footer, margins(matchWrap(), 0, 9, 0, 0));
        return card;
    }

    private String appsValue() {
        if (appsLoading && !appsLoaded) return "读取中…";
        if (!usageGranted) return "待授权";
        if (appsLoaded) return StorageScanner.formatBytes(sumApps(allApps));
        return "等待扫描";
    }

    private String appsDetail() {
        if (appsLoaded) return "已统计 " + allApps.size() + " 个应用 · 安装 / 数据 / 缓存";
        if (!usageGranted) return "需要应用占用统计权限";
        return appsLoading ? "正在读取系统应用存储统计" : "尚未读取";
    }

    private String fileValue(int kind) {
        if (!allFilesGranted) return "待授权";
        if (scanningFiles) return "扫描中…";
        if (scanResult == null) return "等待扫描";
        return StorageScanner.formatBytes(scanResult.totalBytes(kind));
    }

    private String fileDetail(int kind) {
        if (scanResult == null) {
            if (!allFilesGranted) return kind == StorageScanner.KIND_OTHER ? "≥50 MiB · 需要文件访问权限" : "需要文件访问权限";
            return scanningFiles ? "正在遍历共享存储" : "尚未扫描";
        }
        int count = scanResult.listFor(kind).size();
        if (kind == StorageScanner.KIND_APK) return count + " 个安装包 / 安装包集合";
        if (kind == StorageScanner.KIND_VIDEO) return count + " 个视频文件";
        return count + " 个文件 · 均为 ≥50 MiB";
    }

    private long scannedBytes(int kind) {
        if (!allFilesGranted || scanResult == null || scanningFiles) return 0;
        return Math.max(0, scanResult.totalBytes(kind));
    }

    private long saturatedAdd(long a, long b) {
        if (b > 0 && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        return a + Math.max(0, b);
    }

    private String overviewShare(long part, long used) {
        if (part <= 0 || used <= 0) return "0%";
        double share = part * 100d / used;
        return share < 0.1d && part > 0 ? "<0.1%" : String.format(Locale.CHINA, "%.1f%%", share);
    }

    private String overviewDescription(long used, long[] parts) {
        String[] names = {"应用占用", "安装包", "视频", "其他大文件", "未细分"};
        StringBuilder msg = new StringBuilder("已用空间构成：");
        for (int i = 0; i < names.length; i++) {
            if (i > 0) msg.append("；");
            msg.append(names[i]).append(" ").append(overviewShare(parts[i], used));
        }
        return msg.append("。点按下方占用卡片进入对应栏目。").toString();
    }

    private View buildStorageLegend(long[] parts, long used, int[] colors) {
        String[] labels = {"应用", "安装包", "视频", "其他", "未细分"};
        LinearLayout legend = UiKit.row(host);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout item = UiKit.row(host);
            View dot = new View(host);
            dot.setBackground(UiKit.rounded(colors[i], 5, host));
            item.addView(dot, new LinearLayout.LayoutParams(UiKit.dp(host, 9), UiKit.dp(host, 9)));
            TextView name = UiKit.medium(host, labels[i], compactChrome ? 12f : 13f, i == 4 ? UiKit.SECONDARY : UiKit.TEXT);
            item.addView(name, margins(wrapWrap(), 6, 0, 0, 0));
            TextView share = UiKit.medium(host, overviewShare(parts[i], used), compactChrome ? 12f : 13f, i == 4 ? UiKit.SECONDARY : colors[i]);
            item.addView(share, margins(wrapWrap(), 5, 0, 0, 0));
            legend.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        return legend;
    }

    private View metricCard(String label, String value, String detail, String glyph, int accent, int glyphBg, final Runnable action) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setMinimumHeight(UiKit.dp(host, 130));
        card.setBackground(UiKit.rippleOutlined(UiKit.CARD, UiKit.STROKE, 20, host));
        card.setClickable(true);
        card.setFocusable(true);
        card.setPadding(UiKit.dp(host, 19), UiKit.dp(host, 17), UiKit.dp(host, 19), UiKit.dp(host, 17));
        LinearLayout top = UiKit.row(host);
        TextView badge = UiKit.medium(host, glyph, 16, accent);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiKit.rounded(glyphBg, 12, host));
        top.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(host, 36), UiKit.dp(host, 36)));
        TextView title = UiKit.medium(host, label, 16.5f, UiKit.TEXT);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        titleLp.leftMargin = UiKit.dp(host, 12);
        top.addView(title, titleLp);
        TextView arrow = UiKit.medium(host, "查看 ›", 12.5f, accent);
        arrow.setGravity(Gravity.END);
        top.addView(arrow);
        card.addView(top);
        TextView valueView = UiKit.text(host, value, 29, accent, true);
        card.addView(valueView, margins(wrapWrap(), 0, 10, 0, 0));
        TextView detailView = UiKit.text(host, detail, 13, UiKit.SECONDARY, false);
        card.addView(detailView, margins(wrapWrap(), 0, 6, 0, 0));
        card.setContentDescription(label + "，" + value + "。" + detail + "。点按进入对应栏目");
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { action.run(); }
        });
        return card;
    }

    private ArrayList<RankEntry> buildRanking() {
        ArrayList<RankEntry> all = new ArrayList<>();
        if (appsLoaded) {
            ArrayList<AppStat> copy = new ArrayList<>(allApps);
            Collections.sort(copy, new Comparator<AppStat>() {
                @Override public int compare(AppStat a, AppStat b) { return Long.compare(b.totalBytes, a.totalBytes); }
            });
            int limit = Math.min(3, copy.size());
            for (int i = 0; i < limit; i++) {
                final AppStat stat = copy.get(i);
                if (stat.totalBytes <= 0) continue;
                RankEntry e = new RankEntry();
                e.name = stat.label;
                e.detail = "应用 · 安装 " + StorageScanner.formatBytes(stat.appBytes)
                        + " · 数据 " + StorageScanner.formatBytes(stat.dataBytes)
                        + " · 缓存 " + StorageScanner.formatBytes(stat.cacheBytes);
                e.glyph = "应";
                e.size = stat.totalBytes;
                e.accent = UiKit.BLUE;
                e.background = UiKit.BLUE_BG;
                e.action = new Runnable() { @Override public void run() { showAppDetail(stat); } };
                all.add(e);
            }
        }
        if (scanResult != null) {
            int[] kinds = {StorageScanner.KIND_APK, StorageScanner.KIND_VIDEO, StorageScanner.KIND_OTHER};
            String[] glyphs = {"包", "影", "大"};
            int[] accents = {UiKit.ORANGE, UiKit.PURPLE, UiKit.RED};
            int[] backgrounds = {UiKit.ORANGE_BG, UiKit.PURPLE_BG, UiKit.RED_BG};
            for (int i = 0; i < kinds.length; i++) {
                final int kind = kinds[i];
                List<FileItem> list = scanResult.listFor(kind);
                int limit = Math.min(2, list.size());
                for (int j = 0; j < limit; j++) {
                    final FileItem item = list.get(j);
                    RankEntry e = new RankEntry();
                    e.name = item.name;
                    e.detail = (kind == StorageScanner.KIND_APK ? "安装包" : kind == StorageScanner.KIND_VIDEO ? "视频" : "其他大文件")
                            + " · " + shortenPath(item.parent);
                    e.glyph = glyphs[i];
                    e.size = item.size;
                    e.accent = accents[i];
                    e.background = backgrounds[i];
                    e.action = new Runnable() { @Override public void run() { showFileDetail(kind, item); } };
                    all.add(e);
                }
            }
        }
        Collections.sort(all, new Comparator<RankEntry>() {
            @Override public int compare(RankEntry a, RankEntry b) { return Long.compare(b.size, a.size); }
        });
        while (all.size() > 6) all.remove(all.size() - 1);
        return all;
    }

    private String shortenPath(String path) {
        if (path == null || path.isEmpty()) return "共享存储";
        String prefix = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (path.startsWith(prefix)) {
            String relative = path.substring(prefix.length());
            if (relative.startsWith("/")) relative = relative.substring(1);
            return relative.isEmpty() ? "内部存储根目录" : relative;
        }
        return path;
    }

    private View buildRankRow(final RankEntry entry) {
        LinearLayout card = UiKit.row(host);
        card.setBackground(UiKit.rippleOutlined(UiKit.CARD, UiKit.STROKE, 18, host));
        card.setPadding(UiKit.dp(host, 17), UiKit.dp(host, 14), UiKit.dp(host, 18), UiKit.dp(host, 14));
        card.setClickable(true);
        card.setFocusable(true);
        TextView glyph = UiKit.medium(host, entry.glyph, 17, entry.accent);
        glyph.setGravity(Gravity.CENTER);
        glyph.setBackground(UiKit.rounded(entry.background, 13, host));
        card.addView(glyph, new LinearLayout.LayoutParams(UiKit.dp(host, 44), UiKit.dp(host, 44)));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = UiKit.medium(host, entry.name, 16.5f, UiKit.TEXT);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView detail = UiKit.text(host, entry.detail, 13, UiKit.SECONDARY, false);
        detail.setMaxLines(1);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailLp.topMargin = UiKit.dp(host, 6);
        texts.addView(detail, detailLp);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        textsLp.leftMargin = UiKit.dp(host, 14);
        textsLp.rightMargin = UiKit.dp(host, 15);
        card.addView(texts, textsLp);
        TextView size = UiKit.text(host, StorageScanner.formatBytes(entry.size), 20, entry.accent, true);
        size.setGravity(Gravity.END);
        card.addView(size);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { entry.action.run(); }
        });
        return card;
    }

    private View createAppsPage() {
        appsUi = null;
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        // Wide windows keep a live inspector beside the list; the system handles continuous world scaling.
        root.setPadding(UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, compactChrome ? 6 : 8),
                UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, 8));

        LinearLayout heading = UiKit.row(host);
        heading.addView(UiKit.text(host, "应用占用排行", compactChrome ? 21.5f : 23.5f, UiKit.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (appsLoading) {
            heading.addView(UiKit.badge(host, appsLoaded ? "正在刷新" : "正在统计", UiKit.BLUE, UiKit.BLUE_BG));
        } else if (usageGranted && appsLoaded) {
            LinearLayout totalBox = UiKit.row(host);
            TextView total = UiKit.text(host, "合计 " + StorageScanner.formatBytes(sumApps(allApps)), compactChrome ? 17 : 19, UiKit.BLUE, true);
            totalBox.addView(total);
            TextView caption = UiKit.medium(host, "· " + allApps.size() + " 个应用 · 系统统计", compactChrome ? 11.5f : 12.5f, UiKit.SECONDARY);
            totalBox.addView(caption, margins(wrapWrap(), 8, 0, 0, 0));
            heading.addView(totalBox);
        }
        root.addView(heading);

        if (!usageGranted) {
            root.addView(permissionBanner(false), margins(matchWrap(), 0, 14, 0, 0));
            root.addView(stateCard("等待应用占用统计权限", "授权后会自动读取每个应用的安装包、数据和缓存大小。\n也可以连接电脑运行随包 ADB 脚本完成授权。"), margins(matchWrap(), 0, 14, 0, 0));
            return root;
        }

        if (!appsLoaded && appsLoading) {
            root.addView(stateCard("正在统计各应用占用…", "正在向系统读取安装包、应用数据与缓存大小。首次读取可能需要几秒。"),
                    margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1), 0, 11, 0, 0));
            return root;
        }
        if (appsLoaded && allApps.isEmpty()) {
            root.addView(stateCard("没有读到应用统计", "确认已开启『使用情况访问 / 应用占用统计』权限，然后点右上角重新扫描。"),
                    margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1), 0, 11, 0, 0));
            return root;
        }

        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.TOP);
        LinearLayout left = new LinearLayout(host);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout filterRow = UiKit.row(host);
        CheckBox toggle = UiKit.checkbox(host, "显示系统应用");
        toggle.setText("显示系统应用");
        toggle.setTextColor(UiKit.SECONDARY);
        toggle.setTextSize(compactChrome ? 13.5f : 14.5f);
        toggle.setChecked(showSystemApps);
        toggle.setPadding(0, 0, 0, 0);
        toggle.setMinHeight(0);
        toggle.setMinimumHeight(0);
        toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(UiKit.BLUE));
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                if (showSystemApps == checked) return;
                showSystemApps = checked;
                showTab(TAB_APPS);
            }
        });
        filterRow.addView(toggle);
        TextView showing = UiKit.text(host, appsLoaded ? "显示 " + countVisibleApps() + " / " + allApps.size() + " 个" : "", compactChrome ? 12.5f : 13.5f, UiKit.MUTED, false);
        showing.setGravity(Gravity.START);
        filterRow.addView(showing, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 4, 0, 4, 0));
        TextView sortButton = UiKit.outlineButton(host, "排序：" + APP_SORT_SHORT[appSortMode] + " ▾", UiKit.BLUE, UiKit.alpha(UiKit.BLUE, 150));
        sortButton.setTextSize(compactChrome ? 12.5f : 13.5f);
        sortButton.setMinHeight(UiKit.dp(host, 32));
        sortButton.setMinWidth(0);
        sortButton.setPadding(UiKit.dp(host, 10), UiKit.dp(host, 4), UiKit.dp(host, 10), UiKit.dp(host, 4));
        sortButton.setContentDescription("选择应用排序方式，当前" + APP_SORT_LABELS[appSortMode]);
        sortButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseAppSort(); }
        });
        filterRow.addView(sortButton);
        left.addView(filterRow);

        GridView grid = new GridView(host);
        grid.setNumColumns(listColumns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setColumnWidth(1);
        grid.setHorizontalSpacing(UiKit.dp(host, listColumns >= 3 ? 6 : 8));
        grid.setVerticalSpacing(0);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        int gridTop = UiKit.dp(host, splitInspector ? 2 : 4);
        grid.setPadding(0, gridTop, 0, 0);

        appsUi = new AppsUi();
        appsUi.grid = grid;
        appsUi.sortButton = sortButton;
        final AppsAdapter adapter = new AppsAdapter(allApps);
        appsUi.adapter = adapter;
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppStat stat = (AppStat) adapter.getItem(position);
                if (splitInspector) {
                    focusedAppPackage = stat.packageName;
                    updateAppsInspector();
                    adapter.notifyDataSetChanged();
                } else {
                    showAppDetail(stat);
                }
            }
        });
        left.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        ensureFocusedApp();

        if (splitInspector) {
            body.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.58f));
            View gap = new View(host);
            body.addView(gap, new LinearLayout.LayoutParams(UiKit.dp(host, 12), 1));
            body.addView(buildAppsInspector(), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.42f));
            updateAppsInspector();
        } else {
            body.addView(left, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
        root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private View buildAppsInspector() {
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setBackground(UiKit.outlined(UiKit.CARD, UiKit.alpha(UiKit.BLUE, 115), 22, 1, host));
        int padH = UiKit.dp(host, 20);
        scroll.setPadding(padH, UiKit.dp(host, 17), padH, UiKit.dp(host, 17));

        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        TextView eyebrow = UiKit.medium(host, "应用详情  /  APP INSPECTOR", 10.5f, UiKit.alpha(UiKit.BLUE, 235));
        eyebrow.setLetterSpacing(0.075f);
        col.addView(eyebrow);

        LinearLayout identity = new LinearLayout(host);
        identity.setOrientation(LinearLayout.HORIZONTAL);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(host);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(UiKit.dp(host, 7), UiKit.dp(host, 7), UiKit.dp(host, 7), UiKit.dp(host, 7));
        icon.setBackground(UiKit.rounded(UiKit.BLUE_BG, 14, host));
        identity.addView(icon, new LinearLayout.LayoutParams(UiKit.dp(host, 50), UiKit.dp(host, 50)));
        LinearLayout names = new LinearLayout(host);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView name = UiKit.text(host, "", 20, UiKit.TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(name);
        TextView kind = UiKit.medium(host, "", 12.5f, UiKit.BLUE);
        names.addView(kind, margins(wrapWrap(), 0, 3, 0, 0));
        identity.addView(names, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 12, 0, 0, 0));
        LinearLayout.LayoutParams identityLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        identityLp.topMargin = UiKit.dp(host, 9);
        col.addView(identity, identityLp);

        col.addView(UiKit.text(host, "包名", 11.5f, UiKit.MUTED, true), margins(wrapWrap(), 0, 11, 0, 0));
        TextView pkg = UiKit.text(host, "", 13.5f, UiKit.SECONDARY, false);
        pkg.setLineSpacing(0, 1.12f);
        col.addView(pkg, margins(matchWrap(), 0, 2, 0, 0));
        col.addView(UiKit.text(host, "总占用", 11.5f, UiKit.MUTED, true), margins(wrapWrap(), 0, 9, 0, 0));
        TextView total = UiKit.text(host, "—", 31, UiKit.BLUE, true);
        col.addView(total, margins(wrapWrap(), 0, 0, 0, 0));

        MetricViews install = addInspectorMetric(col, "安装包", UiKit.BLUE, UiKit.dp(host, 10));
        MetricViews data = addInspectorMetric(col, "应用数据", UiKit.ACCENT, UiKit.dp(host, 8));
        MetricViews cache = addInspectorMetric(col, "缓存数据", UiKit.ORANGE, UiKit.dp(host, 8));

        TextView notice = UiKit.text(host, "", 12, UiKit.SECONDARY, false);
        notice.setLineSpacing(0, 1.15f);
        col.addView(notice, margins(matchWrap(), 0, 11, 0, 0));
        TextView action = UiKit.button(host, "打开系统应用信息  ›", UiKit.BLUE, Color.rgb(5, 24, 43));
        action.setTextSize(15);
        action.setMinHeight(UiKit.dp(host, 42));
        action.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                AppStat app = findFocusedApp();
                if (app != null) openAppDetails(app.packageName);
            }
        });
        col.addView(action, margins(matchWrap(), 0, 11, 0, 0));

        appsUi.insIcon = icon;
        appsUi.insName = name;
        appsUi.insKind = kind;
        appsUi.insPackage = pkg;
        appsUi.insTotal = total;
        appsUi.insInstall = install;
        appsUi.insData = data;
        appsUi.insCache = cache;
        appsUi.insNotice = notice;
        appsUi.insAction = action;
        return scroll;
    }

    private MetricViews addInspectorMetric(LinearLayout parent, String label, int accent, int topMarginPx) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.rounded(UiKit.CARD_ALT, 14, host));
        card.setPadding(UiKit.dp(host, 13), UiKit.dp(host, 9), UiKit.dp(host, 13), UiKit.dp(host, 9));
        LinearLayout line = new LinearLayout(host);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = UiKit.medium(host, label, 14, UiKit.TEXT);
        line.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView share = UiKit.text(host, "", 12.5f, UiKit.SECONDARY, false);
        line.addView(share);
        TextView value = UiKit.text(host, "—", 16.5f, accent, true);
        value.setGravity(Gravity.END);
        line.addView(value, margins(wrapWrap(), 9, 0, 0, 0));
        card.addView(line);
        ProgressBar bar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(UiKit.alpha(accent, 46)));
        bar.setMinimumHeight(0);
        card.addView(bar, margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(host, 6)), 0, 7, 0, 0));
        parent.addView(card, margins(matchWrap(), 0, topMarginPx, 0, 0));
        MetricViews views = new MetricViews();
        views.value = value;
        views.share = share;
        views.bar = bar;
        return views;
    }

    private View stateCard(String title, String body) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(UiKit.outlined(UiKit.CARD, UiKit.STROKE, 20, 1, host));
        card.setPadding(UiKit.dp(host, 28), UiKit.dp(host, 32), UiKit.dp(host, 28), UiKit.dp(host, 32));
        TextView titleView = UiKit.medium(host, title, 19, UiKit.TEXT);
        titleView.setGravity(Gravity.CENTER);
        card.addView(titleView);
        TextView bodyView = UiKit.text(host, body, 14.5f, UiKit.SECONDARY, false);
        bodyView.setGravity(Gravity.CENTER);
        bodyView.setLineSpacing(0, 1.25f);
        card.addView(bodyView, margins(wrapWrap(), 0, 12, 0, 0));
        return card;
    }

    private final class AppsAdapter extends BaseAdapter {
        private final ArrayList<AppStat> items = new ArrayList<>();

        AppsAdapter(List<AppStat> source) {
            for (AppStat stat : source) {
                if (showSystemApps || stat.userApp) items.add(stat);
            }
            sortItems();
        }

        void sortItems() {
            final java.text.Collator collator = java.text.Collator.getInstance(Locale.CHINA);
            Collections.sort(items, new Comparator<AppStat>() {
                @Override public int compare(AppStat a, AppStat b) {
                    int byName = collator.compare(a.label == null ? "" : a.label, b.label == null ? "" : b.label);
                    if (appSortMode == SORT_NAME) {
                        if (byName != 0) return byName;
                        return a.packageName.compareToIgnoreCase(b.packageName);
                    }
                    long av = sortableValue(a);
                    long bv = sortableValue(b);
                    int byValue = Long.compare(bv, av);
                    if (byValue != 0) return byValue;
                    return byName != 0 ? byName : a.packageName.compareToIgnoreCase(b.packageName);
                }
            });
        }

        private long sortableValue(AppStat stat) {
            if (appSortMode == SORT_INSTALL) return stat.appBytes;
            if (appSortMode == SORT_DATA) return stat.dataBytes;
            if (appSortMode == SORT_CACHE) return stat.cacheBytes;
            return stat.totalBytes;
        }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            final Holder holder;
            LinearLayout outer;
            int iconSize = UiKit.dp(host, compactChrome ? 36 : 40);
            if (convertView == null) {
                outer = new LinearLayout(host);
                outer.setOrientation(LinearLayout.VERTICAL);
                outer.setPadding(0, 0, 0, UiKit.dp(host, compactChrome ? 3 : 4));
                LinearLayout card = UiKit.row(host);
                card.setPadding(UiKit.dp(host, listColumns > 1 ? 10 : 12), UiKit.dp(host, compactChrome ? 4 : 5),
                        UiKit.dp(host, listColumns > 1 ? 10 : 12), UiKit.dp(host, compactChrome ? 4 : 5));
                holder = new Holder();
                holder.card = card;
                holder.icon = new ImageView(host);
                holder.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.icon.setPadding(UiKit.dp(host, 5), UiKit.dp(host, 5), UiKit.dp(host, 5), UiKit.dp(host, 5));
                holder.icon.setBackground(UiKit.rounded(UiKit.BLUE_BG, 11, host));
                card.addView(holder.icon, new LinearLayout.LayoutParams(iconSize, iconSize));

                LinearLayout middle = new LinearLayout(host);
                middle.setOrientation(LinearLayout.VERTICAL);
                holder.name = UiKit.medium(host, "", listColumns > 1 ? 15.5f : 17, UiKit.TEXT);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(TextUtils.TruncateAt.END);
                middle.addView(holder.name);
                holder.breakdown = UiKit.text(host, "", listColumns > 1 ? 12 : 13, UiKit.SECONDARY, false);
                holder.breakdown.setMaxLines(1);
                holder.breakdown.setSingleLine(true);
                holder.breakdown.setEllipsize(TextUtils.TruncateAt.END);
                middle.addView(holder.breakdown, margins(wrapWrap(), 0, 2, 0, 0));
                LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
                midLp.leftMargin = UiKit.dp(host, listColumns > 1 ? 9 : 11);
                midLp.rightMargin = UiKit.dp(host, listColumns > 1 ? 7 : 10);
                card.addView(middle, midLp);

                LinearLayout right = new LinearLayout(host);
                right.setOrientation(LinearLayout.VERTICAL);
                right.setGravity(Gravity.END);
                right.setMinimumWidth(UiKit.dp(host, listColumns > 1 ? 86 : 102));
                holder.total = UiKit.text(host, "", listColumns > 1 ? 18.5f : 20, UiKit.BLUE, true);
                holder.total.setGravity(Gravity.END);
                right.addView(holder.total);
                holder.hint = UiKit.medium(host, "详情  ›", listColumns > 1 ? 11.5f : 12.5f, UiKit.SECONDARY);
                holder.hint.setGravity(Gravity.END);
                right.addView(holder.hint, margins(wrapWrap(), 0, 2, 0, 0));
                card.addView(right);
                outer.addView(card, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                outer.setTag(holder);
            } else {
                outer = (LinearLayout) convertView;
                holder = (Holder) outer.getTag();
            }
            final AppStat stat = items.get(position);
            holder.stat = stat;
            boolean focused = splitInspector && stat.packageName.equals(focusedAppPackage);
            holder.card.setBackground(UiKit.rippleOutlined(focused ? UiKit.CARD_ALT : UiKit.CARD,
                    focused ? UiKit.BLUE : UiKit.STROKE, 16, host));
            holder.name.setText(stat.label);
            String breakdown = listColumns > 1
                    ? "数据 " + StorageScanner.formatBytes(stat.dataBytes) + " · 缓存 " + StorageScanner.formatBytes(stat.cacheBytes)
                    : "安装 " + StorageScanner.formatBytes(stat.appBytes)
                    + "  ·  数据 " + StorageScanner.formatBytes(stat.dataBytes)
                    + "  ·  缓存 " + StorageScanner.formatBytes(stat.cacheBytes);
            holder.breakdown.setText(breakdown);
            holder.total.setText(StorageScanner.formatBytes(stat.totalBytes));
            holder.hint.setText(focused ? "查看中" : (splitInspector ? "详情  ›" : "查看  ›"));
            holder.hint.setTextColor(focused ? UiKit.BLUE : UiKit.SECONDARY);
            if (stat.icon != null) {
                holder.icon.setImageDrawable(stat.icon);
            } else {
                holder.icon.setImageDrawable(null);
            }
            holder.card.setContentDescription(stat.label + "，包名 " + stat.packageName
                    + "，总占用 " + StorageScanner.formatBytes(stat.totalBytes)
                    + "，安装包 " + StorageScanner.formatBytes(stat.appBytes)
                    + "，数据 " + StorageScanner.formatBytes(stat.dataBytes)
                    + "，缓存 " + StorageScanner.formatBytes(stat.cacheBytes)
                    + (splitInspector ? "。点按在右侧查看详情" : "。点按查看详情"));
            holder.card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (splitInspector) {
                        if (stat.packageName.equals(focusedAppPackage)) return;
                        focusedAppPackage = stat.packageName;
                        notifyDataSetChanged();
                        updateAppsInspector();
                    } else {
                        showAppDetail(stat);
                    }
                }
            });
            return outer;
        }

        private final class Holder {
            LinearLayout card;
            ImageView icon;
            TextView name;
            TextView breakdown;
            TextView total;
            TextView hint;
            AppStat stat;
        }
    }

    private AppStat findFocusedApp() {
        if (focusedAppPackage == null || !usageGranted || !appsLoaded) return null;
        for (AppStat stat : allApps) {
            if (stat.packageName.equals(focusedAppPackage) && (showSystemApps || stat.userApp)) return stat;
        }
        return null;
    }

    private void ensureFocusedApp() {
        if (appsUi == null || appsUi.adapter == null) return;
        if (findFocusedApp() != null) return;
        focusedAppPackage = null;
        if (!splitInspector) return;
        for (AppStat stat : appsUi.adapter.items) {
            focusedAppPackage = stat.packageName;
            break;
        }
    }

    private void chooseAppSort() {
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle("应用排序方式")
                .setSingleChoiceItems(APP_SORT_LABELS, appSortMode, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        appSortMode = which;
                        if (appsUi != null) {
                            if (appsUi.adapter != null) {
                                appsUi.adapter.sortItems();
                                appsUi.adapter.notifyDataSetChanged();
                            }
                            if (appsUi.sortButton != null) {
                                appsUi.sortButton.setText("排序：" + APP_SORT_SHORT[appSortMode] + " ▾");
                                appsUi.sortButton.setContentDescription("选择应用排序方式，当前" + APP_SORT_LABELS[appSortMode]);
                            }
                        }
                        ensureFocusedApp();
                        updateAppsInspector();
                        d.dismiss();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        styleDialog(dialog, false);
    }

    private void updateAppsInspector() {
        if (appsUi == null || appsUi.insTotal == null) return;
        AppStat stat = findFocusedApp();
        if (stat == null) {
            appsUi.insIcon.setImageDrawable(null);
            appsUi.insName.setText("选择一个应用");
            appsUi.insKind.setText("应用详情");
            appsUi.insPackage.setText(splitInspector ? "点按左侧列表中的任意应用，在这里持续查看明细。" : "");
            appsUi.insTotal.setText("—");
            bindInspectorMetric(appsUi.insInstall, 0, 0);
            bindInspectorMetric(appsUi.insData, 0, 0);
            bindInspectorMetric(appsUi.insCache, 0, 0);
            appsUi.insNotice.setText("右侧详情会随选择更新；左侧可继续滚动和比较。");
            appsUi.insAction.setEnabled(false);
            appsUi.insAction.setAlpha(0.42f);
            return;
        }
        if (stat.icon != null) appsUi.insIcon.setImageDrawable(stat.icon);
        else appsUi.insIcon.setImageDrawable(null);
        appsUi.insName.setText(stat.label);
        appsUi.insKind.setText((stat.userApp ? "用户应用" : "系统应用") + "  ·  应用占用明细");
        appsUi.insPackage.setText(stat.packageName);
        appsUi.insTotal.setText(StorageScanner.formatBytes(stat.totalBytes));
        bindInspectorMetric(appsUi.insInstall, stat.appBytes, stat.totalBytes);
        bindInspectorMetric(appsUi.insData, stat.dataBytes, stat.totalBytes);
        bindInspectorMetric(appsUi.insCache, stat.cacheBytes, stat.totalBytes);
        appsUi.insNotice.setText(stat.statsAvailable
                ? "安装包、应用数据与缓存均来自系统统计。清理缓存需进入系统应用信息。"
                : "系统未返回此应用的完整统计，安装包大小来自文件信息。");
        appsUi.insAction.setEnabled(true);
        appsUi.insAction.setAlpha(1f);
    }

    private void bindInspectorMetric(MetricViews metric, long bytes, long total) {
        double percent = total > 0 ? Math.max(0d, Math.min(100d, bytes * 100d / total)) : 0d;
        metric.value.setText(total > 0 ? StorageScanner.formatBytes(bytes) : "—");
        metric.share.setText(total > 0 ? String.format(Locale.CHINA, "%.1f%%", percent) : "");
        metric.bar.setProgress((int) Math.round(percent * 10d));
    }

    private void showAppDetail(final AppStat stat) {
        StringBuilder msg = new StringBuilder();
        msg.append("包名  ").append(stat.packageName).append("\n\n");
        msg.append("安装包    ").append(StorageScanner.formatBytes(stat.appBytes)).append("\n");
        msg.append("应用数据  ").append(StorageScanner.formatBytes(stat.dataBytes)).append("\n");
        msg.append("缓存数据  ").append(StorageScanner.formatBytes(stat.cacheBytes)).append("\n");
        msg.append("合计占用  ").append(StorageScanner.formatBytes(stat.totalBytes)).append("\n\n");
        if (!stat.statsAvailable) msg.append("系统未返回此应用的完整统计，安装包大小来自文件信息。\n\n");
        msg.append("本应用负责定位占用；系统缓存的实际清理入口在『应用信息 → 存储』。");
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle(stat.label)
                .setMessage(msg.toString())
                .setNegativeButton("关闭", null)
                .setPositiveButton("应用信息", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { openAppDetails(stat.packageName); }
                }).show();
        styleDialog(dialog, false);
    }

    private FilePage buildFilePage(int kind) {
        final FilePage page = new FilePage();
        page.kind = kind;
        final int accent = fileAccent(kind);
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.setPadding(UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, compactChrome ? 6 : 8),
                UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, 8));
        page.root = root;
        int idx = kind - 1;
        LinearLayout heading = UiKit.row(host);
        LinearLayout words = new LinearLayout(host);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(UiKit.text(host, FILE_TITLES[idx], compactChrome ? 21.5f : 23.5f, UiKit.TEXT, true));
        page.summary = UiKit.medium(host, "准备读取共享存储…", compactChrome ? 12 : 13, accent);
        words.addView(page.summary, margins(wrapWrap(), 0, 2, 0, 0));
        heading.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        page.selectAllButton = UiKit.outlineButton(host, "全选", accent, UiKit.alpha(accent, 160));
        page.selectAllButton.setTextSize(compactChrome ? 13 : 14);
        page.selectAllButton.setMinHeight(UiKit.dp(host, compactChrome ? 30 : 32));
        page.selectAllButton.setMinWidth(UiKit.dp(host, compactChrome ? 88 : 96));
        page.selectAllButton.setPadding(UiKit.dp(host, 11), UiKit.dp(host, 3), UiKit.dp(host, 11), UiKit.dp(host, 3));
        page.selectAllButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (scanResult == null) return;
                List<FileItem> items = scanResult.listFor(kind);
                Set<String> selected = selectedSet(kind);
                if (!items.isEmpty() && selected.size() == items.size()) selected.clear();
                else for (FileItem item : items) selected.add(item.path);
                updateFilePage(kind);
            }
        });
        heading.addView(page.selectAllButton);
        root.addView(heading);
        page.permissionBanner = permissionBanner(true);
        root.addView(page.permissionBanner, margins(matchWrap(), 0, 10, 0, 0));

        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.TOP);
        LinearLayout left = new LinearLayout(host);
        left.setOrientation(LinearLayout.VERTICAL);

        FrameLayout listArea = new FrameLayout(host);
        GridView grid = new GridView(host);
        grid.setNumColumns(listColumns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setColumnWidth(1);
        grid.setHorizontalSpacing(UiKit.dp(host, listColumns >= 3 ? 6 : 8));
        grid.setVerticalSpacing(0);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, UiKit.dp(host, 3), 0, UiKit.dp(host, 2));
        page.grid = grid;
        TextView empty = UiKit.text(host, "", 16, UiKit.SECONDARY, false);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(0, 1.25f);
        page.empty = empty;
        listArea.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        listArea.addView(empty, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        grid.setEmptyView(empty);
        page.adapter = new FilesAdapter(kind);
        grid.setAdapter(page.adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                FileItem item = (FileItem) page.adapter.getItem(position);
                if (splitInspector) {
                    focusedFilePaths[kind - 1] = item.path;
                    updateFilePage(kind);
                } else {
                    showFileDetail(kind, item);
                }
            }
        });
        left.addView(listArea, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout action = UiKit.row(host);
        action.setBackground(UiKit.outlined(UiKit.CARD, UiKit.STROKE, 18, 1, host));
        action.setPadding(UiKit.dp(host, 15), UiKit.dp(host, compactChrome ? 3 : 4), UiKit.dp(host, 10), UiKit.dp(host, compactChrome ? 3 : 4));
        page.selectedLabel = UiKit.text(host, "已选 0 项 · 0 B", compactChrome ? 13.5f : 14.5f, UiKit.SECONDARY, false);
        action.addView(page.selectedLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        page.deleteButton = bigButton("删除所选", UiKit.RED, Color.rgb(42, 9, 17), accent);
        page.deleteButton.setTextSize(compactChrome ? 13.5f : 14.5f);
        page.deleteButton.setMinHeight(UiKit.dp(host, compactChrome ? 30 : 34));
        page.deleteButton.setPadding(UiKit.dp(host, 15), UiKit.dp(host, 4), UiKit.dp(host, 15), UiKit.dp(host, 4));
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        delLp.leftMargin = UiKit.dp(host, 10);
        page.deleteButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { confirmSelectedDelete(kind); }
        });
        action.addView(page.deleteButton, delLp);
        page.actionBar = action;
        left.addView(action, margins(matchWrap(), 0, 6, 0, 0));

        if (splitInspector) {
            body.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.58f));
            View gap = new View(host);
            body.addView(gap, new LinearLayout.LayoutParams(UiKit.dp(host, 12), 1));
            body.addView(buildFileInspector(page, accent), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.42f));
        } else {
            body.addView(left, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
        root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private int fileAccent(int kind) {
        return kind == StorageScanner.KIND_APK ? UiKit.ORANGE : kind == StorageScanner.KIND_VIDEO ? UiKit.PURPLE : UiKit.RED;
    }

    private int fileBackground(int kind) {
        return kind == StorageScanner.KIND_APK ? UiKit.ORANGE_BG : kind == StorageScanner.KIND_VIDEO ? UiKit.PURPLE_BG : UiKit.RED_BG;
    }

    private String fileGlyph(int kind) {
        return kind == StorageScanner.KIND_APK ? "APK" : kind == StorageScanner.KIND_VIDEO ? "影" : "大";
    }

    private View buildFileInspector(FilePage page, int accent) {
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setBackground(UiKit.outlined(UiKit.CARD, UiKit.alpha(accent, 125), 22, 1, host));
        int padH = UiKit.dp(host, 20);
        scroll.setPadding(padH, UiKit.dp(host, 17), padH, UiKit.dp(host, 17));
        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        LinearLayout top = new LinearLayout(host);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);
        LinearLayout words = new LinearLayout(host);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView type = UiKit.medium(host, FILE_TITLES[page.kind - 1] + "  /  FILE INSPECTOR", 11, accent);
        type.setLetterSpacing(0.055f);
        words.addView(type);
        TextView title = UiKit.text(host, "点选一个文件", 21, UiKit.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(0, 1.05f);
        words.addView(title, margins(matchWrap(), 0, 6, 0, 0));
        TextView subtitle = UiKit.text(host, "", 13, accent, false);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setLineSpacing(0, 1.1f);
        subtitle.setVisibility(View.GONE);
        words.addView(subtitle, margins(matchWrap(), 0, 5, 0, 0));
        top.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = UiKit.medium(host, fileGlyph(page.kind), 16.5f, accent);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiKit.rounded(fileBackground(page.kind), 14, host));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(UiKit.dp(host, 46), UiKit.dp(host, 46));
        badgeLp.leftMargin = UiKit.dp(host, 10);
        top.addView(badge, badgeLp);
        col.addView(top);

        col.addView(UiKit.text(host, "文件大小", 11.5f, UiKit.MUTED, true), margins(wrapWrap(), 0, 14, 0, 0));
        TextView size = UiKit.text(host, "—", 31, accent, true);
        col.addView(size, margins(wrapWrap(), 0, 1, 0, 0));

        LinearLayout meta = new LinearLayout(host);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setBackground(UiKit.rounded(UiKit.CARD_ALT, 14, host));
        meta.setPadding(UiKit.dp(host, 13), UiKit.dp(host, 9), UiKit.dp(host, 13), UiKit.dp(host, 10));
        LinearLayout modifiedBox = new LinearLayout(host);
        modifiedBox.setOrientation(LinearLayout.VERTICAL);
        modifiedBox.addView(UiKit.medium(host, "修改时间", 11.5f, UiKit.MUTED));
        TextView modified = UiKit.medium(host, "—", 14, UiKit.TEXT);
        modified.setMaxLines(1);
        modifiedBox.addView(modified, margins(wrapWrap(), 0, 3, 0, 0));
        meta.addView(modifiedBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout bytesBox = new LinearLayout(host);
        bytesBox.setOrientation(LinearLayout.VERTICAL);
        bytesBox.setGravity(Gravity.END);
        bytesBox.addView(UiKit.medium(host, "精确大小", 11.5f, UiKit.MUTED));
        TextView bytes = UiKit.medium(host, "—", 14, UiKit.TEXT);
        bytes.setGravity(Gravity.END);
        bytes.setMaxLines(1);
        bytesBox.addView(bytes, margins(wrapWrap(), 0, 3, 0, 0));
        meta.addView(bytesBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        col.addView(meta, margins(matchWrap(), 0, 13, 0, 0));

        LinearLayout packageBlock = new LinearLayout(host);
        packageBlock.setOrientation(LinearLayout.VERTICAL);
        packageBlock.addView(UiKit.text(host, "包名", 11.5f, UiKit.MUTED, true));
        TextView packageName = UiKit.medium(host, "", 14, UiKit.TEXT);
        packageName.setLineSpacing(0, 1.15f);
        packageBlock.addView(packageName, margins(matchWrap(), 0, 3, 0, 0));
        packageBlock.setVisibility(View.GONE);
        col.addView(packageBlock, margins(matchWrap(), 0, 13, 0, 0));

        col.addView(UiKit.text(host, "完整路径", 11.5f, UiKit.MUTED, true), margins(wrapWrap(), 0, 13, 0, 0));
        TextView path = UiKit.text(host, "", 13.5f, UiKit.SECONDARY, false);
        path.setLineSpacing(0, 1.17f);
        col.addView(path, margins(matchWrap(), 0, 3, 0, 0));
        TextView note = UiKit.text(host, "", 12.5f, UiKit.SECONDARY, false);
        note.setLineSpacing(0, 1.17f);
        col.addView(note, margins(matchWrap(), 0, 13, 0, 0));
        TextView delete = bigButton("删除此文件", UiKit.RED, Color.rgb(42, 9, 17), accent);
        delete.setTextSize(15);
        delete.setMinHeight(UiKit.dp(host, 44));
        delete.setPadding(UiKit.dp(host, 16), UiKit.dp(host, 7), UiKit.dp(host, 16), UiKit.dp(host, 7));
        delete.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                FileItem target = findFocusedFile(page.kind);
                if (target != null) confirmDelete(page.kind, Collections.singletonList(target));
            }
        });
        col.addView(delete, margins(matchWrap(), 0, 14, 0, 0));

        page.insType = type;
        page.insTitle = title;
        page.insSubtitle = subtitle;
        page.insBadge = badge;
        page.insSize = size;
        page.insModified = modified;
        page.insBytes = bytes;
        page.insPackageBlock = packageBlock;
        page.insPackage = packageName;
        page.insPath = path;
        page.insNote = note;
        page.insDelete = delete;
        return scroll;
    }

    private final class FilesAdapter extends BaseAdapter {
        private final int kind;
        private final float density;

        FilesAdapter(int kind) {
            this.kind = kind;
            this.density = getResources().getDisplayMetrics().density;
        }

        @Override public int getCount() {
            return scanResult == null ? 0 : scanResult.listFor(kind).size();
        }

        @Override public Object getItem(int position) {
            return scanResult.listFor(kind).get(position);
        }

        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            final FileHolder holder;
            LinearLayout outer;
            int checkSize = UiKit.dp(host, compactChrome ? 36 : 40);
            int badgeSize = UiKit.dp(host, compactChrome ? 34 : 38);
            if (convertView == null) {
                outer = new LinearLayout(host);
                outer.setOrientation(LinearLayout.VERTICAL);
                outer.setPadding(0, 0, 0, UiKit.dp(host, compactChrome ? 3 : 4));
                LinearLayout card = UiKit.row(host);
                card.setPadding(UiKit.dp(host, compactChrome ? 3 : 4), UiKit.dp(host, compactChrome ? 3 : 4),
                        UiKit.dp(host, listColumns > 1 ? 8 : 11), UiKit.dp(host, compactChrome ? 3 : 4));
                holder = new FileHolder();
                holder.card = card;
                holder.check = UiKit.checkbox(host, "");
                holder.check.setPadding(0, 0, 0, 0);
                holder.check.setMinimumHeight(0);
                holder.check.setMinHeight(0);
                holder.check.setMinimumWidth(0);
                holder.check.setMinWidth(0);
                card.addView(holder.check, new LinearLayout.LayoutParams(checkSize, checkSize));
                holder.badge = UiKit.medium(host, "", listColumns > 1 ? 11.5f : 12.5f, UiKit.TEXT);
                holder.badge.setGravity(Gravity.CENTER);
                card.addView(holder.badge, new LinearLayout.LayoutParams(badgeSize, badgeSize));
                LinearLayout middle = new LinearLayout(host);
                middle.setOrientation(LinearLayout.VERTICAL);
                holder.name = UiKit.medium(host, "", listColumns > 1 ? 15 : 16, UiKit.TEXT);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                middle.addView(holder.name);
                holder.parent = UiKit.text(host, "", listColumns > 1 ? 11 : 11.5f, UiKit.SECONDARY, false);
                holder.parent.setMaxLines(1);
                holder.parent.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                middle.addView(holder.parent, margins(wrapWrap(), 0, 1, 0, 0));
                LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
                midLp.leftMargin = UiKit.dp(host, listColumns > 1 ? 7 : 10);
                midLp.rightMargin = UiKit.dp(host, listColumns > 1 ? 6 : 9);
                card.addView(middle, midLp);
                LinearLayout right = new LinearLayout(host);
                right.setOrientation(LinearLayout.VERTICAL);
                right.setGravity(Gravity.END);
                right.setMinimumWidth(UiKit.dp(host, listColumns > 1 ? 82 : 94));
                holder.size = UiKit.text(host, "", listColumns > 1 ? 17.5f : 19, UiKit.TEXT, true);
                holder.size.setGravity(Gravity.END);
                right.addView(holder.size);
                holder.date = UiKit.text(host, "", listColumns > 1 ? 10.5f : 11.5f, UiKit.SECONDARY, false);
                holder.date.setGravity(Gravity.END);
                right.addView(holder.date, margins(wrapWrap(), 0, 2, 0, 0));
                card.addView(right);
                outer.addView(card, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                outer.setTag(holder);
            } else {
                outer = (LinearLayout) convertView;
                holder = (FileHolder) outer.getTag();
            }
            final FileItem item = (FileItem) getItem(position);
            final int accent = fileAccent(kind);
            final int bg = fileBackground(kind);
            holder.badge.setText(fileGlyph(kind));
            holder.badge.setTextColor(accent);
            holder.badge.setBackground(UiKit.rounded(bg, 11, host));
            holder.name.setText(item.name);
            String locationAndDetail = shortenPath(item.parent);
            if (kind == StorageScanner.KIND_APK) {
                if (listColumns > 1) {
                    locationAndDetail = item.apkPackage != null
                            ? item.apkPackage + (item.apkVersion != null ? "  ·  v" + item.apkVersion : "")
                            : "安装包文件";
                } else {
                    locationAndDetail += item.apkPackage != null
                            ? "  ·  " + item.apkPackage + (item.apkVersion != null ? "  ·  v" + item.apkVersion : "")
                            : "  ·  安装包文件";
                }
            }
            holder.parent.setText(locationAndDetail);
            holder.size.setTextColor(accent);
            holder.size.setText(StorageScanner.formatBytes(item.size));
            String modified = StorageScanner.formatTime(item.modified);
            holder.date.setText(listColumns > 1 && modified.length() > 5 ? modified.substring(5) : modified);
            final Set<String> selected = selectedSet(kind);
            final boolean isSelected = selected.contains(item.path);
            final boolean focused = splitInspector && item.path.equals(focusedFilePaths[kind - 1]);
            int fill = isSelected ? Color.rgb(24, 48, 64) : focused ? UiKit.CARD_ALT : UiKit.CARD;
            holder.card.setBackground(UiKit.rippleOutlined(fill, isSelected || focused ? accent : UiKit.STROKE, 15, host));
            holder.check.setOnCheckedChangeListener(null);
            holder.check.setChecked(isSelected);
            holder.check.setContentDescription((isSelected ? "取消选择 " : "选择 ") + item.name);
            holder.check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                    if (checked) selected.add(item.path); else selected.remove(item.path);
                    updateFilePage(kind);
                }
            });
            holder.card.setContentDescription(item.name + "，大小 " + StorageScanner.formatBytes(item.size)
                    + "，位置 " + shortenPath(item.parent)
                    + "，路径 " + item.path + (splitInspector ? "。点按在右侧查看详情" : "。点按查看详情"));
            holder.card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (splitInspector) {
                        if (item.path.equals(focusedFilePaths[kind - 1])) return;
                        focusedFilePaths[kind - 1] = item.path;
                        updateFilePage(kind);
                    } else {
                        showFileDetail(kind, item);
                    }
                }
            });
            return outer;
        }

        private final class FileHolder {
            LinearLayout card;
            CheckBox check;
            TextView badge;
            TextView name;
            TextView parent;
            TextView size;
            TextView date;
        }
    }

    private Set<String> selectedSet(int kind) {
        if (kind == StorageScanner.KIND_APK) return selectedApkPaths;
        if (kind == StorageScanner.KIND_VIDEO) return selectedVideoPaths;
        return selectedOtherPaths;
    }

    private void clearSelections() {
        selectedApkPaths.clear();
        selectedVideoPaths.clear();
        selectedOtherPaths.clear();
    }

    private void updateFilePage(int kind) {
        if (kind < 1 || kind > 3) return;
        final FilePage page = filePages[kind - 1];
        if (page == null) return;
        page.permissionBanner.setVisibility(allFilesGranted ? View.GONE : View.VISIBLE);
        List<FileItem> items = scanResult == null ? Collections.<FileItem>emptyList() : scanResult.listFor(kind);
        if (!allFilesGranted) {
            page.summary.setText("等待文件访问权限 · 授权后自动开始扫描");
            page.empty.setText("需要『所有文件访问』权限\n授权后将在本机扫描共享存储");
        } else if (scanningFiles && scanResult == null) {
            page.summary.setText("正在扫描共享存储…");
            page.empty.setText("正在遍历文件，较大的存储可能需要一点时间…");
        } else if (scanResult == null) {
            page.summary.setText("尚未扫描");
            page.empty.setText("点右上角『重新扫描』开始");
        } else {
            page.summary.setText("共 " + items.size() + " " + FILE_UNITS[kind - 1]
                    + "  ·  合计 " + StorageScanner.formatBytes(scanResult.totalBytes(kind)));
            if (kind == StorageScanner.KIND_APK) page.empty.setText("没有发现 .apk / .apks / .xapk 文件");
            else if (kind == StorageScanner.KIND_VIDEO) page.empty.setText("没有发现常见格式的视频文件");
            else page.empty.setText("没有发现 ≥50 MiB 的其他文件");
        }
        Set<String> selected = selectedSet(kind);
        int count = 0;
        long bytes = 0;
        for (FileItem item : items) {
            if (selected.contains(item.path)) { count++; bytes += item.size; }
        }
        boolean canSelect = allFilesGranted && scanResult != null && !items.isEmpty();
        boolean showBar = canSelect && count > 0;
        page.actionBar.setVisibility(showBar ? View.VISIBLE : View.GONE);
        page.selectAllButton.setVisibility(canSelect ? View.VISIBLE : View.GONE);
        page.selectedLabel.setText("已选 " + count + " 项  ·  " + StorageScanner.formatBytes(bytes));
        page.selectAllButton.setText(!items.isEmpty() && count == items.size() ? "取消全选" : "全选");
        page.deleteButton.setAlpha(count > 0 ? 1f : 0.38f);
        page.deleteButton.setEnabled(count > 0);
        page.adapter.notifyDataSetChanged();
        updateFileInspector(page, kind, items);
    }

    private FileItem findFocusedFile(int kind) {
        if (scanResult == null || !allFilesGranted) return null;
        String path = focusedFilePaths[kind - 1];
        if (path == null) return null;
        for (FileItem item : scanResult.listFor(kind)) {
            if (path.equals(item.path)) return item;
        }
        return null;
    }

    private void updateFileInspector(FilePage page, int kind, List<FileItem> items) {
        if (page == null || page.insDelete == null) return;
        int accent = fileAccent(kind);
        boolean dataReady = allFilesGranted && scanResult != null;
        FileItem item = null;
        if (dataReady) {
            String path = focusedFilePaths[kind - 1];
            if (path != null) {
                for (FileItem candidate : items) {
                    if (path.equals(candidate.path)) {
                        item = candidate;
                        break;
                    }
                }
            }
            if (item == null && !items.isEmpty()) {
                item = items.get(0);
                focusedFilePaths[kind - 1] = item.path;
            } else if (item == null) {
                focusedFilePaths[kind - 1] = null;
            }
        }
        page.insBadge.setTextColor(accent);
        page.insBadge.setBackground(UiKit.rounded(fileBackground(kind), 14, host));
        page.insSize.setTextColor(accent);
        if (item == null) {
            page.insType.setText(FILE_TITLES[kind - 1] + "  /  FILE INSPECTOR");
            page.insTitle.setText(!allFilesGranted ? "等待文件权限" : (scanResult == null ? "正在读取文件" : "暂无可查看的文件"));
            page.insSubtitle.setVisibility(View.GONE);
            page.insSize.setText("—");
            page.insModified.setText("—");
            page.insBytes.setText("—");
            page.insPackageBlock.setVisibility(View.GONE);
            page.insPath.setText(!allFilesGranted
                    ? "授权『所有文件访问』后，点按左侧文件即可在这里查看完整路径。"
                    : (scanResult == null ? "扫描完成后，点按左侧文件即可在这里持续查看详情。" : "当前分类没有可查看的文件。"));
            page.insNote.setText("右侧详情会随左侧选择更新；勾选只用于批量清理，不会切换正在查看的文件。");
            page.insDelete.setEnabled(false);
            page.insDelete.setAlpha(0.38f);
            return;
        }
        page.insType.setText(FILE_TITLES[kind - 1] + "  /  FILE INSPECTOR");
        page.insTitle.setText(item.name);
        StringBuilder sub = new StringBuilder();
        if (kind == StorageScanner.KIND_APK) {
            if (item.apkLabel != null && !item.apkLabel.isEmpty()) sub.append("解析应用  ").append(item.apkLabel);
            if (item.apkVersion != null && !item.apkVersion.isEmpty()) {
                if (sub.length() > 0) sub.append("  ·  ");
                sub.append("版本  v").append(item.apkVersion);
            }
            if (sub.length() == 0 && item.apkPackage != null && !item.apkPackage.isEmpty()) sub.append("已解析安装包信息");
        }
        if (sub.length() > 0) {
            page.insSubtitle.setText(sub.toString());
            page.insSubtitle.setVisibility(View.VISIBLE);
        } else {
            page.insSubtitle.setVisibility(View.GONE);
        }
        page.insSize.setText(StorageScanner.formatBytes(item.size));
        page.insModified.setText(StorageScanner.formatTime(item.modified));
        page.insBytes.setText(String.format(Locale.CHINA, "%,d 字节", item.size));
        if (kind == StorageScanner.KIND_APK && item.apkPackage != null && !item.apkPackage.isEmpty()) {
            page.insPackage.setText(item.apkPackage);
            page.insPackageBlock.setVisibility(View.VISIBLE);
        } else {
            page.insPackageBlock.setVisibility(View.GONE);
        }
        page.insPath.setText(item.path);
        page.insNote.setText(kind == StorageScanner.KIND_APK
                ? "删除只移除这个安装包文件，不会卸载已经安装的应用。"
                : (kind == StorageScanner.KIND_VIDEO
                ? "删除会移除这个视频文件；操作前请确认不再需要它。"
                : "删除会永久移除这个大文件，不进入回收站；请先核对完整路径。"));
        page.insDelete.setEnabled(true);
        page.insDelete.setAlpha(1f);
    }

    private void showFileDetail(final int kind, final FileItem item) {
        StringBuilder msg = new StringBuilder();
        String typeName = kind == StorageScanner.KIND_APK ? "安装包文件" : kind == StorageScanner.KIND_VIDEO ? "视频文件" : "其他大文件";
        msg.append("类型  ").append(typeName).append("\n");
        if (kind == StorageScanner.KIND_APK && item.apkLabel != null && !item.apkLabel.isEmpty()) {
            msg.append("解析名称  ").append(item.apkLabel).append("\n");
        }
        if (kind == StorageScanner.KIND_APK && item.apkPackage != null) {
            msg.append("包名  ").append(item.apkPackage).append("\n");
            if (item.apkVersion != null) msg.append("版本  ").append(item.apkVersion).append("\n");
        }
        msg.append("大小  ").append(StorageScanner.formatBytes(item.size)).append("  (").append(item.size).append(" 字节)\n");
        msg.append("修改时间  ").append(StorageScanner.formatTime(item.modified)).append("\n\n");
        msg.append("完整路径\n").append(item.path).append("\n\n");
        msg.append("删除只移除这个文件，不会卸载已安装的应用。");
        final String title = (kind == StorageScanner.KIND_APK && item.apkLabel != null && !item.apkLabel.isEmpty()) ? item.apkLabel : item.name;
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle(title)
                .setMessage(msg.toString())
                .setNegativeButton("关闭", null)
                .setPositiveButton("删除此文件", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        confirmDelete(kind, Collections.singletonList(item));
                    }
                }).show();
        styleDialog(dialog, true);
    }

    private void confirmSelectedDelete(int kind) {
        if (scanResult == null) return;
        Set<String> selected = selectedSet(kind);
        ArrayList<FileItem> chosen = new ArrayList<>();
        for (FileItem item : scanResult.listFor(kind)) if (selected.contains(item.path)) chosen.add(item);
        if (!chosen.isEmpty()) confirmDelete(kind, chosen);
    }

    private void confirmDelete(final int kind, final List<FileItem> chosen) {
        if (chosen.isEmpty()) return;
        long total = 0;
        for (FileItem item : chosen) total += item.size;
        StringBuilder names = new StringBuilder();
        int listed = Math.min(chosen.size(), 6);
        for (int i = 0; i < listed; i++) {
            names.append("• ").append(chosen.get(i).name).append("\n");
        }
        if (chosen.size() > listed) names.append("… 以及另外 ").append(chosen.size() - listed).append(" 个文件\n");
        String title = chosen.size() == 1 ? "永久删除这个文件？" : "永久删除选中的 " + chosen.size() + " 个文件？";
        String message = "将释放约 " + StorageScanner.formatBytes(total) + "。\n\n" + names
                + "\n文件从内部存储直接删除，不进入回收站。\n请确认它们不再需要。";
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton("永久删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { performDelete(kind, chosen); }
                }).show();
        styleDialog(dialog, true);
    }

    private void styleDialog(AlertDialog dialog, boolean destructive) {
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (positive != null) positive.setTextColor(destructive ? UiKit.RED : UiKit.ACCENT);
        if (negative != null) negative.setTextColor(UiKit.SECONDARY);
    }

    private void performDelete(int kind, List<FileItem> chosen) {
        if (scanResult == null) return;
        if (!hasAllFilesPermission()) {
            allFilesGranted = false;
            Toast.makeText(host, "文件访问权限已关闭，请重新授权", Toast.LENGTH_LONG).show();
            refreshVisibleUi();
            return;
        }
        int removed = 0;
        long freed = 0;
        final ArrayList<String> deletedVideos = new ArrayList<>();
        final ArrayList<String> failures = new ArrayList<>();
        for (FileItem item : chosen) {
            File file = item.file;
            if (file.isFile() && file.delete()) {
                removed++;
                freed += item.size;
                scanResult.listFor(kind).remove(item);
                selectedSet(kind).remove(item.path);
                if (kind == StorageScanner.KIND_VIDEO) deletedVideos.add(item.path);
            } else if (!file.exists()) {
                removed++;
                freed += item.size;
                scanResult.listFor(kind).remove(item);
                selectedSet(kind).remove(item.path);
            } else {
                failures.add(item.name);
            }
        }
        if (!deletedVideos.isEmpty()) {
            try {
                MediaScannerConnection.scanFile(host.getApplicationContext(),
                        deletedVideos.toArray(new String[0]), null, null);
            } catch (Throwable ignored) {}
        }
        updateHeader();
        updateNavCounts();
        for (int k = StorageScanner.KIND_APK; k <= StorageScanner.KIND_OTHER; k++) updateFilePage(k);
        if (removed > 0) {
            Toast.makeText(host, "已删除 " + removed + " 个文件，释放 " + StorageScanner.formatBytes(freed), Toast.LENGTH_LONG).show();
        }
        if (!failures.isEmpty()) {
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < Math.min(failures.size(), 6); i++) {
                if (i > 0) list.append("\n");
                list.append("• ").append(failures.get(i));
            }
            if (failures.size() > 6) list.append("\n…等 ").append(failures.size()).append(" 个文件");
            AlertDialog dialog = new AlertDialog.Builder(host)
                    .setTitle(failures.size() + " 个文件未能删除")
                    .setMessage("请确认文件访问权限仍然开启，或文件没有被其他应用占用。\n\n" + list)
                    .setPositiveButton("知道了", null).show();
            styleDialog(dialog, false);
        }
    }

    private boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) host.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), host.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable error) {
            return false;
        }
    }

    private boolean hasAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try { return Environment.isExternalStorageManager(); } catch (Throwable ignored) { return false; }
        }
        return host.checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void syncPermissionsAndScan() {
        boolean newUsage = hasUsageAccess();
        boolean newFiles = hasAllFilesPermission();
        if (usageGranted && !newUsage) {
            allApps = new ArrayList<>();
            appsLoaded = false;
        }
        if (allFilesGranted && !newFiles) {
            fileScanGeneration++;
            scanningFiles = false;
            scanResult = null;
            clearSelections();
        }
        usageGranted = newUsage;
        allFilesGranted = newFiles;
        if (usageGranted && !appsLoading && !appsLoaded) startAppsScan();
        if (allFilesGranted && !scanningFiles && scanResult == null) startFileScan();
        refreshVisibleUi();
    }

    private void refreshVisibleUi() {
        if (!uiBuilt) return;
        updateHeader();
        updateNavCounts();
        if (currentTab == TAB_OVERVIEW || currentTab == TAB_APPS) showTab(currentTab);
        else {
            for (int k = StorageScanner.KIND_APK; k <= StorageScanner.KIND_OTHER; k++) updateFilePage(k);
        }
    }

    private void startAppsScan() {
        if (!usageGranted || appsLoading) return;
        appsLoading = true;
        refreshVisibleUi();
        executor.execute(new Runnable() {
            @Override public void run() {
                final ArrayList<AppStat> found = StorageScanner.scanApps(host);
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!isActive()) return;
                        appsLoading = false;
                        allApps = found;
                        appsLoaded = true;
                        refreshVisibleUi();
                    }
                });
            }
        });
    }

    private void startFileScan() {
        if (!allFilesGranted || scanningFiles) return;
        scanningFiles = true;
        scanResult = null;
        clearSelections();
        final int generation = ++fileScanGeneration;
        refreshVisibleUi();
        executor.execute(new Runnable() {
            @Override public void run() {
                final ScanResult found = StorageScanner.scanFiles(host.getApplicationContext());
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!isActive() || generation != fileScanGeneration) return;
                        scanningFiles = false;
                        scanResult = found;
                        refreshVisibleUi();
                    }
                });
            }
        });
    }

    private void onRefreshClicked() {
        if (isBusy()) return;
        boolean started = false;
        if (usageGranted && !appsLoading) { startAppsScan(); started = true; }
        if (allFilesGranted && !scanningFiles) { startFileScan(); started = true; }
        if (!started) {
            showTab(TAB_OVERVIEW);
            Toast.makeText(host, "先在总览中点『去授权』，或运行随包 ADB 授权脚本。", Toast.LENGTH_LONG).show();
        }
    }

    private void openUsageSettings() {
        try {
            host.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (Throwable error) {
            try {
                host.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(host, "无法打开此设置页，请运行随包 ADB 授权脚本。", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openAllFilesSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + host.getPackageName()));
            host.startActivity(intent);
        } catch (Throwable first) {
            try {
                host.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable second) {
                Toast.makeText(host, "无法打开此设置页，请运行随包 ADB 授权脚本。", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openAppDetails(String packageName) {
        try {
            host.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)));
        } catch (Throwable error) {
            Toast.makeText(host, "未能打开系统应用信息页", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margins(LinearLayout.LayoutParams lp, int left, int top, int right, int bottom) {
        lp.setMargins(UiKit.dp(host, left), UiKit.dp(host, top), UiKit.dp(host, right), UiKit.dp(host, bottom));
        return lp;
    }
}
