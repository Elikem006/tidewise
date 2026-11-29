package com.tidewise.repo;

import com.tidewise.domain.Collector;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CollectorRepository extends JpaRepository<Collector, Long> {
    Optional<Collector> findByPhone(String phone);
    boolean existsByPhone(String phone);
}
