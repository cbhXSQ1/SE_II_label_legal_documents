package com.seii.legal.function.support;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * AI 接口按账号的内存限流与并发保护，避免单个账号无限消耗全局共享 API Key。
 *
 * <p>说明：这是单实例内存实现，多实例部署时各实例分别计数（可接受的基线防护），
 * 后续有需要可替换为 Redis 等集中式限流存储。</p>
 */
@Component
public class AiRateLimiter {
    private static final long WINDOW_MILLIS = 60_000L;
    private static final int DEFAULT_CHAT_LIMIT_PER_MINUTE = 20;
    private static final int DEFAULT_CHAT_MAX_CONCURRENT = 1;
    private static final int DEFAULT_TEST_LIMIT_PER_MINUTE = 10;
    private static final int DEFAULT_TEST_MAX_CONCURRENT = 1;

    private final int chatLimitPerMinute;
    private final int chatMaxConcurrent;
    private final int testLimitPerMinute;
    private final int testMaxConcurrent;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public AiRateLimiter() {
        this(DEFAULT_CHAT_LIMIT_PER_MINUTE, DEFAULT_CHAT_MAX_CONCURRENT,
                DEFAULT_TEST_LIMIT_PER_MINUTE, DEFAULT_TEST_MAX_CONCURRENT);
    }

    /** 供测试注入更小/更明确的限额。 */
    public AiRateLimiter(
            int chatLimitPerMinute,
            int chatMaxConcurrent,
            int testLimitPerMinute,
            int testMaxConcurrent) {
        this.chatLimitPerMinute = Math.max(1, chatLimitPerMinute);
        this.chatMaxConcurrent = Math.max(1, chatMaxConcurrent);
        this.testLimitPerMinute = Math.max(1, testLimitPerMinute);
        this.testMaxConcurrent = Math.max(1, testMaxConcurrent);
    }

    public Attempt tryAcquireChat(String accountId) {
        return acquire("chat:" + safeAccount(accountId), chatLimitPerMinute, chatMaxConcurrent,
                "AI 请求过于频繁，请稍后重试", "当前账号已有 AI 请求正在处理，请稍候");
    }

    public Attempt tryAcquireTool(String accountId) {
        // 工具结果回传与对话请求共用同一账号额度，防止绕过限流。
        return acquire("chat:" + safeAccount(accountId), chatLimitPerMinute, chatMaxConcurrent,
                "AI 请求过于频繁，请稍后重试", "当前账号已有 AI 请求正在处理，请稍候");
    }

    public Attempt tryAcquireProviderTest(String accountId) {
        return acquire("provider-test:" + safeAccount(accountId), testLimitPerMinute, testMaxConcurrent,
                "供应商测试过于频繁，请稍后重试", "当前账号已有供应商测试正在执行，请稍候");
    }

    private Attempt acquire(String key, int limit, int concurrency, String rateMessage, String concurrentMessage) {
        Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket());
        synchronized (bucket) {
            long now = System.currentTimeMillis();
            if (bucket.windowStart == 0L || now - bucket.windowStart >= WINDOW_MILLIS) {
                bucket.windowStart = now;
                bucket.count = 0;
            }
            if (bucket.active >= concurrency) {
                return Attempt.denied(concurrentMessage);
            }
            if (bucket.count >= limit) {
                return Attempt.denied(rateMessage);
            }
            bucket.count++;
            bucket.active++;
            return Attempt.allowed(new Permit(bucket));
        }
    }

    private static String safeAccount(String accountId) {
        return accountId == null || accountId.isBlank() ? "anonymous" : accountId;
    }

    private static final class Bucket {
        private long windowStart;
        private int count;
        private int active;
    }

    public static final class Permit implements AutoCloseable {
        private final Bucket bucket;
        private final AtomicBoolean released = new AtomicBoolean(false);

        private Permit(Bucket bucket) {
            this.bucket = bucket;
        }

        @Override
        public void close() {
            if (!released.compareAndSet(false, true)) {
                return;
            }
            synchronized (bucket) {
                if (bucket.active > 0) {
                    bucket.active--;
                }
            }
        }
    }

    public record Attempt(boolean allowed, String message, Permit permit) {
        static Attempt allowed(Permit permit) {
            return new Attempt(true, "", permit);
        }

        static Attempt denied(String message) {
            return new Attempt(false, message, null);
        }
    }
}
