package com.xjw.bilifix.in.feature.live;

import com.xjw.bilifix.in.core.HookApi;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Live-room danmaku compatibility for the international build.
 *
 * <p>The international client announces itself as {@code android_i} in the WebSocket
 * handshake. The live backend keeps the room's {@code INTERACT_WORD} stream flowing but
 * withholds {@code DANMU_MSG}, so the chat list stalls right after the join notice and the
 * on-screen danmaku never starts. Rewriting that single field to the domestic
 * {@code android} restores the full message stream.</p>
 *
 * <p>The rewrite is limited to the handshake body: it requires both {@code roomid} and
 * {@code protover} to be present, so ordinary request bodies that happen to carry a
 * {@code mobi_app} field are left untouched.</p>
 */
public final class LiveDanmakuHooks {
    private static final Pattern MOBI_APP_INTL =
            Pattern.compile("\"mobi_app\"\\s*:\\s*\"android_i\"");
    private static final String MOBI_APP_DOMESTIC = "\"mobi_app\":\"android\"";

    private final HookApi module;
    private final ClassLoader classLoader;
    private final AtomicBoolean rewriteLogged = new AtomicBoolean();

    public LiveDanmakuHooks(HookApi module, ClassLoader classLoader) {
        this.module = module;
        this.classLoader = classLoader;
    }

    public void install() {
        try {
            Class<?> factory = module.load(classLoader, "q50.a$a");
            Method build = module.declaredMethod(factory, "a", int.class, String.class);
            module.addHook("live danmaku auth", build, hookChain -> {
                Object raw = hookChain.getArg(1);
                if (!(raw instanceof String)) {
                    return hookChain.proceed();
                }
                String body = (String) raw;
                if (!body.contains("\"roomid\"") || !body.contains("\"protover\"")) {
                    return hookChain.proceed();
                }
                String rewritten = MOBI_APP_INTL.matcher(body).replaceFirst(MOBI_APP_DOMESTIC);
                if (rewritten.equals(body)) {
                    return hookChain.proceed();
                }
                Object[] args = hookChain.getArgs().toArray();
                args[1] = rewritten;
                if (rewriteLogged.compareAndSet(false, true)) {
                    module.info("live danmaku auth: mobi_app android_i -> android");
                }
                return hookChain.proceed(args);
            });
        } catch (Throwable throwable) {
            module.error("live danmaku hook unavailable", throwable);
        }
    }
}
