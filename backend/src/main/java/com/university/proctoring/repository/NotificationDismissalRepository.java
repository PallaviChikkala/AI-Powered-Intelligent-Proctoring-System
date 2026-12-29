package com.university.proctoring.repository;

import com.university.proctoring.entity.NotificationDismissal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Set;

public interface NotificationDismissalRepository extends JpaRepository<NotificationDismissal, Long> {
    @Query("SELECT d.notificationId FROM NotificationDismissal d WHERE LOWER(d.userEmail) = LOWER(:email)")
    Set<Long> findDismissedIdsByUserEmail(@Param("email") String email);
}
