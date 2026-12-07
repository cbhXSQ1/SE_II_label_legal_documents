package com.seii.legal.function.dto.student;

import java.time.LocalDateTime;

/**
 * 确认已读/上报材料学习记录。studentId 由服务端按登录身份确定。
 */
public record MaterialReadCommand(
        String studentId,
        String materialId,
        LocalDateTime readAt,
        Integer durationSeconds,
        Integer duration
) {
    public int resolvedDuration() {
        Integer value = durationSeconds != null ? durationSeconds : duration;
        return value == null ? 0 : Math.max(0, value);
    }
}
