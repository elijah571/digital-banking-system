package org.elibanking.accountservice.repository;

import org.elibanking.accountservice.entity.Account;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface AccountRepository extends JpaRepository<Account, String>, JpaSpecificationExecutor<Account> {
    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    boolean existsByAccountNumber(String accountNumber);


    Optional<Account> findByAccountNumber(String accountNumber);

    List<Account> findAllByOwnerIdOrderByCreatedAtDesc(String ownerId);

    /**
     * First page of the admin "all accounts" list, bounded by {@code pageable} (which also carries the limit).
     * Stable order: newest first, id as tie-break. Issue 15: replaces the unbounded findAll.
     */
    @Query("SELECT a FROM Account a ORDER BY a.createdAt DESC, a.id DESC")
    List<Account> findFirstPage(Pageable pageable);

    /**
     * Next keyset page for the admin list: accounts strictly older than the cursor {@code (createdAt, id)}.
     * Same stable order as {@link #findFirstPage(Pageable)}.
     */
    @Query("""
            SELECT a FROM Account a
            WHERE a.createdAt < :cursorCreatedAt
               OR (a.createdAt = :cursorCreatedAt AND a.id < :cursorId)
            ORDER BY a.createdAt DESC, a.id DESC
            """)
    List<Account> findPageAfter(@Param("cursorCreatedAt") LocalDateTime cursorCreatedAt,
                                @Param("cursorId") String cursorId,
                                Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Account a SET a.accountHolderName = :name WHERE a.ownerId = :ownerId")
    int renameHolder(@Param("ownerId") String ownerId, @Param("name") String name);

    @Modifying
    @Query(value = """
            UPDATE accounts
            SET account_tier = 'VERIFIED',
                daily_transaction_limit = GREATEST(daily_transaction_limit, :dailyLimit),
                updated_at = CURRENT_TIMESTAMP(6)
            WHERE owner_id = :ownerId
            """, nativeQuery = true)
    int upgradeOwnedAccounts(@Param("ownerId") String ownerId, @Param("dailyLimit") BigDecimal dailyLimit);
}
