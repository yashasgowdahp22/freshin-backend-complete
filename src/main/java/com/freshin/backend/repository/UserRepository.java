
package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByMobile(String mobile);

    @Query("SELECT u FROM User u WHERE LOWER(u.email) = LOWER(:identifier) OR u.mobile = :identifier")
    Optional<User> findByEmailOrMobile(@Param("identifier") String identifier);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByMobile(String mobile);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, Long id);

    boolean existsByMobileAndIdNot(String mobile, Long id);

    @Query("SELECT DISTINCT u FROM User u JOIN UserRole ur ON ur.user = u JOIN ur.role r WHERE UPPER(r.name) = UPPER(:roleName) ORDER BY u.updatedAt DESC")
    List<User> findByRoleName(@Param("roleName") String roleName);

    @Query("SELECT COUNT(DISTINCT u.id) FROM User u JOIN UserRole ur ON ur.user = u JOIN ur.role r WHERE UPPER(r.name) = UPPER(:roleName)")
    long countByRoleName(@Param("roleName") String roleName);
}
