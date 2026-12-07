package com.seii.legal.data.mysql;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.Notification;
import com.seii.legal.data.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcNotificationRepository implements NotificationRepository {
    private final JdbcTemplate jdbc;

    public JdbcNotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Notification> NOTIFICATION = (rs, index) -> new Notification(
            rs.getString("notification_id"), rs.getString("receiver_id"), rs.getString("content"),
            rs.getString("type"), rs.getObject("sent_at", LocalDateTime.class),
            rs.getBoolean("is_read"));

    @Override
    public String save(Notification notification) {
        String id = JdbcRows.id(notification.notificationId());
        jdbc.update("""
            INSERT INTO inbox_notification (notification_id, receiver_id, content, type, sent_at, is_read)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
                id,
                notification.receiverId(),
                notification.content(),
                notification.type(),
                notification.sentAt(),
                notification.read());
        return id;
    }

    @Override
    public Optional<Notification> findById(String notificationId) {
        return jdbc.query("SELECT * FROM inbox_notification WHERE notification_id = ?",
                NOTIFICATION, notificationId).stream().findFirst();
    }

    @Override
    public PageResult<Notification> find(String receiverId, Boolean read, int page, int size) {
        return JdbcRows.page(jdbc, NOTIFICATION, "inbox_notification WHERE receiver_id = ? AND (? IS NULL OR is_read = ?)",
                "sent_at DESC, notification_id", page, size, receiverId, read, read);
    }

    @Override
    public void markRead(String notificationId) {
        jdbc.update("UPDATE inbox_notification SET is_read = TRUE WHERE notification_id = ?", notificationId);
    }
}
