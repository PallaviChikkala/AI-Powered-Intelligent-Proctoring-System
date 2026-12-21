package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import java.time.LocalDateTime;

public class NotificationDto {

    public static class Response {
        private Long id;
        private RecipientType recipientType;
        private Long studentId;
        private String title;
        private String message;
        private NotificationCategory category;
        private Boolean isRead;
        private LocalDateTime createdAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public RecipientType getRecipientType() { return recipientType; }
        public void setRecipientType(RecipientType recipientType) { this.recipientType = recipientType; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public NotificationCategory getCategory() { return category; }
        public void setCategory(NotificationCategory category) { this.category = category; }
        public Boolean getIsRead() { return isRead; }
        public void setIsRead(Boolean isRead) { this.isRead = isRead; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }
}
