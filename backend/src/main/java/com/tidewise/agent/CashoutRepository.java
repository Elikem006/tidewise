package com.tidewise.agent;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CashoutRepository extends JpaRepository<CashoutRequest, Long> {

    List<CashoutRequest> findByCustomerPhoneAndStatus(String customerPhone, CashoutRequest.Status status);

    /** Locked so a double "1" or a late expiry can't approve the same request twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CashoutRequest r where r.id = :id")
    Optional<CashoutRequest> lockById(@Param("id") Long id);
}
