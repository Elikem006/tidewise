package com.tidewise.repo;

import com.tidewise.domain.ShareGrant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface ShareGrantRepository extends JpaRepository<ShareGrant, Long> {
    List<ShareGrant> findByCodeAndRevokedAtIsNullAndExpiresAtAfter(String code, Instant now);
    List<ShareGrant> findByTraderIdAndRevokedAtIsNullAndExpiresAtAfter(Long traderId, Instant now);
}
