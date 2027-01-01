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
import java.util.HashMap;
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
    private static final int TAB_USAGE = 5;
    private static final int TAB_BATTERY = 6;
    private static final int TAB_COUNT = 7;
    private static final int MGMT_USAGE = 0;
    private static final int MGMT_BATTERY = 1;
    private static final int CHART_MAX_BARS = 8;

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
    private static final int SORT_INSTALLED = 5;
    private static final String[] APP_SORT_LABELS = {
            "总占用", "安装包", "应用数据", "缓存", "应用名称", "安装时间"
    };
    private int appSortMode = SORT_TOTAL;
    private boolean appSortAscending = false;
    private boolean overviewShowDonut = false;
    private boolean storageGroupExpanded = true;
    private boolean infoGroupExpanded = true;
    private LinearLayout storageGroupBody;
    private LinearLayout infoGroupBody;
    private TextView storageGroupArrow;
    private TextView infoGroupArrow;
    private LinearLayout storageGroupHeader;
    private LinearLayout infoGroupHeader;
    private static final int USAGE_PERIOD_HOUR = UsageScanner.PERIOD_HOUR;
    private static final int USAGE_PERIOD_DAY = UsageScanner.PERIOD_DAY;
    private static final int USAGE_PERIOD_MONTH = UsageScanner.PERIOD_MONTH;
    private int usagePeriod = USAGE_PERIOD_DAY;
    /** 2-hour slot start hour (0..22, even) selected in day mode, or -1 for the whole day. */
    private int usageSlotHour = -1;
    private boolean usageLoading = false;
    private boolean usageLoaded = false;
    private int usageGeneration = 0;
    private UsageScanner.UsageSnapshot usageSnapshot;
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
        TextView directionButton;
        ImageView insIcon;
        TextView insName;
        TextView insKind;
        TextView insPackage;
        TextView insInstalled;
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
        int sidebarDp = compactChrome ? 182 : 196;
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
                UiKit.dp(host, compactChrome ? 182 : 196), LinearLayout.LayoutParams.MATCH_PARENT));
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
        refreshButton.setTextSize(compactChrome ? 14.5f : 15.5f);
        refreshButton.setMinWidth(UiKit.dp(host, compactChrome ? 116 : 128));
        refreshButton.setMinHeight(UiKit.dp(host, 46));
        refreshButton.setPadding(UiKit.dp(host, compactChrome ? 15 : 18), UiKit.dp(host, 8),
                UiKit.dp(host, compactChrome ? 15 : 18), UiKit.dp(host, 8));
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
        TextView name = UiKit.text(host, "空间清理", compactChrome ? 20 : 21, UiKit.TEXT, true);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = UiKit.dp(host, 2);
        side.addView(name, nameLp);
        TextView device = UiKit.text(host, "PICO Space Pro · 本机", 11.5f, UiKit.SECONDARY, false);
        LinearLayout.LayoutParams deviceLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        deviceLp.topMargin = UiKit.dp(host, 2);
        side.addView(device, deviceLp);

        int[] accents = {UiKit.ACCENT, UiKit.BLUE, UiKit.ORANGE, UiKit.PURPLE, UiKit.RED, UiKit.GOLD, UiKit.ORANGE};
        String[] labels = {"存储总览", "应用占用", "安装包", "视频文件", "其他大文件", "使用时长", "耗电统计"};

        // Group 1: storage management (default expanded).
        storageGroupHeader = buildNavGroupHeader("存储管理", UiKit.ACCENT, false);
        side.addView(storageGroupHeader, margins(matchWrap(), 0, compactChrome ? 9 : 12, 0, 0));
        storageGroupBody = new LinearLayout(host);
        storageGroupBody.setOrientation(LinearLayout.VERTICAL);
        side.addView(storageGroupBody, matchWrap());
        for (int i = TAB_OVERVIEW; i < TAB_USAGE; i++) {
            storageGroupBody.addView(buildNavRow(i, labels[i], accents[i]), navRowParams(i == TAB_OVERVIEW, 0));
        }

        // Group 2: information lookup (default expanded).
        infoGroupHeader = buildNavGroupHeader("信息查看", UiKit.ORANGE, true);
        side.addView(infoGroupHeader, margins(matchWrap(), 0, compactChrome ? 6 : 8, 0, 0));
        infoGroupBody = new LinearLayout(host);
        infoGroupBody.setOrientation(LinearLayout.VERTICAL);
        side.addView(infoGroupBody, matchWrap());
        for (int i = TAB_USAGE; i < TAB_COUNT; i++) {
            infoGroupBody.addView(buildNavRow(i, labels[i], accents[i]), navRowParams(i == TAB_USAGE, 0));
        }
        applyNavGroupState();

        TextView version = UiKit.text(host, APP_VERSION + "  ·  PICO Spatial", 11, UiKit.MUTED, false);
        version.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams versionLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        versionLp.topMargin = UiKit.dp(host, 10);
        side.addView(version, versionLp);
        return scroll;
    }

    private LinearLayout buildNavGroupHeader(final String title, int accent, final boolean infoGroup) {
        final LinearLayout row = UiKit.row(host);
        row.setMinimumHeight(UiKit.dp(host, compactChrome ? 46 : 48));
        row.setPadding(UiKit.dp(host, 8), UiKit.dp(host, compactChrome ? 5 : 6), UiKit.dp(host, 8), UiKit.dp(host, compactChrome ? 5 : 6));
        row.setBackground(UiKit.ripple(UiKit.alpha(accent, 18), 12, host));
        row.setClickable(true);
        row.setFocusable(true);
        TextView arrow = UiKit.medium(host, "▾", compactChrome ? 15 : 16, accent);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(UiKit.dp(host, 22), UiKit.dp(host, 24)));
        TextView label = UiKit.medium(host, title, compactChrome ? 14 : 14.5f, UiKit.TEXT);
        label.setLetterSpacing(0.04f);
        row.addView(label, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 4, 0, 0, 0));
        if (infoGroup) {
            infoGroupArrow = arrow;
        } else {
            storageGroupArrow = arrow;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (infoGroup) infoGroupExpanded = !infoGroupExpanded;
                else storageGroupExpanded = !storageGroupExpanded;
                applyNavGroupState();
            }
        });
        return row;
    }

    private LinearLayout buildNavRow(final int index, String labelText, int accent) {
        final NavItem item = new NavItem();
        item.accent = accent;
        LinearLayout row = UiKit.row(host);
        row.setMinimumHeight(UiKit.dp(host, compactChrome ? 44 : 48));
        row.setPadding(UiKit.dp(host, 10), UiKit.dp(host, compactChrome ? 5 : 6), UiKit.dp(host, 8), UiKit.dp(host, compactChrome ? 5 : 6));
        row.setClickable(true);
        row.setFocusable(true);
        View dot = new View(host);
        dot.setBackground(UiKit.rounded(item.accent, 4, host));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(UiKit.dp(host, 5), UiKit.dp(host, 22));
        dotLp.rightMargin = UiKit.dp(host, 10);
        row.addView(dot, dotLp);
        TextView label = UiKit.medium(host, labelText, compactChrome ? 15.5f : 16f, UiKit.SECONDARY);
        row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = UiKit.medium(host, "", 13f, item.accent);
        badge.setGravity(Gravity.CENTER);
        row.addView(badge);
        row.setContentDescription(labelText);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showTab(index); }
        });
        item.row = row;
        item.dot = dot;
        item.label = label;
        item.badge = badge;
        navItems[index] = item;
        return row;
    }

    private LinearLayout.LayoutParams navRowParams(boolean first, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(host, first ? 2 : (compactChrome ? 2 : 3));
        return lp;
    }

    private void applyNavGroupState() {
        if (storageGroupBody != null) {
            storageGroupBody.setVisibility(storageGroupExpanded ? View.VISIBLE : View.GONE);
        }
        if (infoGroupBody != null) {
            infoGroupBody.setVisibility(infoGroupExpanded ? View.VISIBLE : View.GONE);
        }
        if (storageGroupArrow != null) {
            storageGroupArrow.setText(storageGroupExpanded ? "▾" : "▸");
        }
        if (infoGroupArrow != null) {
            infoGroupArrow.setText(infoGroupExpanded ? "▾" : "▸");
        }
        if (storageGroupHeader != null) {
            storageGroupHeader.setContentDescription("存储管理，" + (storageGroupExpanded ? "已展开，点击收起" : "已收起，点击展开"));
        }
        if (infoGroupHeader != null) {
            infoGroupHeader.setContentDescription("信息查看，" + (infoGroupExpanded ? "已展开，点击收起" : "已收起，点击展开"));
        }
    }

    private void showTab(int index) {
        if (index < 0 || index >= TAB_COUNT || content == null) return;
        if (index != TAB_APPS) appsUi = null;
        if ((index == TAB_USAGE || index == TAB_BATTERY) && usageGranted
                && usageSnapshot == null && !usageLoading) {
            startUsageScan(usagePeriod, usageSlotHour);
        }
        if (index >= TAB_USAGE) {
            if (!infoGroupExpanded) {
                infoGroupExpanded = true;
                applyNavGroupState();
            }
        } else if (!storageGroupExpanded) {
            storageGroupExpanded = true;
            applyNavGroupState();
        }
        View page;
        if (index == TAB_OVERVIEW) page = createOverviewPage();
        else if (index == TAB_APPS) page = createAppsPage();
        else if (index == TAB_USAGE) page = createInfoPage(MGMT_USAGE);
        else if (index == TAB_BATTERY) page = createInfoPage(MGMT_BATTERY);
        else page = filePages[index - TAB_FILES_START].root;
        content.removeAllViews();
        content.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        currentTab = index;
        updateNavStyles();
        if (index >= TAB_FILES_START && index < TAB_USAGE) updateFilePage(index - TAB_FILES_START + 1);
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
        return appsLoading || scanningFiles || usageLoading;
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
        TextView mark = UiKit.medium(host, filesPermission ? "!" : "i", 22, accent);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(UiKit.rounded(UiKit.alpha(accent, 48), 24, host));
        card.addView(mark, new LinearLayout.LayoutParams(UiKit.dp(host, 44), UiKit.dp(host, 44)));

        LinearLayout words = new LinearLayout(host);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = UiKit.medium(host, filesPermission ? "开启文件访问，扫描安装包与视频" : "开启使用情况访问权限", 17, accent);
        words.addView(title);
        TextView description = UiKit.text(host,
                filesPermission
                        ? "用于查看共享存储中的安装包、视频和大文件；删除前会再次确认。"
                        : "用于读取应用占用、使用时长与耗电信息；扫描与统计都在本机完成。",
                14.5f, UiKit.TEXT, false);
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
                "统计口径：应用来自系统 StorageStats；文件来自共享存储扫描，不含 Android/data 与 Android/obb。构成条/环形图以系统已用空间为总量，未识别部分保留为灰色；各项数值以卡片和对应栏目为准。",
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
        if (overviewShowDonut) {
            LinearLayout donutRow = UiKit.row(host);
            StorageDonutView donut = new StorageDonutView(host);
            donut.setData(used, plotted, segmentColors);
            donut.setContentDescription(overviewDescription(used, plotted));
            int donutSize = UiKit.dp(host, compactChrome ? 168 : 190);
            donutRow.addView(donut, new LinearLayout.LayoutParams(donutSize, donutSize));
            donutRow.addView(buildDonutLegend(plotted, used, segmentColors),
                    margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 22, 0, 0, 0));
            card.addView(donutRow, margins(matchWrap(), 0, 16, 0, 0));
        } else {
            StorageOverviewBar bar = new StorageOverviewBar(host);
            bar.setData(total, used, plotted, segmentColors);
            bar.setContentDescription(overviewDescription(used, plotted));
            card.addView(bar, margins(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(host, 26)), 0, 18, 0, 0));
            card.addView(buildStorageLegend(plotted, used, segmentColors), margins(matchWrap(), 0, 14, 0, 0));
        }

        LinearLayout footer = UiKit.row(host);
        footer.addView(UiKit.text(host, "已用 = 总容量 − 当前可用 · 灰色为未细分", 13f, UiKit.MUTED, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView barToggle = chartToggleButton("构成条", !overviewShowDonut);
        barToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (overviewShowDonut) {
                    overviewShowDonut = false;
                    showTab(TAB_OVERVIEW);
                }
            }
        });
        footer.addView(barToggle);
        TextView donutToggle = chartToggleButton("环形图", overviewShowDonut);
        donutToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!overviewShowDonut) {
                    overviewShowDonut = true;
                    showTab(TAB_OVERVIEW);
                }
            }
        });
        footer.addView(donutToggle, margins(wrapWrap(), 6, 0, 0, 0));
        card.addView(footer, margins(matchWrap(), 0, 10, 0, 0));
        return card;
    }

    private TextView chartToggleButton(String text, boolean selected) {
        TextView button = UiKit.outlineButton(host, text,
                selected ? UiKit.ACCENT : UiKit.SECONDARY,
                selected ? UiKit.alpha(UiKit.ACCENT, 190) : UiKit.STROKE);
        if (selected) button.setBackground(UiKit.ripple(UiKit.alpha(UiKit.ACCENT, 36), 12, host));
        button.setTextSize(14.5f);
        button.setMinHeight(UiKit.dp(host, 44));
        button.setMinWidth(UiKit.dp(host, 82));
        button.setPadding(UiKit.dp(host, 14), UiKit.dp(host, 8), UiKit.dp(host, 14), UiKit.dp(host, 8));
        button.setContentDescription(text + (selected ? "，当前显示" : "，点击切换"));
        return button;
    }

    private View buildDonutLegend(long[] parts, long used, int[] colors) {
        String[] labels = {"应用", "安装包", "视频", "其他大文件", "未细分"};
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < labels.length; i++) {
            LinearLayout row = UiKit.row(host);
            View dot = new View(host);
            dot.setBackground(UiKit.rounded(colors[i], 5, host));
            row.addView(dot, new LinearLayout.LayoutParams(UiKit.dp(host, 13), UiKit.dp(host, 13)));
            TextView name = UiKit.medium(host, labels[i], compactChrome ? 14f : 15f,
                    i == 4 ? UiKit.SECONDARY : UiKit.TEXT);
            row.addView(name, margins(wrapWrap(), 10, 0, 0, 0));
            View spacer = new View(host);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
            TextView share = UiKit.medium(host, overviewShare(parts[i], used), compactChrome ? 14f : 15f,
                    i == 4 ? UiKit.SECONDARY : colors[i]);
            row.addView(share);
            column.addView(row, margins(matchWrap(), 0, i == 0 ? 0 : (compactChrome ? 8 : 10), 0, 0));
        }
        return column;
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
            item.addView(dot, new LinearLayout.LayoutParams(UiKit.dp(host, 12), UiKit.dp(host, 12)));
            TextView name = UiKit.medium(host, labels[i], compactChrome ? 12.5f : 13.5f, i == 4 ? UiKit.SECONDARY : UiKit.TEXT);
            item.addView(name, margins(wrapWrap(), 7, 0, 0, 0));
            TextView share = UiKit.medium(host, overviewShare(parts[i], used), compactChrome ? 12.5f : 13.5f, i == 4 ? UiKit.SECONDARY : colors[i]);
            item.addView(share, margins(wrapWrap(), 5, 0, 0, 0));
            legend.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        return legend;
    }

    private View metricCard(String label, String value, String detail, String glyph, int accent, int glyphBg, final Runnable action) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setMinimumHeight(UiKit.dp(host, 140));
        card.setBackground(UiKit.rippleOutlined(UiKit.CARD, UiKit.STROKE, 20, host));
        card.setClickable(true);
        card.setFocusable(true);
        card.setPadding(UiKit.dp(host, 20), UiKit.dp(host, 18), UiKit.dp(host, 20), UiKit.dp(host, 18));
        LinearLayout top = UiKit.row(host);
        TextView badge = UiKit.medium(host, glyph, 19, accent);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(UiKit.rounded(glyphBg, 13, host));
        top.addView(badge, new LinearLayout.LayoutParams(UiKit.dp(host, 44), UiKit.dp(host, 44)));
        TextView title = UiKit.medium(host, label, 17, UiKit.TEXT);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        titleLp.leftMargin = UiKit.dp(host, 13);
        top.addView(title, titleLp);
        TextView arrow = UiKit.medium(host, "查看 ›", 14.5f, accent);
        arrow.setGravity(Gravity.END);
        top.addView(arrow);
        card.addView(top);
        TextView valueView = UiKit.text(host, value, 30, accent, true);
        card.addView(valueView, margins(wrapWrap(), 0, 11, 0, 0));
        TextView detailView = UiKit.text(host, detail, 13.5f, UiKit.SECONDARY, false);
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
        card.setPadding(UiKit.dp(host, 17), UiKit.dp(host, 16), UiKit.dp(host, 18), UiKit.dp(host, 16));
        card.setClickable(true);
        card.setFocusable(true);
        TextView glyph = UiKit.medium(host, entry.glyph, 19, entry.accent);
        glyph.setGravity(Gravity.CENTER);
        glyph.setBackground(UiKit.rounded(entry.background, 14, host));
        card.addView(glyph, new LinearLayout.LayoutParams(UiKit.dp(host, 50), UiKit.dp(host, 50)));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = UiKit.medium(host, entry.name, 17.5f, UiKit.TEXT);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView detail = UiKit.text(host, entry.detail, 13.5f, UiKit.SECONDARY, false);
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
        TextView size = UiKit.text(host, StorageScanner.formatBytes(entry.size), 21, entry.accent, true);
        size.setGravity(Gravity.END);
        card.addView(size);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { entry.action.run(); }
        });
        return card;
    }

    private LinearLayout checkToggle(String label, boolean checked, int accent, final Runnable onToggle) {
        final LinearLayout holder = UiKit.row(host);
        holder.setMinimumHeight(UiKit.dp(host, 48));
        holder.setClickable(true);
        holder.setFocusable(true);
        final UiKit.CheckView check = new UiKit.CheckView(host, accent, 30f);
        check.setContentDescription(label);
        check.setChecked(checked);
        holder.addView(check, new LinearLayout.LayoutParams(UiKit.dp(host, 48), UiKit.dp(host, 48)));
        TextView text = UiKit.medium(host, label, 15.5f, UiKit.SECONDARY);
        holder.addView(text, margins(wrapWrap(), 2, 0, 0, 0));
        holder.setContentDescription(label + (checked ? "，已开启" : "，未开启"));
        View.OnClickListener listener = new View.OnClickListener() {
            @Override public void onClick(View v) { onToggle.run(); }
        };
        holder.setOnClickListener(listener);
        check.setOnClickListener(listener);
        return holder;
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
            TextView caption = UiKit.medium(host, "· 显示 " + countVisibleApps() + " / " + allApps.size() + " 个应用", compactChrome ? 12 : 13, UiKit.SECONDARY);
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
        LinearLayout toggle = checkToggle("显示系统应用", showSystemApps, UiKit.BLUE, new Runnable() {
            @Override public void run() {
                showSystemApps = !showSystemApps;
                showTab(TAB_APPS);
            }
        });
        filterRow.addView(toggle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView sortButton = UiKit.outlineButton(host, "排序：" + APP_SORT_LABELS[appSortMode] + " ▾", UiKit.BLUE, UiKit.alpha(UiKit.BLUE, 150));
        sortButton.setTextSize(compactChrome ? 14f : 15f);
        sortButton.setMinHeight(UiKit.dp(host, 46));
        sortButton.setMinWidth(0);
        sortButton.setPadding(UiKit.dp(host, 14), UiKit.dp(host, 8), UiKit.dp(host, 14), UiKit.dp(host, 8));
        sortButton.setContentDescription("选择应用排序字段，当前" + APP_SORT_LABELS[appSortMode]);
        sortButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseAppSort(); }
        });
        filterRow.addView(sortButton);
        TextView directionButton = UiKit.outlineButton(host,
                appSortAscending ? "升序 ↑" : "降序 ↓",
                UiKit.BLUE, UiKit.alpha(UiKit.BLUE, 150));
        directionButton.setTextSize(compactChrome ? 14f : 15f);
        directionButton.setMinHeight(UiKit.dp(host, 46));
        directionButton.setMinWidth(0);
        directionButton.setPadding(UiKit.dp(host, 14), UiKit.dp(host, 8), UiKit.dp(host, 14), UiKit.dp(host, 8));
        directionButton.setContentDescription(appSortAscending ? "当前升序，点击切换为降序" : "当前降序，点击切换为升序");
        directionButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { toggleAppSortDirection(); }
        });
        filterRow.addView(directionButton, margins(wrapWrap(), 8, 0, 0, 0));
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
        appsUi.directionButton = directionButton;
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
        icon.setPadding(UiKit.dp(host, 8), UiKit.dp(host, 8), UiKit.dp(host, 8), UiKit.dp(host, 8));
        icon.setBackground(UiKit.rounded(UiKit.BLUE_BG, 16, host));
        identity.addView(icon, new LinearLayout.LayoutParams(UiKit.dp(host, 58), UiKit.dp(host, 58)));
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
        TextView installed = UiKit.text(host, "", 12.5f, UiKit.SECONDARY, false);
        col.addView(installed, margins(matchWrap(), 0, 6, 0, 0));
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
        action.setTextSize(16.5f);
        action.setMinHeight(UiKit.dp(host, 50));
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
        appsUi.insInstalled = installed;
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
                        if (byName != 0) return appSortAscending ? byName : -byName;
                        return a.packageName.compareToIgnoreCase(b.packageName);
                    }
                    int byValue;
                    if (appSortMode == SORT_INSTALLED) {
                        long av = a.firstInstallTime;
                        long bv = b.firstInstallTime;
                        if (av <= 0L && bv <= 0L) return compareTieBreak(byName, a, b);
                        if (av <= 0L) return 1;
                        if (bv <= 0L) return -1;
                        byValue = Long.compare(av, bv);
                    } else {
                        byValue = Long.compare(sortableValue(a), sortableValue(b));
                    }
                    if (byValue != 0) return appSortAscending ? byValue : -byValue;
                    return compareTieBreak(byName, a, b);
                }

                private int compareTieBreak(int byName, AppStat a, AppStat b) {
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
            int iconSize = UiKit.dp(host, compactChrome ? 46 : 50);
            if (convertView == null) {
                outer = new LinearLayout(host);
                outer.setOrientation(LinearLayout.VERTICAL);
                outer.setPadding(0, 0, 0, UiKit.dp(host, compactChrome ? 5 : 7));
                LinearLayout card = UiKit.row(host);
                card.setPadding(UiKit.dp(host, listColumns > 1 ? 10 : 12), UiKit.dp(host, compactChrome ? 7 : 9),
                        UiKit.dp(host, listColumns > 1 ? 10 : 12), UiKit.dp(host, compactChrome ? 7 : 9));
                holder = new Holder();
                holder.card = card;
                holder.icon = new ImageView(host);
                holder.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.icon.setPadding(UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6));
                holder.icon.setBackground(UiKit.rounded(UiKit.BLUE_BG, 13, host));
                card.addView(holder.icon, new LinearLayout.LayoutParams(iconSize, iconSize));

                LinearLayout middle = new LinearLayout(host);
                middle.setOrientation(LinearLayout.VERTICAL);
                holder.name = UiKit.medium(host, "", listColumns > 1 ? 16.5f : 17.5f, UiKit.TEXT);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(TextUtils.TruncateAt.END);
                middle.addView(holder.name);
                holder.breakdown = UiKit.text(host, "", listColumns > 1 ? 12.5f : 13.5f, UiKit.SECONDARY, false);
                holder.breakdown.setMaxLines(1);
                holder.breakdown.setSingleLine(true);
                holder.breakdown.setEllipsize(TextUtils.TruncateAt.END);
                middle.addView(holder.breakdown, margins(wrapWrap(), 0, 3, 0, 0));
                LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
                midLp.leftMargin = UiKit.dp(host, listColumns > 1 ? 9 : 12);
                midLp.rightMargin = UiKit.dp(host, listColumns > 1 ? 7 : 10);
                card.addView(middle, midLp);

                LinearLayout right = new LinearLayout(host);
                right.setOrientation(LinearLayout.VERTICAL);
                right.setGravity(Gravity.END);
                right.setMinimumWidth(UiKit.dp(host, listColumns > 1 ? 92 : 108));
                holder.total = UiKit.text(host, "", listColumns > 1 ? 19f : 21, UiKit.BLUE, true);
                holder.total.setGravity(Gravity.END);
                right.addView(holder.total);
                holder.hint = UiKit.medium(host, "详情  ›", listColumns > 1 ? 12.5f : 14f, UiKit.SECONDARY);
                holder.hint.setGravity(Gravity.END);
                right.addView(holder.hint, margins(wrapWrap(), 0, 3, 0, 0));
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
                .setTitle("应用排序字段")
                .setSingleChoiceItems(APP_SORT_LABELS, appSortMode, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which != appSortMode) {
                            appSortMode = which;
                            appSortAscending = which == SORT_NAME;
                        }
                        if (appsUi != null && appsUi.adapter != null) {
                            appsUi.adapter.sortItems();
                            appsUi.adapter.notifyDataSetChanged();
                        }
                        updateSortControls();
                        ensureFocusedApp();
                        updateAppsInspector();
                        d.dismiss();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        styleDialog(dialog, false);
    }

    private void toggleAppSortDirection() {
        appSortAscending = !appSortAscending;
        if (appsUi != null && appsUi.adapter != null) {
            appsUi.adapter.sortItems();
            appsUi.adapter.notifyDataSetChanged();
        }
        updateSortControls();
        ensureFocusedApp();
        updateAppsInspector();
    }

    private void updateSortControls() {
        if (appsUi == null) return;
        if (appsUi.sortButton != null) {
            appsUi.sortButton.setText("排序：" + APP_SORT_LABELS[appSortMode] + " ▾");
            appsUi.sortButton.setContentDescription("选择应用排序字段，当前" + APP_SORT_LABELS[appSortMode]);
        }
        if (appsUi.directionButton != null) {
            appsUi.directionButton.setText(appSortAscending ? "升序 ↑" : "降序 ↓");
            appsUi.directionButton.setContentDescription(appSortAscending
                    ? "当前升序，点击切换为降序" : "当前降序，点击切换为升序");
        }
    }

    private void updateAppsInspector() {
        if (appsUi == null || appsUi.insTotal == null) return;
        AppStat stat = findFocusedApp();
        if (stat == null) {
            appsUi.insIcon.setImageDrawable(null);
            appsUi.insName.setText("选择一个应用");
            appsUi.insKind.setText("应用详情");
            appsUi.insPackage.setText(splitInspector ? "点按左侧列表中的任意应用，在这里持续查看明细。" : "");
            if (appsUi.insInstalled != null) appsUi.insInstalled.setText("");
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
        if (appsUi.insInstalled != null) {
            appsUi.insInstalled.setText("安装时间  " + (stat.firstInstallTime > 0L
                    ? StorageScanner.formatTime(stat.firstInstallTime) : "未知"));
        }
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
        msg.append("包名  ").append(stat.packageName).append("\n");
        msg.append("安装时间  ").append(stat.firstInstallTime > 0L
                ? StorageScanner.formatTime(stat.firstInstallTime) : "未知").append("\n\n");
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

    private View createInfoPage(int mode) {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.setPadding(UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, compactChrome ? 6 : 8),
                UiKit.dp(host, compactChrome ? 14 : 18), UiKit.dp(host, 8));

        boolean battery = mode == MGMT_BATTERY;
        LinearLayout heading = UiKit.row(host);
        LinearLayout headingWords = new LinearLayout(host);
        headingWords.setOrientation(LinearLayout.VERTICAL);
        headingWords.addView(UiKit.text(host, battery ? "耗电统计" : "使用时长", compactChrome ? 22 : 24, UiKit.TEXT, true));
        headingWords.addView(UiKit.text(host,
                        battery ? "按前台使用时长估算各应用耗电，支持按小时 / 日 / 月查看"
                                : "查看各应用前台使用时长与占比，支持按小时 / 日 / 月查看",
                        compactChrome ? 12.5f : 13.5f, UiKit.SECONDARY, false),
                margins(wrapWrap(), 0, 3, 0, 0));
        heading.addView(headingWords, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (battery) {
            heading.addView(UiKit.badge(host, "估算值 · 非实测", UiKit.ORANGE, UiKit.ORANGE_BG));
        }
        root.addView(heading);

        LinearLayout body = battery ? buildBatteryBody() : buildUsageBody();
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(body, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1), 0, 12, 0, 0));
        return root;
    }

    private LinearLayout buildUsageBody() {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);

        if (!usageGranted) {
            root.addView(permissionBanner(false), margins(matchWrap(), 0, 14, 0, 0));
            root.addView(stateCard("等待使用情况访问权限", "授权后会在本机读取应用的前台使用时长，不会联网或上传。"),
                    margins(matchWrap(), 0, 14, 0, 0));
            return root;
        }

        root.addView(buildPeriodRow(UiKit.GOLD), margins(matchWrap(), 0, 14, 0, 0));

        if (usageLoading && usageSnapshot == null) {
            root.addView(stateCard("正在统计使用情况…", "正在读取系统使用时长，仅在本机处理。"),
                    margins(matchWrap(), 0, 14, 0, 0));
            return root;
        }
        if (usageSnapshot == null || !usageSnapshot.available) {
            root.addView(stateCard("暂时无法读取使用统计", "请确认已开启使用情况访问权限，然后点右上角重新扫描。"),
                    margins(matchWrap(), 0, 14, 0, 0));
            root.addView(UiKit.text(host, usageFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 10, 2, 0));
            return root;
        }

        ArrayList<UsageScanner.UsageEntry> visible = filterUsageEntries(usageSnapshot);
        long totalMs = 0L;
        for (UsageScanner.UsageEntry entry : visible) totalMs = saturatedAdd(totalMs, entry.foregroundMs);

        root.addView(usageSummaryCard("前台使用总时长", UsageScanner.formatDuration(totalMs),
                        visible.size() + " 个应用 · " + (usageSnapshot.rangeLabel == null ? "" : usageSnapshot.rangeLabel), UiKit.GOLD),
                margins(matchWrap(), 0, 14, 0, 0));

        HashMap<String, AppStat> appMap = new HashMap<>();
        for (AppStat stat : allApps) appMap.put(stat.packageName, stat);
        if (!visible.isEmpty()) {
            root.addView(usageBarChartCard(visible, appMap, false), margins(matchWrap(), 0, 12, 0, 0));
        }

        LinearLayout filterRow = UiKit.row(host);
        filterRow.addView(checkToggle("显示系统应用", showSystemApps, UiKit.GOLD, new Runnable() {
            @Override public void run() {
                showSystemApps = !showSystemApps;
                showTab(currentTab);
            }
        }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        filterRow.addView(UiKit.text(host, "显示 " + visible.size() + " 个应用", 13f, UiKit.MUTED, false));
        root.addView(filterRow, margins(matchWrap(), 0, 4, 0, 0));

        if (visible.isEmpty()) {
            boolean daySlot = usageSnapshot != null && usageSnapshot.slotHour >= 0;
            root.addView(stateCard(daySlot ? "该时段暂无使用记录" : "该周期暂无使用记录",
                            daySlot ? "所选 2 小时时段内没有前台活动；可切换其他时段或选择“全天”查看。"
                                    : "系统按小时 / 日 / 月记录前台活动；切换周期或稍后刷新再查看。"),
                    margins(matchWrap(), 0, 14, 0, 0));
            root.addView(UiKit.text(host, usageFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 10, 2, 12));
            return root;
        }

        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        for (UsageScanner.UsageEntry entry : visible) {
            AppStat stat = appMap.get(entry.packageName);
            if (stat == null) continue;
            list.addView(buildUsageRow(entry, stat, totalMs), margins(matchWrap(), 0, 0, 0, 9));
        }
        root.addView(list, margins(matchWrap(), 0, 8, 0, 0));
        root.addView(UiKit.text(host, usageFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 8, 2, 12));
        return root;
    }

    private LinearLayout buildBatteryBody() {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);

        if (!usageGranted) {
            root.addView(estimateNoticeCard(), margins(matchWrap(), 0, 12, 0, 0));
            root.addView(permissionBanner(false), margins(matchWrap(), 0, 12, 0, 0));
            root.addView(stateCard("等待使用情况访问权限", "授权后会在本机读取应用使用时长并按前台时长估算耗电，不会联网或上传。"),
                    margins(matchWrap(), 0, 12, 0, 0));
            return root;
        }

        root.addView(estimateNoticeCard(), margins(matchWrap(), 0, 12, 0, 0));
        root.addView(buildPeriodRow(UiKit.ORANGE), margins(matchWrap(), 0, 14, 0, 0));

        if (usageLoading && usageSnapshot == null) {
            root.addView(stateCard("正在统计耗电情况…", "正在读取本机使用时长并按前台时长折算估算，仅在本机处理。"),
                    margins(matchWrap(), 0, 12, 0, 0));
            return root;
        }
        if (usageSnapshot == null || !usageSnapshot.available) {
            root.addView(stateCard("暂时无法读取耗电统计", "请确认已开启使用情况访问权限，然后点右上角重新扫描。"),
                    margins(matchWrap(), 0, 12, 0, 0));
            root.addView(UiKit.text(host, batteryFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 10, 2, 0));
            return root;
        }

        ArrayList<UsageScanner.UsageEntry> visible = filterUsageEntries(usageSnapshot);
        Collections.sort(visible, new Comparator<UsageScanner.UsageEntry>() {
            @Override public int compare(UsageScanner.UsageEntry a, UsageScanner.UsageEntry b) {
                int byPower = Double.compare(b.estimatedMah, a.estimatedMah);
                if (byPower != 0) return byPower;
                return a.packageName.compareToIgnoreCase(b.packageName);
            }
        });
        long totalMs = 0L;
        double totalEstimated = 0d;
        for (UsageScanner.UsageEntry entry : visible) {
            totalMs = saturatedAdd(totalMs, entry.foregroundMs);
            totalEstimated += entry.estimatedMah;
        }

        LinearLayout summary = UiKit.row(host);
        summary.addView(usageSummaryCard("估算总耗电", "≈ " + UsageScanner.formatMah(totalEstimated),
                        visible.size() + " 个应用 · 按前台时长折算", UiKit.ORANGE),
                margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 0, 0, 8, 0));
        summary.addView(usageSummaryCard("前台使用总时长", UsageScanner.formatDuration(totalMs),
                        "折算基准 350 mAh / 小时", UiKit.GOLD),
                margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1), 8, 0, 0, 0));
        root.addView(summary, margins(matchWrap(), 0, 12, 0, 0));

        HashMap<String, AppStat> appMap = new HashMap<>();
        for (AppStat stat : allApps) appMap.put(stat.packageName, stat);
        if (!visible.isEmpty()) {
            root.addView(usageBarChartCard(visible, appMap, true), margins(matchWrap(), 0, 12, 0, 0));
        }

        LinearLayout filterRow = UiKit.row(host);
        filterRow.addView(checkToggle("显示系统应用", showSystemApps, UiKit.ORANGE, new Runnable() {
            @Override public void run() {
                showSystemApps = !showSystemApps;
                showTab(currentTab);
            }
        }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        filterRow.addView(UiKit.text(host, "显示 " + visible.size() + " 个应用", 13f, UiKit.MUTED, false));
        root.addView(filterRow, margins(matchWrap(), 0, 4, 0, 0));

        if (visible.isEmpty()) {
            boolean daySlot = usageSnapshot != null && usageSnapshot.slotHour >= 0;
            root.addView(stateCard(daySlot ? "该时段暂无耗电记录" : "该周期暂无耗电记录",
                            daySlot ? "所选 2 小时时段内没有前台活动；可切换其他时段或选择“全天”查看。"
                                    : "系统尚未记录该周期的前台活动；切换周期或稍后刷新再查看。"),
                    margins(matchWrap(), 0, 12, 0, 0));
            root.addView(UiKit.text(host, batteryFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 10, 2, 12));
            return root;
        }

        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        for (UsageScanner.UsageEntry entry : visible) {
            AppStat stat = appMap.get(entry.packageName);
            if (stat == null) continue;
            list.addView(buildBatteryRow(entry, stat, totalEstimated), margins(matchWrap(), 0, 0, 0, 9));
        }
        root.addView(list, margins(matchWrap(), 0, 8, 0, 0));
        root.addView(UiKit.text(host, batteryFootnote(), 12.5f, UiKit.MUTED, false), margins(matchWrap(), 2, 8, 2, 12));
        return root;
    }

    private LinearLayout buildPeriodRow(int accent) {
        LinearLayout container = new LinearLayout(host);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout periodRow = UiKit.row(host);
        periodRow.addView(UiKit.medium(host, "统计周期", 15, UiKit.TEXT));
        int[] periods = {USAGE_PERIOD_HOUR, USAGE_PERIOD_DAY, USAGE_PERIOD_MONTH};
        String[] periodLabels = {"小时", "日", "月"};
        for (int i = 0; i < periods.length; i++) {
            final int period = periods[i];
            TextView periodButton = usagePeriodButton(periodLabels[i], usagePeriod == period, accent);
            periodButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (usagePeriod == period && usageSlotHour == -1
                            && usageSnapshot != null && usageSnapshot.period == period) return;
                    startUsageScan(period, -1);
                    refreshVisibleUi();
                }
            });
            periodRow.addView(periodButton, margins(wrapWrap(), i == 0 ? 12 : 8, 0, 0, 0));
        }
        TextView rangeView = UiKit.text(host, currentRangeLabel(), compactChrome ? 12.5f : 13f, accent, false);
        rangeView.setGravity(Gravity.END);
        rangeView.setMaxLines(2);
        periodRow.addView(rangeView, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 8, 0, 0, 0));
        container.addView(periodRow, matchWrap());
        if (usagePeriod == USAGE_PERIOD_DAY) {
            container.addView(buildSlotGrid(accent), margins(matchWrap(), 0, 8, 0, 0));
        }
        return container;
    }

    /** In day mode, lets the user narrow the view to any 2-hour slot of today (or back to the whole day). */
    private LinearLayout buildSlotGrid(int accent) {
        LinearLayout grid = new LinearLayout(host);
        grid.setOrientation(LinearLayout.VERTICAL);
        int[] hours = {-1, 0, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22};
        for (int row = 0; row < 2; row++) {
            LinearLayout line = UiKit.row(host);
            for (int col = 0; col < 7; col++) {
                int idx = row * 7 + col;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
                lp.leftMargin = UiKit.dp(host, col == 0 ? 0 : 5);
                lp.rightMargin = UiKit.dp(host, col == 6 ? 0 : 5);
                if (idx >= hours.length) {
                    // A plain View with WRAP_CONTENT expands to the available height; keep the
                    // spacer at the same fixed height as the slot chips.
                    View spacer = new View(host);
                    line.addView(spacer, new LinearLayout.LayoutParams(0, UiKit.dp(host, 44), 1));
                    continue;
                }
                final int hour = hours[idx];
                String label = hour < 0 ? "全天" : slotLabel(hour);
                TextView chip = usageSlotButton(label, hour, usageSlotHour == hour, accent);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        if (usageSlotHour == hour && usageSnapshot != null
                                && usageSnapshot.period == USAGE_PERIOD_DAY && usageSnapshot.slotHour == hour) return;
                        startUsageScan(USAGE_PERIOD_DAY, hour);
                        refreshVisibleUi();
                    }
                });
                line.addView(chip, lp);
            }
            grid.addView(line, row == 0 ? matchWrap() : margins(matchWrap(), 0, 6, 0, 0));
        }
        return grid;
    }

    private TextView usageSlotButton(String text, int hour, boolean selected, int accent) {
        TextView button = UiKit.outlineButton(host, text,
                selected ? accent : UiKit.SECONDARY,
                selected ? UiKit.alpha(accent, 190) : UiKit.STROKE);
        if (selected) button.setBackground(UiKit.ripple(UiKit.alpha(accent, 40), 12, host));
        button.setTextSize(13.5f);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(1);
        button.setMinHeight(UiKit.dp(host, 44));
        button.setMinWidth(0);
        button.setPadding(UiKit.dp(host, 4), UiKit.dp(host, 6), UiKit.dp(host, 4), UiKit.dp(host, 6));
        String desc = hour < 0 ? "全天" : slotDescription(hour);
        button.setContentDescription(desc + (selected ? "，当前时段" : "，点击查看该时段"));
        return button;
    }

    private static String slotLabel(int hour) {
        return String.format(Locale.CHINA, "%02d–%02d", hour, hour + 2);
    }

    private String slotDescription(int hour) {
        return String.format(Locale.CHINA, "%02d:00 至 %02d:00", hour, hour + 2);
    }

    private String currentRangeLabel() {
        if (usageSnapshot != null && usageSnapshot.rangeLabel != null) return usageSnapshot.rangeLabel;
        if (usagePeriod == USAGE_PERIOD_HOUR) return "本小时";
        if (usagePeriod == USAGE_PERIOD_MONTH) return "本月";
        if (usagePeriod == USAGE_PERIOD_DAY && usageSlotHour >= 0) {
            String end = usageSlotHour == 22 ? "24:00" : String.format(Locale.CHINA, "%02d:00", usageSlotHour + 2);
            return "今日 " + slotDescription(usageSlotHour).substring(0, 5) + "–" + end;
        }
        return "今日";
    }

    private View estimateNoticeCard() {
        boolean system = usageSnapshot != null && usageSnapshot.systemPowerAvailable;
        LinearLayout card = UiKit.row(host);
        card.setBackground(UiKit.outlined(UiKit.ORANGE_BG, UiKit.alpha(UiKit.ORANGE, 225), 18, 1.5f, host));
        card.setPadding(UiKit.dp(host, 16), UiKit.dp(host, 14), UiKit.dp(host, 16), UiKit.dp(host, 14));
        TextView mark = UiKit.medium(host, "估", 22, UiKit.ORANGE);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(UiKit.rounded(UiKit.alpha(UiKit.ORANGE, 60), 26, host));
        card.addView(mark, new LinearLayout.LayoutParams(UiKit.dp(host, 52), UiKit.dp(host, 52)));
        LinearLayout words = new LinearLayout(host);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = UiKit.medium(host, "耗电为估算值，不是系统实测", compactChrome ? 16.5f : 17.5f, UiKit.ORANGE);
        words.addView(title);
        String bodyText = system
                ? "系统功耗接口只提供开机以来的累计值，无法按小时 / 日 / 月拆分；本页按「前台时长 × 350 mAh/小时」折算，仅供比较应用耗电的相对高低。"
                : "系统未向本应用开放按应用的电池统计。本页按「前台时长 × 350 mAh/小时」折算，仅用于比较哪些应用更耗电，不代表真实消耗的电量。";
        TextView body = UiKit.text(host, bodyText, compactChrome ? 13f : 13.5f, UiKit.TEXT, false);
        body.setAlpha(0.88f);
        body.setLineSpacing(0, 1.2f);
        words.addView(body, margins(wrapWrap(), 0, 5, 0, 0));
        card.addView(words, margins(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1), 14, 0, 0, 0));
        card.setContentDescription("提示：" + title.getText() + "。" + bodyText);
        return card;
    }

    private String usageFootnote() {
        return "使用时长来自系统 UsageStats，日 / 月按自然日与自然月从活动事件计算，“日”下可再选择全天或每 2 小时一段；小时按整点区间计算。系统只保留近期事件，超出范围会在周期旁注明起始日期。数据仅在本机读取，不保存、不上传。";
    }

    private String batteryFootnote() {
        return "估算公式：前台使用时长 × 350 mAh/小时。系统未向本机第三方应用开放按应用的电池统计，结果仅用于比较应用耗电的相对高低。数据仅在本机读取，不保存、不上传。";
    }

    private ArrayList<UsageScanner.UsageEntry> filterUsageEntries(UsageScanner.UsageSnapshot snapshot) {
        HashMap<String, AppStat> appMap = new HashMap<>();
        for (AppStat stat : allApps) appMap.put(stat.packageName, stat);
        ArrayList<UsageScanner.UsageEntry> visible = new ArrayList<>();
        if (snapshot == null) return visible;
        for (UsageScanner.UsageEntry entry : snapshot.entries) {
            AppStat stat = appMap.get(entry.packageName);
            if (stat == null) continue;
            if (!showSystemApps && !stat.userApp) continue;
            visible.add(entry);
        }
        return visible;
    }

    private TextView usagePeriodButton(String text, boolean selected, int accent) {
        TextView button = UiKit.outlineButton(host, text,
                selected ? accent : UiKit.SECONDARY,
                selected ? UiKit.alpha(accent, 190) : UiKit.STROKE);
        if (selected) button.setBackground(UiKit.ripple(UiKit.alpha(accent, 40), 12, host));
        button.setTextSize(15f);
        button.setMinHeight(UiKit.dp(host, 46));
        button.setMinWidth(UiKit.dp(host, 74));
        button.setPadding(UiKit.dp(host, 18), UiKit.dp(host, 8), UiKit.dp(host, 18), UiKit.dp(host, 8));
        button.setContentDescription(text + (selected ? "，当前周期" : "，点击查看"));
        return button;
    }

    private String usageShare(long value, long total) {
        if (value <= 0L || total <= 0L) return "0%";
        double share = value * 100d / total;
        return share < 0.1d ? "<0.1%" : String.format(Locale.CHINA, "%.1f%%", share);
    }

    private View usageSummaryCard(String label, String value, String detail, int accent) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.outlined(UiKit.CARD, UiKit.STROKE, 18, 1, host));
        card.setPadding(UiKit.dp(host, 18), UiKit.dp(host, 13), UiKit.dp(host, 18), UiKit.dp(host, 13));
        card.addView(UiKit.medium(host, label, 13.5f, UiKit.MUTED));
        card.addView(UiKit.text(host, value, 27, accent, true), margins(wrapWrap(), 0, 5, 0, 0));
        TextView detailView = UiKit.text(host, detail, 13f, UiKit.SECONDARY, false);
        detailView.setMaxLines(2);
        detailView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(detailView, margins(wrapWrap(), 0, 5, 0, 0));
        return card;
    }

    private View usageBarChartCard(ArrayList<UsageScanner.UsageEntry> visible,
                                   HashMap<String, AppStat> appMap, boolean battery) {
        int accent = battery ? UiKit.ORANGE : UiKit.GOLD;
        int count = Math.min(CHART_MAX_BARS, visible.size());
        String[] labels = new String[count];
        double[] values = new double[count];
        String[] valueLabels = new String[count];
        StringBuilder desc = new StringBuilder();
        for (int i = 0; i < count; i++) {
            UsageScanner.UsageEntry entry = visible.get(i);
            AppStat stat = appMap.get(entry.packageName);
            String appLabel = stat != null ? stat.label : entry.packageName;
            labels[i] = appLabel;
            if (battery) {
                values[i] = entry.estimatedMah;
                valueLabels[i] = compactMah(entry.estimatedMah);
                if (i > 0) desc.append("，");
                desc.append(appLabel).append("估算 ").append(UsageScanner.formatMah(entry.estimatedMah));
            } else {
                values[i] = entry.foregroundMs;
                valueLabels[i] = compactDuration(entry.foregroundMs);
                if (i > 0) desc.append("，");
                desc.append(appLabel).append(" ").append(UsageScanner.formatDuration(entry.foregroundMs));
            }
        }
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.outlined(UiKit.CARD, UiKit.STROKE, 18, 1, host));
        card.setPadding(UiKit.dp(host, 16), UiKit.dp(host, 13), UiKit.dp(host, 16), UiKit.dp(host, 12));

        LinearLayout header = UiKit.row(host);
        TextView title = UiKit.medium(host, (battery ? "估算耗电概览" : "使用时长概览") + " · 前 " + count + " 个应用",
                compactChrome ? 15.5f : 16.5f, accent);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (battery) header.addView(UiKit.badge(host, "估算值", UiKit.ORANGE, UiKit.ORANGE_BG));
        card.addView(header);
        String subtitleText = (battery ? "柱高为估算耗电（按前台时长折算）" : "柱高为前台使用时长")
                + (visible.size() > count
                ? " · 其余 " + (visible.size() - count) + " 个应用见下方列表"
                : " · 按从高到低排列");
        card.addView(UiKit.text(host, subtitleText, 12.5f, UiKit.MUTED, false), margins(wrapWrap(), 0, 4, 0, 0));

        UsageBarChartView chart = new UsageBarChartView(host);
        chart.setData(labels, values, valueLabels, accent);
        chart.setContentDescription((battery ? "估算耗电柱状图：" : "使用时长柱状图：") + desc);
        card.addView(chart, margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                UiKit.dp(host, compactChrome ? 168 : 190)), 0, 8, 0, 0));
        return card;
    }

    private String compactDuration(long millis) {
        if (millis <= 0L) return "0分";
        long minutes = millis / 60000L;
        if (minutes < 1L) return "<1分";
        long hours = minutes / 60L;
        long mins = minutes % 60L;
        if (hours > 0L) return mins > 0L ? hours + "时" + mins + "分" : hours + "时";
        return mins + "分";
    }

    private String compactMah(double mah) {
        if (mah <= 0d) return "0";
        if (mah >= 1000d) return String.format(Locale.CHINA, "%.1fAh", mah / 1000d);
        if (mah < 10d) return String.format(Locale.CHINA, "%.1fmAh", mah);
        return String.format(Locale.CHINA, "%.0fmAh", mah);
    }

    private View buildUsageRow(final UsageScanner.UsageEntry entry, final AppStat stat, long totalMs) {
        LinearLayout card = UiKit.row(host);
        card.setBackground(UiKit.rippleOutlined(UiKit.CARD, UiKit.STROKE, 16, host));
        card.setPadding(UiKit.dp(host, 12), UiKit.dp(host, 10), UiKit.dp(host, 16), UiKit.dp(host, 10));
        card.setClickable(true);
        card.setFocusable(true);
        int iconSize = UiKit.dp(host, compactChrome ? 48 : 52);
        ImageView icon = new ImageView(host);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6));
        icon.setBackground(UiKit.rounded(UiKit.GOLD_BG, 14, host));
        if (stat.icon != null) icon.setImageDrawable(stat.icon);
        card.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout middle = new LinearLayout(host);
        middle.setOrientation(LinearLayout.VERTICAL);
        TextView name = UiKit.medium(host, stat.label, compactChrome ? 16.5f : 17.5f, UiKit.TEXT);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(name);
        String metaText = "最近使用 " + (entry.lastUsedTime > 0L
                ? StorageScanner.formatTime(entry.lastUsedTime) : "未知");
        TextView metaView = UiKit.text(host, metaText, compactChrome ? 12.5f : 13.5f, UiKit.SECONDARY, false);
        metaView.setMaxLines(1);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(metaView, margins(wrapWrap(), 0, 4, 0, 0));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        midLp.leftMargin = UiKit.dp(host, 12);
        midLp.rightMargin = UiKit.dp(host, 12);
        card.addView(middle, midLp);

        LinearLayout right = new LinearLayout(host);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView usageView = UiKit.text(host, UsageScanner.formatDuration(entry.foregroundMs), 19, UiKit.GOLD, true);
        usageView.setGravity(Gravity.END);
        right.addView(usageView);
        TextView shareView = UiKit.text(host, "占 " + usageShare(entry.foregroundMs, totalMs),
                compactChrome ? 12.5f : 13.5f, UiKit.SECONDARY, false);
        shareView.setGravity(Gravity.END);
        right.addView(shareView, margins(wrapWrap(), 0, 3, 0, 0));
        card.addView(right);

        card.setContentDescription(stat.label + "，前台使用 " + UsageScanner.formatDuration(entry.foregroundMs)
                + "，占总时长 " + usageShare(entry.foregroundMs, totalMs));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showUsageDetail(entry, stat); }
        });
        return card;
    }

    private void showUsageDetail(final UsageScanner.UsageEntry entry, final AppStat stat) {
        StringBuilder msg = new StringBuilder();
        msg.append("包名  ").append(stat.packageName).append("\n");
        if (usageSnapshot != null && usageSnapshot.rangeLabel != null) {
            msg.append("统计周期  ").append(usageSnapshot.rangeLabel).append("\n");
        }
        msg.append("前台使用  ").append(UsageScanner.formatDuration(entry.foregroundMs)).append("\n");
        if (entry.lastUsedTime > 0L) msg.append("最近使用  ").append(StorageScanner.formatTime(entry.lastUsedTime)).append("\n");
        if (stat.firstInstallTime > 0L) msg.append("安装时间  ").append(StorageScanner.formatTime(stat.firstInstallTime)).append("\n");
        msg.append("\n使用时长来自系统 UsageStats，仅在本机读取，不保存、不上传。");
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle(stat.label)
                .setMessage(msg.toString())
                .setNegativeButton("关闭", null)
                .setPositiveButton("应用信息", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { openAppDetails(stat.packageName); }
                }).show();
        styleDialog(dialog, false);
    }

    private View buildBatteryRow(final UsageScanner.UsageEntry entry, final AppStat stat, double totalEstimated) {
        LinearLayout card = UiKit.row(host);
        card.setBackground(UiKit.rippleOutlined(UiKit.CARD, UiKit.STROKE, 16, host));
        card.setPadding(UiKit.dp(host, 12), UiKit.dp(host, 10), UiKit.dp(host, 16), UiKit.dp(host, 10));
        card.setClickable(true);
        card.setFocusable(true);
        int iconSize = UiKit.dp(host, compactChrome ? 48 : 52);
        ImageView icon = new ImageView(host);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6), UiKit.dp(host, 6));
        icon.setBackground(UiKit.rounded(UiKit.ORANGE_BG, 14, host));
        if (stat.icon != null) icon.setImageDrawable(stat.icon);
        card.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout middle = new LinearLayout(host);
        middle.setOrientation(LinearLayout.VERTICAL);
        TextView name = UiKit.medium(host, stat.label, compactChrome ? 16.5f : 17.5f, UiKit.TEXT);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(name);
        String metaText = "前台 " + UsageScanner.formatDuration(entry.foregroundMs);
        if (entry.lastUsedTime > 0L) metaText += " · 最近 " + StorageScanner.formatTime(entry.lastUsedTime);
        TextView metaView = UiKit.text(host, metaText, compactChrome ? 12.5f : 13.5f, UiKit.SECONDARY, false);
        metaView.setMaxLines(1);
        metaView.setEllipsize(TextUtils.TruncateAt.END);
        middle.addView(metaView, margins(wrapWrap(), 0, 4, 0, 0));
        ProgressBar shareBar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        shareBar.setMax(1000);
        double estimatedShare = totalEstimated > 0d ? entry.estimatedMah / totalEstimated : 0d;
        shareBar.setProgress((int) Math.round(Math.max(0d, Math.min(1d, estimatedShare)) * 1000d));
        shareBar.setProgressTintList(android.content.res.ColorStateList.valueOf(UiKit.ORANGE));
        shareBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(UiKit.alpha(UiKit.ORANGE, 46)));
        shareBar.setMinimumHeight(0);
        middle.addView(shareBar, margins(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(host, 7)), 0, 8, 0, 0));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        midLp.leftMargin = UiKit.dp(host, 12);
        midLp.rightMargin = UiKit.dp(host, 12);
        card.addView(middle, midLp);

        LinearLayout right = new LinearLayout(host);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView powerView = UiKit.text(host, "≈ " + UsageScanner.formatMah(entry.estimatedMah), 19, UiKit.ORANGE, true);
        powerView.setGravity(Gravity.END);
        right.addView(powerView);
        String shareText = "估算 · 占 " + String.format(Locale.CHINA, "%.1f%%", Math.max(0d, Math.min(100d, estimatedShare * 100d)));
        TextView shareView = UiKit.text(host, shareText, compactChrome ? 12.5f : 13.5f, UiKit.SECONDARY, false);
        shareView.setGravity(Gravity.END);
        right.addView(shareView, margins(wrapWrap(), 0, 3, 0, 0));
        card.addView(right);

        card.setContentDescription(stat.label + "，估算耗电 " + UsageScanner.formatMah(entry.estimatedMah)
                + "，前台使用 " + UsageScanner.formatDuration(entry.foregroundMs) + "，占估算总量 " + shareText);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showBatteryDetail(entry, stat); }
        });
        return card;
    }

    private void showBatteryDetail(final UsageScanner.UsageEntry entry, final AppStat stat) {
        StringBuilder msg = new StringBuilder();
        msg.append("包名  ").append(stat.packageName).append("\n");
        if (usageSnapshot != null && usageSnapshot.rangeLabel != null) {
            msg.append("统计周期  ").append(usageSnapshot.rangeLabel).append("\n");
        }
        msg.append("估算耗电  ≈ ").append(UsageScanner.formatMah(entry.estimatedMah)).append("（按前台时长估算）\n");
        msg.append("前台使用  ").append(UsageScanner.formatDuration(entry.foregroundMs)).append("\n");
        msg.append("估算基准  350 mAh / 小时\n");
        if (entry.systemPowerMah >= 0d) {
            msg.append("系统功耗  ").append(UsageScanner.formatMah(entry.systemPowerMah)).append("（开机以来累计，仅供参考）\n");
        }
        if (entry.lastUsedTime > 0L) msg.append("最近使用  ").append(StorageScanner.formatTime(entry.lastUsedTime)).append("\n");
        if (stat.firstInstallTime > 0L) msg.append("安装时间  ").append(StorageScanner.formatTime(stat.firstInstallTime)).append("\n");
        msg.append("\n估算说明：系统未向本机第三方应用开放按应用的电池统计，耗电数值按前台时长折算，仅用于比较应用耗电的相对高低，不代表实际电量。");
        AlertDialog dialog = new AlertDialog.Builder(host)
                .setTitle(stat.label)
                .setMessage(msg.toString())
                .setNegativeButton("关闭", null)
                .setPositiveButton("应用信息", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { openAppDetails(stat.packageName); }
                }).show();
        styleDialog(dialog, false);
    }

    private void startUsageScan(int period) {
        startUsageScan(period, -1);
    }

    private void startUsageScan(int period, int slotHour) {
        usagePeriod = period;
        usageSlotHour = period == USAGE_PERIOD_DAY ? slotHour : -1;
        if (!usageGranted || executor == null) return;
        usageLoading = true;
        usageSnapshot = null;
        final int generation = ++usageGeneration;
        final int scanPeriod = period;
        final int scanSlot = usageSlotHour;
        final Context appContext = host.getApplicationContext();
        executor.execute(new Runnable() {
            @Override public void run() {
                final UsageScanner.UsageSnapshot snapshot = UsageScanner.scanUsage(appContext, scanPeriod, scanSlot);
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!isActive() || generation != usageGeneration) return;
                        usageLoading = false;
                        usageLoaded = true;
                        usageSnapshot = snapshot;
                        if (currentTab == TAB_USAGE || currentTab == TAB_BATTERY) refreshVisibleUi();
                    }
                });
            }
        });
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
        page.selectAllButton.setTextSize(15);
        page.selectAllButton.setMinHeight(UiKit.dp(host, 46));
        page.selectAllButton.setMinWidth(UiKit.dp(host, 106));
        page.selectAllButton.setPadding(UiKit.dp(host, 16), UiKit.dp(host, 8), UiKit.dp(host, 16), UiKit.dp(host, 8));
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
        action.setPadding(UiKit.dp(host, 15), UiKit.dp(host, compactChrome ? 6 : 7), UiKit.dp(host, 10), UiKit.dp(host, compactChrome ? 6 : 7));
        page.selectedLabel = UiKit.text(host, "已选 0 项 · 0 B", compactChrome ? 14f : 15f, UiKit.SECONDARY, false);
        action.addView(page.selectedLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        page.deleteButton = bigButton("删除所选", UiKit.RED, Color.rgb(42, 9, 17), accent);
        page.deleteButton.setTextSize(compactChrome ? 15f : 16f);
        page.deleteButton.setMinHeight(UiKit.dp(host, 46));
        page.deleteButton.setPadding(UiKit.dp(host, 18), UiKit.dp(host, 8), UiKit.dp(host, 18), UiKit.dp(host, 8));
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
        delete.setTextSize(16.5f);
        delete.setMinHeight(UiKit.dp(host, 50));
        delete.setPadding(UiKit.dp(host, 18), UiKit.dp(host, 10), UiKit.dp(host, 18), UiKit.dp(host, 10));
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
            int checkSize = UiKit.dp(host, compactChrome ? 48 : 52);
            int badgeSize = UiKit.dp(host, compactChrome ? 42 : 46);
            if (convertView == null) {
                outer = new LinearLayout(host);
                outer.setOrientation(LinearLayout.VERTICAL);
                outer.setPadding(0, 0, 0, UiKit.dp(host, compactChrome ? 5 : 7));
                LinearLayout card = UiKit.row(host);
                card.setPadding(UiKit.dp(host, compactChrome ? 3 : 4), UiKit.dp(host, compactChrome ? 5 : 7),
                        UiKit.dp(host, listColumns > 1 ? 8 : 12), UiKit.dp(host, compactChrome ? 5 : 7));
                holder = new FileHolder();
                holder.card = card;
                holder.check = new UiKit.CheckView(host, fileAccent(kind), 30f);
                card.addView(holder.check, new LinearLayout.LayoutParams(checkSize, checkSize));
                holder.badge = UiKit.medium(host, "", listColumns > 1 ? 12.5f : 13.5f, UiKit.TEXT);
                holder.badge.setGravity(Gravity.CENTER);
                card.addView(holder.badge, new LinearLayout.LayoutParams(badgeSize, badgeSize));
                LinearLayout middle = new LinearLayout(host);
                middle.setOrientation(LinearLayout.VERTICAL);
                holder.name = UiKit.medium(host, "", listColumns > 1 ? 15.5f : 16.5f, UiKit.TEXT);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                middle.addView(holder.name);
                holder.parent = UiKit.text(host, "", listColumns > 1 ? 12f : 12.5f, UiKit.SECONDARY, false);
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
                right.setMinimumWidth(UiKit.dp(host, listColumns > 1 ? 88 : 100));
                holder.size = UiKit.text(host, "", listColumns > 1 ? 18.5f : 20, UiKit.TEXT, true);
                holder.size.setGravity(Gravity.END);
                right.addView(holder.size);
                holder.date = UiKit.text(host, "", listColumns > 1 ? 11.5f : 12.5f, UiKit.SECONDARY, false);
                holder.date.setGravity(Gravity.END);
                right.addView(holder.date, margins(wrapWrap(), 0, 3, 0, 0));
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
            holder.check.setChecked(isSelected);
            holder.check.setContentDescription((isSelected ? "取消选择 " : "选择 ") + item.name);
            holder.check.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean checked = !holder.check.isChecked();
                    holder.check.setChecked(checked);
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
            UiKit.CheckView check;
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
        int minHeight = UiKit.dp(host, 48);
        int padH = UiKit.dp(host, 18);
        int padV = UiKit.dp(host, 10);
        if (positive != null) {
            positive.setTextColor(destructive ? UiKit.RED : UiKit.ACCENT);
            positive.setTextSize(16.5f);
            positive.setMinHeight(minHeight);
            positive.setMinWidth(UiKit.dp(host, 84));
            positive.setPadding(padH, padV, padH, padV);
        }
        if (negative != null) {
            negative.setTextColor(UiKit.SECONDARY);
            negative.setTextSize(16.5f);
            negative.setMinHeight(minHeight);
            negative.setMinWidth(UiKit.dp(host, 84));
            negative.setPadding(padH, padV, padH, padV);
        }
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
            usageGeneration++;
            usageLoading = false;
            usageLoaded = false;
            usageSnapshot = null;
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
        if (currentTab == TAB_OVERVIEW || currentTab == TAB_APPS
                || currentTab == TAB_USAGE || currentTab == TAB_BATTERY) showTab(currentTab);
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
        if (usageGranted) { startUsageScan(usagePeriod, usageSlotHour); started = true; }
        if (usageGranted && !appsLoading) { startAppsScan(); started = true; }
        if (allFilesGranted && !scanningFiles) { startFileScan(); started = true; }
        if (!started) {
            showTab(TAB_OVERVIEW);
            Toast.makeText(host, "先在总览中点『去授权』，或运行随包 ADB 授权脚本。", Toast.LENGTH_LONG).show();
        } else if (currentTab == TAB_USAGE || currentTab == TAB_BATTERY) {
            refreshVisibleUi();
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
