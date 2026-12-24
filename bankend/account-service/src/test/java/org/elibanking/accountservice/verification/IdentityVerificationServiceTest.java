package org.elibanking.accountservice.verification;

import org.elibanking.accountservice.entity.Account;
import org.elibanking.accountservice.entity.AccountStatus;
import org.elibanking.accountservice.entity.AccountTier;
import org.elibanking.accountservice.entity.AccountType;
import org.elibanking.accountservice.repository.AccountRepository;
import org.elibanking.accountservice.security.Caller;
import org.elibanking.accountservice.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IdentityVerificationServiceTest {

    private static final String IMAGE = Base64.getEncoder().encodeToString(
            new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x01, 0x02});
    private static final String WEBM_VIDEO = webmVideo();

    @Autowired
    private IdentityVerificationService verificationService;

    @Autowired
    private AccountRepository accountRepository;

    private Caller caller;

    @BeforeEach
    void createAccount() {
        String ownerId = "verification-" + UUID.randomUUID();
        caller = new Caller(ownerId, ownerId + "@example.test", "USER");
        Account account = new Account();
        account.setAccountNumber(String.format("%010d", Math.floorMod(UUID.randomUUID().hashCode(), 10_000_000_000L)));
        account.setOwnerId(ownerId);
        account.setAccountHolderName("Elijah Okafor");
        account.setEmail(ownerId + "@example.test");
        account.setPhone("080" + String.format("%08d", Math.floorMod(UUID.randomUUID().hashCode(), 100_000_000)));
        account.setAccountType(AccountType.SAVINGS);
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setAccountTier(AccountTier.STANDARD);
        account.setBalance(BigDecimal.ZERO);
        account.setDailyTransactionLimit(new BigDecimal("100000.00"));
        accountRepository.saveAndFlush(account);
    }

    /** This account has no ledger wallet, and every test class shares one database. Left behind, it fails the reconciliation tests. */
    @AfterEach
    void removeAccount() {
        accountRepository.deleteAll(accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(caller.userId()));
    }

    @Test
    void staffCannotApproveTheirOwnIdentity() {
        Caller self = new Caller(caller.userId(), "me@example.test", "ADMIN");
        org.junit.jupiter.api.Assertions.assertThrows(org.elibanking.accountservice.exception.AccountAccessDeniedException.class,
                () -> verificationService.review(self, caller.userId(), "IDENTITY", true, null));
    }

    @Test
    void anAuditorSeesTheReviewsButCannotDecide() {
        Caller auditor = new Caller("auditor-1", "auditor@example.test", "ROLE_AUDITOR",
                org.elibanking.common.security.AdminRbac.permissionsFor("ROLE_AUDITOR"));

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> verificationService.pendingReviews(auditor));
        org.junit.jupiter.api.Assertions.assertThrows(org.elibanking.accountservice.exception.AccountOperationException.class,
                () -> verificationService.review(auditor, caller.userId(), "IDENTITY", true, null));
        org.junit.jupiter.api.Assertions.assertThrows(org.elibanking.accountservice.exception.AccountOperationException.class,
                () -> verificationService.pendingReviews(caller));
    }

    @Test
    void aReviewOfAnUnknownCustomerIsNotFound() {
        Caller admin = new Caller("admin-1", "admin@example.test", "ADMIN");
        org.junit.jupiter.api.Assertions.assertThrows(org.elibanking.accountservice.exception.AccountNotFoundException.class,
                () -> verificationService.review(admin, "nobody", "IDENTITY", true, null));
    }

    @Test
    void documentIdentityVerificationSubmissionWaitsForManualReview() {
        VerificationStatusResponse result = verificationService.verifyIdentity(caller,
                new DocumentIdentityRequest("NIN_SLIP", IMAGE, WEBM_VIDEO, true));

        assertEquals("MANUAL", result.provider());
        assertEquals("PENDING_REVIEW", result.identityStatus());
        assertEquals("NIN_SLIP", result.documentType());
        assertNull(result.identityLivenessScore());
    }

    @Test
    void accountUpgradeSubmissionWaitsForManualReview() {
        VerificationStatusResponse result = verificationService.upgradeAccount(caller,
                new AccountUpgradeRequest("12345678901", "Elijah", "Okafor", "UTILITY_BILL",
                        "25 Main Street Lagos", IMAGE, WEBM_VIDEO, true));

        assertEquals("PENDING_REVIEW", result.accountUpgradeStatus());
        assertEquals("PENDING_REVIEW", result.addressStatus());
        assertEquals(AccountTier.STANDARD, result.accountTier());
        assertEquals(new BigDecimal("100000.00"), result.dailyTransactionLimit());
        assertEquals(AccountTier.STANDARD, accountRepository
                .findAllByOwnerIdOrderByCreatedAtDesc(caller.userId()).getFirst().getAccountTier());
    }

    private static String webmVideo() {
        byte[] bytes = new byte[1024];
        bytes[0] = 0x1a;
        bytes[1] = 0x45;
        bytes[2] = (byte) 0xdf;
        bytes[3] = (byte) 0xa3;
        return Base64.getEncoder().encodeToString(bytes);
    }
}
