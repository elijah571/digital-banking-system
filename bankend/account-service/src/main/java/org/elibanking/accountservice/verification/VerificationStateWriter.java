package org.elibanking.accountservice.verification;

import lombok.RequiredArgsConstructor;
import org.elibanking.accountservice.audit.AuditLogWriter;
import org.elibanking.accountservice.exception.AccountNotFoundException;
import org.elibanking.accountservice.outbox.AccountActivityEvents;
import org.elibanking.accountservice.repository.AccountRepository;
import org.elibanking.common.web.RequestIdContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
@RequiredArgsConstructor
public class VerificationStateWriter {

    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final AccountActivityEvents activity;
    private final AuditLogWriter audit;
    private final PaperBox box;

    @Transactional
    public void submitManualIdentity(String ownerId, String documentType, String documentImage, String faceVideo) {
        jdbc.update("""
                INSERT INTO account_verification (owner_id, provider, identity_status, document_type,
                    identity_document_image, identity_face_video, identity_consent_at, identity_verified_at)
                VALUES (?, 'MANUAL', 'PENDING_REVIEW', ?, ?, ?, CURRENT_TIMESTAMP(6), NULL)
                ON DUPLICATE KEY UPDATE provider='MANUAL', identity_status='PENDING_REVIEW', document_type=VALUES(document_type),
                    identity_document_image=VALUES(identity_document_image), identity_face_video=VALUES(identity_face_video),
                    identity_consent_at=CURRENT_TIMESTAMP(6), identity_verified_at=NULL, review_reason=NULL,
                    reviewed_by=NULL, reviewed_at=NULL
                """, ownerId, documentType, box.lock(documentImage, ownerId, "identity_document_image"), box.lock(faceVideo, ownerId, "identity_face_video"));
        activity.record("IDENTITY_PENDING_REVIEW", ownerId, null, null, null);
    }

    @Transactional
    public void submitManualUpgrade(String ownerId, String bvnLastFour, String addressDocumentType,
                                    String addressDocument, String faceVideo, String firstName, String lastName,
                                    String residentialAddress) {
        jdbc.update("""
                INSERT INTO account_verification (owner_id, provider, upgrade_status, bvn_last_four,
                    address_document_type, address_status, upgrade_document_image, upgrade_face_video,
                    first_name, last_name, residential_address, upgrade_consent_at)
                VALUES (?, 'MANUAL', 'PENDING_REVIEW', ?, ?, 'PENDING_REVIEW', ?, ?, ?, ?, ?, CURRENT_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE provider='MANUAL', upgrade_status='PENDING_REVIEW', bvn_last_four=VALUES(bvn_last_four),
                    address_document_type=VALUES(address_document_type), address_status='PENDING_REVIEW',
                    upgrade_document_image=VALUES(upgrade_document_image), upgrade_face_video=VALUES(upgrade_face_video),
                    first_name=VALUES(first_name), last_name=VALUES(last_name), residential_address=VALUES(residential_address),
                    upgrade_consent_at=CURRENT_TIMESTAMP(6), account_upgraded_at=NULL, review_reason=NULL,
                    reviewed_by=NULL, reviewed_at=NULL
                """, ownerId, bvnLastFour, addressDocumentType, box.lock(addressDocument, ownerId, "upgrade_document_image"),
                box.lock(faceVideo, ownerId, "upgrade_face_video"), firstName, lastName, box.lock(residentialAddress, ownerId, "residential_address"));
        activity.record("UPGRADE_PENDING_REVIEW", ownerId, null, null, null);
    }

    /** The decision also deletes the papers: nobody needs them after it. */
    @Transactional
    public void review(String ownerId, String type, String status, String reason, String reviewer) {
        String column = "IDENTITY".equals(type) ? "identity_status" : "upgrade_status";
        String approvalTime = "VERIFIED".equals(status) ? "CURRENT_TIMESTAMP(6)" : "NULL";
        String update = "UPDATE account_verification SET " + column + "=?, review_reason=?, reviewed_by=?, reviewed_at=CURRENT_TIMESTAMP(6)"
                + ("UPGRADE".equals(type) ? ", address_status=?, address_verified_at=" + approvalTime + ", account_upgraded_at=" + approvalTime
                + ", upgrade_document_image=NULL, upgrade_face_video=NULL, residential_address=NULL"
                : ", identity_verified_at=" + approvalTime + ", identity_document_image=NULL, identity_face_video=NULL")
                + " WHERE owner_id=?";
        jdbc.update(update, "UPGRADE".equals(type) ? new Object[]{status, reason, reviewer, status, ownerId}
                : new Object[]{status, reason, reviewer, ownerId});
        String decision = ("UPGRADE".equals(type) ? "UPGRADE_" : "IDENTITY_") + status;
        audit.record(reviewer, "KYC_" + decision, "VERIFICATION", ownerId, RequestIdContext.current().orElse(null), null);
        activity.record(decision, ownerId, null, null, reason);
    }

    @Transactional
    public void identityResult(String ownerId, String status, String documentType, BigDecimal faceMatchScore,
                               BigDecimal livenessScore, boolean consentGranted) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO account_verification (
                    owner_id, provider, identity_status, document_type,
                    identity_face_match_score, identity_liveness_score,
                    identity_consent_at, identity_verified_at
                )
                VALUES (?, 'DOJAH', ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    provider = 'DOJAH',
                    identity_status = VALUES(identity_status),
                    document_type = VALUES(document_type),
                    identity_face_match_score = VALUES(identity_face_match_score),
                    identity_liveness_score = VALUES(identity_liveness_score),
                    identity_consent_at = VALUES(identity_consent_at),
                    identity_verified_at = VALUES(identity_verified_at)
                """, ownerId, status, documentType, faceMatchScore, livenessScore, consentGranted ? now : null,
                "VERIFIED".equals(status) ? now : null);
        activity.record("IDENTITY_" + status, ownerId, null, null, null);
    }

    @Transactional
    public void upgradeResult(String ownerId, String status, String bvnLastFour, String addressDocumentType,
                              String addressStatus, BigDecimal faceMatchScore, BigDecimal livenessScore,
                              boolean consentGranted, BigDecimal verifiedDailyLimit) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if ("VERIFIED".equals(status)) {
            int updated = accounts.upgradeOwnedAccounts(ownerId, verifiedDailyLimit);
            if (updated == 0) {
                throw new AccountNotFoundException("No account found for the authenticated user");
            }
        }

        jdbc.update("""
                INSERT INTO account_verification (
                    owner_id, provider, upgrade_status, bvn_last_four, address_document_type, address_status,
                    upgrade_face_match_score, upgrade_liveness_score, upgrade_consent_at, address_verified_at,
                    account_upgraded_at
                )
                VALUES (?, 'DOJAH', ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    provider = 'DOJAH',
                    upgrade_status = VALUES(upgrade_status),
                    bvn_last_four = VALUES(bvn_last_four),
                    address_document_type = VALUES(address_document_type),
                    address_status = VALUES(address_status),
                    upgrade_face_match_score = VALUES(upgrade_face_match_score),
                    upgrade_liveness_score = VALUES(upgrade_liveness_score),
                    upgrade_consent_at = VALUES(upgrade_consent_at),
                    address_verified_at = VALUES(address_verified_at),
                    account_upgraded_at = VALUES(account_upgraded_at)
                """, ownerId, status, bvnLastFour, addressDocumentType, addressStatus, faceMatchScore, livenessScore,
                consentGranted ? now : null, "VERIFIED".equals(addressStatus) ? now : null,
                "VERIFIED".equals(status) ? now : null);
        activity.record("UPGRADE_" + status, ownerId, null, null, null);
    }
}
