package com.tidewise.web;

import com.tidewise.common.ApiException;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.SmsMessage;
import com.tidewise.repo.SmsMessageRepository;
import com.tidewise.service.Views;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Demo helpers for the pitch: the SMS outbox (so judges can see receipts arrive even without
 * a real phone or an SMS provider). Disabled unless tidewise.demo.enabled=true.
 */
@RestController
public class DemoController {

    private final SmsMessageRepository sms;
    private final boolean enabled;

    public DemoController(SmsMessageRepository sms, TideWiseProperties props) {
        this.sms = sms;
        this.enabled = props.demo() != null && props.demo().enabled();
    }

    @GetMapping("/api/demo/sms")
    public List<Views.SmsView> outbox(@RequestParam(required = false) String phone) {
        if (!enabled) throw ApiException.notFound("Not found");
        List<SmsMessage> list = phone == null || phone.isBlank()
                ? sms.findTop50ByOrderByIdDesc()
                : sms.findTop20ByToOrderByIdDesc(PhoneNumbers.normalize(phone));
        return list.stream().map(m -> new Views.SmsView(m.getId(), PhoneNumbers.toLocal(m.getTo()), m.getKind(),
                m.getBody(), m.getStatus().name(), m.getCreatedAt())).toList();
    }
}
