package com.tidewise.repo;

import com.tidewise.domain.Payout;
import com.tidewise.domain.TxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PayoutRepository extends JpaRepository<Payout, Long> {
    Optional<Payout> findByCycleId(Long cycleId);
    Optional<Payout> findByMomoReferenceId(String ref);
    List<Payout> findByTraderIdOrderByCreatedAtAsc(Long traderId);
    List<Payout> findByStatusAndCreatedAtBefore(TxStatus status, Instant before);
}
