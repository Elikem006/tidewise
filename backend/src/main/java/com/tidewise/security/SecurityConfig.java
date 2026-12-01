package com.tidewise.security;

import com.tidewise.common.TideWiseProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
public class SecurityConfig {

    /** Routes anyone may call. Everything else under /api needs a collector token. */
    static final String[] PUBLIC = {
            "/api/health",
            "/api/auth/**",
            "/api/ussd",            // Africa's Talking calls this; it identifies the trader by phone number
            "/api/momo/callback/**", // MTN calls this; no JWT
            "/api/lender/**",       // consent is the 6-digit share code, rate-limited
            "/api/demo/**",         // DemoController refuses unless tidewise.demo.enabled=true
            "/api/voice/**",        // TideWise Voice: caller identified by her number; money always needs her PIN
            "/api/agent/**",        // PROTOTYPE agent screen: sample agents, no login; she approves on her phone
            "/", "/*.html", "/assets/**", "/favicon.ico", "/error"
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthFilter jwtFilter) throws Exception {
        http
                .csrf(c -> c.disable()) // stateless JWT API; no cookies
                .cors(c -> {})
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .authorizeHttpRequests(a -> a
                        .requestMatchers(PUBLIC).permitAll()
                        .requestMatchers("/api/**").hasRole("COLLECTOR")
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
                    res.setStatus(401);
                    res.setContentType("application/json");
                    res.getWriter().write("{\"success\":false,\"code\":\"UNAUTHORIZED\",\"error\":\"Please log in again.\"}");
                }))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(TideWiseProperties props) {
        CorsConfiguration cfg = new CorsConfiguration();
        String origins = props.cors() == null ? "*" : props.cors().allowedOrigins();
        List<String> list = Arrays.stream((origins == null || origins.isBlank() ? "*" : origins).split(","))
                .map(String::trim).toList();
        cfg.setAllowedOriginPatterns(list);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }
}
