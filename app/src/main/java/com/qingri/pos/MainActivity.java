package com.qingri.pos;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 窗口点餐：WebView 壳 + WiFi 小票机直连（ESC/POS over TCP 9100）。
 * 页面把小票渲染成黑白点阵，这里只负责把字节发到打印机。
 */
public class MainActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.WHITE);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(false);
        web.setBackgroundColor(Color.WHITE);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new PrintBridge(), "AndroidPrint");

        setContentView(web);
        loadIndex();
        hideSystemBars();
    }

    /** 用固定 baseUrl 加载，让 localStorage 有一个稳定 origin（刷新不丢菜单和单号）。 */
    private void loadIndex() {
        try {
            InputStream in = getAssets().open("index.html");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            String html = new String(bos.toByteArray(), "UTF-8");
            web.loadDataWithBaseURL("https://appassets.local/", html, "text/html", "UTF-8", null);
        } catch (Exception e) {
            web.loadUrl("file:///android_asset/index.html");
        }
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    /** 返回键收起到后台，避免误退。 */
    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("AndroidPrint");
            web.destroy();
        }
        super.onDestroy();
    }

    /** 暴露给页面：window.AndroidPrint */
    public class PrintBridge {

        /** 测试打印机是否连得上（建立一次 TCP 连接）。 */
        @JavascriptInterface
        public String ping(String ip, int port) {
            try (Socket so = new Socket()) {
                so.connect(new InetSocketAddress(ip, port <= 0 ? 9100 : port), 1500);
                return "OK";
            } catch (Exception e) {
                return "ERR:" + describe(e);
            }
        }

        /** 发送 ESC/POS 原始字节（Base64），走 TCP 9100。 */
        @JavascriptInterface
        public String print(String base64, String ip, int port) {
            byte[] data;
            try {
                data = Base64.decode(base64, Base64.DEFAULT);
            } catch (Exception e) {
                return "ERR:数据解码失败";
            }
            try (Socket so = new Socket()) {
                so.connect(new InetSocketAddress(ip, port <= 0 ? 9100 : port), 2500);
                so.setSoTimeout(4000);
                OutputStream out = so.getOutputStream();
                out.write(data);
                out.flush();
                return "OK";
            } catch (Exception e) {
                return "ERR:" + describe(e);
            }
        }

        @JavascriptInterface
        public String version() {
            return "qingri-pos/1.0";
        }

        private String describe(Exception e) {
            String m = e.getMessage();
            return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
        }
    }
}
