package org.elibanking.authservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** The newest code that a person got to confirm their email. Only its hash is stored. */
@Entity
@Table(name = "email_code")
@Getter
@Setter
@NoArgsConstructor
public class EmailCode {

    @Id
    private String userId;

    @Column(nullable = false, length = 100)
    private String codeHash;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private int triesLeft;

    @Column(nullable = false)
    private Instant sentAt;

    @Column(nullable = false)
    private Instant hourStartedAt;

    @Column(nullable = false)
    private int sentThisHour;
}
