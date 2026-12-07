package com.seii.legal.rule.impl;

import com.seii.legal.data.entity.Notification;
import com.seii.legal.data.repository.NotificationRepository;
import com.seii.legal.rule.notification.NotificationService;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;

@Component
public class DefaultNotificationService implements NotificationService {

    private final NotificationRepository notificationRepository;

    public DefaultNotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Override
    public String sendInApp(String receiverId, String content, String type) {
        return notificationRepository.save(new Notification(
                null, receiverId, content, type, LocalDateTime.now(), false));
    }

    @Override
    public boolean sendMail(String receiver, String subject, String content) {
        return receiver != null && !receiver.isBlank();
    }
}
