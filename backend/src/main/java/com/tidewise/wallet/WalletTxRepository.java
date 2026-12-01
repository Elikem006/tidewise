package com.tidewise.wallet;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface WalletTxRepository extends JpaRepository<WalletTx, Long> {

    List<WalletTx> findByWalletIdOrderByIdDesc(Long walletId, Pageable page);

    boolean existsByReceipt(String receipt);

    @Query("select coalesce(sum(t.amount), 0) from WalletTx t "
            + "where t.wallet.id = :walletId and t.type in :types and t.createdAt >= :since")
    BigDecimal sumSince(@Param("walletId") Long walletId, @Param("types") Collection<WalletTx.Type> types,
                        @Param("since") Instant since);
}
