package com.xjw.bilifix.in.feature.live;

import android.os.SystemClock;

import com.xjw.bilifix.in.core.HookApi;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Defaults a live room to the highest free quality tier.
 *
 * <p>Every play-url request funnels through {@code r30.a}'s {@code w}/{@code y}/{@code x}
 * overloads, all of which take {@code (roomId, noPlayUrl, qn, ...)}. Raising {@code qn} to
 * {@value #TARGET_QN} (原画) makes the backend hand back the original stream.</p>
 *
 * <p>Only the first playable request of a room is raised. A manual quality switch in the same
 * room goes through untouched, because the room id has already been recorded. Leaving and
 * re-entering the same room is treated as a new session once {@link #SESSION_GAP_MS} has
 * elapsed, which keeps the default in effect without fighting in-room switches.</p>
 */
public final class LiveQualityHooks {
    /** 10000 = 原画, the highest tier the live backend serves without a membership. */
    private static final int TARGET_QN = 10000;
    private static final long SESSION_GAP_MS = 30L * 60L * 1000L;

    private final HookApi module;
    private final ClassLoader classLoader;

    private volatile long activeRoomId = Long.MIN_VALUE;
    private volatile long activeSince;

    public LiveQualityHooks(HookApi module, ClassLoader classLoader) {
        this.module = module;
        this.classLoader = classLoader;
    }

    public void install() {
        try {
            Class<?> api = module.load(classLoader, "r30.a");
            int hooked = 0;
            for (Method method : api.getDeclaredMethods()) {
                String name = method.getName();
                if (!"w".equals(name) && !"y".equals(name) && !"x".equals(name)) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length < 3 || params[0] != long.class || params[2] != int.class) {
                    continue;
                }
                module.addHook("live quality " + name, method, this::raiseQuality);
                hooked++;
            }
            if (hooked == 0) {
                module.warn("live quality: play-url entry not matched");
            }
        } catch (Throwable throwable) {
            module.error("live quality hook unavailable", throwable);
        }
    }

    private Object raiseQuality(XposedInterface.Chain chain) throws Throwable {
        Object[] args = chain.getArgs().toArray();
        if (args.length < 3 || !(args[0] instanceof Long) || !(args[2] instanceof Integer)) {
            return chain.proceed();
        }
        int currentQn = (Integer) args[2];
        if (currentQn == TARGET_QN || isMetadataOnly(args[1])) {
            return chain.proceed();
        }
        long roomId = (Long) args[0];
        long now = SystemClock.elapsedRealtime();
        if (roomId == activeRoomId && now - activeSince <= SESSION_GAP_MS) {
            return chain.proceed();
        }
        activeRoomId = roomId;
        activeSince = now;
        args[2] = TARGET_QN;
        module.info("live quality: room " + roomId + " " + currentQn + " -> " + TARGET_QN);
        return chain.proceed(args);
    }

    /**
     * {@code noPlayUrl} is an int in {@code w} and a boolean in {@code y}/{@code x}.
     * Metadata-only requests carry no stream and must keep their original qn.
     */
    private static boolean isMetadataOnly(Object flag) {
        if (flag instanceof Boolean) {
            return (Boolean) flag;
        }
        if (flag instanceof Integer) {
            return ((Integer) flag) != 0;
        }
        return false;
    }
}
