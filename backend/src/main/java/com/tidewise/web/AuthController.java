package com.tidewise.web;

import com.tidewise.security.CurrentCollector;
import com.tidewise.service.AuthService;
import com.tidewise.service.Views;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Views.AuthResponse register(@RequestBody AuthService.RegisterRequest req) {
        return auth.register(req);
    }

    @PostMapping("/api/auth/login")
    public Views.AuthResponse login(@RequestBody AuthService.LoginRequest req) {
        return auth.login(req);
    }

    @GetMapping("/api/me")
    public Views.CollectorView me() {
        return auth.me(CurrentCollector.id());
    }
}
