package org.elibanking.transactionservice.repository;

import org.elibanking.transactionservice.entity.Transaction;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
@Repository
public interface TransactionRepository extends JpaRepository<Transaction, String>, JpaSpecificationExecutor<Transaction> {
    /** What the account sent, in any status, and what it received. Money that did not arrive is not shown to the receiver. */
    @Query("""
            SELECT t FROM Transaction t
            WHERE t.senderAccountNumber = :account
               OR (t.receiverAccountNumber = :account
                   AND t.status = org.elibanking.transactionservice.entity.TransactionStatus.COMPLETED)
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    List<Transaction> findHistory(@Param("account") String accountNumber, Pageable newest);

    /** The newest 1000, so one busy account cannot fill the memory. The statement has all of them, page by page. */
    default List<Transaction> findHistory(String accountNumber) {
        return findHistory(accountNumber, PageRequest.of(0, 1000));
    }

    /**
     * First page of the admin "all transactions" list, bounded by {@code pageable}. Stable order: newest first,
     * id as tie-break. Issue 15: replaces the unbounded findAll.
     */
    @Query("SELECT t FROM Transaction t ORDER BY t.createdAt DESC, t.id DESC")
    List<Transaction> findFirstPage(Pageable pageable);

    /** Next keyset page: transactions strictly older than the cursor {@code (createdAt, id)}, same stable order. */
    @Query("""
            SELECT t FROM Transaction t
            WHERE t.createdAt < :cursorCreatedAt
               OR (t.createdAt = :cursorCreatedAt AND t.id < :cursorId)
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    List<Transaction> findPageAfter(@Param("cursorCreatedAt") LocalDateTime cursorCreatedAt,
                                    @Param("cursorId") String cursorId,
                                    Pageable pageable);

    List<Transaction> findTop50ByStatusAndHeldAtIsNullAndCreatedAtBefore(
            org.elibanking.transactionservice.entity.TransactionStatus status, java.time.LocalDateTime cutoff);

    List<Transaction> findTop50ByStatusAndCreatedAtBefore(
            org.elibanking.transactionservice.entity.TransactionStatus status, java.time.LocalDateTime cutoff);

    List<Transaction> findTop50ByStatusInAndFinalClaimedAtBefore(
            List<org.elibanking.transactionservice.entity.TransactionStatus> statuses, LocalDateTime cutoff);

    @Query(value = "SELECT * FROM transactions WHERE status='PENDING_VERIFICATION' AND COALESCE(verification_started_at, created_at) < :cutoff ORDER BY created_at LIMIT 50", nativeQuery = true)
    List<Transaction> findExpiredVerifications(@Param("cutoff") LocalDateTime cutoff);

}
