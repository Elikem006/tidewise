package com.tidewise.web;

import com.tidewise.service.ShareService;
import com.tidewise.service.Views;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LenderController {

    public record OpenRequest(String code, String lenderName) {}

    private final ShareService shares;

    public LenderController(ShareService shares) {
        this.shares = shares;
    }

    /** A bank or MFI enters the 6-digit code the trader gave them. */
    @PostMapping("/api/lender/statement")
    public Views.LenderView open(@RequestBody OpenRequest req, HttpServletRequest http) {
        String fwd = http.getHeader("X-Forwarded-For");
        String ip = fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : http.getRemoteAddr();
        return shares.open(req.code(), req.lenderName(), ip);
    }
}
