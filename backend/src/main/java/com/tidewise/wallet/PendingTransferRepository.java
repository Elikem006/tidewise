package com.tidewise.wallet;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PendingTransferRepository extends JpaRepository<PendingTransfer, Long> {

    /** Locked so a release and a cancel can't both happen to the same send. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PendingTransfer p where p.id = :id")
    Optional<PendingTransfer> lockById(@Param("id") Long id);

    List<PendingTransfer> findByFromPhoneAndStatusOrderByCreatedAtAsc(String fromPhone, PendingTransfer.Status status);

    @Query("select p.id from PendingTransfer p where p.status = com.tidewise.wallet.PendingTransfer.Status.HELD "
            + "and p.releaseAt <= :now order by p.releaseAt")
    List<Long> dueIds(@Param("now") Instant now);
}
