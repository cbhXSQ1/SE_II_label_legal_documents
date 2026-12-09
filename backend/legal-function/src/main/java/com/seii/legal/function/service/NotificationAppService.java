package com.seii.legal.function.service;

import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Notification;
import com.seii.legal.data.repository.NotificationRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.function.dto.notification.ReadNotificationCommand;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationAppService {

    private final SessionRepository sessionRepository;
    private final NotificationRepository notificationRepository;

    public NotificationAppService(
            SessionRepository sessionRepository,
            NotificationRepository notificationRepository) {
        this.sessionRepository = sessionRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<Notification>> list(String credential, Boolean read, Integer page, Integer size) {
        LoginUser user = currentUser(credential);
        int safePage = PageResult.normalizePage(page);
        int safeSize = PageResult.normalizeSize(size);
        return AppResult.ok(notificationRepository.find(user.accountId(), read, safePage, safeSize));
    }

    @Transactional
    public AppResult<Void> markRead(String credential, ReadNotificationCommand command) {
        LoginUser user = currentUser(credential);
        if (command == null || command.notificationId() == null || command.notificationId().isBlank()) {
            return AppResult.fail("通知不存在");
        }
        Optional<Notification> found = notificationRepository.findById(command.notificationId());
        if (found.isEmpty()) {
            return AppResult.fail("通知不存在");
        }
        Notification notification = found.get();
        if (!user.accountId().equals(notification.receiverId())) {
            return AppResult.fail("无权操作该通知");
        }
        notificationRepository.markRead(notification.notificationId());
        return AppResult.ok(null);
    }

    private LoginUser currentUser(String credential) {
        return sessionRepository.findByCredential(credential)
                .orElseThrow(() -> new AuthException("登录已失效，请重新登录"));
    }
}
