package org.elibanking.accountservice.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "accounts")
@Getter
@Setter
// Never let an entity toString() leak PII or balances into logs.
@ToString(exclude = {"accountHolderName", "email", "phone", "balance", "dailyTransactionLimit"})
@AllArgsConstructor
@NoArgsConstructor
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false, unique = true)
    private String accountNumber;

    /** auth-service user id of the owner (null for accounts created before authentication existed). */
    @Column(name = "owner_id")
    private String ownerId;

    @Column(nullable = false)
    private String accountHolderName;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false, unique = true)
    private String phone;

    @Enumerated(EnumType.STRING) // <-- Fixed: Changed from @Generated to @Enumerated
    @Column(nullable = false)
    private AccountType accountType;

    @Enumerated(EnumType.STRING) // <-- Fixed: Changed from @Generated to @Enumerated
    @Column(nullable = false)
    private AccountStatus accountStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_tier", nullable = false)
    private AccountTier accountTier = AccountTier.STANDARD;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal balance;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal dailyTransactionLimit;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    // Identity-based equality on the generated id only (not mutable business fields), so hashCode is stable
    // across persist/flush and entities behave correctly in Sets/Maps. Transient (unsaved) instances are
    // equal only by reference.
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Account other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
