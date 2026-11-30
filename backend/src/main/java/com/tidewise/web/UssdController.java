package com.tidewise.web;

import com.tidewise.common.ApiException;
import com.tidewise.service.UssdService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Africa's Talking USSD callback. Point the AT service code's callback URL at
 * https://<your-host>/api/ussd. AT posts form fields and expects plain text back.
 *
 * AT shows whatever text comes back, so an error must never leave as the JSON error body (or a 500): the phone would
 * show a broken screen. Any failure ends the session with a short, polite "END" screen instead.
 */
@RestController
public class UssdController {

    private static final Logger log = LoggerFactory.getLogger(UssdController.class);
    static final String SORRY = "END Sorry, something went wrong. Nothing was changed. Please dial again.";

    private final UssdService ussd;

    public UssdController(UssdService ussd) {
        this.ussd = ussd;
    }

    @PostMapping(value = "/api/ussd", produces = MediaType.TEXT_PLAIN_VALUE)
    public String handle(@RequestParam(required = false) String sessionId,
                         @RequestParam(required = false) String serviceCode,
                         @RequestParam String phoneNumber,
                         @RequestParam(required = false, defaultValue = "") String text) {
        try {
            return ussd.handle(phoneNumber, text);
        } catch (ApiException e) {
            // Business errors carry a message that is safe to show the user.
            return "END " + e.getMessage();
        } catch (RuntimeException e) {
            // Never log the menu text: it can hold a PIN typed into the sharing menu.
            log.error("USSD request failed (session {})", sessionId, e);
            return SORRY;
        }
    }
}
