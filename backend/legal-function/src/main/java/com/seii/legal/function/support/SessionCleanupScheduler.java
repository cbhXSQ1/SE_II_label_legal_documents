package com.seii.legal.function.support;

import com.seii.legal.data.repository.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定期清理已过期的登录会话，防止 login_session 表长期膨胀。
 */
@Component
public class SessionCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(SessionCleanupScheduler.class);

    private final SessionRepository sessionRepository;

    public SessionCleanupScheduler(SessionRepository sessionRepository) {
        this.sessionRepository = sessionRepository;
    }

    @Scheduled(fixedDelayString = "${legal.session.cleanup-interval-ms:3600000}")
    public int cleanupExpiredSessions() {
        int removed = sessionRepository.deleteExpired();
        if (removed > 0) {
            log.info("清理过期登录会话 {} 条", removed);
        }
        return removed;
    }
}
