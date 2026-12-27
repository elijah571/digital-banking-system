package org.elibanking.authservice.repository;

import jakarta.persistence.LockModeType;
import org.elibanking.authservice.entity.EmailCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface EmailCodeRepository extends JpaRepository<EmailCode, String> {

    /** Locks the row, so that tries at the same moment are counted one by one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from EmailCode c where c.userId = :userId")
    Optional<EmailCode> findLocked(String userId);
}
