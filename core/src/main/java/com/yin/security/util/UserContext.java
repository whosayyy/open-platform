package com.yin.security.util;

import java.util.concurrent.Callable;

/**
 * 虚拟线程安全的用户上下文。
 * <p>
 * 使用普通 {@link ThreadLocal} 并显式保存/恢复，避免隐式继承到线程池线程造成用户串号。
 * 需要在其他线程使用用户上下文时，调用方必须在目标任务内重新通过
 * {@link #runWith(Long, Runnable)} 或 {@link #callWith(Long, Callable)} 绑定。
 * <p>
 * 由 WKC AI Platform 自带（vendor 自主工程 {@code wkc-common}）。
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();

    private UserContext() {
    }

    /** 获取当前绑定用户 ID，未绑定时返回 null。 */
    public static Long getUser() {
        return USER_ID.get();
    }

    /** 在用户上下文中执行任务。 */
    public static void runWith(Long userId, Runnable task) {
        Long previous = USER_ID.get();
        USER_ID.set(userId);
        try {
            task.run();
        } finally {
            restore(previous);
        }
    }

    /** 在用户上下文中执行任务（可抛受检异常）。 */
    public static <T> T callWith(Long userId, Callable<T> task) throws Exception {
        Long previous = USER_ID.get();
        USER_ID.set(userId);
        try {
            return task.call();
        } finally {
            restore(previous);
        }
    }

    private static void restore(Long previous) {
        if (previous == null) {
            USER_ID.remove();
        } else {
            USER_ID.set(previous);
        }
    }
}
