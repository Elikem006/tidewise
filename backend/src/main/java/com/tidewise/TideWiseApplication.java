package com.tidewise;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;

@SpringBootApplication
@EnableAsync
@EnableScheduling
@ConfigurationPropertiesScan
public class TideWiseApplication {

    /** Ghana runs on GMT all year (no daylight saving), so Africa/Accra == UTC+0. */
    public static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE));
        SpringApplication.run(TideWiseApplication.class, args);
    }

    /** Money always leaves the API with two decimals: 20.00, never 20.0. */
    @Bean
    public com.fasterxml.jackson.databind.Module moneyModule() {
        var m = new com.fasterxml.jackson.databind.module.SimpleModule("money");
        m.addSerializer(java.math.BigDecimal.class, new com.fasterxml.jackson.databind.JsonSerializer<>() {
            @Override
            public void serialize(java.math.BigDecimal v, com.fasterxml.jackson.core.JsonGenerator g,
                                  com.fasterxml.jackson.databind.SerializerProvider p) throws java.io.IOException {
                g.writeNumber(v.setScale(2, java.math.RoundingMode.HALF_UP));
            }
        });
        return m;
    }

    /** Injected everywhere "today" matters, so tests and the seeder can control time. */
    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
