package com.tidewise.repo;

import com.tidewise.domain.CycleStatus;
import com.tidewise.domain.SavingsCycle;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SavingsCycleRepository extends JpaRepository<SavingsCycle, Long> {
    Optional<SavingsCycle> findFirstByTraderIdAndStatusOrderByStartDateDesc(Long traderId, CycleStatus status);
    List<SavingsCycle> findByTraderIdAndStatusOrderByStartDateAsc(Long traderId, CycleStatus status);
    List<SavingsCycle> findByTraderIdOrderByStartDateAsc(Long traderId);
    long countByTraderIdAndStatus(Long traderId, CycleStatus status);
}
