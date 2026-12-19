package io.github.nicoenhance.hooks;

import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import io.github.libxposed.api.XposedInterface;

/**
 * Hook family that translates WebView content.
 *
 * <p>Two independent mechanisms live here: the niconico copyright page and the supporter
 * renderer are replaced with a translated local copy when the WebView tries to load them, and
 * any other {@code loadData} / {@code loadDataWithBaseURL} payload is run through the text
 * translator.</p>
 */
public final class WebViewHooks {

    private static final String COPYRIGHT_ASSET_URL = "file:///android_asset/copyright/copyright.html";
    private static final String COPYRIGHT_BASE_URL = "file:///android_asset/copyright/";
    private static final String SUPPORTER_RENDERER_ASSET_URL = "file:///android_asset/supporter_renderer/index.html";
    private static final String SUPPORTER_RENDERER_BASE_URL = "file:///android_asset/supporter_renderer/";
    private static final String SUPPORTER_RENDERER_SCRIPT_ASSET = "supporter_renderer/index.js";

    private final HookContext ctx;

    public WebViewHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    /** {@code WebView.loadUrl} (both overloads) and the two {@code loadData} variants. */
    public void hookWebViewMethods() throws NoSuchMethodException {
        Method loadUrl = WebView.class.getMethod("loadUrl", String.class);
        ctx.hook(loadUrl)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    WebView wv = (WebView) chain.getThisObject();
                    if (loadTranslatedLocalAsset(wv, (String) chain.getArg(0))) return null;
                    return chain.proceed();
                });

        Method loadUrlWithHeaders = WebView.class.getMethod("loadUrl", String.class, Map.class);
        ctx.hook(loadUrlWithHeaders)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    WebView wv = (WebView) chain.getThisObject();
                    if (loadTranslatedLocalAsset(wv, (String) chain.getArg(0))) return null;
                    return chain.proceed();
                });

        Method loadData = WebView.class.getMethod("loadData", String.class, String.class, String.class);
        ctx.hook(loadData)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String translated = translateWebContent((String) chain.getArg(0));
                    if (translated == null) return chain.proceed();
                    return chain.proceed(new Object[]{translated, chain.getArg(1), chain.getArg(2)});
                });

        Method loadDataWithBaseUrl = WebView.class.getMethod(
                "loadDataWithBaseURL", String.class, String.class, String.class, String.class, String.class);
        ctx.hook(loadDataWithBaseUrl)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String translated = translateWebContent((String) chain.getArg(1));
                    if (translated == null) return chain.proceed();
                    return chain.proceed(new Object[]{
                            chain.getArg(0), translated, chain.getArg(2), chain.getArg(3), chain.getArg(4)
                    });
                });
    }

    // ── local asset replacement ────────────────────────────────────────────

    private static final String COPYRIGHT_HTML = "<!DOCTYPE html>"
            + "<html><head>"
            + "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\" />"
            + "<meta http-equiv=\"Content-Script-Type\" content=\"text/javascript\" />"
            + "<title>niconico | 版权信息</title>"
            + "<link rel=\"stylesheet\" href=\"style.css\" type=\"text/css\" />"
            + "<meta name=\"viewport\" content=\"width=device-width, user-scalable=no, initial-scale=1.0, maximum-scale=1.0\" />"
            + "</head><body><div id=\"content\">"
            + "<span style=\"color:#0099ff; font-size:18px\"><strong>版权信息</strong></span>"
            + "<div class=\"contentBlock\"><p>niconico (niconico 动画 / niconico 直播)</p>"
            + "<p>(C) DWANGO Co., Ltd.</p></div>"
            + "</div></body></html>";

    /** Built lazily once: the translated supporter renderer HTML never changes for the process. */
    private volatile String supporterRendererHtml;

    private boolean loadTranslatedLocalAsset(WebView webView, String url) {
        // Check the URL before touching the config provider: this hook runs for every
        // WebView.loadUrl in the app, and previously each one cost a ContentResolver round-trip
        // even though only two local asset URLs are ever rewritten.
        boolean copyright = COPYRIGHT_ASSET_URL.equals(url);
        boolean supporter = !copyright && SUPPORTER_RENDERER_ASSET_URL.equals(url);
        if (!copyright && !supporter) return false;
        ctx.refreshConfigThrottled(webView.getContext());
        if (!ctx.shouldTranslateWebContent()) return false;
        if (copyright) {
            webView.loadDataWithBaseURL(COPYRIGHT_BASE_URL, COPYRIGHT_HTML, "text/html", "UTF-8", null);
            return true;
        }
        return loadTranslatedSupporterRenderer(webView);
    }

    private boolean loadTranslatedSupporterRenderer(WebView webView) {
        try {
            String html = supporterRendererHtml;
            if (html == null) {
                String script = translateSupporterRendererScript(readTargetAsset(webView, SUPPORTER_RENDERER_SCRIPT_ASSET));
                html = "<!DOCTYPE html>"
                        + "<html><head>"
                        + "<link rel=\"stylesheet\" href=\"./index.css\">"
                        + "</head><body><div id=\"app\" width=\"1280\" height=\"720\"></div>"
                        + "<script>" + script.replace("</script", "<\\/script") + "</script>"
                        + "</body></html>";
                supporterRendererHtml = html;
            }
            webView.loadDataWithBaseURL(SUPPORTER_RENDERER_BASE_URL, html, "text/html", "UTF-8", null);
            return true;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to load translated supporter renderer", t);
            return false;
        }
    }

    private String readTargetAsset(WebView webView, String path) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                webView.getContext().getAssets().open(path), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int read;
            while ((read = r.read(buf)) != -1) sb.append(buf, 0, read);
            return sb.toString();
        }
    }

    private String translateSupporterRendererScript(String script) {
        return script
                .replace("\"ja-jp\":\"提　供\"", "\"ja-jp\":\"赞　助\"")
                .replace("\"zh-tw\":\"贊　助\"", "\"zh-tw\":\"赞　助\"")
                .replace("\"左側サイドバナー\"", "\"左侧边栏横幅\"")
                .replace("\"右側サイドバナー\"", "\"右侧边栏横幅\"")
                .replace("\"ready()が完了していません\"", "\"ready() 尚未完成\"");
    }

    private String translateWebContent(String data) {
        if (data == null || !ctx.shouldTranslateWebContent()) return null;
        return ctx.repository().translateText(data);
    }
}
