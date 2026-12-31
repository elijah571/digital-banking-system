package org.elibanking.walletservice.enquiry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public interface NameEnquiryRepository extends JpaRepository<NameEnquiry, String> {

    int deleteByExpiresAtBefore(Instant time);
}
