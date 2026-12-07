package com.amani.douyindl;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * 抖音无水印下载 —— 自有算法实现，零第三方库、零外部解析接口。
 *
 * 原理（全部在手机本地完成，只访问抖音自己的公开页面）：
 *  1. 从分享文案里提取链接（一次可提取多条，排队逐个处理）；
 *  2. 手动跟随跳转，从最终地址里解析出作品 ID（aweme_id）；
 *  3. 五条解析通道按顺序尝试：分享页直连 → iteminfo 接口 → 主站视频页直连
 *     → WebView 渲染分享页 → WebView 渲染主站页；
 *  4. 所有通道的结果都必须过「无水印校验门」：只收 play_addr 来源的地址，
 *     含 playwm / watermark 标记的一律拒绝；全过不了门就不下载；
 *  5. 保存走 MediaStore 进系统相册（视频在「Movies/视频下载」，
 *     图片在「Pictures/视频下载」），文件名用视频标题。
 *
 * 使用流程（v1.3 连续模式）：
 *  - 在抖音复制链接 → 切回本应用，剪贴板监听会自动填入并（开关打开时）自动开下；
 *  - 一个下完自动回到待命状态，不用点任何「再来一个」；
 *  - 每条任务都进下方的下载记录列表，点已完成的条目即可打开播放；
 *  - 结果卡和每条记录都有「海报」（保存封面图到相册）和「复制介绍」
 *    （复制完整文案到剪贴板）两个动作；也可设置下载视频时自动带海报。
 *
 * v1.4 新增：
 *  - 应用内播放器（PlayerActivity）：点记录里的「播放」按钮、缩略图或整行，
 *    直接在应用里全屏播放，不用跳去相册；播不了时自动改走系统播放器；
 *  - 视频缩略图上有 ▶ 角标，一眼能看出能播；
 *  - 启动时从相册「视频下载」文件夹把以前下过的视频读回下载记录，
 *    重启应用记录不丢。
 *
 * v2.0 新增：
 *  - 点「解析并保存」时先同步读一次最新剪贴板（前台 + 点击手势是所有
 *    安卓/厂商系统都放行读剪贴板的时刻，华为鸿蒙也不例外）：剪贴板里有
 *    新抖音链接就优先按剪贴板下载（多条批量排队），没有或只有已处理过的
 *    才按输入框内容走；读不到剪贴板就静默回落输入框，只记调试日志。
 *  - 剪贴板共三条读取路径并行：前台监听 + onResume 静默自动读（由「复制
 *    新链接后自动下载」开关控制）、「粘贴链接」点击读、「解析并保存」点击
 *    读；三路共用同一套去重标记（lastClipUrl + 在队集合），同一条链接
 *    绝不会被重复处理；「复制介绍」的自拷贝忽略窗口继续生效。
 *
 * v2.1 新增：
 *  - 海报上的 ▶ 说话算话：点结果卡封面或记录缩略图就播放——已保存的播本地
 *    文件，还没保存的（刚解析完）直接在线播那条过了校验门的无水印播放地址；
 *  - 结果卡和每条记录新增「播放地址」按钮：一键把无水印播放地址复制到
 *    剪贴板（带自拷贝忽略窗口，不会误触发剪贴板监听）；从相册恢复的旧
 *    记录没有解析数据，该按钮保持禁用；
 *  - 下载记录改为最新在上：新记录一律插到列表顶部，状态更新原地进行、
 *    不挪位置；启动恢复的旧记录按时间从新到旧接在下面，整体保持最新在上；
 *  - 界面不再是纯文字：每个动作都配了小图标（向量图，图标+文字并存）——
 *    粘贴=剪贴板、解析并保存=下载箭头、播放=三角、海报=图片、复制介绍=
 *    双页、播放地址=链接、分享=节点、设置=齿轮；大标题左边也加上了和
 *    启动图标同造型的标志；
 *  - 「下载视频时自动带海报」改为默认关：海报只在手点「海报」时才存，
 *    不再自动跟着视频一起下。
 *
 * v1.5 新增（基本配置）：
 *  - 自己的启动图标（深绿底 + 白色播放三角，自适应图标 + 各密度 PNG）；
 *  - 「设置」折叠区：保存位置（相册 / 下载文件夹）、文件名（标题 / 标题＋作者）、
 *    清空下载记录（只清列表不删文件）、关于说明；两个开关的选择都存
 *    SharedPreferences，重启不丢；下载记录为空时有一行友好的空状态提示。
 *
 * 界面只说人话：技术细节（链接、作品 ID、通道、原始地址）只写进
 * 底部的「调试详情」折叠日志，方便出问题时把原文发回来定位。
 */
public class MainActivity extends Activity {

    // 手机 Safari 的 UA：分享页对移动端 UA 返回带数据的版本
    private static final String MOBILE_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
                    + "AppleWebKit/605.1.15 (KHTML, like Gecko) "
                    + "Version/16.6 Mobile/15E148 Safari/604.1";

    private static final String ALBUM_DIR = "视频下载";

    // 按钮小图标的配色：主操作用深绿（与启动图标底色一致），次要操作用中性灰
    private static final int ICON_GREEN = 0xFF2E5E3A;
    private static final int ICON_GRAY = 0xFF666666;

    // 桌面 Chrome 的 UA：通道3 请求 www.douyin.com 视频页时用
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/126.0.0.0 Safari/537.36";

    private EditText inputBox;
    private TextView messageLabel;      // 白话提示
    private Switch autoClipSwitch;      // 复制新链接后自动下载
    private Switch autoPosterSwitch;    // 下载视频时自动带海报
    private Button primaryButton;       // 主按钮，文案随队列状态变化
    private ProgressBar progressBar;
    private LinearLayout resultCard;    // 最近解析结果卡：封面 + 标题 + 作者 + 播放/海报/分享/复制介绍/播放地址
    private ImageView coverView;
    private TextView cardBadge;         // 结果卡封面上的 ▶ 角标
    private TextView videoTitleView;
    private TextView authorView;
    private Button cardPlayBtn;
    private Button cardPosterBtn;
    private Button cardShareBtn;
    private Button cardCopyBtn;
    private Button cardPlayUrlBtn;
    private LinearLayout historyList;   // 下载记录列表
    private TextView historyEmptyView;  // 下载记录为空时的友好提示
    private RadioGroup saveLocGroup;    // 设置：保存位置
    private RadioGroup nameStyleGroup;  // 设置：文件名风格
    private ScrollView logScroll;
    private TextView logView;
    private WebView hiddenWebView;      // 备用通道用的离屏 WebView
    private final Handler ui = new Handler(Looper.getMainLooper());

    // ---------- 队列状态 ----------
    private final ArrayDeque<TaskItem> queue = new ArrayDeque<>();
    private final Set<String> activeUrls = new HashSet<>();  // 排队中+处理中，去重用
    private boolean processing = false;
    private TaskItem currentItem;
    private int totalEnqueued = 0;      // 本轮累计入队数（按钮进度文案用）
    private int finishedCount = 0;      // 本轮已完成数
    private ParseResult lastResult;     // 最近一次解析结果（结果卡动作用）
    private TaskItem lastResultItem;    // 产生最近一次解析结果的那条记录（结果卡「播放」/点封面用）
    private TaskItem lastCompletedItem; // 最近一条下载完成的记录

    // 已保存文件的去重键（MediaStore id / 文件名）：启动恢复与本轮下载合并时防重复
    private final Set<String> knownSavedKeys = new HashSet<>();
    private final Set<String> knownSavedNames = new HashSet<>();

    // 播放器在另一个 Activity 里出的错，先暂存，回到主界面时写进调试详情
    private static volatile String pendingPlayerError;

    static void notePlayerError(String s) {
        pendingPlayerError = s;
    }

    // ---------- 剪贴板 ----------
    private ClipboardManager clipboard;
    private ClipboardManager.OnPrimaryClipChangedListener clipListener;
    private String lastClipUrl;                    // 上次处理过的剪贴板链接，避免重复触发
    private volatile long ignoreClipUntil = 0;     // 本应用自己写剪贴板后的忽略窗口

    private SharedPreferences prefs;

    // 解析过程中的 Cookie（抖音分享页有时会下发 ttwid 等，直接回带即可）
    private final Map<String, String> cookies = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE);
        buildUi();

        // 剪贴板监听：应用在前台时，复制到新抖音链接就自动处理
        clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipListener = () -> handleClipboard("监听");
        if (clipboard != null) {
            clipboard.addPrimaryClipChangedListener(clipListener);
        }

        // 接收抖音等 App 的「分享到本应用」
        Intent intent = getIntent();
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.isEmpty()) {
                inputBox.setText(shared);
                showMessage("已收到分享内容，点下面的按钮就能保存到" + placeName() + "。");
                log("收到 ACTION_SEND 分享文案。");
            }
        }

        // 把以前下载到相册「视频下载」里的视频读回下载记录（重启不丢）
        restoreHistory();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 播放器那边留下的错误信息，回到主界面时补进调试详情
        String perr = pendingPlayerError;
        if (perr != null) {
            pendingPlayerError = null;
            log(perr);
        }
        // 回到前台时再查一次剪贴板（监听漏掉的这里补上，去重逻辑保证不会重复处理）
        handleClipboard("onResume");
    }

    @Override
    protected void onDestroy() {
        if (clipboard != null && clipListener != null) {
            clipboard.removePrimaryClipChangedListener(clipListener);
        }
        super.onDestroy();
    }

    // ---------- 界面（纯代码构建，不用布局文件） ----------

    private void buildUi() {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        int gap = (int) (10 * density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // 标题行：左边是 App 标志（和启动图标同一个造型），右边是大标题
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logoView = new ImageView(this);
        // 用启动图标的 PNG 位图（全套 mipmap 密度都有）：和桌面图标长得一模一样，
        // 且在模拟器兼容模式等环境里也能正常渲染（之前的矢量版在那种环境下是空白的）
        logoView.setImageResource(R.mipmap.ic_launcher);
        int logoSize = (int) (30 * density);
        titleRow.addView(logoView, new LinearLayout.LayoutParams(logoSize, logoSize));
        TextView title = new TextView(this);
        title.setText("抖音无水印");
        title.setTextSize(20);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = (int) (8 * density);
        titleRow.addView(title, titleLp);
        root.addView(titleRow);

        TextView subtitle = new TextView(this);
        subtitle.setText("粘贴抖音链接，视频、图集、海报无水印保存到相册");
        subtitle.setTextSize(13);
        subtitle.setTextColor(0xFF666666);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int) (4 * density);
        root.addView(subtitle, subLp);

        inputBox = new EditText(this);
        inputBox.setHint("把抖音的分享文案或链接粘贴到这里（可一次粘多条）");
        inputBox.setMinLines(3);
        inputBox.setMaxLines(6);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = gap;
        root.addView(inputBox, inputLp);

        // 操作行：「粘贴链接」和主按钮并排一行（权重 45 / 55）
        // 「粘贴链接」：亲手点击触发的剪贴板读取任何系统都不拦
        // （华为鸿蒙常拦后台/静默读取，这是给用户留的稳妥入口）
        LinearLayout buttonRow = new LinearLayout(this);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = gap;
        root.addView(buttonRow, rowLp);

        Button pasteButton = new Button(this);
        pasteButton.setText("粘贴链接");
        pasteButton.setTextSize(16);
        setBtnIcon(pasteButton, R.drawable.ic_paste, ICON_GRAY, 20);
        LinearLayout.LayoutParams pasteLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 45);
        pasteButton.setOnClickListener(v -> onPasteButton());
        buttonRow.addView(pasteButton, pasteLp);

        primaryButton = new Button(this);
        primaryButton.setText(primaryLabel());
        primaryButton.setTextSize(17);
        setBtnIcon(primaryButton, R.drawable.ic_download, ICON_GREEN, 20);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 55);
        btnLp.leftMargin = (int) (8 * density);
        primaryButton.setOnClickListener(v -> onParseButton());
        buttonRow.addView(primaryButton, btnLp);

        messageLabel = new TextView(this);
        messageLabel.setTextSize(14);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = gap;
        root.addView(messageLabel, msgLp);

        // 开关一：复制新链接后自动下载
        autoClipSwitch = new Switch(this);
        autoClipSwitch.setText("复制新链接后自动下载");
        autoClipSwitch.setTextSize(14);
        autoClipSwitch.setChecked(prefs.getBoolean("auto_clip", true));
        autoClipSwitch.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean("auto_clip", checked).apply();
            showMessage(checked ? "已打开：在抖音复制新链接，切回来就会自动下载。"
                    : "已关闭：复制后只帮你填好链接，点按钮才开始。");
        });
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = gap;
        root.addView(autoClipSwitch, swLp);

        // 开关二：下载视频时自动带海报
        autoPosterSwitch = new Switch(this);
        autoPosterSwitch.setText("下载视频时自动带海报");
        autoPosterSwitch.setTextSize(14);
        autoPosterSwitch.setChecked(prefs.getBoolean("auto_poster", false));
        autoPosterSwitch.setOnCheckedChangeListener((v, checked) ->
                prefs.edit().putBoolean("auto_poster", checked).apply());
        LinearLayout.LayoutParams sw2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(autoPosterSwitch, sw2Lp);

        // 设置：折叠区（保存位置 / 文件名 / 清空记录 / 关于），默认收起
        root.addView(buildSettingsPanel(density, gap));

        // （主按钮已并入输入框下方的操作行，见上方 buttonRow）

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = gap;
        root.addView(progressBar, pbLp);

        // 结果卡：最近一次解析的封面 + 标题 + 作者，下面带「海报」「复制介绍」
        resultCard = new LinearLayout(this);
        resultCard.setOrientation(LinearLayout.VERTICAL);
        resultCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = gap;
        LinearLayout cardTop = new LinearLayout(this);
        cardTop.setOrientation(LinearLayout.HORIZONTAL);
        int coverSize = (int) (72 * density);
        FrameLayout coverWrap = new FrameLayout(this);
        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverWrap.addView(coverView, new FrameLayout.LayoutParams(coverSize, coverSize));
        cardBadge = makePlayBadge((int) (26 * density));
        cardBadge.setVisibility(View.GONE);
        coverWrap.addView(cardBadge, new FrameLayout.LayoutParams(
                (int) (26 * density), (int) (26 * density), Gravity.CENTER));
        // 点封面（海报）就播放：上面的 ▶ 不是摆设——已保存的播本地文件，
        // 还没保存的直接在线播那条无水印播放地址
        coverView.setOnClickListener(v -> playFromCard());
        coverWrap.setOnClickListener(v -> playFromCard());
        cardTop.addView(coverWrap);
        LinearLayout cardText = new LinearLayout(this);
        cardText.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ctLp.leftMargin = gap;
        videoTitleView = new TextView(this);
        videoTitleView.setTextSize(15);
        cardText.addView(videoTitleView);
        authorView = new TextView(this);
        authorView.setTextSize(13);
        cardText.addView(authorView);
        cardTop.addView(cardText, ctLp);
        resultCard.addView(cardTop);
        // 按钮分两行（和下载记录的行保持一致）：第一行看/存/分享，第二行复制类；
        // 一行塞四个会把「复制介绍」「播放地址」挤成两行字
        LinearLayout cardBtnRow = new LinearLayout(this);
        cardBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        cardPlayBtn = new Button(this);
        cardPlayBtn.setText("播放");
        cardPlayBtn.setTextSize(13);
        cardPlayBtn.setSingleLine(true);
        cardPlayBtn.setEnabled(false);
        setBtnIcon(cardPlayBtn, R.drawable.ic_play, ICON_GREEN, 18);
        cardPlayBtn.setOnClickListener(v -> playFromCard());
        cardBtnRow.addView(cardPlayBtn, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cardPosterBtn = new Button(this);
        cardPosterBtn.setText("海报");
        cardPosterBtn.setTextSize(13);
        cardPosterBtn.setSingleLine(true);
        setBtnIcon(cardPosterBtn, R.drawable.ic_image, ICON_GRAY, 18);
        cardPosterBtn.setOnClickListener(v -> {
            if (lastResult != null) savePoster(lastResult, true);
        });
        cardBtnRow.addView(cardPosterBtn, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cardShareBtn = new Button(this);
        cardShareBtn.setText("分享");
        cardShareBtn.setTextSize(13);
        cardShareBtn.setSingleLine(true);
        cardShareBtn.setEnabled(false);
        setBtnIcon(cardShareBtn, R.drawable.ic_share, ICON_GRAY, 18);
        cardShareBtn.setOnClickListener(v -> {
            if (lastResultItem != null) shareItem(lastResultItem);
        });
        cardBtnRow.addView(cardShareBtn, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        resultCard.addView(cardBtnRow);
        LinearLayout cardBtnRow2 = new LinearLayout(this);
        cardBtnRow2.setOrientation(LinearLayout.HORIZONTAL);
        cardCopyBtn = new Button(this);
        cardCopyBtn.setText("复制介绍");
        cardCopyBtn.setTextSize(13);
        cardCopyBtn.setSingleLine(true);
        setBtnIcon(cardCopyBtn, R.drawable.ic_copy, ICON_GRAY, 18);
        cardCopyBtn.setOnClickListener(v -> {
            if (lastResult != null) copyDesc(lastResult.desc);
        });
        cardBtnRow2.addView(cardCopyBtn, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cardPlayUrlBtn = new Button(this);
        cardPlayUrlBtn.setText("播放地址");
        cardPlayUrlBtn.setTextSize(13);
        cardPlayUrlBtn.setSingleLine(true);
        cardPlayUrlBtn.setEnabled(false);
        setBtnIcon(cardPlayUrlBtn, R.drawable.ic_link, ICON_GRAY, 18);
        cardPlayUrlBtn.setOnClickListener(v -> {
            if (lastResult != null) copyPlayUrl(lastResult.videoUrl);
        });
        cardBtnRow2.addView(cardPlayUrlBtn, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        resultCard.addView(cardBtnRow2);
        root.addView(resultCard, cardLp);

        // 下载记录
        TextView historyTitle = new TextView(this);
        historyTitle.setText("下载记录");
        historyTitle.setTextSize(16);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        htLp.topMargin = (int) (16 * density);
        root.addView(historyTitle, htLp);
        historyList = new LinearLayout(this);
        historyList.setOrientation(LinearLayout.VERTICAL);
        root.addView(historyList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        // 空状态：一条记录都没有时给一句友好的提示
        historyEmptyView = new TextView(this);
        historyEmptyView.setText("还没有下载记录。去抖音复制一条链接，回来就自动开始。");
        historyEmptyView.setTextSize(13);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        emptyLp.topMargin = gap;
        root.addView(historyEmptyView, emptyLp);

        // 调试详情：默认折叠，点一下展开/收起
        final TextView debugToggle = new TextView(this);
        debugToggle.setText("调试详情 ▸");
        debugToggle.setTextSize(13);
        LinearLayout.LayoutParams dbgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        dbgLp.topMargin = (int) (18 * density);
        root.addView(debugToggle, dbgLp);
        logView = new TextView(this);
        logView.setTextSize(11);
        logScroll = new ScrollView(this);
        logScroll.addView(logView);
        logScroll.setVisibility(View.GONE);
        root.addView(logScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (260 * density)));
        debugToggle.setOnClickListener(v -> {
            boolean show = logScroll.getVisibility() != View.VISIBLE;
            logScroll.setVisibility(show ? View.VISIBLE : View.GONE);
            debugToggle.setText(show ? "调试详情 ▾" : "调试详情 ▸");
        });

        // 离屏 WebView：一像素大小、不可见，仅作备用解析通道
        hiddenWebView = new WebView(this);
        hiddenWebView.setVisibility(View.INVISIBLE);
        WebSettings ws = hiddenWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setUserAgentString(MOBILE_UA);
        root.addView(hiddenWebView, new LinearLayout.LayoutParams(1, 1));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    // ---------- 设置（基本配置，全部存 SharedPreferences，重启不丢） ----------

    /** 保存位置：true = 下载文件夹，false = 相册（视频下载，默认）。 */
    private boolean useDownloads() {
        return prefs != null && prefs.getInt("save_loc", 0) == 1;
    }

    /** 保存位置的白话名，提示文案里用。 */
    private String placeName() {
        return useDownloads() ? "下载文件夹" : "相册";
    }

    /** 文件名风格：0 = 用视频标题（默认），1 = 标题＋作者。 */
    private int nameStyle() {
        return prefs != null ? prefs.getInt("name_style", 0) : 0;
    }

    /** 主按钮文案：和「粘贴链接」并排一行、宽度有限，用短版；保存到哪儿由副标题和状态文案说明。 */
    private String primaryLabel() {
        return "解析并保存";
    }

    /** 下载记录为空时显示友好提示，有记录就藏起来。 */
    private void updateEmptyState() {
        ui.post(() -> {
            if (historyEmptyView != null && historyList != null) {
                historyEmptyView.setVisibility(
                        historyList.getChildCount() == 0 ? View.VISIBLE : View.GONE);
            }
        });
    }

    /** 「设置」折叠区：保存位置、文件名、清空下载记录、关于。默认收起，点标题展开。 */
    private View buildSettingsPanel(float density, int gap) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);

        final TextView toggle = new TextView(this);
        toggle.setText("设置 ▸");
        toggle.setTextSize(14);
        setTextIcon(toggle, R.drawable.ic_settings, ICON_GRAY, 18);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tgLp.topMargin = gap;
        wrap.addView(toggle, tgLp);
        toggle.setOnClickListener(v -> {
            boolean show = panel.getVisibility() != View.VISIBLE;
            panel.setVisibility(show ? View.VISIBLE : View.GONE);
            toggle.setText(show ? "设置 ▾" : "设置 ▸");
        });

        // —— 保存位置 ——
        TextView locTitle = new TextView(this);
        locTitle.setText("保存位置");
        locTitle.setTextSize(15);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        secLp.topMargin = gap;
        panel.addView(locTitle, secLp);

        saveLocGroup = new RadioGroup(this);
        saveLocGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton rbAlbum = new RadioButton(this);
        rbAlbum.setId(View.generateViewId());
        rbAlbum.setText("相册（视频下载）");
        rbAlbum.setTextSize(14);
        RadioButton rbDl = new RadioButton(this);
        rbDl.setId(View.generateViewId());
        rbDl.setText("下载文件夹");
        rbDl.setTextSize(14);
        saveLocGroup.addView(rbAlbum);
        saveLocGroup.addView(rbDl);
        if (useDownloads()) rbDl.setChecked(true); else rbAlbum.setChecked(true);
        final int albumId = rbAlbum.getId();
        saveLocGroup.setOnCheckedChangeListener((group, checkedId) -> {
            boolean dl = checkedId != albumId;
            prefs.edit().putInt("save_loc", dl ? 1 : 0).apply();
            log("设置：保存位置改为" + (dl ? "下载文件夹" : "相册（视频下载）") + "。");
            showMessage(dl ? "保存位置已改为「下载文件夹」，之后下载的会存到那里。"
                    : "保存位置已改为「相册（视频下载）」，之后下载的会存到那里。");
            refreshChrome();
        });
        panel.addView(saveLocGroup);

        TextView locHint = new TextView(this);
        locHint.setText("只影响之后新下载的文件，之前存好的不会搬家。");
        locHint.setTextSize(12);
        panel.addView(locHint);

        // —— 文件名 ——
        TextView nameTitle = new TextView(this);
        nameTitle.setText("文件名");
        nameTitle.setTextSize(15);
        LinearLayout.LayoutParams sec2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sec2Lp.topMargin = gap;
        panel.addView(nameTitle, sec2Lp);

        nameStyleGroup = new RadioGroup(this);
        nameStyleGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton rbTitle = new RadioButton(this);
        rbTitle.setId(View.generateViewId());
        rbTitle.setText("用视频标题");
        rbTitle.setTextSize(14);
        RadioButton rbTitleAuthor = new RadioButton(this);
        rbTitleAuthor.setId(View.generateViewId());
        rbTitleAuthor.setText("标题＋作者");
        rbTitleAuthor.setTextSize(14);
        nameStyleGroup.addView(rbTitle);
        nameStyleGroup.addView(rbTitleAuthor);
        if (nameStyle() == 1) rbTitleAuthor.setChecked(true); else rbTitle.setChecked(true);
        final int titleId = rbTitle.getId();
        nameStyleGroup.setOnCheckedChangeListener((group, checkedId) -> {
            int style = (checkedId == titleId) ? 0 : 1;
            prefs.edit().putInt("name_style", style).apply();
            log("设置：文件名改为" + (style == 1 ? "标题＋作者" : "用视频标题") + "。");
            showMessage(style == 1 ? "文件名已改为「标题＋作者」，之后下载的会带上作者名。"
                    : "文件名已改为「用视频标题」。");
        });
        panel.addView(nameStyleGroup);

        // —— 清空下载记录 ——
        Button clearBtn = new Button(this);
        clearBtn.setText("清空下载记录");
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clrLp.topMargin = gap;
        clearBtn.setOnClickListener(v -> confirmClearHistory());
        panel.addView(clearBtn, clrLp);

        // —— 关于 ——
        TextView aboutTitle = new TextView(this);
        aboutTitle.setText("关于");
        aboutTitle.setTextSize(15);
        LinearLayout.LayoutParams sec3Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sec3Lp.topMargin = gap;
        panel.addView(aboutTitle, sec3Lp);

        TextView about = new TextView(this);
        about.setTextSize(13);
        about.setText("抖音无水印 · 版本 2.2\n"
                + "粘贴抖音分享链接，在本机解析出无水印视频，保存到相册或下载文件夹。\n"
                + "解析全部在本机完成，只连接抖音官方页面；无账号、无广告、不上传任何数据。\n"
                + "内置 5 条解析通道，一条不通自动换下一条。");
        panel.addView(about);

        wrap.addView(panel);
        return wrap;
    }

    /** 清空下载记录前先确认：只清列表，不删已保存的视频。 */
    private void confirmClearHistory() {
        new AlertDialog.Builder(this)
                .setTitle("清空下载记录？")
                .setMessage("只清列表，不删已保存的视频。")
                .setPositiveButton("清空", (dialog, which) -> {
                    historyList.removeAllViews();
                    knownSavedKeys.clear();
                    knownSavedNames.clear();
                    updateEmptyState();
                    log("设置：已清空下载记录列表（文件都还在，没有删任何视频）。");
                    toast("下载记录已清空，视频都还在");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- UI 辅助（都切回主线程） ----------

    /** 给按钮配一个小图标（向量图，放在文字左边），图标和文字并存、不互相替代。 */
    private void setBtnIcon(Button b, int resId, int color, int sizeDp) {
        Drawable d = tintedIcon(resId, color, sizeDp);
        if (d == null) return;
        b.setCompoundDrawables(d, null, null, null);
        b.setCompoundDrawablePadding(
                (int) (4 * getResources().getDisplayMetrics().density));
    }

    /** 给文本视图（如「设置」入口）配一个小图标，放在文字左边。 */
    private void setTextIcon(TextView t, int resId, int color, int sizeDp) {
        Drawable d = tintedIcon(resId, color, sizeDp);
        if (d == null) return;
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(
                (int) (4 * getResources().getDisplayMetrics().density));
    }

    /** 取一个向量图标，着色并定好尺寸（复合 drawable 要先设 bounds 才画得出来）。 */
    private Drawable tintedIcon(int resId, int color, int sizeDp) {
        Drawable d = getDrawable(resId);
        if (d == null) return null;
        d = d.mutate();
        d.setTint(color);
        int s = (int) (sizeDp * getResources().getDisplayMetrics().density);
        d.setBounds(0, 0, s, s);
        return d;
    }

    /** 视频缩略图正中的 ▶ 角标（半透明黑圆底白字），一眼看出能播。 */
    private TextView makePlayBadge(int sizePx) {
        TextView badge = new TextView(this);
        badge.setText("▶");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(12);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xA6000000);
        badge.setBackground(bg);
        return badge;
    }

    private void showMessage(String s) {
        ui.post(() -> messageLabel.setText(s == null ? "" : s));
    }

    private void toast(String s) {
        ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    private void log(String s) {
        ui.post(() -> logView.append(s + "\n"));
    }

    /** 主按钮与进度条按队列状态刷新：忙碌时显示「正在处理第 X/Y 个…」。 */
    private void refreshChrome() {
        ui.post(() -> {
            if (processing || !queue.isEmpty()) {
                primaryButton.setText("正在处理第 " + (finishedCount + 1) + "/"
                        + totalEnqueued + " 个…");
                progressBar.setVisibility(View.VISIBLE);
            } else {
                primaryButton.setText(primaryLabel());
                progressBar.setVisibility(View.GONE);
            }
        });
    }

    private void setProgressIndeterminate() {
        ui.post(() -> {
            progressBar.setIndeterminate(true);
        });
    }

    private void setProgressPercent(int percent) {
        ui.post(() -> {
            progressBar.setIndeterminate(false);
            progressBar.setProgress(percent);
        });
    }

    // ---------- 剪贴板：发现新抖音链接就自动填入（开关开时自动开下） ----------

    private void handleClipboard(String from) {
        try {
            if (System.currentTimeMillis() < ignoreClipUntil) {
                // 刚才是本应用自己往剪贴板写了「介绍」，别把自己触发的事件当新任务
                log("忽略本应用自己写入的剪贴板变化（来源：" + from + "）。");
                return;
            }
            if (clipboard == null || !clipboard.hasPrimaryClip()) return;
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence t = clip.getItemAt(0).getText();
            if (t == null) return;
            String s = t.toString();
            if (!s.contains("douyin.com") && !s.contains("iesdouyin")) return;
            List<String> urls = extractAllUrls(s);
            if (urls.isEmpty()) return;
            String key = urls.get(0);
            if (key.equals(lastClipUrl)) return;   // 同一条链接不重复处理
            lastClipUrl = key;
            log("剪贴板发现新链接（来源：" + from + "）：" + key);
            ui.post(() -> {
                if (!s.equals(inputBox.getText().toString())) {
                    inputBox.setText(s);
                }
            });
            if (autoClipSwitch != null && autoClipSwitch.isChecked()) {
                int added = enqueueText(s, false);
                if (added > 0) {
                    showMessage("发现新链接，已自动开始下载，去下面的记录里看进度。");
                } else {
                    log("剪贴板链接已在队列中或已处理过，跳过。");
                }
            } else {
                showMessage("已填入剪贴板里的链接，点按钮开始下载。");
            }
        } catch (Exception e) {
            log("读剪贴板失败：" + e.getMessage());
        }
    }

    /**
     * 「粘贴链接」按钮：用户亲手点击触发的读取不被系统拦截（华为鸿蒙尤其如此）。
     * 有抖音链接就填入输入框；自动下载开关打开时立刻走和自动路径一样的入队流程；
     * 没有抖音链接就白话提示先去抖音复制。
     */
    private void onPasteButton() {
        try {
            CharSequence t = null;
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                ClipData clip = clipboard.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    t = clip.getItemAt(0).getText();
                }
            }
            String s = t == null ? "" : t.toString();
            boolean hasDouyin = s.contains("douyin.com") || s.contains("iesdouyin");
            if (!hasDouyin || extractAllUrls(s).isEmpty()) {
                showMessage("剪贴板里没有抖音链接，先去抖音复制一条");
                log("粘贴按钮：剪贴板里没有抖音链接。");
                return;
            }
            // 标记为已处理，免得剪贴板监听随后又把同一条当新链接再触发一次
            lastClipUrl = extractAllUrls(s).get(0);
            inputBox.setText(s);
            log("粘贴按钮：已填入剪贴板内容。");
            if (autoClipSwitch != null && autoClipSwitch.isChecked()) {
                int added = enqueueText(s, false);
                if (added > 0) {
                    showMessage("已粘贴，开始下载了，去下面的记录里看进度。");
                } else {
                    showMessage("这条链接已经在下载了，看下面记录的进度。");
                }
            } else {
                showMessage("已粘贴好链接，点下面的按钮开始下载。");
            }
        } catch (Exception e) {
            log("粘贴按钮读剪贴板失败：" + e.getMessage());
            showMessage("没读到剪贴板，先去抖音复制一条链接再点。");
        }
    }

    /**
     * 同步读一次剪贴板文本。读不到（系统限制时通常是静默返回空，不抛异常）
     * 或内容为空时返回 null，调用方按「没读到」处理，不打扰用户。
     */
    private String peekClipboardText() {
        try {
            if (clipboard == null || !clipboard.hasPrimaryClip()) return null;
            ClipData clip = clipboard.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence t = clip.getItemAt(0).getText();
            if (t == null) return null;
            String s = t.toString();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 主按钮「解析并保存」：点击这一下是应用在前台 + 用户亲手手势，
     * 是所有安卓/厂商系统都允许读剪贴板的时刻，所以先同步读最新剪贴板：
     *  - 剪贴板里有「新」抖音链接（不是上次处理过的那条，也不在排队/处理中）
     *    → 剪贴板优先：把剪贴板内容填进输入框并入队（多条就批量排队），
     *      盖过输入框里可能残留的旧内容；
     *  - 剪贴板里没有抖音链接、或只有已经处理过的那条 → 回落到输入框，
     *    和以前版本完全一致；
     *  - 剪贴板根本没读到（多半是被系统限制，静默返回空）→ 也按输入框处理，
     *    不弹任何吓人的错误，只在调试详情里记一笔。
     */
    private void onParseButton() {
        String clipText = peekClipboardText();
        if (clipText == null) {
            log("本次点击未读到剪贴板（可能被系统限制），已按输入框内容处理");
        } else if (clipText.contains("douyin.com") || clipText.contains("iesdouyin")) {
            List<String> clipUrls = extractAllUrls(clipText);
            if (!clipUrls.isEmpty()) {
                String key = clipUrls.get(0);
                boolean anyNotActive = false;
                for (String u : clipUrls) {
                    if (!activeUrls.contains(u)) {
                        anyNotActive = true;
                        break;
                    }
                }
                if (!key.equals(lastClipUrl) && anyNotActive) {
                    // 剪贴板优先：填入输入框并入队；enqueueText 会同步更新
                    // lastClipUrl，监听/onResume 不会对同一条二次触发
                    inputBox.setText(clipText);
                    log("点击解析：剪贴板里有新链接，按剪贴板处理：" + key);
                    int added = enqueueText(clipText, true);
                    if (added > 0) return;
                } else {
                    log("点击解析：剪贴板里没有新链接（已处理过或正在处理），按输入框内容处理");
                }
            } else {
                log("点击解析：剪贴板里没有抖音链接，按输入框内容处理");
            }
        } else {
            log("点击解析：剪贴板里没有抖音链接，按输入框内容处理");
        }
        int added = enqueueText(inputBox.getText().toString(), true);
        if (added == 0) {
            showMessage("没找到新的抖音链接，把分享文案完整粘贴进来试试。");
        }
    }

    // ---------- 队列：入队 → 逐个处理 → 完成自动接下一个 ----------

    /**
     * 把一段文案里的全部抖音链接入队（批量粘贴一次多条也支持）。
     * 与正在排队/处理中的链接自动去重。返回新入队条数。
     */
    private int enqueueText(String text, boolean fromButton) {
        if (text == null) return 0;
        List<String> urls = extractAllUrls(text);
        int added = 0;
        for (String u : urls) {
            if (activeUrls.contains(u)) continue;
            activeUrls.add(u);
            TaskItem item = new TaskItem(u);
            queue.add(item);
            totalEnqueued++;
            added++;
            addHistoryRow(item);
            log("入队：" + u);
        }
        if (added > 0) {
            // 共享去重标记：不管这批链接是从剪贴板、粘贴按钮还是输入框进来的，
            // 都把首条记为「最近处理过」，剪贴板监听/onResume 不会再把同一条重复触发
            if (!urls.isEmpty()) {
                lastClipUrl = urls.get(0);
            }
            if (fromButton) {
                showMessage("已加入 " + added + " 条，正在逐个下载，看下面记录的进度。");
            }
            refreshChrome();
            pumpQueue();
        }
        return added;
    }

    private void pumpQueue() {
        if (processing) return;
        final TaskItem item = queue.poll();
        if (item == null) {
            // 队列清空：本轮计数归零，界面自动回到待命状态，不用点任何按钮
            totalEnqueued = 0;
            finishedCount = 0;
            refreshChrome();
            return;
        }
        processing = true;
        currentItem = item;
        refreshChrome();
        setProgressIndeterminate();
        item.setStatus("解析中…");
        new Thread(() -> {
            try {
                doParse(item);
            } catch (Exception e) {
                log("出错：" + e);
                failTask(item, "解析时出了点问题");
            }
        }, "parse").start();
    }

    /** 当前任务收尾：更新计数、放行队列里的下一条。 */
    private void finishTask(TaskItem item) {
        activeUrls.remove(item.url);
        finishedCount++;
        processing = false;
        if (currentItem == item) currentItem = null;
        refreshChrome();
        pumpQueue();
    }

    private void failTask(TaskItem item, String plainReason) {
        log("任务失败：" + plainReason + "（" + item.url + "）");
        item.setStatus("没下成：" + plainReason);
        showMessage("有一条没下成：" + plainReason + "，其余的会继续。");
        finishTask(item);
    }

    // ---------- 下载记录列表行 ----------

    /** 新任务的行插到列表最上面（最新在上）；启动恢复的旧记录用 append 接到下面。 */
    private void addHistoryRow(final TaskItem item) {
        addHistoryRow(item, false);
    }

    private void addHistoryRow(final TaskItem item, final boolean append) {
        ui.post(() -> {
            float density = getResources().getDisplayMetrics().density;
            int gap = (int) (8 * density);
            int thumbSize = (int) (54 * density);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = gap;
            row.setPadding(0, gap, 0, gap);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            FrameLayout thumbWrap = new FrameLayout(this);
            item.thumbView = new ImageView(this);
            item.thumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbWrap.addView(item.thumbView,
                    new FrameLayout.LayoutParams(thumbSize, thumbSize));
            int badgeSize = (int) (24 * density);
            item.badgeView = makePlayBadge(badgeSize);
            item.badgeView.setVisibility(View.GONE);
            thumbWrap.addView(item.badgeView, new FrameLayout.LayoutParams(
                    badgeSize, badgeSize, Gravity.CENTER));
            // 点缩略图（海报）就播放，和封面上的 ▶ 角标一个意思
            item.thumbView.setOnClickListener(v -> openItem(item));
            thumbWrap.setOnClickListener(v -> openItem(item));
            top.addView(thumbWrap);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tLp.leftMargin = gap;
            item.titleView = new TextView(this);
            item.titleView.setTextSize(14);
            item.titleView.setText("抖音视频（解析中）");
            texts.addView(item.titleView);
            item.statusView = new TextView(this);
            item.statusView.setTextSize(12);
            item.statusView.setText("排队中…");
            texts.addView(item.statusView);
            top.addView(texts, tLp);
            row.addView(top);

            // 按钮分两行：第一行是看/存/分享，第二行是复制类，免得一行五个挤不下
            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            item.playBtn = new Button(this);
            item.playBtn.setText("播放");
            item.playBtn.setTextSize(13);
            item.playBtn.setSingleLine(true);
            item.playBtn.setEnabled(false);
            setBtnIcon(item.playBtn, R.drawable.ic_play, ICON_GREEN, 18);
            item.playBtn.setOnClickListener(v -> openItem(item));
            btnRow.addView(item.playBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            item.posterBtn = new Button(this);
            item.posterBtn.setText("海报");
            item.posterBtn.setTextSize(13);
            item.posterBtn.setSingleLine(true);
            item.posterBtn.setEnabled(false);
            setBtnIcon(item.posterBtn, R.drawable.ic_image, ICON_GRAY, 18);
            item.posterBtn.setOnClickListener(v -> {
                if (item.result != null) savePoster(item.result, true);
            });
            btnRow.addView(item.posterBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            item.shareBtn = new Button(this);
            item.shareBtn.setText("分享");
            item.shareBtn.setTextSize(13);
            item.shareBtn.setSingleLine(true);
            item.shareBtn.setEnabled(false);
            setBtnIcon(item.shareBtn, R.drawable.ic_share, ICON_GRAY, 18);
            item.shareBtn.setOnClickListener(v -> shareItem(item));
            btnRow.addView(item.shareBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(btnRow);

            LinearLayout btnRow2 = new LinearLayout(this);
            btnRow2.setOrientation(LinearLayout.HORIZONTAL);
            item.copyBtn = new Button(this);
            item.copyBtn.setText("复制介绍");
            item.copyBtn.setTextSize(13);
            item.copyBtn.setSingleLine(true);
            item.copyBtn.setEnabled(false);
            setBtnIcon(item.copyBtn, R.drawable.ic_copy, ICON_GRAY, 18);
            item.copyBtn.setOnClickListener(v -> copyDesc(item.result != null
                    ? item.result.desc : null));
            btnRow2.addView(item.copyBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            item.playUrlBtn = new Button(this);
            item.playUrlBtn.setText("播放地址");
            item.playUrlBtn.setTextSize(13);
            item.playUrlBtn.setSingleLine(true);
            item.playUrlBtn.setEnabled(false);
            setBtnIcon(item.playUrlBtn, R.drawable.ic_link, ICON_GRAY, 18);
            item.playUrlBtn.setOnClickListener(v -> copyPlayUrl(item.result != null
                    ? item.result.videoUrl : null));
            btnRow2.addView(item.playUrlBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(btnRow2);

            // 点整条记录：下好了就打开播放
            row.setOnClickListener(v -> openItem(item));
            item.row = row;
            if (append) {
                historyList.addView(row);
            } else {
                // 最新在上：新记录一律插到列表顶部，之后的状态更新只改这一行、不挪位
                historyList.addView(row, 0);
            }
            updateEmptyState();
        });
    }

    /**
     * 打开一条记录的播放：
     *  - 已保存的视频 → 应用内播放器播本地文件；
     *  - 还没保存好、但已解析出无水印播放地址 → 同一个播放器直接在线播这个
     *    地址（结果卡点封面、记录点缩略图走的都是这条路）；
     *  - 已保存的图文 → 交给系统查看器；
     *  - 什么都还没有 → 白话提示。
     */
    private void openItem(TaskItem item) {
        String t = (item.titleView != null) ? item.titleView.getText().toString() : "";
        if (item.savedUri != null && item.savedMime != null
                && item.savedMime.startsWith("video")) {
            openPlayer(item.savedUri.toString(), t);
            return;
        }
        if (item.result != null && item.result.videoUrl != null) {
            log("这条还没保存好，改用无水印播放地址在线播放：" + item.result.videoUrl);
            openPlayer(item.result.videoUrl, t);
            return;
        }
        if (item.savedUri == null) {
            toast("这条还没下载好。");
            return;
        }
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(item.savedUri,
                item.savedMime != null ? item.savedMime : "*/*");
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(view);
        } catch (Exception e) {
            log("打开失败：" + e.getMessage());
            toast("没有找到能打开它的应用，去相册里看吧。");
        }
    }

    /** 打开应用内播放器：本地文件的 content:// 地址和在线的 http(s) 地址都收。 */
    private void openPlayer(String uriStr, String title) {
        try {
            Intent player = new Intent(this, PlayerActivity.class);
            player.putExtra(PlayerActivity.EXTRA_URI, uriStr);
            player.putExtra(PlayerActivity.EXTRA_TITLE, title != null ? title : "");
            startActivity(player);
        } catch (Exception e) {
            log("打开应用内播放器失败：" + e.getMessage());
            toast("播放器没打开，去相册里看吧。");
        }
    }

    /** 结果卡的封面和「播放」按钮共用：播最近一次解析出的那条。 */
    private void playFromCard() {
        if (lastResultItem != null) {
            openItem(lastResultItem);
        } else if (lastResult != null && lastResult.videoUrl != null) {
            openPlayer(lastResult.videoUrl,
                    videoTitleView != null ? videoTitleView.getText().toString() : "");
        } else {
            toast("还没有可以播放的视频。");
        }
    }

    private void shareItem(TaskItem item) {
        if (item.savedUri == null) {
            toast("这条还没下载好，没法分享。");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(item.savedMime != null ? item.savedMime : "*/*");
        send.putExtra(Intent.EXTRA_STREAM, item.savedUri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, "分享"));
        } catch (Exception e) {
            log("分享失败：" + e.getMessage());
            toast("分享没打开，去相册里手动分享吧。");
        }
    }

    // ---------- 海报 / 复制介绍 / 播放地址 ----------

    /**
     * 保存封面海报到相册（Pictures/视频下载），文件名 <标题>-海报.jpg。
     * manual=true 时给明确反馈（点按钮触发）；自动带海报时不弹提示、只记日志。
     */
    private void savePoster(final ParseResult r, final boolean manual) {
        if (r == null || r.coverUrl == null || r.coverUrl.isEmpty()) {
            if (manual) toast("这个作品没有海报。");
            log("海报：没有可用的封面地址，跳过。");
            return;
        }
        final String name = makeBaseName(r) + "-海报.jpg";
        new Thread(() -> {
            try {
                Uri uri = saveMedia(r.coverUrl, name, "image/jpeg", false, null);
                log("海报已保存到相册：" + name + " → " + uri);
                if (manual) toast("海报已保存到" + placeName());
            } catch (Exception e) {
                log("海报保存失败：" + e.getMessage());
                if (manual) toast("海报没存上，去调试详情看原因。");
            }
        }, "poster").start();
    }

    /** 把完整介绍文案（原文，含话题标签）复制到剪贴板。 */
    private void copyDesc(String desc) {
        if (desc == null || desc.isEmpty()) {
            toast("这个作品没有介绍文字。");
            return;
        }
        try {
            // 先立忽略窗口：这次写入是本应用自己干的，剪贴板监听别误当成新链接
            ignoreClipUntil = System.currentTimeMillis() + 2500;
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("介绍", desc));
            }
            toast("介绍已复制，去粘贴就行");
            log("已复制介绍到剪贴板（已设置 2.5 秒自拷贝忽略窗口）。");
        } catch (Exception e) {
            log("复制介绍失败：" + e.getMessage());
            toast("复制没成功，再试一次。");
        }
    }

    /**
     * 把过了无水印校验门的播放地址复制到剪贴板——就是海报上那个 ▶
     * 点开后真正播放的地址，明明白白给出来。同「复制介绍」一样先立
     * 自拷贝忽略窗口，免得剪贴板监听把刚复制的地址误当成新任务。
     */
    private void copyPlayUrl(String playUrl) {
        if (playUrl == null || playUrl.isEmpty()) {
            toast("这条还没有播放地址。");
            return;
        }
        try {
            ignoreClipUntil = System.currentTimeMillis() + 2500;
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("播放地址", playUrl));
            }
            toast("播放地址已复制");
            log("已复制播放地址到剪贴板（已设置 2.5 秒自拷贝忽略窗口）：" + playUrl);
        } catch (Exception e) {
            log("复制播放地址失败：" + e.getMessage());
            toast("复制没成功，再试一次。");
        }
    }

    // ---------- 解析主流程（单条任务） ----------

    private void doParse(TaskItem item) throws Exception {
        cookies.clear();
        String url = item.url;
        log("链接：" + url);

        // 手动跟随跳转，解析作品 ID
        List<String> chain = new ArrayList<>();
        String finalUrl = followRedirects(url, chain);
        String awemeId = extractAwemeId(finalUrl);
        if (awemeId == null) {
            for (String u : chain) {
                awemeId = extractAwemeId(u);
                if (awemeId != null) break;
            }
        }
        if (awemeId == null) {
            log("跳转走完仍未找到作品 ID。最终地址：" + finalUrl);
            failTask(item, "链接打不开或已失效");
            return;
        }
        log("作品 ID：" + awemeId);
        item.awemeId = awemeId;

        String shareUrl = "https://www.iesdouyin.com/share/video/" + awemeId + "/";

        // 通道1：iesdouyin 分享页直连 → _ROUTER_DATA
        ParseResult result = null;
        try {
            String html = httpGet(shareUrl, shareUrl);
            result = extractFromHtml(html);
        } catch (Exception e) {
            log("通道1：请求失败：" + e.getMessage());
        }
        if (acceptResult(result, "通道1", item)) return;

        // 通道2：iteminfo 接口（抖音自家旧版分享后端，可能已下线，失败就跳过）
        ParseResult r2 = null;
        try {
            String apiUrl = "https://www.iesdouyin.com/web/api/v2/aweme/iteminfo/?item_ids="
                    + awemeId;
            String json = httpGet(apiUrl, shareUrl);
            r2 = parseItemInfo(json);
        } catch (Exception e) {
            log("通道2：请求失败：" + e.getMessage());
        }
        if (acceptResult(r2, "通道2", item)) return;

        // 通道3：www.douyin.com 视频页直连（桌面 UA）→ 内嵌数据 / play_addr 片段
        ParseResult r3 = null;
        try {
            String html = httpGetDesktop("https://www.douyin.com/video/" + awemeId);
            r3 = extractFromHtml(html);
            if (r3 == null || !r3.hasVideo()) {
                List<String> snippet = snippetPlayAddrUrls(html);
                if (snippet != null && !snippet.isEmpty()) {
                    if (r3 == null) r3 = new ParseResult();
                    if (!r3.hasVideo()) r3.videoUrls = snippet;
                }
            }
        } catch (Exception e) {
            log("通道3：请求失败：" + e.getMessage());
        }
        if (acceptResult(r3, "通道3", item)) return;

        // 通道4/5：WebView 渲染（异步，在主线程继续；任务仍算处理中）
        ui.post(() -> startWebViewChannel(4, item));
    }

    // ---------- HTTP 基础 ----------

    /** 手动跟随跳转（最多 10 跳），返回最终地址，chain 里记录每一跳。 */
    private String followRedirects(String start, List<String> chain) throws Exception {
        String current = start;
        for (int i = 0; i < 10; i++) {
            chain.add(current);
            HttpURLConnection conn = openConn(current, start);
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            collectCookies(conn);
            if (code >= 300 && code < 400) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) return current;
                current = new URL(new URL(current), loc).toString();
            } else {
                conn.disconnect();
                return current;
            }
        }
        return current;
    }

    /** 普通 GET，返回响应正文（自动处理 gzip）。 */
    private String httpGet(String url, String referer) throws Exception {
        HttpURLConnection conn = openConn(url, referer);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        collectCookies(conn);
        InputStream in = (code >= 200 && code < 400)
                ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) throw new Exception("HTTP " + code + " 无响应内容");
        if ("gzip".equalsIgnoreCase(conn.getContentEncoding())) {
            in = new GZIPInputStream(in);
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int n;
        while ((n = in.read(tmp)) > 0) buf.write(tmp, 0, n);
        in.close();
        conn.disconnect();
        return new String(buf.toByteArray(), "UTF-8");
    }

    /** 用桌面 UA 的 GET（通道3 请求 www.douyin.com 视频页用）。 */
    private String httpGetDesktop(String url) throws Exception {
        HttpURLConnection conn = openConnUa(url, "https://www.douyin.com/", DESKTOP_UA);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        collectCookies(conn);
        InputStream in = (code >= 200 && code < 400)
                ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) throw new Exception("HTTP " + code + " 无响应内容");
        if ("gzip".equalsIgnoreCase(conn.getContentEncoding())) {
            in = new GZIPInputStream(in);
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int n;
        while ((n = in.read(tmp)) > 0) buf.write(tmp, 0, n);
        in.close();
        conn.disconnect();
        return new String(buf.toByteArray(), "UTF-8");
    }

    private HttpURLConnection openConn(String url, String referer) throws Exception {
        return openConnUa(url, referer, MOBILE_UA);
    }

    private HttpURLConnection openConnUa(String url, String referer, String ua) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", ua);
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null) conn.setRequestProperty("Referer", referer);
        String cookieHeader = cookieHeader();
        if (!cookieHeader.isEmpty()) conn.setRequestProperty("Cookie", cookieHeader);
        return conn;
    }

    private void collectCookies(HttpURLConnection conn) {
        for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie")) {
                for (String v : e.getValue()) {
                    String pair = v.split(";", 2)[0];
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        cookies.put(pair.substring(0, eq).trim(),
                                pair.substring(eq + 1).trim());
                    }
                }
            }
        }
    }

    private String cookieHeader() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    // ---------- 提取工具 ----------

    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s，。；、）】」]+");

    /** 提取文案里的全部链接（按出现顺序去重）。 */
    private static List<String> extractAllUrls(String text) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (text == null) return new ArrayList<>(out);
        Matcher m = URL_PATTERN.matcher(text);
        while (m.find()) {
            String u = m.group();
            while (u.endsWith(".") || u.endsWith(")") || u.endsWith(",")) {
                u = u.substring(0, u.length() - 1);
            }
            if (!u.isEmpty()) out.add(u);
        }
        return new ArrayList<>(out);
    }

    private static String extractFirstUrl(String text) {
        List<String> all = extractAllUrls(text);
        return all.isEmpty() ? null : all.get(0);
    }

    private static String extractAwemeId(String s) {
        if (s == null) return null;
        String[] patterns = {
                "(?:video|note)/(\\d{10,})",   // /video/<id>、/note/<id>、/share/video/<id>
                "modal_id=(\\d{10,})",
                "aweme_id=(\\d{10,})",
        };
        for (String p : patterns) {
            Matcher m = Pattern.compile(p).matcher(s);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /**
     * 从分享页 HTML 里提取 window._ROUTER_DATA 的 JSON，
     * 用括号配平扫描截取（不用脆弱的正则），再递归找 play_addr / 图文图片，
     * 顺带取封面（优先原图 origin_cover）和作者昵称给结果卡与记录列表展示。
     */
    private ParseResult extractFromHtml(String html) {
        if (html == null) return null;
        int key = html.indexOf("_ROUTER_DATA");
        if (key < 0) {
            log("页面里没有 _ROUTER_DATA（可能被限流或页面结构已变）。");
            return null;
        }
        int start = html.indexOf('{', key);
        if (start < 0) return null;
        String jsonText = balancedJson(html, start);
        if (jsonText == null) return null;
        try {
            JSONObject root = new JSONObject(new JSONTokener(jsonText));
            ParseResult r = new ParseResult();
            List<String> play = findUrlList(root, "play_addr");
            if (play != null && !play.isEmpty()) r.videoUrls = play;
            // 硬规矩：绝不使用 download_addr —— 那是带水印的地址。
            // 页面里只有 download_addr 时，本通道按失败处理，换下一条通道。
            if (r.videoUrls == null && findUrlList(root, "download_addr") != null) {
                log("页面里只有 download_addr（带水印），按规则不采用。");
            }
            r.imageUrls = findImageUrls(root);
            r.desc = findFirstString(root, "desc");
            r.coverUrl = findCoverUrl(root);
            if (r.coverUrl == null && r.imageUrls != null && !r.imageUrls.isEmpty()) {
                r.coverUrl = r.imageUrls.get(0);   // 图文没有独立封面时用第一张图
            }
            r.authorName = findAuthorName(root);
            return r;
        } catch (Exception e) {
            log("解析页面数据失败：" + e.getMessage());
            return null;
        }
    }

    /** 从 from 处开始做括号配平（跳过字符串内部），返回完整的 JSON 对象文本。 */
    private static String balancedJson(String s, int from) {
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else if (c == '"') {
                inStr = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) return s.substring(from, i + 1);
            }
        }
        return null;
    }

    /** 递归查找第一个带指定键名、且内含 url_list 的对象，返回其 url_list。 */
    private List<String> findUrlList(Object node, String keyName) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has(keyName)) {
                Object target = obj.opt(keyName);
                if (target instanceof JSONObject) {
                    JSONArray arr = ((JSONObject) target).optJSONArray("url_list");
                    if (arr != null && arr.length() > 0) {
                        List<String> out = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            String u = arr.optString(i, "");
                            if (!u.isEmpty()) out.add(fixUrl(u));
                        }
                        if (!out.isEmpty()) return out;
                    }
                }
            }
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    List<String> r = findUrlList(obj.opt(names.optString(i)), keyName);
                    if (r != null) return r;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                List<String> r = findUrlList(arr.opt(i), keyName);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** 图文作品：找 image_post_info.images，优先取 display_image（无水印原图）。 */
    private List<String> findImageUrls(Object node) {
        JSONObject info = findObjectWithKey(node, "image_post_info");
        if (info == null) return null;
        Object post = info.opt("image_post_info");
        if (!(post instanceof JSONObject)) return null;
        JSONArray images = ((JSONObject) post).optJSONArray("images");
        if (images == null) return null;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < images.length(); i++) {
            JSONObject img = images.optJSONObject(i);
            if (img == null) continue;
            String picked = null;
            JSONObject display = img.optJSONObject("display_image");
            if (display != null) {
                JSONArray arr = display.optJSONArray("url_list");
                if (arr != null && arr.length() > 0) picked = arr.optString(0);
            }
            if (picked == null) {
                JSONArray arr = img.optJSONArray("url_list");
                if (arr != null && arr.length() > 0) picked = arr.optString(0);
            }
            if (picked != null && !picked.isEmpty()) out.add(fixUrl(picked));
        }
        return out.isEmpty() ? null : out;
    }

    /**
     * 封面海报：video 对象（持有 play_addr 的那个）里的封面，
     * 优先 origin_cover（原图，清晰度最高），其次 cover、dynamic_cover；
     * url_list 里取第一条（通常是最高清的那条）。
     */
    private String findCoverUrl(JSONObject root) {
        JSONObject videoObj = findObjectWithKey(root, "play_addr");
        if (videoObj == null) return null;
        for (String k : new String[]{"origin_cover", "cover", "dynamic_cover"}) {
            JSONObject c = videoObj.optJSONObject(k);
            if (c != null) {
                JSONArray arr = c.optJSONArray("url_list");
                if (arr != null && arr.length() > 0) {
                    String u = arr.optString(0, "");
                    if (!u.isEmpty()) return u;
                }
            }
        }
        return null;
    }

    /** 作者昵称：author 对象里的 nickname。 */
    private String findAuthorName(JSONObject root) {
        JSONObject holder = findObjectWithKey(root, "author");
        if (holder == null) return null;
        JSONObject author = holder.optJSONObject("author");
        if (author == null) return null;
        String n = author.optString("nickname", "");
        return n.isEmpty() ? null : n;
    }

    private JSONObject findObjectWithKey(Object node, String keyName) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has(keyName)) return obj;
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    JSONObject r = findObjectWithKey(obj.opt(names.optString(i)), keyName);
                    if (r != null) return r;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = findObjectWithKey(arr.opt(i), keyName);
                if (r != null) return r;
            }
        }
        return null;
    }

    private String findFirstString(Object node, String keyName) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            String v = obj.optString(keyName, "");
            if (!v.isEmpty()) return v;
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String r = findFirstString(obj.opt(names.optString(i)), keyName);
                    if (r != null) return r;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String r = findFirstString(arr.opt(i), keyName);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** playwm 是带水印的播放地址，换成 play 即无水印版。 */
    private static String fixUrl(String u) {
        if (u.contains("playwm")) u = u.replace("playwm", "play");
        return u;
    }

    // ---------- 无水印校验门（所有通道的结果都必须过这一关） ----------

    /**
     * 验收一条通道的结果：
     *  - 有视频候选时，必须过无水印校验门选出干净地址，否则整条通道判失败；
     *  - 只有图文时直接通过（图文取的是原图）；
     *  - 什么都没有（或只有 download_addr）判失败，换下一条通道。
     * 通过后把结果挂到任务上并进入保存流程，返回 true。
     */
    private boolean acceptResult(ParseResult r, String channel, TaskItem item) {
        if (r == null) {
            log(channel + "：无数据，通道失败。");
            return false;
        }
        if (r.videoUrls != null && !r.videoUrls.isEmpty()) {
            String clean = pickCleanVideoUrl(r.videoUrls, channel);
            if (clean == null) {
                log(channel + "：有 play_addr 候选但全部未通过无水印校验，通道失败。");
                return false;
            }
            r.videoUrl = clean;
            log(channel + "：解析成功，已通过无水印校验。");
            onParsed(item, r);
            return true;
        }
        if (r.hasImages()) {
            log(channel + "：图文作品，共 " + r.imageUrls.size() + " 张图，通道成功。");
            onParsed(item, r);
            return true;
        }
        log(channel + "：未找到 play_addr，通道失败。");
        return false;
    }

    /**
     * 无水印校验门：从 play_addr 候选里选出一条干净的、清晰度最高的地址。
     * 规则：含 playwm 的先做 playwm→play 替换再复检；替换后仍含 playwm、
     * 或含 watermark 标记的一律拒绝。全部被拒返回 null。
     */
    private String pickCleanVideoUrl(List<String> candidates, String channel) {
        String best = null;
        int bestScore = -1;
        for (String raw : candidates) {
            if (raw == null || raw.isEmpty()) continue;
            String u = raw;
            if (u.contains("playwm")) {
                u = u.replace("playwm", "play");
                log(channel + "：候选含 playwm，已替换为 play 后重新校验。");
            }
            String low = u.toLowerCase(Locale.US);
            if (low.contains("playwm")) {
                log(channel + "：拒绝候选（替换后仍含 playwm）：" + raw);
                continue;
            }
            if (low.contains("watermark")) {
                log(channel + "：拒绝候选（含 watermark 标记）：" + raw);
                continue;
            }
            int score = ratioScore(u);
            if (score > bestScore) {
                bestScore = score;
                best = u;
            }
        }
        if (best != null) {
            log(channel + "：无水印校验通过，选用清晰度分数 " + bestScore + " 的地址：" + best);
        }
        return best;
    }

    /** 从地址里估算清晰度分数（ratio=720p 之类），选候选时比大小用。 */
    private int ratioScore(String u) {
        Matcher m = Pattern.compile("ratio=(\\d+)").matcher(u);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        if (u.contains("1080")) return 1080;
        if (u.contains("720")) return 720;
        if (u.contains("540")) return 540;
        if (u.contains("360")) return 360;
        return 0;
    }

    /** 通道5 兜底：video 元素地址必须是干净的官方 play 地址才收。 */
    private boolean isCleanPlaySrc(String u) {
        if (u == null || u.isEmpty()) return false;
        String low = u.toLowerCase(Locale.US);
        if (low.contains("playwm") || low.contains("watermark")) return false;
        return low.contains("/aweme/v1/play")
                || (low.contains("/play/") && low.contains("video_id="));
    }

    // ---------- 通道2：iteminfo 接口解析 ----------

    private ParseResult parseItemInfo(String jsonText) {
        if (jsonText == null || jsonText.isEmpty()) {
            log("通道2：接口返回为空。");
            return null;
        }
        try {
            JSONObject root = new JSONObject(new JSONTokener(jsonText));
            JSONArray list = root.optJSONArray("item_list");
            if (list == null || list.length() == 0) {
                log("通道2：item_list 为空（接口可能已下线或被限制）。");
                return null;
            }
            JSONObject item = list.optJSONObject(0);
            if (item == null) return null;
            ParseResult r = new ParseResult();
            String desc = item.optString("desc", "");
            r.desc = desc.isEmpty() ? null : desc;
            JSONObject video = item.optJSONObject("video");
            if (video != null) {
                JSONObject pa = video.optJSONObject("play_addr");
                if (pa != null) {
                    JSONArray arr = pa.optJSONArray("url_list");
                    if (arr != null && arr.length() > 0) {
                        List<String> out = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            String u = arr.optString(i, "");
                            if (!u.isEmpty()) out.add(u);
                        }
                        if (!out.isEmpty()) r.videoUrls = out;
                    }
                }
                // 封面同样优先 origin_cover 原图
                for (String k : new String[]{"origin_cover", "cover"}) {
                    if (r.coverUrl != null) break;
                    JSONObject cover = video.optJSONObject(k);
                    if (cover != null) {
                        JSONArray arr = cover.optJSONArray("url_list");
                        if (arr != null && arr.length() > 0) r.coverUrl = arr.optString(0);
                    }
                }
            }
            JSONObject author = item.optJSONObject("author");
            if (author != null) {
                String n = author.optString("nickname", "");
                r.authorName = n.isEmpty() ? null : n;
            }
            JSONArray images = item.optJSONArray("images");
            if (images != null && images.length() > 0) {
                List<String> out = new ArrayList<>();
                for (int i = 0; i < images.length(); i++) {
                    JSONObject img = images.optJSONObject(i);
                    if (img == null) continue;
                    JSONArray arr = img.optJSONArray("url_list");
                    if (arr != null && arr.length() > 0) {
                        String u = arr.optString(0, "");
                        if (!u.isEmpty()) out.add(u);
                    }
                }
                if (!out.isEmpty()) r.imageUrls = out;
            }
            if (r.coverUrl == null && r.imageUrls != null && !r.imageUrls.isEmpty()) {
                r.coverUrl = r.imageUrls.get(0);
            }
            return r;
        } catch (Exception e) {
            log("通道2：解析接口数据失败：" + e.getMessage());
            return null;
        }
    }

    // ---------- 通道3 辅助：从页面原文里抠 play_addr 的 url_list 片段 ----------

    private List<String> snippetPlayAddrUrls(String html) {
        if (html == null) return null;
        int idx = html.indexOf("play_addr");
        if (idx < 0) return null;
        int ul = html.indexOf("url_list", idx);
        if (ul < 0) return null;
        int start = html.indexOf('[', ul);
        if (start < 0) return null;
        String arrText = balancedArray(html, start);
        if (arrText == null) return null;
        try {
            JSONArray arr = new JSONArray(new JSONTokener(arrText));
            List<String> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                String u = arr.optString(i, "");
                if (!u.isEmpty()) out.add(u);
            }
            if (!out.isEmpty()) {
                log("通道3：从页面片段里抠到 " + out.size() + " 条 play_addr 候选。");
                return out;
            }
        } catch (Exception e) {
            log("片段解析失败：" + e.getMessage());
        }
        return null;
    }

    /** 括号配平扫描（方括号版，跳过字符串内部）。 */
    private static String balancedArray(String s, int from) {
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else if (c == '"') {
                inStr = true;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) return s.substring(from, i + 1);
            }
        }
        return null;
    }

    // ---------- 通道4/5：WebView 渲染 ----------

    private int webViewStage = 0;
    private boolean webViewDone = false;
    private TaskItem webViewItem;

    private void startWebViewChannel(final int stage, final TaskItem item) {
        webViewStage = stage;
        webViewItem = item;
        webViewDone = false;
        String url = (stage == 4)
                ? "https://www.iesdouyin.com/share/video/" + item.awemeId + "/"
                : "https://www.douyin.com/video/" + item.awemeId;
        log("通道" + stage + "：WebView 加载 " + url);
        hiddenWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                // 只允许 http(s)，拦住跳去抖音 App 的自定义协议
                return u == null || !u.startsWith("http");
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                if (webViewDone || webViewStage != stage) return;
                webViewDone = true;
                // 页面加载完再等 2 秒，让内嵌数据有机会渲染进 DOM
                ui.postDelayed(() -> extractFromWebView(stage), 2000);
            }
        });
        hiddenWebView.loadUrl(url);
        // 20 秒超时保护
        ui.postDelayed(() -> {
            if (!webViewDone && webViewStage == stage) {
                webViewDone = true;
                log("通道" + stage + "：WebView 超时。");
                webViewChannelFailed(stage);
            }
        }, 20000);
    }

    private void extractFromWebView(final int stage) {
        hiddenWebView.evaluateJavascript(
                "(function(){return document.documentElement.outerHTML})()",
                value -> {
                    String html = null;
                    try {
                        Object v = new JSONTokener(value).nextValue();
                        if (v instanceof String) html = (String) v;
                    } catch (Exception ignored) {
                    }
                    if (html != null) {
                        ParseResult r = extractFromHtml(html);
                        if (r == null || !r.hasVideo()) {
                            List<String> snippet = snippetPlayAddrUrls(html);
                            if (snippet != null && !snippet.isEmpty()) {
                                if (r == null) r = new ParseResult();
                                if (!r.hasVideo()) r.videoUrls = snippet;
                            }
                        }
                        if (acceptResult(r, "通道" + stage, webViewItem)) return;
                    } else {
                        log("通道" + stage + "：没取到页面内容。");
                    }
                    if (stage == 4) {
                        startWebViewChannel(5, webViewItem);
                    } else {
                        tryVideoElementSrc();
                    }
                });
    }

    /** 通道5 兜底：读页面里 video 元素的真实地址，过不了无水印门就判失败。 */
    private void tryVideoElementSrc() {
        log("通道5：尝试读取页面 video 元素地址…");
        hiddenWebView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');"
                        + "return v?(v.currentSrc||v.src||''):''})()",
                value -> {
                    String src = null;
                    try {
                        Object v = new JSONTokener(value).nextValue();
                        if (v instanceof String) src = (String) v;
                    } catch (Exception ignored) {
                    }
                    if (src != null && !src.isEmpty() && isCleanPlaySrc(src)) {
                        List<String> one = new ArrayList<>();
                        one.add(src);
                        ParseResult r = new ParseResult();
                        r.videoUrls = one;
                        if (acceptResult(r, "通道5", webViewItem)) return;
                    } else {
                        log("通道5：video 元素地址为空或未通过无水印门（主站播放器常给带水印流）："
                                + src);
                    }
                    allChannelsFailed();
                });
    }

    private void webViewChannelFailed(int stage) {
        if (stage == 4) {
            startWebViewChannel(5, webViewItem);
        } else {
            allChannelsFailed();
        }
    }

    private void allChannelsFailed() {
        log("全部 5 条通道均失败（无数据或未通过无水印校验），已停止，未下载任何文件。");
        failTask(webViewItem, "没能拿到无水印的版本");
    }

    // ---------- 保存到相册 ----------

    private void onParsed(final TaskItem item, final ParseResult r) {
        item.result = r;
        lastResult = r;
        lastResultItem = item;
        ui.post(() -> {
            if (item.posterBtn != null) item.posterBtn.setEnabled(r.coverUrl != null);
            if (item.copyBtn != null) {
                item.copyBtn.setEnabled(r.desc != null && !r.desc.isEmpty());
            }
            if (item.playUrlBtn != null) item.playUrlBtn.setEnabled(r.videoUrl != null);
            // 解析一成功就能播（在线播无水印地址），不用等保存完
            if (item.playBtn != null && r.videoUrl != null) item.playBtn.setEnabled(true);
            if (cardPlayUrlBtn != null) cardPlayUrlBtn.setEnabled(r.videoUrl != null);
            if (cardPlayBtn != null && r.videoUrl != null) cardPlayBtn.setEnabled(true);
        });
        new Thread(() -> {
            try {
                saveFlow(item, r);
            } catch (Exception e) {
                log("保存出错：" + e);
                failTask(item, "保存时出了点问题");
            }
        }, "save").start();
    }

    private void saveFlow(TaskItem item, ParseResult r) throws Exception {
        // 先加载封面图：结果卡和记录条目都展示出来，让用户先看到拿到的是什么
        Bitmap cover = (r.coverUrl != null) ? fetchBitmap(r.coverUrl) : null;
        final Bitmap coverFinal = cover;
        ui.post(() -> {
            videoTitleView.setText(
                    r.desc != null && !r.desc.isEmpty() ? r.desc : "（无标题）");
            authorView.setText(r.authorName != null ? "作者：" + r.authorName : "");
            coverView.setImageBitmap(coverFinal);
            cardBadge.setVisibility(r.hasVideo() ? View.VISIBLE : View.GONE);
            resultCard.setVisibility(View.VISIBLE);
            if (item.thumbView != null && coverFinal != null) {
                item.thumbView.setImageBitmap(coverFinal);
            }
            if (item.titleView != null) {
                item.titleView.setText(
                        r.desc != null && !r.desc.isEmpty() ? r.desc : "（无标题）");
            }
        });

        item.lastPercent = -1;
        String base = makeBaseName(r);
        if (r.hasVideo() && r.videoUrl != null) {
            String name = base + ".mp4";
            log("开始保存视频：" + name + "，地址：" + r.videoUrl);
            item.setStatus("保存中 0%");
            Uri uri = saveMedia(r.videoUrl, name, "video/mp4", true,
                    (done, total) -> reportItemProgress(item, done, total, 0, 1));
            item.savedUri = uri;
            item.savedMime = "video/*";
            item.savedName = name;
            item.savedKey = mediaKeyOf(uri);
            if (item.savedKey != null) knownSavedKeys.add(item.savedKey);
            knownSavedNames.add(name);
            lastCompletedItem = item;
            log("视频已保存到相册：" + name + " → " + uri);

            // 自动带海报：开关打开且有封面时，把海报也存进相册
            boolean posterOk = false;
            if (autoPosterSwitch != null && autoPosterSwitch.isChecked()
                    && r.coverUrl != null && !r.coverUrl.isEmpty()) {
                try {
                    String posterName = base + "-海报.jpg";
                    Uri pUri = saveMedia(r.coverUrl, posterName, "image/jpeg", false, null);
                    posterOk = true;
                    log("自动带海报已保存：" + posterName + " → " + pUri);
                } catch (Exception e) {
                    log("自动带海报失败（不影响视频）：" + e.getMessage());
                }
            }
            item.setStatus(posterOk ? "✓ 已保存到" + placeName() + "（视频+海报已保存）"
                    : "✓ 已保存到" + placeName());
            ui.post(() -> {
                if (item.shareBtn != null) item.shareBtn.setEnabled(true);
                if (item.playBtn != null) item.playBtn.setEnabled(true);
                if (item.badgeView != null) item.badgeView.setVisibility(View.VISIBLE);
                if (cardPlayBtn != null) cardPlayBtn.setEnabled(true);
                if (cardShareBtn != null) cardShareBtn.setEnabled(true);
            });
            showMessage("已保存到" + placeName() + "：" + name);
        } else if (r.hasImages()) {
            int n = r.imageUrls.size();
            item.setStatus("保存中 0%");
            Uri first = null;
            for (int i = 0; i < n; i++) {
                String name = base + "_" + (i + 1) + ".jpg";
                final int idx = i;
                Uri uri = saveMedia(r.imageUrls.get(i), name, "image/jpeg", false,
                        (done, total) -> reportItemProgress(item, done, total, idx, n));
                if (first == null) first = uri;
                log("图片已保存到相册：" + name + " → " + uri);
            }
            item.savedUri = first;
            item.savedMime = "image/*";
            item.savedName = base + "_1.jpg";
            item.savedKey = mediaKeyOf(first);
            if (item.savedKey != null) knownSavedKeys.add(item.savedKey);
            item.setStatus("✓ 已保存到" + placeName() + "（共 " + n + " 张）");
            ui.post(() -> {
                if (item.shareBtn != null) item.shareBtn.setEnabled(true);
                if (cardShareBtn != null) cardShareBtn.setEnabled(true);
                // 图文没有「播放」，把播放按钮藏掉，角标也不显示
                if (item.playBtn != null) item.playBtn.setVisibility(View.GONE);
            });
            showMessage("图文已保存到" + placeName() + "，共 " + n + " 张。");
        }
        finishTask(item);
    }

    private interface ProgressCb {
        void onProgress(long done, long total);
    }

    /** 保存进度同时写进记录条目的状态和顶部进度条。 */
    private void reportItemProgress(TaskItem item, long done, long total,
                                    int index, int count) {
        if (total <= 0) {
            item.setStatus("保存中…");
            setProgressIndeterminate();
            return;
        }
        int percent = (int) (((index + (double) done / total) / count) * 100);
        if (percent != item.lastPercent) {
            item.lastPercent = percent;
            item.setStatus("保存中 " + percent + "%");
            setProgressPercent(percent);
        }
    }

    private Bitmap fetchBitmap(String url) {
        try {
            HttpURLConnection conn = openConn(url, "https://www.iesdouyin.com/");
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            Bitmap bmp = BitmapFactory.decodeStream(in);
            in.close();
            conn.disconnect();
            return bmp;
        } catch (Exception e) {
            log("封面图加载失败：" + e.getMessage());
            return null;
        }
    }

    /** 下载一个媒体文件并存入相册，返回它的 content Uri。带真实进度回调。 */
    private Uri saveMedia(String url, String fileName, String mime, boolean isVideo,
                          ProgressCb cb) throws Exception {
        HttpURLConnection conn = openConn(url, "https://www.iesdouyin.com/");
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("下载请求返回 HTTP " + code);
        }
        long total = conn.getContentLength();
        InputStream in = conn.getInputStream();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return saveViaMediaStore(in, fileName, mime, isVideo, total, cb);
            }
            return saveViaFile(in, fileName, mime, isVideo, total, cb);
        } finally {
            in.close();
            conn.disconnect();
        }
    }

    /** Android 10+：MediaStore 写入，先 IS_PENDING 占位，写完再发布。 */
    private Uri saveViaMediaStore(InputStream in, String fileName, String mime,
                                  boolean isVideo, long total, ProgressCb cb)
            throws Exception {
        ContentResolver resolver = getContentResolver();
        Uri collection = isVideo
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        // 保存位置设置：相册 → Movies/Pictures；下载文件夹 → Download（都放在「视频下载」子目录里）
        String parent = useDownloads()
                ? Environment.DIRECTORY_DOWNLOADS
                : (isVideo ? Environment.DIRECTORY_MOVIES
                        : Environment.DIRECTORY_PICTURES);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, parent + "/" + ALBUM_DIR);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri item = resolver.insert(collection, cv);
        if (item == null) throw new Exception("MediaStore 建档失败");
        try {
            OutputStream out = resolver.openOutputStream(item);
            if (out == null) throw new Exception("MediaStore 打不开输出流");
            try {
                copyStream(in, out, total, cb);
            } finally {
                out.close();
            }
        } catch (Exception e) {
            resolver.delete(item, null, null);
            throw e;
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(item, done, null, null);
        return item;
    }

    /** Android 8–9：写公共 Movies/Pictures 目录，再让媒体扫描器登记进相册。 */
    private Uri saveViaFile(InputStream in, String fileName, String mime,
                            boolean isVideo, long total, ProgressCb cb) throws Exception {
        File baseDir = Environment.getExternalStoragePublicDirectory(
                useDownloads() ? Environment.DIRECTORY_DOWNLOADS
                        : (isVideo ? Environment.DIRECTORY_MOVIES
                                : Environment.DIRECTORY_PICTURES));
        File dir = new File(baseDir, ALBUM_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("建不了相册目录：" + dir.getAbsolutePath());
        }
        String stem = fileName;
        String ext = "";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            stem = fileName.substring(0, dot);
            ext = fileName.substring(dot);
        }
        File f = new File(dir, fileName);
        int i = 1;
        while (f.exists()) {
            f = new File(dir, stem + " (" + i + ")" + ext);
            i++;
        }
        FileOutputStream out = new FileOutputStream(f);
        try {
            copyStream(in, out, total, cb);
        } finally {
            out.close();
        }
        // 让相册立刻能看到，并拿回 content Uri 供打开/分享
        final Uri[] scanned = new Uri[1];
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()},
                new String[]{mime},
                (path, uri) -> {
                    scanned[0] = uri;
                    latch.countDown();
                });
        try {
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        if (scanned[0] != null) return scanned[0];
        log("媒体扫描未及时返回 Uri，打开/分享可能受限，但文件已存好：" + f.getAbsolutePath());
        return Uri.fromFile(f);
    }

    private void copyStream(InputStream in, OutputStream out, long total, ProgressCb cb)
            throws Exception {
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            done += n;
            if (cb != null) cb.onProgress(done, total);
        }
        out.flush();
    }

    // ---------- 启动恢复：把相册里以前下过的视频读回下载记录 ----------

    /** 从 content Uri 里取 MediaStore id 作为去重键；取不到就退回用最后一段路径。 */
    private static String mediaKeyOf(Uri uri) {
        if (uri == null) return null;
        try {
            long id = ContentUris.parseId(uri);
            if (id > 0) return "id:" + id;
        } catch (Exception ignored) {
        }
        String seg = uri.getLastPathSegment();
        return seg != null ? "seg:" + seg : null;
    }

    private void restoreHistory() {
        new Thread(() -> {
            List<RestoredItem> found;
            try {
                found = querySavedVideos();
            } catch (Exception e) {
                log("恢复下载记录失败（不影响新下载）：" + e.getMessage());
                return;
            }
            if (found.isEmpty()) {
                log("启动恢复：相册「视频下载」里暂时没有以前的视频。");
                return;
            }
            log("启动恢复：从相册读回 " + found.size() + " 个以前下载的视频。");
            for (RestoredItem ri : found) {
                addRestoredRow(ri);
            }
        }, "restore").start();
    }

    /**
     * 查相册「Movies/视频下载」里的全部视频（按时间从新到旧，最多 100 个），
     * 连缩略图一起取回来。API 29+ 按 RELATIVE_PATH 查；26–28 按文件路径查。
     */
    private List<RestoredItem> querySavedVideos() {
        List<RestoredItem> out = new ArrayList<>();
        ContentResolver resolver = getContentResolver();
        boolean modern = Build.VERSION.SDK_INT >= 29;
        Uri collection = modern
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
        };
        // 按当前「保存位置」设置查对应的目录：相册查 Movies，下载文件夹查 Download
        String parentDir = useDownloads()
                ? Environment.DIRECTORY_DOWNLOADS : Environment.DIRECTORY_MOVIES;
        String selection;
        String[] args;
        if (modern) {
            selection = MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?";
            args = new String[]{parentDir + "/" + ALBUM_DIR + "%"};
        } else {
            String dir = Environment.getExternalStoragePublicDirectory(parentDir)
                    .getAbsolutePath() + "/" + ALBUM_DIR + "/";
            selection = MediaStore.Video.Media.DATA + " LIKE ?";
            args = new String[]{dir + "%"};
        }
        Cursor c = null;
        try {
            c = resolver.query(collection, proj, selection, args,
                    MediaStore.Video.Media.DATE_ADDED + " DESC");
            if (c == null) return out;
            int idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
            int nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
            while (c.moveToNext() && out.size() < 100) {
                long id = c.getLong(idCol);
                String name = c.getString(nameCol);
                if (name == null || !name.toLowerCase(Locale.US).endsWith(".mp4")) continue;
                Uri uri = ContentUris.withAppendedId(collection, id);
                Bitmap thumb = null;
                try {
                    if (modern) {
                        thumb = resolver.loadThumbnail(uri, new Size(192, 192), null);
                    } else {
                        thumb = MediaStore.Video.Thumbnails.getThumbnail(
                                resolver, id,
                                MediaStore.Video.Thumbnails.MINI_KIND, null);
                    }
                } catch (Exception e) {
                    log("恢复记录：取缩略图失败（不影响播放）：" + name);
                }
                RestoredItem ri = new RestoredItem();
                ri.uri = uri;
                ri.displayName = name;
                ri.key = "id:" + id;
                ri.thumb = thumb;
                out.add(ri);
            }
        } catch (SecurityException e) {
            // API 26–28 没拿到读相册权限时走到这里：跳过恢复，不影响新下载
            log("恢复记录：没有读取相册的权限，跳过（新下载不受影响）。");
            return new ArrayList<>();
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    /** 把一条恢复出来的旧视频挂进下载记录列表（与本轮新下载按 id / 文件名去重）。 */
    private void addRestoredRow(final RestoredItem ri) {
        final TaskItem item = new TaskItem("");
        item.savedUri = ri.uri;
        item.savedMime = "video/*";
        item.savedKey = ri.key;
        item.savedName = ri.displayName;
        // 旧记录按查询顺序（从新到旧）接到列表下面，会话里的新记录永远在它们上面
        addHistoryRow(item, true);
        // addHistoryRow 的建行代码先入队，这段定制紧随其后执行
        ui.post(() -> {
            if ((ri.key != null && knownSavedKeys.contains(ri.key))
                    || knownSavedNames.contains(ri.displayName)) {
                // 本轮已经下过同一个视频，列表里已有新的一行，这条旧的就不重复显示
                if (item.row != null) historyList.removeView((View) item.row);
                updateEmptyState();
                return;
            }
            if (ri.key != null) knownSavedKeys.add(ri.key);
            knownSavedNames.add(ri.displayName);
            String title = ri.displayName;
            if (title.toLowerCase(Locale.US).endsWith(".mp4")) {
                title = title.substring(0, title.length() - 4);
            }
            if (item.titleView != null) item.titleView.setText(title);
            item.setStatus("✓ 已保存到" + placeName());
            if (item.thumbView != null && ri.thumb != null) {
                item.thumbView.setImageBitmap(ri.thumb);
            }
            if (item.badgeView != null) item.badgeView.setVisibility(View.VISIBLE);
            if (item.playBtn != null) item.playBtn.setEnabled(true);
            if (item.shareBtn != null) item.shareBtn.setEnabled(true);
            // 旧记录没有解析数据，海报/复制介绍/播放地址保持禁用（点了也没数据可用）
        });
    }

    /** 启动恢复时从相册查到的一条旧视频。 */
    private static class RestoredItem {
        Uri uri;
        String displayName;
        String key;
        Bitmap thumb;
    }

    // ---------- 文件名 ----------

    /**
     * 文件名主干：默认用视频标题（去掉话题标签和非法字符，过长截断）；
     * 设置里选了「标题＋作者」时，在标题后面加上作者名；
     * 没有标题就用时间兜底。
     */
    private String makeBaseName(ParseResult r) {
        String desc = (r != null) ? r.desc : null;
        String base = null;
        if (desc != null) {
            base = desc.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
            int hash = base.indexOf('#');
            if (hash > 0) base = base.substring(0, hash);
            base = base.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
            base = base.replaceAll("\\s+", " ");
            if (base.length() > 50) base = base.substring(0, 50).trim();
            if (base.isEmpty()) base = null;
        }
        if (base == null) {
            base = "抖音视频_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA)
                    .format(new Date());
        }
        if (nameStyle() == 1 && r != null && r.authorName != null
                && !r.authorName.trim().isEmpty()) {
            String author = r.authorName
                    .replaceAll("[\\\\/:*?\"<>|#\n\r\t]", " ").trim();
            if (!author.isEmpty()) base = base + "-" + author;
        }
        return base;
    }

    // ---------- 数据类 ----------

    private static class ParseResult {
        List<String> videoUrls;   // play_addr 候选（未经校验门之前的原始候选）
        String videoUrl;          // 过了无水印校验门后选定的地址
        List<String> imageUrls;
        String desc;              // 介绍原文（完整，含话题标签）——「复制介绍」就复制它
        String coverUrl;          // 海报地址（优先 origin_cover 原图）
        String authorName;

        boolean hasVideo() {
            return videoUrls != null && !videoUrls.isEmpty();
        }

        boolean hasImages() {
            return imageUrls != null && !imageUrls.isEmpty();
        }
    }

    /** 下载记录里的一条任务：链接、解析结果、保存结果和它自己的那一行界面。 */
    private class TaskItem {
        final String url;
        String awemeId;
        ParseResult result;
        Uri savedUri;
        String savedMime;
        int lastPercent = -1;

        // 这一行里的控件（在主线程建好后填进来）
        View row;
        ImageView thumbView;
        TextView badgeView;
        TextView titleView;
        TextView statusView;
        Button playBtn;
        Button posterBtn;
        Button copyBtn;
        Button shareBtn;
        Button playUrlBtn;
        String savedKey;    // MediaStore 去重键
        String savedName;   // 保存后的文件名

        TaskItem(String url) {
            this.url = url;
        }

        void setStatus(final String s) {
            ui.post(() -> {
                if (statusView != null) statusView.setText(s);
            });
        }
    }
}
