package com.example.floatbrowser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

/**
 * 悬浮小窗浏览器本体。
 *
 * 三个关键设计：
 * 1. 窗口 type 用 TYPE_APPLICATION_OVERLAY（Android 8.0+），必须已有悬浮窗权限；
 * 2. 不加 FLAG_NOT_FOCUSABLE —— 加了 WebView 里的输入框弹不出软键盘；
 *    改用 FLAG_NOT_TOUCH_MODAL，让小窗之外的触摸照常传给下面的应用；
 * 3. 自己处理拖动/缩放手势，用 updateViewLayout 改 x/y/width/height。
 */
public class FloatingBrowserService extends Service {

    public static final String ACTION_START = "com.example.floatbrowser.START";
    public static final String ACTION_STOP = "com.example.floatbrowser.STOP";
    public static final String EXTRA_URL = "extra_url";

    private static final String CHANNEL_ID = "floating_browser";
    private static final int NOTI_ID = 1;

    private WindowManager wm;
    private View root;
    private WebView web;
    private EditText addressBar;
    private TextView titleText;
    private WindowManager.LayoutParams params;

    private int screenW, screenH;
    private int minW, minH;

    private boolean isAdded = false;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        screenW = wm.getDefaultDisplay().getWidth();
        screenH = wm.getDefaultDisplay().getHeight();
        minW = dp(200);
        minH = dp(160);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            removeWindow();
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTI_ID, buildNotification());

        if (!isAdded) {
            buildWindow();
            isAdded = true;
        }
        String url = intent.getStringExtra(EXTRA_URL);
        if (url != null && !url.isEmpty()) {
            loadUrl(url);
        }
        return START_STICKY;
    }

    // ---------------- 窗口构建 ----------------

    private void buildWindow() {
        root = LayoutInflater.from(this).inflate(R.layout.floating_window, null);
        addressBar = root.findViewById(R.id.address_bar);
        titleText = root.findViewById(R.id.win_title);
        web = root.findViewById(R.id.web_view);
        View dragHandle = root.findViewById(R.id.drag_handle);
        View resizeHandle = root.findViewById(R.id.resize_handle);

        setupWebView();
        bindControls(dragHandle, resizeHandle);

        int w = Math.min(dp(340), (int) (screenW * 0.8f));
        int h = Math.min(dp(480), (int) (screenH * 0.6f));

        params = new WindowManager.LayoutParams();
        params.type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params.format = PixelFormat.TRANSLUCENT; // 不留黑底
        params.gravity = Gravity.TOP | Gravity.START;
        params.width = w;
        params.height = h;
        params.x = Math.max(0, (screenW - w) / 2);
        params.y = Math.max(0, (screenH - h) / 3);
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        // 让软键盘能把小窗顶上去，而不是被键盘盖住
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        }

        clampToScreen();
        wm.addView(root, params);
    }

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " FloatBrowser/1.0");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                titleText.setText(trimTitle(view.getTitle()));
                addressBar.setText(url);
            }
        });
    }

    private void bindControls(View dragHandle, View resizeHandle) {
        // 标题栏：拖动移动窗口
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY, baseX, baseY;
            boolean moving;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = (int) e.getRawX();
                        startY = (int) e.getRawY();
                        baseX = params.x;
                        baseY = params.y;
                        moving = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) e.getRawX() - startX;
                        int dy = (int) e.getRawY() - startY;
                        if (!moving && Math.abs(dx) + Math.abs(dy) < dp(6)) return true;
                        moving = true;
                        params.x = baseX + dx;
                        params.y = baseY + dy;
                        clampToScreen();
                        update();
                        return true;
                    case MotionEvent.ACTION_UP:
                        return moving;
                    default:
                        return false;
                }
            }
        });

        // 右下角：拖动缩放
        resizeHandle.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY, baseW, baseH;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = (int) e.getRawX();
                        startY = (int) e.getRawY();
                        baseW = params.width;
                        baseH = params.height;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nw = baseW + (int) e.getRawX() - startX;
                        int nh = baseH + (int) e.getRawY() - startY;
                        params.width = Math.max(minW, Math.min(nw, screenW - params.x));
                        params.height = Math.max(minH, Math.min(nh, screenH - params.y));
                        update();
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.performClick();
                        return true;
                    default:
                        return false;
                }
            }
        });

        // 地址栏
        root.findViewById(R.id.btn_go).setOnClickListener(v -> {
            String input = addressBar.getText().toString().trim();
            if (input.isEmpty()) return;
            if (!input.startsWith("http://") && !input.startsWith("https://")) {
                input = "https://" + input;
            }
            loadUrl(input);
        });

        // 前进 / 后退 / 刷新 / 全屏 / 关闭
        root.findViewById(R.id.btn_back).setOnClickListener(v -> {
            if (web != null && web.canGoBack()) web.goBack();
        });
        root.findViewById(R.id.btn_forward).setOnClickListener(v -> {
            if (web != null && web.canGoForward()) web.goForward();
        });
        root.findViewById(R.id.btn_reload).setOnClickListener(v -> {
            if (web != null) web.reload();
        });
        root.findViewById(R.id.btn_expand).setOnClickListener(v -> toggleMax());
        root.findViewById(R.id.btn_close).setOnClickListener(v -> {
            removeWindow();
            stopSelf();
        });
    }

    /** 全屏 / 还原 切换，记住原来的小窗尺寸 */
    private void toggleMax() {
        if (params.width == screenW && params.height == screenH) {
            params.width = restoreW;
            params.height = restoreH;
            params.x = restoreX;
            params.y = restoreY;
        } else {
            restoreW = params.width;
            restoreH = params.height;
            restoreX = params.x;
            restoreY = params.y;
            params.width = screenW;
            params.height = screenH;
            params.x = 0;
            params.y = 0;
        }
        update();
    }

    private int restoreW = 0, restoreH = 0, restoreX = 0, restoreY = 0;

    private void loadUrl(String url) {
        if (web == null) return;
        web.loadUrl(url);
        titleText.setText("加载中…");
    }

    // ---------------- 窗口工具 ----------------

    private void update() {
        if (isAdded && root != null && params != null) {
            try {
                wm.updateViewLayout(root, params);
            } catch (IllegalArgumentException ignored) {
                // 窗口已被移除（例如权限被撤销），忽略
            }
        }
    }

    /** 保证窗口至少有一截留在屏幕里，别拖丢了找不回来 */
    private void clampToScreen() {
        int keep = dp(60);
        int maxX = screenW - keep;
        int maxY = screenH - keep;
        if (params.x > maxX) params.x = maxX;
        if (params.y > maxY) params.y = maxY;
        if (params.x < -(params.width - keep)) params.x = -(params.width - keep);
        if (params.y < 0) params.y = 0;
    }

    private void removeWindow() {
        if (isAdded && root != null) {
            try {
                wm.removeView(root);
            } catch (Exception ignored) {
            }
            isAdded = false;
            root = null;
            web = null;
        }
        stopForeground(true);
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "悬浮窗浏览器", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("关闭通知不会关掉小窗，用它来收起小窗");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Intent stop = new Intent(this, FloatingBrowserService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 0, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("悬浮小窗运行中")
                .setContentText("点这里关闭小窗")
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭小窗", pi)
                .setContentIntent(pi)
                .build();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static String trimTitle(String t) {
        if (t == null || t.trim().isEmpty()) return "网页";
        return t.length() > 18 ? t.substring(0, 18) + "…" : t;
    }

    @Override
    public void onDestroy() {
        removeWindow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
