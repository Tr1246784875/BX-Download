package com.bxdownload;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseIntArray;
import android.view.LayoutInflater;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.bxdownload.cloud.BaiduDrive;
import com.bxdownload.cloud.CloudAccounts;
import com.bxdownload.cloud.CloudDrive;
import com.bxdownload.cloud.CloudFile;
import com.bxdownload.cloud.XunleiDrive;
import com.bxdownload.engine.DownloadTask;
import com.bxdownload.engine.LinkParser;
import com.bxdownload.engine.Util;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 「网盘加速器」主界面（暗色主题），底部两个页面互相切换：
 *  - 「下载」页：粘贴任意云盘直链 / thunder:// 链接 → 多线程下载；点「添加并开始下载」时弹出下载设置弹窗选线程数。
 *  - 「网盘」页：夸克 / 百度 / UC / 迅雷网盘账号（在独立的 LoginActivity 网页登录并自动保存账号）、
 *               查看剩余空间和文件列表、点文件 → 弹出下载设置弹窗选线程数 → 开始下载。
 */
public class MainActivity extends Activity {
    private static final int REQ_NOTIFY = 12;
    private static final int REQ_STORAGE = 11;
    private static final int REQ_LOGIN = 21;

    // ---- 下载页 ----
    private EditText etLinks;
    private LinearLayout llTasks;
    private TextView tvSummary, tvMsg, tvEmpty, tvConnNow;
    private ScrollView pageDownload, pageCloud, pageAbout;
    private TextView tabDownload, tabCloud, tabAbout, tvTitle, tvHistory, tvGreeting, tvClock, tvDate;
    private EditText etCode;
    private String lastClockText = "";
    private View header, tabIndicator;
    private BlurBackdropView blurBackdrop;
    private float lastHeaderT = -1f;
    private LinearLayout llAccounts;

    private TaskManager tm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);

    private final Map<DownloadTask, Row> rows = new LinkedHashMap<>();
    private final List<DownloadTask> shown = new ArrayList<>();
    private final HashSet<DownloadTask> announcedDone = new HashSet<>();
    private boolean clipboardChecked = false;
    private int currentTab = 0;

    // ---- 网盘页 ----
    private static class AccountCard {
        View root;
        View dot;
        TextView tvName, tvStatus, tvQuota, tvRefresh;
        Button btnLogin, btnLogout;
        ProgressBar pb;
        // 卡片内嵌的文件列表面板
        View panel;
        LinearLayout llFiles;
        TextView tvCloudPath, tvCloudCount, tvCloudEmpty;
        QuadDotLoaderView pbCloud;
        Button btnUp;
    }

    private final Map<String, AccountCard> cards = new LinkedHashMap<>();
    private CloudDrive activeDrive;
    private final Deque<String[]> dirStack = new ArrayDeque<>(); // 每项：[dirId, dirName]
    private String activeDirId = "";
    private int filesSeq = 0;
    private boolean cloudInited = false;
    private android.animation.ValueAnimator scrollAnim;
    private final Map<View, android.animation.ValueAnimator> panelAnims = new java.util.HashMap<>();

    // ---- 关于页 ----
    /** 开发者 QQ 号：头像实时从 QQ 头像接口拉取（改头像后重新进入关于页即可看到最新的）。 */
    private static final String DEV_QQ = "2711164285";
    /** 开发者抖音号与对应主页标识（由公开用户信息接口按抖音号解析得到），点头像卡片跳转抖音主页。 */
    private static final String DEV_DOUYIN_ID = "BanXia.FuLing";
    private static final String DEV_DOUYIN_SEC_UID = "MS4wLjABAAAAhgrqdSAazf19YnyRBaHR8E7ftZsD--oYEWrphrRc5NA";
    private static final String DEV_DOUYIN_URL = "https://www.douyin.com/user/" + DEV_DOUYIN_SEC_UID;
    private static final String DOUYIN_PKG = "com.ss.android.ugc.aweme";
    private ImageView ivAboutAvatar;
    private TextView tvAvatarLetter, tvAboutVersion;
    private volatile boolean avatarLoading = false;
    private long avatarLoadedAt = 0L;

    static class Row {
        View root;
        TextView name, state, progress, speed, eta, source;
        ProgressBar bar;
        Button action, remove;
        Boolean lastIndeterminate = null;
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                refresh();
            } catch (Throwable ignore) {
            }
            try {
                updateClock();
            } catch (Throwable ignore) {
            }
            try {
                if (blurBackdrop != null) blurBackdrop.refresh();
            } catch (Throwable ignore) {
            }
            handler.postDelayed(this, 500);
        }
    };

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        tm = TaskManager.get(this);
        CloudAccounts.init(this);
        CloudAccounts.syncToWebView(this);
        // 迅雷网盘：接口必须带网页风控令牌，交给隐藏网页组件（XunleiWeb）在 pan.xunlei.com 页面里请求
        XunleiWeb.bind(this);
        XunleiDrive.setBridge(new XunleiDrive.Bridge() {
            @Override
            public String get(String apiPath) throws java.io.IOException {
                return XunleiWeb.get(apiPath);
            }
        });

        tvTitle = findViewById(R.id.tv_title);
        header = findViewById(R.id.ll_header);
        tabIndicator = findViewById(R.id.tab_indicator);
        pageDownload = findViewById(R.id.page_download);
        pageCloud = findViewById(R.id.page_cloud);
        pageAbout = findViewById(R.id.page_about);
        tabDownload = findViewById(R.id.tab_download);
        tabCloud = findViewById(R.id.tab_cloud);
        tabAbout = findViewById(R.id.tab_about);
        ivAboutAvatar = findViewById(R.id.iv_about_avatar);
        tvAvatarLetter = findViewById(R.id.tv_avatar_letter);
        tvAboutVersion = findViewById(R.id.tv_about_version);
        tvHistory = findViewById(R.id.tv_history);
        tvGreeting = findViewById(R.id.tv_greeting);
        tvClock = findViewById(R.id.tv_clock);
        tvDate = findViewById(R.id.tv_date);

        // 下载页
        etLinks = findViewById(R.id.et_links);
        etCode = findViewById(R.id.et_code);
        tvConnNow = findViewById(R.id.tv_conn_now);
        llTasks = findViewById(R.id.ll_tasks);
        tvSummary = findViewById(R.id.tv_summary);
        tvEmpty = findViewById(R.id.tv_empty);
        findViewById(R.id.btn_start).setOnClickListener(v -> onStartClick());

        // 网盘页（文件列表已并入每张账号卡片内，这里只留着账号容器）
        llAccounts = findViewById(R.id.ll_accounts);
        // 底栏悬浮胶囊的磨砂背景：截取主内容模糊后垫在胶囊下面，透出底部内容
        blurBackdrop = findViewById(R.id.tab_blur);
        View mainContent = findViewById(R.id.ll_main);
        if (blurBackdrop != null) blurBackdrop.setSource(mainContent);
        // 用户手指一碰网盘页就停掉自动滚动动画，避免和手指抢
        pageCloud.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN && scrollAnim != null) scrollAnim.cancel();
            return false;
        });

        tabDownload.setOnClickListener(v -> {
            tabDownloadClick();
            selectTab(0);
        });
        tabCloud.setOnClickListener(v -> {
            tabCloudClick();
            selectTab(1);
        });
        if (tabAbout != null) {
            tabAbout.setOnClickListener(v -> {
                tabAboutClick();
                selectTab(2);
            });
        }
        View aboutDev = findViewById(R.id.ll_about_dev);
        if (aboutDev != null) {
            Ui.pressFeedback(aboutDev);
            aboutDev.setOnClickListener(v -> openDouyinHome());
        }
        View aboutDonate = findViewById(R.id.ll_about_donate);
        if (aboutDonate != null) {
            Ui.pressFeedback(aboutDonate);
            aboutDonate.setOnClickListener(v -> showDonateDialog());
        }
        // 顶栏标题缩放/上移随滚动联动：以左侧为轴
        tvTitle.setPivotX(0f);
        tvTitle.setPivotY(dp(14));
        Ui.pressFeedback(findViewById(R.id.btn_start));
        View btnPaste = findViewById(R.id.btn_paste);
        if (btnPaste != null) {
            Ui.pressFeedback(btnPaste);
            btnPaste.setOnClickListener(v -> pasteFromClipboard(true));
        }
        if (tvHistory != null) {
            Ui.pressFeedback(tvHistory);
            tvHistory.setOnClickListener(v -> showHistory());
        }

        buildAccountCards();
        updateConnNow();
        selectTab(0);
        updateClock();

        for (CloudDrive d : CloudAccounts.drives()) {
            updateAccountCard(d);
            if (d instanceof XunleiDrive && CloudAccounts.isLoggedIn(this, d)) XunleiWeb.warmup();
        }
        for (CloudDrive d : CloudAccounts.drives()) {
            if (CloudAccounts.isLoggedIn(this, d)) refreshQuota(d);
        }
        setupScrollAnim(pageDownload);
        setupScrollAnim(pageCloud);
        setupScrollAnim(pageAbout);
    }

    private int dp(float d) {
        return Math.round(d * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------
    // 滚动联动动画 / 胶囊底栏动画
    // ------------------------------------------------------------------

    /** 滚动动画：内容往上滚动时，顶栏标题渐缩上移、副标题淡出，带阻尼跟随 */
    private void setupScrollAnim(final ScrollView sv) {
        if (sv == null) return;
        sv.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (sv.getVisibility() != View.VISIBLE) return;
            float y = sv.getScrollY();
            float t = Math.min(1f, y / (float) dp(84));
            applyHeaderScroll(t);
            if (blurBackdrop != null) blurBackdrop.refresh();
        });
    }

    private void applyHeaderScroll(float t) {
        if (Math.abs(t - lastHeaderT) < 0.004f) return;
        lastHeaderT = t;
        if (header == null) return;
        // 阻尼曲线：越滚越快然后缓缓收住
        float e = 1f - (float) Math.pow(1f - t, 2.2);
        header.setTranslationY(-dp(6) * e);
        tvTitle.setScaleX(1f - 0.08f * e);
        tvTitle.setScaleY(1f - 0.08f * e);
        tvTitle.setAlpha(1f - 0.2f * e);
    }

    private void resetHeaderScroll() {
        lastHeaderT = -1f;
        if (header != null) header.setTranslationY(0f);
        tvTitle.setScaleX(1f);
        tvTitle.setScaleY(1f);
        tvTitle.setAlpha(1f);
    }

    private void tabDownloadClick() {
        if (currentTab != 0) Ui.bump(tabDownload);
        else tabBounce(tabDownload);
    }

    private void tabCloudClick() {
        if (currentTab != 1) Ui.bump(tabCloud);
        else tabBounce(tabCloud);
    }

    /** 底栏标签：文字与左侧线条图标同步着色（选中亮蓝，未选中灰）。 */
    private void setTabTint(TextView tab, boolean selected) {
        if (tab == null) return;
        int c = getColor(selected ? R.color.primary : R.color.hint);
        tab.setTextColor(c);
        tab.setCompoundDrawableTintList(ColorStateList.valueOf(c));
    }

    private void tabAboutClick() {
        if (currentTab != 2) Ui.bump(tabAbout);
        else tabBounce(tabAbout);
    }

    private void tabBounce(View v) {
        Ui.bump(v);
    }

    // ------------------------------------------------------------------
    // 关于页：版本号 / QQ 头像实时拉取 / 跳转抖音主页
    // ------------------------------------------------------------------

    /** 每次切到关于页（含从抖音返回）都刷新版本号和头像。 */
    private void refreshAboutPage() {
        if (tvAboutVersion != null) {
            try {
                tvAboutVersion.setText("v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
            } catch (Throwable ignore) {
            }
        }
        loadQqAvatar(true);
    }

    /**
     * 实时拉取开发者 QQ 头像：每次进入关于页都带时间戳、禁用缓存重新请求 qlogo 接口，
     * 拉取失败时保留当前已显示的头像（或首字母兜底），不弹任何提示。
     */
    private void loadQqAvatar(final boolean force) {
        if (ivAboutAvatar == null || avatarLoading) return;
        if (!force && avatarLoadedAt > 0L) return;
        avatarLoading = true;
        io.execute(() -> {
            Bitmap bm = null;
            HttpURLConnection conn = null;
            try {
                URL u = new URL("https://q1.qlogo.cn/g?b=qq&nk=" + DEV_QQ + "&s=640&t=" + System.currentTimeMillis());
                conn = (HttpURLConnection) u.openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) Mobile");
                conn.setRequestProperty("Cache-Control", "no-cache");
                conn.setRequestProperty("Pragma", "no-cache");
                if (conn.getResponseCode() == 200) {
                    try (InputStream in = conn.getInputStream()) {
                        bm = BitmapFactory.decodeStream(in);
                    }
                }
            } catch (Throwable ignore) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            final Bitmap circle = (bm != null && bm.getWidth() >= 20 && bm.getHeight() >= 20) ? circleCrop(bm, 192) : null;
            handler.post(() -> {
                avatarLoading = false;
                if (circle != null && ivAboutAvatar != null) {
                    avatarLoadedAt = System.currentTimeMillis();
                    ivAboutAvatar.setImageBitmap(circle);
                    ivAboutAvatar.setVisibility(View.VISIBLE);
                    if (tvAvatarLetter != null) tvAvatarLetter.setVisibility(View.GONE);
                }
            });
        });
    }

    /** 把方形头像居中裁成圆形（不依赖任何第三方图片库）。 */
    private static Bitmap circleCrop(Bitmap src, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float side = Math.min(src.getWidth(), src.getHeight());
        float scale = size / side;
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((size - src.getWidth() * scale) / 2f, (size - src.getHeight() * scale) / 2f);
        BitmapShader sh = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        sh.setLocalMatrix(m);
        p.setShader(sh);
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        return out;
    }

    /**
     * 点击开发者卡片：有抖音 App 就让抖音直接打开该用户主页；没装抖音（或抖音接不住）再用浏览器打开网页版主页。
     */
    private void openDouyinHome() {
        if (isPkgInstalled(DOUYIN_PKG)) {
            // 1) 把抖音个人主页链接指定交给抖音处理（系统会把 www.douyin.com/user/... 这类链接路由回抖音 App 内的主页页）
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(DEV_DOUYIN_URL));
                i.setPackage(DOUYIN_PKG);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (i.resolveActivity(getPackageManager()) != null) {
                    startActivity(i);
                    return;
                }
            } catch (Throwable ignore) {
            }
            // 2) 退一步：抖音自身的 deeplink 协议直接打开用户主页
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("snssdk1128://user/profile/" + DEV_DOUYIN_SEC_UID + "?refer=web"));
                i.setPackage(DOUYIN_PKG);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (i.resolveActivity(getPackageManager()) != null) {
                    startActivity(i);
                    return;
                }
            } catch (Throwable ignore) {
            }
        }
        // 3) 没装抖音：浏览器打开网页版抖音主页
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(DEV_DOUYIN_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.douyin.com/user/" + DEV_DOUYIN_SEC_UID)));
            } catch (Throwable e2) {
                Toast.makeText(this, "抖音号：" + DEV_DOUYIN_ID, Toast.LENGTH_LONG).show();
            }
        }
    }

    /** 打赏作者：圆角弹窗里展示收款二维码 + 一句感谢的话。 */
    private void showDonateDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_donate, null);
        new RoundDialog.Builder(this)
                .title("打赏作者")
                .view(v)
                .positive("关闭", null)
                .show();
    }

    private boolean isPkgInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        // 回到前台时若正停在关于页，顺手再刷一次头像（QQ 换头像后能实时更新）
        if (currentTab == 2) refreshAboutPage();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !clipboardChecked && currentTab == 0) checkClipboard();
    }

    @Override
    public void onBackPressed() {
        if (currentTab != 0) {
            selectTab(0);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_LOGIN && resultCode == RESULT_OK && data != null) {
            CloudDrive d = CloudAccounts.byId(data.getStringExtra(LoginActivity.EXTRA_DRIVE));
            updateAccountCard(d);
            refreshQuota(d);
            CloudAccounts.syncToWebView(this);
            if (d instanceof XunleiDrive) XunleiWeb.reload();
            // v5.0：登录成功回来只刷新卡片与容量，不自动展开文件列表；想看去点这张卡片即可
            updateAccountCard(d);
            setMsg("「" + d.title() + "」登录成功，账号已保存到本机，点卡片可查看文件");
        }
    }

    /** 读剪贴板里的文字（读不到返回空串）。 */
    private String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return "";
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) return "";
            CharSequence cs = cd.getItemAt(0).coerceToText(this);
            return cs == null ? "" : cs.toString().trim();
        } catch (Throwable e) {
            return "";
        }
    }

    /** 第一次打开时，如果剪贴板里正好有链接，自动帮用户填进去（并自动识别提取码）。 */
    private void checkClipboard() {
        String s = readClipboard();
        if (s.isEmpty() || s.length() > 8000) return;
        String low = s.toLowerCase();
        if (low.contains("http://") || low.contains("https://") || low.contains("thunder://")) {
            clipboardChecked = true;
            if (etLinks.getText().length() == 0) {
                etLinks.setText(s);
                String code = LinkParser.extractCode(s);
                if (!code.isEmpty() && etCode.getText().length() == 0) etCode.setText(code);
            }
        }
    }

    /** 粘贴板按钮 / 首次自动填入：链接进输入框，提取码自动进提取码框。 */
    private void pasteFromClipboard(boolean manual) {
        String s = readClipboard();
        if (s.isEmpty()) {
            if (manual) setMsg("剪贴板是空的，先复制链接或提取码再点粘贴");
            return;
        }
        if (s.length() > 8000) s = s.substring(0, 8000);
        clipboardChecked = true;
        String low = s.toLowerCase();
        String code = LinkParser.extractCode(s);
        boolean isLink = low.contains("http://") || low.contains("https://") || low.contains("thunder://");
        if (isLink) {
            String cur = etLinks.getText().toString().trim();
            if (cur.isEmpty()) {
                etLinks.setText(s);
            } else if (!cur.contains(s)) {
                etLinks.setText(cur + "\n" + s);
            }
            if (!code.isEmpty()) etCode.setText(code);
            etLinks.setSelection(etLinks.getText().length());
            setMsg(code.isEmpty() ? "已粘贴到输入框，点「开始解析」" : "已粘贴，并自动识别提取码：" + code);
        } else if (!code.isEmpty()) {
            etCode.setText(code);
            setMsg("已自动识别提取码：" + code);
        } else if (manual) {
            String cur = etLinks.getText().toString().trim();
            etLinks.setText(cur.isEmpty() ? s : cur + "\n" + s);
            setMsg("已粘贴到输入框，点「开始解析」");
        }
    }

    // ------------------------------------------------------------------
    // 首页时钟：系统时间（大字）+ 按时间变化的问候语
    // ------------------------------------------------------------------

    private void updateClock() {
        if (tvClock == null) return;
        Calendar cal = Calendar.getInstance();
        String hm = String.format(Locale.getDefault(), "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        if (hm.equals(lastClockText)) return;
        lastClockText = hm;
        tvClock.setText(hm);
        if (tvGreeting != null) tvGreeting.setText(greetingFor(cal.get(Calendar.HOUR_OF_DAY)));
        if (tvDate != null) {
            tvDate.setText(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date()));
        }
    }

    private static String greetingFor(int h) {
        if (h < 5) return "夜深了，注意休息";
        if (h < 8) return "早上好，新的一天开始啦";
        if (h < 11) return "上午好";
        if (h < 13) return "中午好，记得按时吃饭";
        if (h < 17) return "下午好";
        if (h < 19) return "傍晚好";
        if (h < 23) return "晚上好";
        return "夜深了，注意休息";
    }

    // ------------------------------------------------------------------
    // 下载历史
    // ------------------------------------------------------------------

    private void showHistory() {
        final List<HistoryStore.Item> list = HistoryStore.all(this);
        if (list.isEmpty()) {
            showTip("下载历史", "还没有下载记录。\n点「开始解析」或网盘文件「下载」后，记录会出现在这里，点一条可把链接重新填回输入框。");
            return;
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        sv.addView(box, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final Dialog[] holder = new Dialog[1];
        final LayoutInflater inflater = LayoutInflater.from(this);
        final SimpleDateFormat df = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        for (final HistoryStore.Item it : list) {
            View row = inflater.inflate(R.layout.item_history, box, false);
            TextView name = row.findViewById(R.id.tv_hist_name);
            TextView meta = row.findViewById(R.id.tv_hist_meta);
            String nm = it.name == null || it.name.isEmpty() ? shorten(it.url, 46) : it.name;
            name.setText(nm);
            StringBuilder sb = new StringBuilder();
            String st = stateText(it.state);
            if (!st.isEmpty()) sb.append(st).append(" · ");
            if (!it.source.isEmpty() && !"direct".equals(it.source)) {
                String sn = DownloadPrefs.sourceName(it.source);
                sb.append(sn.isEmpty() ? it.source : sn).append(" · ");
            }
            if (it.time > 0) sb.append(df.format(new Date(it.time)));
            meta.setText(sb.toString());
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                String cur = etLinks.getText().toString().trim();
                if (cur.isEmpty()) etLinks.setText(it.url);
                else etLinks.setText(it.url + "\n" + cur);
                etCode.setText(LinkParser.extractCode(it.url));
                selectTab(0);
                if (pageDownload != null) pageDownload.smoothScrollTo(0, 0);
                setMsg("已从历史填入链接，点「开始解析」即可下载");
            });
            box.addView(row);
        }
        // 底部“清空记录”按钮
        TextView clear = new TextView(this);
        clear.setText("清空下载历史");
        clear.setTextColor(getColor(R.color.err));
        clear.setTextSize(13);
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(0, dp(10), 0, dp(6));
        clear.setBackgroundResource(R.drawable.bg_btn_outline);
        clear.setOnClickListener(v -> {
            HistoryStore.clear(this);
            box.removeAllViews();
            setMsg("已清空下载历史");
            if (holder[0] != null) holder[0].dismiss();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(2);
        box.addView(clear, clp);
        final View[] contentRef = {sv};
        holder[0] = new RoundDialog.Builder(this)
                .title("下载历史（" + list.size() + "）")
                .view(sv)
                .positive("关闭", null)
                .show();
    }

    private static String stateText(String st) {
        if (st == null) return "";
        if (st.equals("DONE")) return "已完成";
        if (st.equals("ERROR")) return "失败";
        if (st.equals("CANCELED")) return "已取消";
        if (st.equals("ADDED") || st.isEmpty()) return "已添加";
        return "下载中";
    }

    /** 底部提示条已按用户要求移除：保留空实现，各处的操作反馈调用不再显示任何底部提示。 */
    private void setMsg(String s) {
    }

    // ------------------------------------------------------------------
    // 页面切换 / 下载设置
    // ------------------------------------------------------------------

    private void selectTab(int idx) {
        int prev = currentTab;
        currentTab = idx == 2 ? 2 : (idx == 1 ? 1 : 0);
        pageDownload.setVisibility(currentTab == 0 ? View.VISIBLE : View.GONE);
        pageCloud.setVisibility(currentTab == 1 ? View.VISIBLE : View.GONE);
        if (pageAbout != null) pageAbout.setVisibility(currentTab == 2 ? View.VISIBLE : View.GONE);
        setTabTint(tabDownload, currentTab == 0);
        setTabTint(tabCloud, currentTab == 1);
        setTabTint(tabAbout, currentTab == 2);
        // 底栏是「上图标、下文字」的小标签：选中与未选中保持同一字号（12sp，与参考图比例一致），只换颜色
        tabDownload.setTextSize(12);
        tabCloud.setTextSize(12);
        if (tabAbout != null) tabAbout.setTextSize(12);
        if (tvHistory != null) tvHistory.setVisibility(currentTab == 2 ? View.GONE : View.VISIBLE);
        // 胶囊底栏：高亮块用阻尼弹簧滑到选中的那一格（三格，每格 88dp）
        if (tabIndicator != null) {
            float targetX = dp(88) * currentTab;
            if (prev != currentTab) Ui.springTranslationX(tabIndicator, targetX, 460);
            else tabIndicator.setTranslationX(targetX);
        }
        tvTitle.setText(currentTab == 0 ? "直链下载" : (currentTab == 1 ? "我的网盘" : "关于"));
        resetHeaderScroll();
        if (blurBackdrop != null) blurBackdrop.refresh();
        if (prev != currentTab) {
            Ui.pageIn(currentTab == 0 ? pageDownload : (currentTab == 1 ? pageCloud : pageAbout));
        }
        if (currentTab == 1 && !cloudInited) {
            cloudInited = true;
            initCloudPage();
        }
        if (currentTab == 2) refreshAboutPage();
    }

    private void updateConnNow() {
        tvConnNow.setText("线程数 · " + DownloadPrefs.describe(this) + " · 点「开始解析」或文件「下载」时可改");
    }

    /** 在下载设置弹窗里点了确认后的回调，conns 是本次实际要用的连接数。 */
    private interface OnConnChosen {
        void onChosen(int conns);
    }

    /**
     * 下载设置弹窗：点击下载时以弹窗形式展开。
     * 顶部显示这次要下载的文件 / 直链摘要，下面是线程数单选项（默认当前保存的模式，
     * 「自动」一项会预告本次按网盘自动选多少连接），点「开始下载」后保存选择并立即开始本次下载。
     */
    private void showDownloadDialog(final String infoText, final String driveId, final OnConnChosen cb) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null);
        final TextView tvInfo = v.findViewById(R.id.tv_dialog_info);
        final TextView tvConn = v.findViewById(R.id.tv_dialog_conn);

        if (infoText != null && !infoText.isEmpty()) {
            tvInfo.setText(infoText);
            tvInfo.setVisibility(View.VISIBLE);
        }
        final int n = DownloadPrefs.MODE_VALUES.length;
        final View[] boxes = new View[n];
        final List<TextView> tops = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int idBox = getResources().getIdentifier("box_conn_" + i, "id", getPackageName());
            int idTop = getResources().getIdentifier("box_conn_" + i + "_top", "id", getPackageName());
            boxes[i] = v.findViewById(idBox);
            tops.add((TextView) v.findViewById(idTop));
        }
        final int savedMode = DownloadPrefs.getMode(this);
        final int[] chosen = {savedMode};
        applyConnBoxes(boxes, tops, null, savedMode);
        tvConn.setText(connPreviewText(savedMode, driveId));
        for (int i = 0; i < n; i++) {
            final int mode = i;
            boxes[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View b) {
                    chosen[0] = mode;
                    applyConnBoxes(boxes, tops, null, mode);
                    tvConn.setText(connPreviewText(mode, driveId));
                    // 选中方框的弹性反馈（取自 Galaxy Radio-buttons/Na3ar-17 的选中过渡，无回弹抖动）
                    b.animate().cancel();
                    b.setScaleX(1f);
                    b.setScaleY(1f);
                    b.animate().scaleX(1.07f).scaleY(1.07f).setDuration(100)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .withEndAction(() -> b.animate().scaleX(1f).scaleY(1f).setDuration(170)
                                    .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start())
                            .start();
                }
            });
        }
        new RoundDialog.Builder(this)
                .title("下载设置")
                .view(v)
                .negative("取消")
                .positive("开始下载", new Runnable() {
                    @Override
                    public void run() {
                        int m = chosen[0];
                        DownloadPrefs.setMode(MainActivity.this, m);
                        updateConnNow();
                        final int conns = DownloadPrefs.connectionsFor(MainActivity.this, driveId);
                        if (cb != null) cb.onChosen(conns);
                    }
                })
                .show();
    }

    /** 刷新线程数小方框的选中样式。 */
    private void applyConnBoxes(View[] boxes, List<TextView> tops, List<TextView> subs, int mode) {
        for (int i = 0; i < boxes.length; i++) {
            boolean sel = i == mode;
            boxes[i].setBackgroundResource(sel ? R.drawable.bg_box_sel : R.drawable.bg_box);
            boxes[i].setSelected(sel);
            if (i < tops.size()) tops.get(i).setTextColor(getColor(sel ? R.color.primary : R.color.text));
            if (subs != null && i < subs.size()) subs.get(i).setTextColor(getColor(sel ? R.color.text2 : R.color.hint));
        }
    }

    private String connPreviewText(int mode, String driveId) {
        int conns = DownloadPrefs.previewConnections(this, mode, driveId);
        String how;
        if (mode > 0) {
            how = "手动指定";
        } else {
            String nm = DownloadPrefs.sourceName(driveId);
            how = nm.isEmpty() ? "直链 · 自动" : nm + " · 自动";
        }
        return "本次将使用 " + conns + " 个连接（" + how + "）";
    }

    // ------------------------------------------------------------------
    // 下载页：添加任务
    // ------------------------------------------------------------------

    private void onStartClick() {
        String text = etLinks.getText().toString();
        // 提取码：优先用输入框里填的；没填就从粘贴的文字 / 链接参数里自动识别并回填
        String code = etCode.getText().toString().trim();
        if (code.isEmpty()) {
            String auto = LinkParser.extractCode(text);
            if (!auto.isEmpty()) {
                code = auto;
                etCode.setText(code);
            }
        }
        final LinkParser.Result res = LinkParser.parseLinks(text);
        if (res.links.isEmpty()) {
            String msg = "请先在上面的输入框里粘贴下载链接（每行一个）。";
            if (!res.problems.isEmpty()) msg = joinLines(res.problems, 8);
            showTip("提示", msg);
            return;
        }
        // 需要提取码的网盘分享链接：把提取码自动附加到链接参数里（已有 pwd 的不动）
        boolean usedCode = false;
        if (!code.isEmpty()) {
            for (int i = 0; i < res.links.size(); i++) {
                String before = res.links.get(i);
                String after = LinkParser.attachCode(before, code);
                if (!after.equals(before)) {
                    res.links.set(i, after);
                    usedCode = true;
                }
            }
        }
        final String finalCode = code;
        final boolean codeAttached = usedCode;
        final String first = res.links.get(0);
        StringBuilder info = new StringBuilder();
        if (res.links.size() == 1) {
            info.append("链接：").append(shorten(first, 120));
        } else {
            info.append("共 ").append(res.links.size()).append(" 条链接\n第一条：").append(shorten(first, 100));
        }
        if (codeAttached) {
            info.append("\n提取码：").append(finalCode).append("（已自动附加到链接）");
        }
        showDownloadDialog(info.toString(), "direct", new OnConnChosen() {
            @Override
            public void onChosen(int conns) {
                for (String url : res.links) tm.add(url, conns);
                etLinks.setText("");
                hideKeyboard();
                setMsg("已添加 " + res.links.size() + " 个任务（" + conns + " 个连接），正在解析链接…");
                if (!res.problems.isEmpty()) {
                    showTip("有链接被跳过", joinLines(res.problems, 8));
                }
                requestNotifyPermissionIfNeeded();
                requestLegacyStorageIfNeeded();
            }
        });
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max) + "…";
    }

    private void requestNotifyPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIFY);
            } catch (Throwable ignore) {
            }
        }
    }

    private void requestLegacyStorageIfNeeded() {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            } catch (Throwable ignore) {
            }
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etLinks.getWindowToken(), 0);
            etLinks.clearFocus();
        } catch (Throwable ignore) {
        }
    }

    private static String joinLines(List<String> list, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < max; i++) {
            if (i > 0) sb.append('\n');
            sb.append(list.get(i));
        }
        if (list.size() > max) sb.append("\n…");
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 下载页：界面刷新
    // ------------------------------------------------------------------

    private void refresh() {
        List<DownloadTask> cur = tm.snapshot();
        if (!sameTasks(cur)) rebuildRows(cur);

        double totalSpeed = 0;
        for (Map.Entry<DownloadTask, Row> e : rows.entrySet()) {
            DownloadTask t = e.getKey();
            bindRow(e.getValue(), t);
            if (DownloadTask.DOWNLOADING.equals(t.state)) totalSpeed += t.speed;
            if (DownloadTask.DONE.equals(t.state) && (t.exported || (!t.exporting && !t.exportNote.isEmpty()))) {
                if (announcedDone.add(t)) {
                    setMsg(t.exportNote == null || t.exportNote.isEmpty()
                            ? "「" + t.filename + "」下载完成" : "「" + t.filename + "」" + t.exportNote);
                }
            }
        }
        tvEmpty.setVisibility(cur.isEmpty() ? View.VISIBLE : View.GONE);
        int active = tm.activeCount();
        tvSummary.setText(active > 0
                ? "总速度 " + Util.fmtSpeed(totalSpeed) + " · " + active + " 个下载中"
                : "总速度 " + Util.fmtSpeed(totalSpeed));
    }

    private boolean sameTasks(List<DownloadTask> cur) {
        if (cur.size() != shown.size()) return false;
        for (int i = 0; i < cur.size(); i++) {
            if (cur.get(i) != shown.get(i)) return false;
        }
        return true;
    }

    private void rebuildRows(List<DownloadTask> cur) {
        final List<DownloadTask> old = new ArrayList<>(shown);
        llTasks.removeAllViews();
        rows.clear();
        shown.clear();
        announcedDone.clear();
        shown.addAll(cur);
        LayoutInflater inflater = LayoutInflater.from(this);
        int newIndex = 0;
        for (DownloadTask t : cur) {
            View item = inflater.inflate(R.layout.item_task, llTasks, false);
            Row r = new Row();
            r.root = item;
            r.source = item.findViewById(R.id.tv_source);
            r.name = item.findViewById(R.id.tv_name);
            r.state = item.findViewById(R.id.tv_state);
            r.progress = item.findViewById(R.id.tv_progress);
            r.speed = item.findViewById(R.id.tv_speed);
            r.eta = item.findViewById(R.id.tv_eta);
            r.bar = item.findViewById(R.id.pb);
            r.action = item.findViewById(R.id.btn_action);
            r.remove = item.findViewById(R.id.btn_remove);
            r.action.setOnClickListener(v -> onActionClick(t));
            r.remove.setOnClickListener(v -> onRemoveClick(t));
            item.setOnClickListener(v -> showDetails(t));
            rows.put(t, r);
            llTasks.addView(item);
            bindRow(r, t);
            if (!old.contains(t)) {
                Ui.enterItem(item, newIndex);
                newIndex++;
            }
        }
    }

    private static String shortSource(String source) {
        if ("quark".equals(source)) return "夸克";
        if ("uc".equals(source)) return "UC";
        if ("baidu".equals(source)) return "百度";
        if ("xunlei".equals(source)) return "迅雷";
        return "";
    }

    private void bindRow(Row r, DownloadTask t) {
        String st = t.state;
        boolean done = DownloadTask.DONE.equals(st);
        String name = t.filename;
        if (name == null || name.isEmpty()) {
            name = DownloadTask.ERROR.equals(st) ? "（未能解析链接）" : "解析中…";
        }
        r.name.setText(name);
        String ss = shortSource(t.source);
        if (ss.isEmpty()) {
            r.source.setVisibility(View.GONE);
        } else {
            r.source.setVisibility(View.VISIBLE);
            r.source.setText(ss);
        }

        long doneBytes = t.bytesDone();
        long total = t.total;

        boolean indeterminate;
        int permille = 0;
        if (done) {
            indeterminate = false;
            permille = 1000;
        } else if (total > 0) {
            indeterminate = false;
            permille = (int) Math.min(1000, doneBytes * 1000 / total);
        } else {
            indeterminate = DownloadTask.PROBING.equals(st) || DownloadTask.DOWNLOADING.equals(st);
        }
        if (r.lastIndeterminate == null || r.lastIndeterminate != indeterminate) {
            r.bar.setIndeterminate(indeterminate);
            r.lastIndeterminate = indeterminate;
        }
        if (!indeterminate) r.bar.setProgress(permille);

        String prog;
        if (done) {
            if (t.exporting) prog = "100% · 正在保存到系统「下载」…";
            else prog = "100% · " + Util.humanSize(total > 0 ? total : doneBytes);
        } else if (total > 0) {
            prog = String.format(Locale.US, "%d%% · %s / %s",
                    (int) (doneBytes * 100 / total), Util.humanSize(doneBytes), Util.humanSize(total));
        } else if (doneBytes > 0) {
            prog = "已下载 " + Util.humanSize(doneBytes);
        } else {
            prog = "--";
        }
        r.progress.setText(prog);

        if (DownloadTask.DOWNLOADING.equals(st)) {
            r.speed.setText(Util.fmtSpeed(t.speed));
            if (t.speed > 0 && total > doneBytes) {
                r.eta.setText("剩 " + Util.humanTime((total - doneBytes) / t.speed));
            } else {
                r.eta.setText("");
            }
        } else {
            r.speed.setText("");
            r.eta.setText("");
        }

        String stText;
        int color;
        if (done) {
            if (t.exporting) stText = "正在保存…";
            else stText = "✓ 已完成";
            color = getColor(R.color.ok);
        } else if (DownloadTask.ERROR.equals(st)) {
            stText = "✗ 出错";
            color = getColor(R.color.err);
        } else if (DownloadTask.DOWNLOADING.equals(st)) {
            stText = "下载中";
            color = getColor(R.color.primary);
        } else if (DownloadTask.PAUSED.equals(st)) {
            stText = "已暂停";
            color = getColor(R.color.warn);
        } else if (DownloadTask.PROBING.equals(st)) {
            stText = "解析中…";
            color = getColor(R.color.hint);
        } else if (DownloadTask.PAUSING.equals(st)) {
            stText = "暂停中…";
            color = getColor(R.color.hint);
        } else if (DownloadTask.CANCELING.equals(st)) {
            stText = "正在取消…";
            color = getColor(R.color.hint);
        } else {
            stText = st;
            color = getColor(R.color.hint);
        }
        r.state.setText(stText);
        r.state.setTextColor(color);

        String actionLabel;
        boolean actionEnabled = true;
        if (DownloadTask.DOWNLOADING.equals(st) || DownloadTask.PROBING.equals(st)) actionLabel = "暂停";
        else if (DownloadTask.PAUSED.equals(st) || DownloadTask.ERROR.equals(st)) actionLabel = "继续";
        else if (done) actionLabel = "打开";
        else {
            actionLabel = "…";
            actionEnabled = false;
        }
        r.action.setText(actionLabel);
        r.action.setEnabled(actionEnabled);
        r.action.setVisibility(actionEnabled ? View.VISIBLE : View.GONE);

        boolean removeEnabled = !DownloadTask.CANCELING.equals(st);
        if (done) r.remove.setText("移除");
        else if (DownloadTask.PAUSED.equals(st) || DownloadTask.ERROR.equals(st)) r.remove.setText("移除");
        else r.remove.setText("取消");
        r.remove.setEnabled(removeEnabled);
        r.remove.setVisibility(removeEnabled ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------
    // 下载页：按钮回调
    // ------------------------------------------------------------------

    private void onActionClick(DownloadTask t) {
        String st = t.state;
        if (DownloadTask.DOWNLOADING.equals(st) || DownloadTask.PROBING.equals(st)) {
            t.pause();
            setMsg("正在暂停…进度会自动保存，点「继续」接着下");
        } else if (DownloadTask.PAUSED.equals(st) || DownloadTask.ERROR.equals(st)) {
            t.start();
            setMsg("继续下载：" + (t.filename.isEmpty() ? "…" : t.filename));
        } else if (DownloadTask.DONE.equals(st)) {
            openTask(t);
        }
    }

    private void onRemoveClick(DownloadTask t) {
        String st = t.state;
        if (DownloadTask.DONE.equals(st) || DownloadTask.CANCELED.equals(st)) {
            tm.remove(t);
            return;
        }
        new RoundDialog.Builder(this)
                .title("确认取消")
                .message("取消后会删除这个任务已经下载的未完成文件，确定吗？")
                .negative("再想想")
                .positive("取消任务", () -> tm.remove(t))
                .show();
    }

    private void openTask(DownloadTask t) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Uri uri = null;
        if (t.savedUri != null && !t.savedUri.isEmpty()) {
            uri = Uri.parse(t.savedUri);
        } else if (t.path != null && t.path.exists()) {
            uri = Uri.parse("content://" + getPackageName() + ".files/" + Uri.encode(t.path.getName()));
        }
        if (uri == null) {
            Toast.makeText(this, "文件已经被移走了～可以到系统的「文件管理 → 下载」里找找看。", Toast.LENGTH_LONG).show();
            return;
        }
        intent.setDataAndType(uri, Util.guessMime(t.filename));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            showTip("没有能打开它的应用", "手机上没有装能播放/打开这种文件的软件。\n可以去系统的「文件管理 → 下载」文件夹里找到它・用别的软件打开。");
        } catch (Throwable e) {
            Toast.makeText(this, "打开失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showDetails(DownloadTask t) {
        StringBuilder sb = new StringBuilder();
        sb.append("状态：").append(t.state).append('\n');
        if (t.error != null && !t.error.isEmpty()) sb.append("错误原因：").append(t.error).append('\n');
        if (t.exportNote != null && !t.exportNote.isEmpty()) sb.append("保存结果：").append(t.exportNote).append('\n');
        if (t.total > 0) sb.append("大小：").append(Util.humanSize(t.total)).append('\n');
        String src = DownloadPrefs.sourceName(t.source);
        if (!src.isEmpty()) sb.append("来源：").append(src).append('\n');
        if (t.ranged) {
            sb.append("下载方式：多线程，").append(t.connections).append(" 个连接，分成 ")
                    .append(t.segments.length).append(" 段\n");
        } else if (!DownloadTask.WAITING.equals(t.state) && !DownloadTask.PROBING.equals(t.state)) {
            sb.append("下载方式：单连接（该服务器不支持分段）\n");
        } else {
            sb.append("下载方式：最多 ").append(t.connections).append(" 个连接\n");
        }
        if (t.savedPath != null && !t.savedPath.isEmpty()) {
            sb.append("保存位置：").append(t.savedPath).append('\n');
        }
        sb.append("链接：").append(t.url);
        showTip(t.filename == null || t.filename.isEmpty() ? "任务详情" : t.filename, sb.toString());
    }

    // ------------------------------------------------------------------
    // 网盘页：账号卡片 + 文件列表（合在一张卡片里：登录前点卡片登录，登录后点卡片查看文件）
    // ------------------------------------------------------------------

    private void buildAccountCards() {
        llAccounts.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        int cardIdx = 0;
        for (final CloudDrive d : CloudAccounts.drives()) {
            View v = inflater.inflate(R.layout.item_account, llAccounts, false);
            AccountCard c = new AccountCard();
            c.root = v;
            c.dot = v.findViewById(R.id.v_dot);
            c.tvName = v.findViewById(R.id.tv_acc_name);
            c.tvStatus = v.findViewById(R.id.tv_acc_status);
            c.tvQuota = v.findViewById(R.id.tv_acc_quota);
            c.tvRefresh = v.findViewById(R.id.tv_acc_refresh);
            c.btnLogin = v.findViewById(R.id.btn_acc_login);
            c.btnLogout = v.findViewById(R.id.btn_acc_logout);
            c.pb = v.findViewById(R.id.pb_acc);
            c.panel = v.findViewById(R.id.files_panel);
            c.llFiles = v.findViewById(R.id.ll_files);
            c.tvCloudPath = v.findViewById(R.id.tv_cloud_path);
            c.tvCloudCount = v.findViewById(R.id.tv_cloud_count);
            c.tvCloudEmpty = v.findViewById(R.id.tv_cloud_empty);
            c.pbCloud = v.findViewById(R.id.pb_cloud);
            c.btnUp = v.findViewById(R.id.btn_cloud_up);
            c.tvName.setText(d.title());
            try {
                c.dot.setBackgroundTintList(ColorStateList.valueOf(d.accent()));
                c.pb.setProgressTintList(ColorStateList.valueOf(d.accent()));
                c.pbCloud.setIndeterminateTintList(ColorStateList.valueOf(d.accent()));
            } catch (Throwable ignore) {
            }
            c.tvRefresh.setTextColor(d.accent());
            c.btnLogin.setTextColor(d.accent());
            c.tvRefresh.setOnClickListener(x -> {
                refreshQuota(d);
                if (activeDrive == d) loadFiles();
                setMsg("正在刷新" + d.title() + "的容量和文件列表…");
            });
            c.btnLogin.setOnClickListener(x -> openLogin(d));
            c.btnLogout.setOnClickListener(x -> confirmLogout(d));
            c.btnUp.setOnClickListener(x -> {
                if (activeDrive == d) goUpDir();
            });
            v.setOnClickListener(x -> onAccountCardClick(d));
            cards.put(d.id(), c);
            llAccounts.addView(v);
            Ui.enterItem(v, cardIdx);
            cardIdx++;
        }
    }

    private void onAccountCardClick(CloudDrive d) {
        if (CloudAccounts.isLoggedIn(this, d)) {
            // 登录后点卡片：在卡片里展开文件列表（已展开时再点一次＝刷新文件）
            if (activeDrive == d) {
                dirStack.clear();
                activeDirId = d.rootId();
                updateCloudPath();
                loadFiles();
            } else {
                selectDrive(d);
            }
        } else {
            openLogin(d);
        }
    }

    private void updateAccountCard(CloudDrive d) {
        AccountCard c = cards.get(d.id());
        if (c == null) return;
        String cookie = CloudAccounts.getCookie(this, d.id());
        boolean logged = CloudAccounts.hasMarker(d, cookie);
        if (!logged) {
            c.tvStatus.setVisibility(View.VISIBLE);
            c.tvStatus.setText("未登录");
            c.tvStatus.setTextColor(getColor(R.color.hint));
            c.tvQuota.setText("未登录 · 点卡片登录后可查看剩余空间和文件");
            c.tvQuota.setTextColor(getColor(R.color.text2));
            c.btnLogin.setText("点击登录");
            c.btnLogout.setVisibility(View.GONE);
            c.tvRefresh.setVisibility(View.GONE);
            c.pb.setVisibility(View.GONE);
            c.panel.setVisibility(View.GONE);
        } else {
            long at = CloudAccounts.savedAt(this, d.id());
            String when = at > 0 ? new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(at)) : "";
            // 登录后不再显示绿色保存时间（保留占位，把右侧按钮顶到最右）
            c.tvStatus.setText("");
            c.tvStatus.setVisibility(View.VISIBLE);
            c.btnLogin.setText("重新登录");
            c.btnLogout.setVisibility(View.VISIBLE);
            c.tvRefresh.setVisibility(View.VISIBLE);
        }
        boolean active = (d == activeDrive);
        c.root.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip);
        if (logged) {
            c.panel.setVisibility(active ? View.VISIBLE : View.GONE);
            if (active) updateCloudPath();
        }
    }

    private void openLogin(CloudDrive d) {
        Intent i = new Intent(this, LoginActivity.class);
        i.putExtra(LoginActivity.EXTRA_DRIVE, d.id());
        try {
            startActivityForResult(i, REQ_LOGIN);
        } catch (Throwable e) {
            Toast.makeText(this, "打不开登录页：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void confirmLogout(final CloudDrive d) {
        new RoundDialog.Builder(this)
                .title("退出" + d.title())
                .message("退出后会删除本机保存的「" + d.title() + "」账号信息（登录凭据），并收起这张卡片里的文件列表。下次使用需要重新网页登录。")
                .negative("不退出")
                .positive("退出登录", () -> {
                    CloudAccounts.clear(MainActivity.this, d);
                    if (d instanceof XunleiDrive) XunleiWeb.clearLoginState();
                    if (activeDrive == d) {
                        activeDrive = null;
                        dirStack.clear();
                        filesSeq++;
                    }
                    AccountCard c = cards.get(d.id());
                    if (c != null) {
                        c.llFiles.removeAllViews();
                        c.tvCloudCount.setText("");
                        c.panel.setVisibility(View.GONE);
                    }
                    updateAccountCard(d);
                    setMsg("已退出「" + d.title() + "」并删除本机保存的账号");
                })
                .show();
    }

    private void showTip(String title, String msg) {
        new RoundDialog.Builder(this).title(title).message(msg).positive("知道了", null).show();
    }

    /** 查询某个网盘的空间信息并更新卡片。 */
    private void refreshQuota(final CloudDrive d) {
        final AccountCard c = cards.get(d.id());
        if (c == null) return;
        final String cookie = CloudAccounts.getCookie(this, d.id());
        if (!CloudAccounts.hasMarker(d, cookie)) {
            updateAccountCard(d);
            return;
        }
        c.tvQuota.setTextColor(getColor(R.color.text2));
        c.tvQuota.setText("正在获取剩余空间…");
        io.execute(() -> {
            try {
                final CloudDrive.Quota q = d.quota(cookie);
                uiPost(() -> {
                    if (!cookie.equals(CloudAccounts.getCookie(MainActivity.this, d.id()))) return;
                    if (q.total > 0) {
                        int permille = (int) Math.min(1000, q.used * 1000 / q.total);
                        int pct = (int) Math.min(100, q.used * 100 / q.total);
                        c.pb.setVisibility(View.VISIBLE);
                        c.pb.setProgress(permille);
                        int col = pct >= 90 ? R.color.err : (pct >= 75 ? R.color.warn : R.color.primary);
                        c.pb.setProgressTintList(ColorStateList.valueOf(getColor(col)));
                        c.tvQuota.setText("已用 " + Util.humanSize(q.used) + " / 共 " + Util.humanSize(q.total)
                                + " · 剩余 " + Util.humanSize(q.free()));
                        c.tvQuota.setTextColor(getColor(R.color.text2));
                    } else {
                        c.pb.setVisibility(View.GONE);
                        c.tvQuota.setText("剩余空间：接口没有返回容量数据");
                        c.tvQuota.setTextColor(getColor(R.color.warn));
                    }
                });
            } catch (final Exception e) {
                final String msg = friendly(e);
                uiPost(() -> {
                    if (!cookie.equals(CloudAccounts.getCookie(MainActivity.this, d.id()))) return;
                    c.pb.setVisibility(View.GONE);
                    c.tvQuota.setText("容量获取失败：" + msg);
                    c.tvQuota.setTextColor(getColor(R.color.warn));
                });
            }
        });
    }

    private void uiPost(Runnable r) {
        handler.post(r);
    }

    private static String friendly(Exception e) {
        String m = e.getMessage();
        if (m != null && !m.trim().isEmpty()) return m;
        return Util.errText(e);
    }

    // ------------------------------------------------------------------
    // 网盘页：文件列表（显示在当前展开的那张账号卡片里）
    // ------------------------------------------------------------------

    private AccountCard activeCard() {
        if (activeDrive == null) return null;
        return cards.get(activeDrive.id());
    }

    private void initCloudPage() {
        // v5.0：进入网盘页不再自动展开任何一个网盘的文件列表，只有用户点了卡片才展开
        for (CloudDrive d : CloudAccounts.drives()) updateAccountCard(d);
    }

    private void selectDrive(CloudDrive d) {
        if (!CloudAccounts.isLoggedIn(this, d)) {
            openLogin(d);
            return;
        }
        final CloudDrive old = activeDrive;
        final AccountCard cNew = cards.get(d.id());
        final AccountCard cOld = old != null && old != d ? cards.get(old.id()) : null;
        activeDrive = d;
        dirStack.clear();
        activeDirId = d.rootId();
        for (CloudDrive x : CloudAccounts.drives()) {
            AccountCard c = cards.get(x.id());
            if (c == null) continue;
            boolean on = (x == activeDrive);
            c.root.setBackgroundResource(on ? R.drawable.bg_chip_active : R.drawable.bg_chip);
            if (!on && c != cNew && c.panel.getVisibility() == View.VISIBLE) {
                // 旧的网盘卡片：文件面板收起（短促下滑，130ms）
                collapsePanel(c.panel, 130, null);
            }
        }
        updateCloudPath();
        loadFiles();
        if (cNew == null) return;
        // 新网盘卡片：文件面板展开（高度 0 → 内容高度 + 淡入，190ms）
        expandPanel(cNew.panel, 190, true);
        // 先等旧面板收完（卡片位置落定），再平滑滚到被点的这张卡片，动画短促不拖沓
        final boolean hadOld = cOld != null && cOld != cNew;
        cNew.root.postDelayed(() -> {
            if (activeDrive == d) scrollToCard(cNew.root, hadOld ? 250 : 220);
        }, hadOld ? 135 : 20);
    }

    /** 把网盘页滚到某张账号卡片（做成短促的减速滚动动画，而不是瞬间跳过去）。 */
    private void scrollToCard(final View card, int duration) {
        if (pageCloud == null || card == null || pageCloud.getVisibility() != View.VISIBLE) return;
        if (pageCloud.getHeight() <= 0) return;
        int y = 0;
        View v = card;
        while (v != null && v != pageCloud) {
            y += v.getTop();
            Object p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        final int target = Math.max(0, y - dp(8));
        final int start = pageCloud.getScrollY();
        if (scrollAnim != null) scrollAnim.cancel();
        if (Math.abs(target - start) < 2) return;
        scrollAnim = android.animation.ValueAnimator.ofInt(start, target);
        scrollAnim.setDuration(duration);
        scrollAnim.setInterpolator(new android.view.animation.DecelerateInterpolator(2.4f));
        scrollAnim.addUpdateListener(a -> {
            if (pageCloud != null) pageCloud.scrollTo(0, (Integer) a.getAnimatedValue());
        });
        scrollAnim.start();
    }

    /** 展开卡片里的文件面板：高度从当前（0）动画到内容高度，可选淡入。 */
    private void expandPanel(final View panel, int duration, boolean fade) {
        if (panel == null) return;
        android.animation.ValueAnimator running = panelAnims.remove(panel);
        if (running != null) running.cancel();
        panel.setVisibility(View.VISIBLE);
        final android.view.ViewGroup.LayoutParams lp = panel.getLayoutParams();
        final int start = Math.max(0, lp.height > 0 ? lp.height : panel.getHeight());
        lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        panel.setLayoutParams(lp);
        int w = panel.getWidth();
        if (w <= 0 && panel.getParent() instanceof View) w = ((View) panel.getParent()).getWidth();
        panel.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, w), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int target = panel.getMeasuredHeight();
        if (target <= 0 || Math.abs(target - start) < 2) {
            lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            panel.setLayoutParams(lp);
            panel.setAlpha(1f);
            return;
        }
        lp.height = start;
        panel.setLayoutParams(lp);
        if (fade && start == 0) panel.setAlpha(0f);
        final android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(start, target);
        va.setDuration(duration);
        va.setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f));
        va.addUpdateListener(a -> {
            lp.height = (Integer) a.getAnimatedValue();
            panel.setLayoutParams(lp);
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (panelAnims.get(panel) == va) panelAnims.remove(panel);
                lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                panel.setLayoutParams(lp);
                panel.setAlpha(1f);
            }
        });
        panelAnims.put(panel, va);
        va.start();
    }

    /** 文件列表内容变化（加载完 / 失败提示）后，平滑把面板高度调整到新内容高度。 */
    private void refitPanel(final View panel, int duration) {
        if (panel == null || panel.getVisibility() != View.VISIBLE) return;
        expandPanel(panel, duration, false);
    }

    /** 收起卡片里的文件面板：高度动画到 0 后隐藏。 */
    private void collapsePanel(final View panel, int duration, final Runnable after) {
        if (panel == null || panel.getVisibility() != View.VISIBLE) {
            if (after != null) after.run();
            return;
        }
        android.animation.ValueAnimator running = panelAnims.remove(panel);
        if (running != null) running.cancel();
        final android.view.ViewGroup.LayoutParams lp = panel.getLayoutParams();
        final int start = Math.max(panel.getHeight(), lp.height > 0 ? lp.height : 0);
        if (start <= 0) {
            lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            panel.setLayoutParams(lp);
            panel.setVisibility(View.GONE);
            if (after != null) after.run();
            return;
        }
        lp.height = start;
        panel.setLayoutParams(lp);
        final android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(start, 0);
        va.setDuration(duration);
        va.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        va.addUpdateListener(a -> {
            lp.height = (Integer) a.getAnimatedValue();
            panel.setLayoutParams(lp);
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (panelAnims.get(panel) == va) panelAnims.remove(panel);
                lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                panel.setLayoutParams(lp);
                panel.setVisibility(View.GONE);
                if (after != null) after.run();
            }
        });
        panelAnims.put(panel, va);
        va.start();
    }

    private void updateCloudPath() {
        AccountCard c = activeCard();
        if (c == null) return;
        if (activeDrive == null) {
            c.tvCloudPath.setText("点卡片查看文件");
            c.btnUp.setEnabled(false);
            c.btnUp.setAlpha(0.4f);
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (dirStack.isEmpty()) {
            sb.append("根目录");
        } else {
            boolean first = true;
            for (String[] e : dirStack) {
                if (!first) sb.append(" / ");
                sb.append(e[1]);
                first = false;
            }
        }
        c.tvCloudPath.setText(sb.toString());
        c.btnUp.setEnabled(!dirStack.isEmpty());
        c.btnUp.setAlpha(dirStack.isEmpty() ? 0.4f : 1f);
    }

    private void clearFiles() {
        AccountCard c = activeCard();
        if (c == null) return;
        c.llFiles.removeAllViews();
        c.tvCloudCount.setText("");
    }

    private void showCloudEmpty(String text) {
        AccountCard c = activeCard();
        if (c == null) return;
        c.tvCloudEmpty.setText(text);
        c.tvCloudEmpty.setVisibility(View.VISIBLE);
    }

    private void loadFiles() {
        final CloudDrive d = activeDrive;
        final AccountCard c = activeCard();
        if (d == null || c == null) return;
        final String cookie = CloudAccounts.getCookie(this, d.id());
        if (!CloudAccounts.hasMarker(d, cookie)) {
            clearFiles();
            showCloudEmpty("「" + d.title() + "」还没登录或登录已失效\n点上面的网盘卡片重新登录");
            return;
        }
        final int seq = ++filesSeq;
        final String dirId = activeDirId;
        clearFiles();
        showCloudEmpty("正在读取 " + d.title() + " 的文件列表…");
        c.pbCloud.setVisibility(View.VISIBLE);
        io.execute(() -> {
            try {
                final List<CloudFile> list = d.list(cookie, dirId);
                uiPost(() -> {
                    if (seq != filesSeq) return;
                    c.pbCloud.setVisibility(View.GONE);
                    renderFiles(d, list);
                });
            } catch (final Exception e) {
                final String msg = friendly(e);
                uiPost(() -> {
                    if (seq != filesSeq) return;
                    c.pbCloud.setVisibility(View.GONE);
                    clearFiles();
                    showCloudEmpty(d.title() + " 文件列表获取失败：\n" + msg
                            + "\n\n可以点账号卡片上的「↻ 刷新」重试，或点「重新登录」更新登录状态。");
                    refitPanel(c.panel, 180);
                });
            }
        });
    }

    private void renderFiles(final CloudDrive d, List<CloudFile> list) {
        final AccountCard c = activeCard();
        if (c == null) return;
        clearFiles();
        if (list.isEmpty()) {
            showCloudEmpty("这个文件夹是空的");
            refitPanel(c.panel, 180);
            return;
        }
        c.tvCloudEmpty.setVisibility(View.GONE);
        c.tvCloudCount.setText("共 " + list.size() + " 项");
        LayoutInflater inflater = LayoutInflater.from(this);
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        int fileIdx = 0;
        for (final CloudFile f : list) {
            View item = inflater.inflate(R.layout.item_file, c.llFiles, false);
            TextView icon = item.findViewById(R.id.tv_file_icon);
            TextView name = item.findViewById(R.id.tv_file_name);
            TextView meta = item.findViewById(R.id.tv_file_meta);
            TextView btnGet = item.findViewById(R.id.btn_file_get);
            icon.setText(f.dir ? "📁" : "📄");
            name.setText(f.name);
            StringBuilder mb = new StringBuilder();
            if (f.dir) {
                mb.append("文件夹");
            } else {
                mb.append(Util.humanSize(f.size));
            }
            if (f.modified > 0) mb.append(" · ").append(df.format(new Date(f.modified)));
            meta.setText(mb.toString());
            if (f.dir) {
                btnGet.setText("›");
                btnGet.setTextColor(getColor(R.color.hint));
            } else {
                btnGet.setText("下载");
            }
            View.OnClickListener click = v -> {
                if (f.dir) {
                    enterFolder(f);
                } else {
                    confirmDownload(f);
                }
            };
            item.setOnClickListener(click);
            btnGet.setOnClickListener(click);
            c.llFiles.addView(item);
            Ui.enterItem(item, fileIdx);
            fileIdx++;
        }
        // 文件逐条进场后，面板高度平滑撑到新内容高度（不瞬间跳变）
        refitPanel(c.panel, 200);
    }

    private void enterFolder(CloudFile dir) {
        if (activeDrive == null) return;
        dirStack.push(new String[]{activeDrive.childId(activeDirId, dir), dir.name});
        activeDirId = dirStack.peek()[0];
        updateCloudPath();
        loadFiles();
    }

    private void goUpDir() {
        if (activeDrive == null || dirStack.isEmpty()) return;
        dirStack.pop();
        activeDirId = dirStack.isEmpty() ? activeDrive.rootId() : dirStack.peek()[0];
        updateCloudPath();
        loadFiles();
    }

    /** 点网盘文件「下载」：先弹出下载设置弹窗（文件信息 + 线程数选项），确认后立即开始下载。 */
    private void confirmDownload(final CloudFile f) {
        final CloudDrive d = activeDrive;
        if (d == null) return;
        String info = "文件：" + (f.name == null || f.name.isEmpty() ? "未命名" : f.name)
                + "\n大小：" + (f.dir ? "文件夹" : Util.humanSize(f.size))
                + "\n来源：" + d.title()
                + "\n\n下载完成后自动保存到系统「下载」文件夹。";
        showDownloadDialog(info, d.id(), new OnConnChosen() {
            @Override
            public void onChosen(int conns) {
                startCloudDownload(d, f, conns);
            }
        });
    }

    private void startCloudDownload(final CloudDrive d, final CloudFile f, final int conns) {
        final String cookie = CloudAccounts.getCookie(this, d.id());
        setMsg("正在向 " + d.title() + " 获取「" + f.name + "」的下载直链…");
        requestNotifyPermissionIfNeeded();
        requestLegacyStorageIfNeeded();
        io.execute(() -> {
            try {
                final CloudDrive.CloudLink link = d.download(cookie, f);
                CloudAccounts.refreshCookie(MainActivity.this, d.id(), link.cookie);
                uiPost(() -> {
                    tm.add(link.url, conns, link.cookie, link.referer, link.userAgent, d.id(), f.name);
                    setMsg("已添加下载：" + f.name + "（" + conns + " 个连接）—— 去「下载」页看进度");
                });
            } catch (final Exception e) {
                final String msg = friendly(e);
                uiPost(() -> showTip(d.title() + " · 下载失败",
                        "「" + f.name + "」添加下载失败：\n" + msg + "\n\n" + hintFor(d)));
            }
        });
    }

    private static String hintFor(CloudDrive d) {
        if (d instanceof BaiduDrive) {
            return "百度网盘对网页端下载有额外的签名校验，App 不会破解它。如果这个文件在百度网盘官方 App 里能正常下载，建议改用官方 App 下载。";
        }
        if (d instanceof com.bxdownload.cloud.XunleiDrive) {
            return "迅雷网盘的网页登录令牌（access_token）有效期约 2 小时，过期后会提示“登录已过期”：点账号卡片上的「重新登录」在网页里重新登录一次即可。另外迅雷直链也可能提示需要会员或触发风控，App 不会破解这些限制。";
        }
        return "可以稍后在账号卡片上点「↻ 刷新」重试；如果提示登录失效，点「重新登录」更新账号后再试。";
    }
}