package com.yin.ai.platform.engine;

import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * 虚拟线程安全的上下文持有者。
 * <p>
 * 使用 {@link ThreadLocal} 做显式作用域绑定，并在退出时恢复原值。
 * 上下文不会自动传播到线程池或新线程；异步边界必须在目标任务内重新绑定。
 * <p>
 * 用法：
 * <pre>{@code
 * ExecutionContextHolder.runWith(ctx, () -> {
 *     skillRuntime.execute(skillName, userInput);
 * });
 * }</pre>
 */
public final class ExecutionContextHolder {

    private static final ThreadLocal<ExecutionContext> CURRENT = new ThreadLocal<>();

    private ExecutionContextHolder() { }

    /** 获取当前上下文（无绑定时抛异常） */
    public static ExecutionContext get() {
        ExecutionContext ctx = CURRENT.get();
        if (ctx == null) {
            throw new IllegalStateException(
                    "No ExecutionContext bound. Call ExecutionContextHolder.runWith(ctx, task) first.");
        }
        return ctx;
    }

    /** 获取当前上下文或 null */
    public static Optional<ExecutionContext> getOptional() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** 在上下文中执行任务，自动清理 */
    public static <T> T runWith(ExecutionContext ctx, Callable<T> task) throws Exception {
        ExecutionContext previous = CURRENT.get();
        CURRENT.set(ctx);
        try {
            return task.call();
        } finally {
            restore(previous);
        }
    }

    /** 在上下文中执行任务，自动清理 */
    public static void runWith(ExecutionContext ctx, Runnable task) {
        ExecutionContext previous = CURRENT.get();
        CURRENT.set(ctx);
        try {
            task.run();
        } finally {
            restore(previous);
        }
    }

    private static void restore(ExecutionContext previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
