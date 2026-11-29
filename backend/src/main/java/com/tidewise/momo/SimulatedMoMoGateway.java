package com.tidewise.momo;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Offline MoMo for demos: every request is "approved" a few seconds after it is made,
 * except wallets whose number ends in 000, which always decline (to show the failure path).
 */
public class SimulatedMoMoGateway implements MoMoGateway {

    private record Pending(long createdAt, boolean willFail) {}

    private final Map<String, Pending> requests = new ConcurrentHashMap<>();
    private final long approvalMillis;

    public SimulatedMoMoGateway(long approvalSeconds) {
        this.approvalMillis = Math.max(0, approvalSeconds) * 1000;
    }

    @Override
    public String requestToPay(String msisdn, BigDecimal amount, String note, String referenceId) {
        requests.put(referenceId, new Pending(System.currentTimeMillis(), msisdn.endsWith("000")));
        return referenceId;
    }

    @Override
    public Status paymentStatus(String referenceId) {
        return statusOf(referenceId);
    }

    @Override
    public String transfer(String msisdn, BigDecimal amount, String note, String referenceId) {
        return requestToPay(msisdn, amount, note, referenceId);
    }

    @Override
    public Status transferStatus(String referenceId) {
        return statusOf(referenceId);
    }

    private Status statusOf(String ref) {
        Pending p = requests.get(ref);
        if (p == null) return Status.FAILED; // unknown (e.g. server restarted mid-request)
        if (System.currentTimeMillis() - p.createdAt() < approvalMillis) return Status.PENDING;
        return p.willFail() ? Status.FAILED : Status.SUCCESSFUL;
    }

    @Override
    public String mode() {
        return "simulated";
    }
}
