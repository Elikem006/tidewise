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

    List<WalletTx> findByWalletIdAndTypeAndAnnouncedFalseOrderByIdAsc(Long walletId, WalletTx.Type type);

    @Query("select coalesce(sum(t.amount), 0) from WalletTx t "
            + "where t.wallet.id = :walletId and t.type in :types and t.createdAt >= :since")
    BigDecimal sumSince(@Param("walletId") Long walletId, @Param("types") Collection<WalletTx.Type> types,
                        @Param("since") Instant since);

    /** Held sends since a time that were not cancelled: they count against the daily limit. */
    @Query("select coalesce(sum(t.amount), 0) from WalletTx t, PendingTransfer p "
            + "where t.transferId = p.id and t.wallet.id = :walletId "
            + "and t.type = com.tidewise.wallet.WalletTx.Type.SEND_HELD "
            + "and p.status <> com.tidewise.wallet.PendingTransfer.Status.CANCELLED and t.createdAt >= :since")
    BigDecimal sumHeldSince(@Param("walletId") Long walletId, @Param("since") Instant since);
}
