package com.seii.legal.function.controller;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Notification;
import com.seii.legal.function.dto.notification.ReadNotificationCommand;
import com.seii.legal.function.service.NotificationAppService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口：当前登录账号的通知列表与已读标记。
 */
@RestController
@RequestMapping("/app/notification")
public class NotificationController {

    private final NotificationAppService notificationAppService;

    public NotificationController(NotificationAppService notificationAppService) {
        this.notificationAppService = notificationAppService;
    }

    @GetMapping
    public AppResult<PageResult<Notification>> list(
            @RequestHeader(value = "Authorization", required = false) String credential,
            @RequestParam(required = false) Boolean read,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return notificationAppService.list(credential, read, page, size);
    }

    @PostMapping("/read")
    public AppResult<Void> read(
            @RequestHeader(value = "Authorization", required = false) String credential,
            @RequestBody ReadNotificationCommand command) {
        return notificationAppService.markRead(credential, command);
    }
}
