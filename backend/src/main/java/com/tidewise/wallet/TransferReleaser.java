package com.tidewise.wallet;

import com.tidewise.common.PhoneNumbers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Releases held sends when their cooling-off wait is over. Each release runs in its own transaction
 * (through {@link WalletService}), so one failure doesn't stop the others.
 */
@Component
public class TransferReleaser {

    private static final Logger log = LoggerFactory.getLogger(TransferReleaser.class);

    private final WalletService wallets;
    private final PendingTransferRepository transfers;
    private final Clock clock;

    public TransferReleaser(WalletService wallets, PendingTransferRepository transfers, Clock clock) {
        this.wallets = wallets;
        this.transfers = transfers;
        this.clock = clock;
    }

    /** Every 10 seconds. Returns how many were released. */
    @Scheduled(fixedDelay = 10_000)
    public int releaseDue() {
        int n = 0;
        for (Long id : transfers.dueIds(clock.instant())) {
            try {
                if (wallets.release(id)) n++;
            } catch (RuntimeException e) {
                log.warn("Could not release held transfer {}: {}", id, e.getMessage());
            }
        }
        return n;
    }

    /** Demo only: release everything she has waiting now, so the stage doesn't wait 2 minutes. */
    public int releaseAllFor(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        int n = 0;
        for (PendingTransfer p : transfers.findByFromPhoneAndStatusOrderByCreatedAtAsc(e164, PendingTransfer.Status.HELD)) {
            if (wallets.release(p.getId())) n++;
        }
        return n;
    }
}
