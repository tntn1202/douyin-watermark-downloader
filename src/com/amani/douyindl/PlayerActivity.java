package com.amani.douyindl;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.Toast;
import android.widget.VideoView;

/**
 * 应用内播放器：全屏黑底，VideoView + 系统 MediaController，
 * 右上角有关闭按钮。播放出错时自动改走系统播放器（ACTION_VIEW 选择器），
 * 并把错误留给 MainActivity 写进「调试详情」日志。
 * 地址两种都收：已保存文件的 content:// 和还没保存时直接在线播的
 * 无水印 http(s) 播放地址（后者会带上手机浏览器 UA 请求）。
 */
public class PlayerActivity extends Activity {

    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_TITLE = "title";

    private VideoView videoView;
    private Uri uri;
    private boolean fellBack = false;
    private boolean orientationApplied = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 播放器一律先竖屏进来；等视频尺寸出来后，在 onPrepared 里按视频本身的方向定一次。
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        String s = getIntent() != null ? getIntent().getStringExtra(EXTRA_URI) : null;
        if (s == null || s.isEmpty()) {
            finish();
            return;
        }
        uri = Uri.parse(s);
        String titleText = getIntent().getStringExtra(EXTRA_TITLE);

        float density = getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        videoView = new VideoView(this);
        root.addView(videoView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        MediaController mc = new MediaController(this);
        mc.setAnchorView(videoView);
        videoView.setMediaController(mc);

        // 标题（左上角，半透明底，白字）
        if (titleText != null && !titleText.isEmpty()) {
            android.widget.TextView title = new android.widget.TextView(this);
            title.setText(titleText);
            title.setTextColor(Color.WHITE);
            title.setTextSize(13);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setBackgroundColor(0x66000000);
            title.setPadding((int) (10 * density), (int) (6 * density),
                    (int) (10 * density), (int) (6 * density));
            FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            tLp.topMargin = (int) (10 * density);
            tLp.leftMargin = (int) (10 * density);
            tLp.rightMargin = (int) (120 * density);
            root.addView(title, tLp);
        }

        // 关闭按钮（右上角）
        Button close = new Button(this);
        close.setText("✕ 关闭");
        close.setTextSize(13);
        close.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        cLp.topMargin = (int) (10 * density);
        cLp.rightMargin = (int) (10 * density);
        root.addView(close, cLp);

        setContentView(root);

        videoView.setOnErrorListener((mp, what, extra) -> {
            if (!fellBack) {
                fellBack = true;
                MainActivity.notePlayerError("应用内播放器出错（what=" + what
                        + ", extra=" + extra + "），已改用系统播放器打开：" + uri);
                fallbackToSystemPlayer();
            }
            return true;
        });
        // 在线地址（http/https）带上手机浏览器的 UA 再播：播放地址是按这个
        // 身份拿到的，CDN 对陌生客户端有时会拒；本地 content:// 文件照旧直播。
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            java.util.Map<String, String> headers = new java.util.HashMap<>();
            headers.put("User-Agent",
                    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
                            + "AppleWebKit/605.1.15 (KHTML, like Gecko) "
                            + "Version/16.6 Mobile/15E148 Safari/604.1");
            videoView.setVideoURI(uri, headers);
        } else {
            videoView.setVideoURI(uri);
        }
        videoView.setOnPreparedListener(mp -> {
            applyVideoOrientation(mp);
            videoView.start();
        });
    }

    /**
     * 按视频自身的宽高定一次方向：横视频横屏、竖视频竖屏。
     * 只在准备完成时定这一次，之后不再跟用户抢方向；
     * 拿不到尺寸（0）就保持竖屏不动。
     */
    private void applyVideoOrientation(MediaPlayer mp) {
        if (orientationApplied) {
            return;
        }
        int w = mp.getVideoWidth();
        int h = mp.getVideoHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        orientationApplied = true;
        if (w > h) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    /** VideoView 播不了时，交给系统其它播放器。 */
    private void fallbackToSystemPlayer() {
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, "video/*");
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(view, "用其它播放器打开"));
        } catch (Exception e) {
            MainActivity.notePlayerError("系统播放器也打不开：" + e.getMessage());
            Toast.makeText(this, "没有能播放它的应用，去相册里看吧。",
                    Toast.LENGTH_LONG).show();
        }
        finish();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (videoView != null && videoView.isPlaying()) {
            videoView.pause();
        }
    }

    @Override
    protected void onDestroy() {
        if (videoView != null) {
            videoView.stopPlayback();
        }
        super.onDestroy();
    }
}
