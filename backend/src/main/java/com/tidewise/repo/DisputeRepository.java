package com.tidewise.repo;

import com.tidewise.domain.Dispute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface DisputeRepository extends JpaRepository<Dispute, Long> {

    long countByTraderIdAndStatus(Long traderId, Dispute.Status status);

    long countByTraderId(Long traderId);

    Optional<Dispute> findFirstByPaymentIdAndStatus(Long contributionId, Dispute.Status status);

    List<Dispute> findByCollectorIdOrderByCreatedAtDesc(Long collectorId);

    List<Dispute> findByCollectorIdAndTraderIdOrderByCreatedAtDesc(Long collectorId, Long traderId);

    /** Payments that are currently disputed: left out of the score until resolved. */
    @Query("select d.payment.id from Dispute d where d.trader.id = :traderId and d.status = com.tidewise.domain.Dispute.Status.OPEN")
    Set<Long> openPaymentIds(@Param("traderId") Long traderId);
}
