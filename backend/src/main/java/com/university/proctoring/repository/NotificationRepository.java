package com.university.proctoring.repository;

import com.university.proctoring.entity.Notification;
import com.university.proctoring.entity.enums.RecipientType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    @Query("""
        SELECT n FROM Notification n
        WHERE n.recipientType = 'ALL'
           OR (n.recipientType = :recipientType AND (:studentId IS NULL OR n.student.id = :studentId OR n.student IS NULL))
        ORDER BY n.createdAt DESC
    """)
    List<Notification> findForPortal(@Param("recipientType") RecipientType recipientType, @Param("studentId") Long studentId);
}
