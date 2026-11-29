package com.tidewise.repo;

import com.tidewise.domain.LenderAccess;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LenderAccessRepository extends JpaRepository<LenderAccess, Long> {
    List<LenderAccess> findTop10ByGrantTraderIdOrderByViewedAtDesc(Long traderId);
}
