package com.tidewise.sms;

import com.tidewise.domain.SmsMessage;
import com.tidewise.repo.SmsMessageRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Stores the message, then sends it in the background only after the surrounding
 * database transaction commits — so a receipt is never texted for a payment that rolled back,
 * and a slow SMS provider never slows down the collector's app.
 */
@Service
public class SmsService {

    private final SmsMessageRepository repo;
    private final SmsGateway gateway;
    private final ApplicationEventPublisher events;

    public SmsService(SmsMessageRepository repo, SmsGateway gateway, ApplicationEventPublisher events) {
        this.repo = repo;
        this.gateway = gateway;
        this.events = events;
    }

    public SmsMessage queue(String toE164, String kind, String body) {
        SmsMessage m = new SmsMessage();
        m.setTo(toE164);
        m.setKind(kind);
        m.setBody(body);
        m = repo.save(m);
        events.publishEvent(new SmsQueuedEvent(m.getId()));
        return m;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onQueued(SmsQueuedEvent e) {
        repo.findById(e.smsId()).ifPresent(m -> {
            SmsGateway.Result r = gateway.send(m.getTo(), m.getBody());
            if (r.simulated()) m.setStatus(SmsMessage.Status.SIMULATED);
            else m.setStatus(r.delivered() ? SmsMessage.Status.SENT : SmsMessage.Status.FAILED);
            m.setProviderMessageId(r.providerMessageId());
            m.setProviderError(r.error());
            repo.save(m);
        });
    }
}
