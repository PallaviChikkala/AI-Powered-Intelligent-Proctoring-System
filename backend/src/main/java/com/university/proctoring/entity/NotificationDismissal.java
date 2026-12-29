package com.university.proctoring.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "notification_dismissals",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_notif_dismissal_user", columnNames = {"notification_id", "user_email"})
    },
    indexes = {
        @Index(name = "idx_notif_dismissal_email", columnList = "user_email")
    }
)
public class NotificationDismissal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notification_id", nullable = false)
    private Long notificationId;

    @Column(name = "user_email", nullable = false, length = 160)
    private String userEmail;

    @Column(name = "dismissed_at", nullable = false)
    private LocalDateTime dismissedAt;

    @PrePersist
    protected void onCreate() {
        if (this.dismissedAt == null) {
            this.dismissedAt = LocalDateTime.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getNotificationId() { return notificationId; }
    public void setNotificationId(Long notificationId) { this.notificationId = notificationId; }
    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }
    public LocalDateTime getDismissedAt() { return dismissedAt; }
    public void setDismissedAt(LocalDateTime dismissedAt) { this.dismissedAt = dismissedAt; }
}
