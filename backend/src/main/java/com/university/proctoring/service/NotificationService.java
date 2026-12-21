package com.university.proctoring.service;

import com.university.proctoring.dto.NotificationDto;
import com.university.proctoring.entity.Notification;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.NotificationRepository;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public NotificationService(NotificationRepository notificationRepository, SimpMessagingTemplate messagingTemplate) {
        this.notificationRepository = notificationRepository;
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
        return notificationRepository.findForPortal(RecipientType.STUDENT, studentId)
                .stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<NotificationDto.Response> getForAdmin() {
        return notificationRepository.findForPortal(RecipientType.ADMIN, null)
                .stream().map(this::toDto).toList();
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
