package org.elibanking.transactionservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "transactions")
@Getter
@Setter
// Keep monetary amount out of toString/logs.
@ToString(exclude = {"amount"})
@AllArgsConstructor
@NoArgsConstructor
public class Transaction {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String senderAccountNumber;

    /** auth-service user id of the user who started the transfer. */
    @Column(name = "sender_user_id")
    private String senderUserId;

    @Column(nullable = false)
    private String receiverAccountNumber;

    /** Who owns the receiving account, to tell them about the money. Null for older transfers. */
    @Column(name = "receiver_user_id")
    private String receiverUserId;

    private String description;

    private String failureReason;

    @Column(name = "final_status")
    @Enumerated(EnumType.STRING)
    private TransactionStatus finalStatus;

    @Column(name = "final_reason")
    private String finalReason;

    @Column(name = "final_claimed_at")
    private LocalDateTime finalClaimedAt;

    @Column(name = "verification_started_at")
    private LocalDateTime verificationStartedAt;

    @Column(nullable = false)
    private String referenceNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @CreationTimestamp
    private LocalDateTime createdAt;


    private LocalDateTime completedAt;

    /** When the amount was held in TRANSFER_IN_FLIGHT (wallet-plan 3.4). Null until then; the recovery job holds those transfers. */
    private LocalDateTime heldAt;

    /**
     * Optimistic lock (wallet-plan section 4, slice 3c.1). Two writers that read the same version cannot both save, which
     * fixes the verify race: a second verify of the same transfer fails instead of completing it twice.
     */
    @Version
    private Long version;

    // Identity-based equality on the generated id only (not mutable fields such as version/status/amount),
    // so hashCode stays stable across persist/flush and the entity is safe in Sets/Maps.
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Transaction other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
