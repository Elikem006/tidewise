package com.tidewise.web;

import com.tidewise.service.UssdService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Africa's Talking USSD callback. Point the AT service code's callback URL at
 * https://<your-host>/api/ussd. AT posts form fields and expects plain text back.
 */
@RestController
public class UssdController {

    private final UssdService ussd;

    public UssdController(UssdService ussd) {
        this.ussd = ussd;
    }

    @PostMapping(value = "/api/ussd", produces = MediaType.TEXT_PLAIN_VALUE)
    public String handle(@RequestParam(required = false) String sessionId,
                         @RequestParam(required = false) String serviceCode,
                         @RequestParam String phoneNumber,
                         @RequestParam(required = false, defaultValue = "") String text) {
        return ussd.handle(phoneNumber, text);
    }
}
