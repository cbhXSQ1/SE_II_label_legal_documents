package com.seii.legal.rule.impl;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Notification;
import com.seii.legal.data.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultNotificationServiceTest {

    @Test
    void sendInAppPersistsNotificationAndReturnsSavedId() {
        RecordingNotificationRepository repository = new RecordingNotificationRepository();
        DefaultNotificationService service = new DefaultNotificationService(repository);

        LocalDateTime before = LocalDateTime.now().minusSeconds(1);
        String id = service.sendInApp("u-1", "您有新的标注任务", "TASK");
        LocalDateTime after = LocalDateTime.now().plusSeconds(1);

        assertEquals("notification-1", id);
        assertEquals(1, repository.saved.size());
        Notification saved = repository.saved.get(0);
        assertNull(saved.notificationId(), "新通知应由仓储生成主键");
        assertEquals("u-1", saved.receiverId());
        assertEquals("您有新的标注任务", saved.content());
        assertEquals("TASK", saved.type());
        assertFalse(saved.read());
        assertNotNull(saved.sentAt());
        assertTrue(saved.sentAt().isAfter(before) && saved.sentAt().isBefore(after));
    }

    @Test
    void sendInAppPersistsOneNotificationPerCall() {
        RecordingNotificationRepository repository = new RecordingNotificationRepository();
        DefaultNotificationService service = new DefaultNotificationService(repository);

        service.sendInApp("u-1", "第一条", "TASK");
        service.sendInApp("u-2", "第二条", "REVIEW");

        assertEquals(2, repository.saved.size());
        assertEquals("u-2", repository.saved.get(1).receiverId());
        assertEquals("REVIEW", repository.saved.get(1).type());
    }

    @Test
    void sendMailKeepsExistingBehaviour() {
        DefaultNotificationService service = new DefaultNotificationService(
                new RecordingNotificationRepository());

        assertTrue(service.sendMail("u-1", "主题", "内容"));
        assertFalse(service.sendMail(null, "主题", "内容"));
        assertFalse(service.sendMail(" ", "主题", "内容"));
    }

    private static final class RecordingNotificationRepository implements NotificationRepository {

        private final List<Notification> saved = new ArrayList<>();

        @Override
        public String save(Notification notification) {
            saved.add(notification);
            return "notification-" + saved.size();
        }

        @Override
        public Optional<Notification> findById(String notificationId) {
            return saved.stream()
                    .filter(notification -> notificationId.equals(notification.notificationId()))
                    .findFirst();
        }

        @Override
        public PageResult<Notification> find(String receiverId, Boolean read, int page, int size) {
            List<Notification> matched = saved.stream()
                    .filter(notification -> receiverId.equals(notification.receiverId()))
                    .toList();
            return new PageResult<>(matched, matched.size(), page, size);
        }

        @Override
        public void markRead(String notificationId) {
            // 单元测试不涉及读状态变更
        }
    }
}
