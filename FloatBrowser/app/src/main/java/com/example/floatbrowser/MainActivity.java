package com.example.floatbrowser;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

/**
 * 入口界面：只做两件事——申请悬浮窗权限、把要打开的网址交给 Service。
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_OVERLAY = 1001;
    private static final int REQ_NOTIFY = 1002;
    private static final String PREF = "float_prefs";
    private static final String KEY_URL = "last_url";

    private EditText urlInput;
    private TextView tipText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        urlInput = findViewById(R.id.url_input);
        tipText = findViewById(R.id.tip_text);

        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        urlInput.setText(sp.getString(KEY_URL, "https://m.baidu.com"));

        findViewById(R.id.btn_start).setOnClickListener(v -> tryStart());
        findViewById(R.id.btn_stop).setOnClickListener(v -> stopService());

        findViewById(R.id.btn_open_baidu).setOnClickListener(v -> quick("https://m.baidu.com"));
        findViewById(R.id.btn_open_bilibili).setOnClickListener(v -> quick("https://m.bilibili.com"));
        findViewById(R.id.btn_open_zhihu).setOnClickListener(v -> quick("https://www.zhihu.com"));

        refreshTip();
    }

    private void quick(String url) {
        urlInput.setText(url);
        tryStart();
    }

    private void tryStart() {
        String url = normalize(urlInput.getText().toString());
        if (TextUtils.isEmpty(url)) {
            Toast.makeText(this, "先填个网址", Toast.LENGTH_SHORT).show();
            return;
        }
        urlInput.setText(url);
        getSharedPreferences(PREF, MODE_PRIVATE).edit().putString(KEY_URL, url).apply();

        if (!Settings.canDrawOverlays(this)) {
            requestOverlay();
            return;
        }
        startFloating(url);
    }

    private void startFloating(String url) {
        Intent it = new Intent(this, FloatingBrowserService.class);
        it.setAction(FloatingBrowserService.ACTION_START);
        it.putExtra(FloatingBrowserService.EXTRA_URL, url);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(it);
        } else {
            startService(it);
        }
        Toast.makeText(this, "已开启，回桌面就能看到小窗", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private void requestOverlay() {
        tipText.setText("需要「显示在其他应用上层」权限，点确定去开启，回来再点一次开始");
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (Exception e) {
            // 部分厂商 ROM 不支持带包名的 intent，退回到通用设置页
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private void stopService() {
        Intent it = new Intent(this, FloatingBrowserService.class);
        it.setAction(FloatingBrowserService.ACTION_STOP);
        startService(it);
        Toast.makeText(this, "已关闭悬浮窗", Toast.LENGTH_SHORT).show();
    }

    private void refreshTip() {
        if (Settings.canDrawOverlays(this)) {
            tipText.setText("权限已就绪 ✓  小窗可以拖标题栏移动、拖右下角缩放");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            }
        } else {
            tipText.setText("还没开悬浮窗权限，点「开启悬浮小窗」去授权");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshTip();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 注意：从设置页回来不代表用户一定授权了，必须重新检查
        if (requestCode == REQ_OVERLAY && Settings.canDrawOverlays(this)) {
            String url = normalize(urlInput.getText().toString());
            if (!TextUtils.isEmpty(url)) startFloating(url);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshTip();
    }

    /** 用户只输入 baidu.com 时也补全成 https:// */
    private static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (TextUtils.isEmpty(s)) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "https://" + s;
        }
        return s;
    }

    public static void dummy(Activity a) { /* 保持 import，避免误删 */ }
}
