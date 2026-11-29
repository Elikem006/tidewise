package com.tidewise.repo;

import com.tidewise.domain.Trader;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TraderRepository extends JpaRepository<Trader, Long> {
    Optional<Trader> findByPhone(String phone);
    boolean existsByPhone(String phone);
    List<Trader> findByCollectorIdAndActiveTrueOrderByNameAsc(Long collectorId);
    long countByCollectorIdAndActiveTrue(Long collectorId);
}
