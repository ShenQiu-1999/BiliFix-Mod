package com.xjw.bilifix.in.feature.esports;

import android.content.Context;
import android.net.Uri;

import com.xjw.bilifix.in.core.HookApi;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Rewrites the retired international esports H5 entry onto the domestic route.
 *
 * <p>The international region feed ({@code mobi_app=android_i}) still advertises
 * {@code https://www.bilibili.com/h5/game/home?navhide=1} for channel tid 65550, but that route
 * has been dropped from the site and now answers HTTP 404. The same card in the domestic feed
 * points at {@code /h5/match/data/home}, which is still served and renders the match calendar.</p>
 *
 * <p>Two transports are covered because the host reaches H5 pages either through the Aghanim
 * request builder or directly through {@code BiliWebView.loadUrl}.</p>
 */
public final class EsportsHooks {
    private static final String LEGACY_PATH = "/h5/game/home";
    private static final String CURRENT_PATH = "/h5/match/data/home";

    private final HookApi module;
    private final ClassLoader classLoader;

    public EsportsHooks(HookApi module, ClassLoader classLoader) {
        this.module = module;
        this.classLoader = classLoader;
    }

    public void install() {
        installGroup("Aghanim esports entry", this::installAghanimHooks);
        installGroup("BiliWebView esports entry", this::installWebViewHooks);
        installGroup("MWeb esports entry", this::installMWebHook);
    }

    private void installMWebHook() throws Throwable {
        Class<?> activityClass = module.load(classLoader,
                "tv.danmaku.bili.ui.webview.MWebActivity");
        Method normalizeUri = module.declaredMethod(activityClass, "H9", Uri.class);
        module.addHook("MWebActivity esports entry", normalizeUri, hookChain -> {
            Object result = hookChain.proceed();
            if (!(result instanceof Uri)) {
                return result;
            }
            Uri original = (Uri) result;
            Uri fixed = rewrite(original);
            if (fixed == null || fixed.equals(original)) {
                return result;
            }
            module.info("esports MWeb entry rewritten: host=" + safeHost(original)
                    + " " + LEGACY_PATH + " -> " + CURRENT_PATH);
            return fixed;
        });
    }

    private void installAghanimHooks() throws Throwable {
        Class<?> requestKt = module.load(classLoader,
                "com.bilibili.app.comm.aghanim.api.WebRequestKt");
        Class<?> sceneMode = module.load(classLoader,
                "com.bilibili.app.comm.aghanim.api.SceneMode");
        Class<?> kotlinFunction = module.load(classLoader, "sf3.l");
        Method buildRequest = module.declaredMethod(requestKt, "h",
                Uri.class, Context.class, sceneMode, kotlinFunction);
        Method buildDefaultRequest = module.declaredMethod(requestKt, "i",
                Uri.class, Context.class, sceneMode, kotlinFunction,
                int.class, Object.class);
        installUriHook("Aghanim esports entry", buildRequest);
        installUriHook("Aghanim default esports entry", buildDefaultRequest);
    }

    private void installUriHook(String label, Method method) {
        module.addHook(label, method, hookChain -> {
            Uri original = hookChain.getArg(0) instanceof Uri
                    ? (Uri) hookChain.getArg(0) : null;
            Uri fixed = rewrite(original);
            if (fixed == null || fixed.equals(original)) {
                return hookChain.proceed();
            }
            Object[] args = hookChain.getArgs().toArray();
            args[0] = fixed;
            module.info("esports entry rewritten: host=" + safeHost(original)
                    + " " + LEGACY_PATH + " -> " + CURRENT_PATH);
            return hookChain.proceed(args);
        });
    }

    private void installWebViewHooks() throws Throwable {
        Class<?> webViewClass = module.load(classLoader,
                "com.bilibili.app.comm.bh.BiliWebView");
        int count = 0;
        for (Method method : webViewClass.getDeclaredMethods()) {
            if (!"loadUrl".equals(method.getName())) {
                continue;
            }
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length == 0 || parameterTypes[0] != String.class) {
                continue;
            }
            method.setAccessible(true);
            module.addHook("BiliWebView esports loadUrl", method, hookChain -> {
                String raw = String.valueOf(hookChain.getArg(0));
                String fixed = rewrite(raw);
                if (fixed.equals(raw)) {
                    return hookChain.proceed();
                }
                Object[] args = hookChain.getArgs().toArray();
                args[0] = fixed;
                module.info("esports WebView entry rewritten: " + LEGACY_PATH
                        + " -> " + CURRENT_PATH);
                return hookChain.proceed(args);
            });
            count++;
        }
        if (count == 0) {
            throw new NoSuchMethodException("BiliWebView has no declared String loadUrl");
        }
        module.info("esports WebView hooks installed: overloads=" + count);
    }

    private static Uri rewrite(Uri original) {
        if (original == null || original.isOpaque()) {
            return original;
        }
        String scheme = original.getScheme();
        if (scheme == null) {
            return original;
        }
        String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(normalizedScheme) && !"https".equals(normalizedScheme)) {
            return original;
        }
        String host = original.getHost();
        if (host == null) {
            return original;
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (!"bilibili.com".equals(normalizedHost)
                && !normalizedHost.endsWith(".bilibili.com")) {
            return original;
        }
        String path = original.getEncodedPath();
        if (path == null) {
            return original;
        }
        String suffix;
        if (path.equals(LEGACY_PATH)) {
            suffix = "";
        } else if (path.startsWith(LEGACY_PATH + "/")) {
            suffix = path.substring(LEGACY_PATH.length());
        } else {
            return original;
        }
        return original.buildUpon()
                .encodedPath(CURRENT_PATH + suffix)
                .build();
    }

    private static String rewrite(String raw) {
        if (raw == null || !raw.contains(LEGACY_PATH)) {
            return raw;
        }
        try {
            Uri parsed = Uri.parse(raw);
            Uri fixed = rewrite(parsed);
            if (fixed == null || fixed.equals(parsed)) {
                return raw;
            }
            return fixed.toString();
        } catch (Throwable throwable) {
            return raw;
        }
    }

    private static String safeHost(Uri uri) {
        return uri == null ? "null" : String.valueOf(uri.getHost());
    }

    private void installGroup(String label, ThrowingAction action) {
        try {
            action.run();
            module.info("esports hook group ready: " + label);
        } catch (Throwable throwable) {
            module.error("esports hook group unavailable: " + label, throwable);
        }
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Throwable;
    }
}
