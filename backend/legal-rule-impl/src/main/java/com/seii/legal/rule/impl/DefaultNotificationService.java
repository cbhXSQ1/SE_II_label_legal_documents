package com.seii.legal.rule.impl;

import com.seii.legal.rule.notification.NotificationService;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class DefaultNotificationService implements NotificationService {

    public DefaultNotificationService() {
    }

    @Override
    public String sendInApp(String receiverId, String content, String type) {
        return UUID.randomUUID().toString();
    }

    @Override
    public boolean sendMail(String receiver, String subject, String content) {
        return receiver != null && !receiver.isBlank();
    }
}
