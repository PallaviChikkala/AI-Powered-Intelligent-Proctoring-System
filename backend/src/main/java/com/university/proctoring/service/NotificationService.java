package com.university.proctoring.service;

import com.university.proctoring.dto.NotificationDto;
import com.university.proctoring.entity.Notification;
import com.university.proctoring.entity.NotificationDismissal;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.NotificationDismissalRepository;
import com.university.proctoring.repository.NotificationRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationDismissalRepository dismissalRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationDismissalRepository dismissalRepository,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.notificationRepository = notificationRepository;
        this.dismissalRepository = dismissalRepository;
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public NotificationDto.Response send(
            RecipientType recipientType,
            Student student,
            String title,
            String message,
            NotificationCategory category
    ) {
        Notification notification = new Notification();
        notification.setRecipientType(recipientType);
        notification.setStudent(student);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setCategory(category);
        Notification saved = notificationRepository.save(notification);
        NotificationDto.Response dto = toDto(saved);
        messagingTemplate.convertAndSend("/topic/notifications", dto);
        return dto;
    }

    @Transactional(readOnly = true)
    public List<NotificationDto.Response> getForStudent(Long studentId) {
        Set<Long> dismissed = currentDismissedIds();
        return notificationRepository.findForPortal(RecipientType.STUDENT, studentId)
                .stream()
                .filter(n -> !dismissed.contains(n.getId()))
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationDto.Response> getForAdmin() {
        Set<Long> dismissed = currentDismissedIds();
        return notificationRepository.findForPortal(RecipientType.ADMIN, null)
                .stream()
                .filter(n -> !dismissed.contains(n.getId()))
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public int clearForStudent(Long studentId) {
        String userEmail = resolveCurrentEmail();
        List<Notification> visible = notificationRepository.findForPortal(RecipientType.STUDENT, studentId);
        return dismissAllForUser(visible, userEmail);
    }

    @Transactional
    public int clearForAdmin() {
        String userEmail = resolveCurrentEmail();
        List<Notification> visible = notificationRepository.findForPortal(RecipientType.ADMIN, null);
        return dismissAllForUser(visible, userEmail);
    }

    private Set<Long> currentDismissedIds() {
        return SecurityUtils.getCurrentUser()
                .map(AuthenticatedUser::email)
                .filter(e -> e != null && !e.isBlank())
                .map(dismissalRepository::findDismissedIdsByUserEmail)
                .orElse(Set.of());
    }

    private String resolveCurrentEmail() {
        return SecurityUtils.getCurrentUser()
                .map(AuthenticatedUser::email)
                .filter(e -> e != null && !e.isBlank())
                .map(String::toLowerCase)
                .orElseThrow(() -> new com.university.proctoring.exception.ForbiddenException("Authentication required."));
    }

    private int dismissAllForUser(List<Notification> notifications, String userEmail) {
        Set<Long> alreadyDismissed = dismissalRepository.findDismissedIdsByUserEmail(userEmail);
        int added = 0;
        for (Notification n : notifications) {
            if (!alreadyDismissed.contains(n.getId())) {
                NotificationDismissal d = new NotificationDismissal();
                d.setNotificationId(n.getId());
                d.setUserEmail(userEmail);
                dismissalRepository.save(d);
                added++;
            }
        }
        return added;
    }

    @Transactional
    public NotificationDto.Response markAsRead(Long notificationId) {
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + notificationId));
        notification.setIsRead(true);
        return toDto(notificationRepository.save(notification));
    }

    public NotificationDto.Response toDto(Notification n) {
        NotificationDto.Response dto = new NotificationDto.Response();
        dto.setId(n.getId());
        dto.setRecipientType(n.getRecipientType());
        dto.setStudentId(n.getStudent() != null ? n.getStudent().getId() : null);
        dto.setTitle(n.getTitle());
        dto.setMessage(n.getMessage());
        dto.setCategory(n.getCategory());
        dto.setIsRead(n.getIsRead());
        dto.setCreatedAt(n.getCreatedAt());
        return dto;
    }
}
