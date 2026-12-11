package org.elibanking.paymentservice.entity;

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
@Table(name = "payments")
@Getter
@Setter
// Keep monetary amount out of toString/logs.
@ToString(exclude = {"amount"})
@NoArgsConstructor
@AllArgsConstructor
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    private String stripePaymentIntentId;
    private String stripeChargeId;

    @Column(nullable = false)
    private String accountNumber;
    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    private String currency;
    @Enumerated(EnumType.STRING)
    private PaymentStatus status;

    private String description;

    private String failureReason;
    @CreationTimestamp
    private LocalDateTime createdAt;
    @UpdateTimestamp
    private LocalDateTime updatedAt;

    // Identity-based equality on the generated id only, so hashCode is stable across persist/flush.
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Payment other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
