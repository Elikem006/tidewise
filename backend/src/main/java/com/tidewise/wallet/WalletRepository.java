package com.tidewise.wallet;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByPhone(String phone);

    List<Wallet> findAllByOrderByIdAsc();

    /** Id only, so a write can load the row for the first time under its lock (never a stale copy). */
    @Query("select w.id from Wallet w where w.phone = :phone")
    Optional<Long> findIdByPhone(@Param("phone") String phone);

    /** Row lock for the length of the transaction, so two payments at once can't both spend the same cedis. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.id = :id")
    Optional<Wallet> lockById(@Param("id") Long id);
}
