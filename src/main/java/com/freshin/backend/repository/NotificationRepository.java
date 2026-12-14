package com.freshin.backend.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.Notification;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query(
            value = "SELECT n FROM Notification n LEFT JOIN FETCH n.order o WHERE n.user.id = :userId ORDER BY n.createdAt DESC, n.id DESC",
            countQuery = "SELECT COUNT(n) FROM Notification n WHERE n.user.id = :userId"
    )
    Page<Notification> findByUserIdWithOrder(@Param("userId") Long userId, Pageable pageable);

    @Query(
            value = "SELECT n FROM Notification n LEFT JOIN FETCH n.order o WHERE n.user.id = :userId AND n.read = false ORDER BY n.createdAt DESC, n.id DESC",
            countQuery = "SELECT COUNT(n) FROM Notification n WHERE n.user.id = :userId AND n.read = false"
    )
    Page<Notification> findUnreadByUserIdWithOrder(@Param("userId") Long userId, Pageable pageable);

    long countByUserIdAndReadFalse(Long userId);

    @Query("SELECT n FROM Notification n LEFT JOIN FETCH n.order o WHERE n.id = :id AND n.user.id = :userId")
    Optional<Notification> findByIdAndUserIdWithOrder(@Param("id") Long id, @Param("userId") Long userId);

    boolean existsByEventKey(String eventKey);

    Optional<Notification> findByEventKey(String eventKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.read = true, n.readAt = :readAt WHERE n.user.id = :userId AND n.read = false")
    int markAllAsRead(@Param("userId") Long userId, @Param("readAt") LocalDateTime readAt);
}
