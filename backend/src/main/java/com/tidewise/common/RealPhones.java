package com.tidewise.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The guard for a real phone line (REAL_PHONES). The sample wallets have made-up numbers that may belong to real
 * people, so on a real line (Twilio, or Africa's Talking live) nothing is ever called or texted unless it is listed.
 *
 * Format: {@code REAL_PHONES=0245100001=+233XXXXXXXXX[,<sample>=<real>...]}. A ring or SMS for the sample number
 * goes to the real phone, and a call from the real phone is that sample wallet. Empty (the default): nobody.
 *
 * The real number lives only in the environment (the local start script), never in the repo or a log line.
 */
@Component
public class RealPhones {

    private final Map<String, String> sampleToReal = new HashMap<>();
    private final Map<String, String> realToSample = new HashMap<>();

    public RealPhones(@Value("${tidewise.real-phones:}") String spec) {
        if (spec == null || spec.isBlank()) return;
        for (String pair : spec.split(",")) {
            if (pair.isBlank()) continue;
            String[] p = pair.split("=");
            String sample = p.length == 2 ? PhoneNumbers.tryNormalize(p[0]) : null;
            String real = p.length == 2 ? PhoneNumbers.tryNormalize(p[1]) : null;
            if (sample == null || real == null) {
                // never echo the entry: it holds a real number
                throw new IllegalArgumentException("REAL_PHONES: each entry must be <sample>=<real>, both Ghana numbers");
            }
            sampleToReal.put(sample, real);
            realToSample.put(real, sample);
        }
    }

    /** The real phone to call or text for this sample number, if it is listed. */
    public Optional<String> toReal(String number) {
        String e164 = PhoneNumbers.tryNormalize(number);
        return e164 == null ? Optional.empty() : Optional.ofNullable(sampleToReal.get(e164));
    }

    /** The sample wallet this real phone stands for, if it is listed. */
    public Optional<String> toSample(String number) {
        String e164 = PhoneNumbers.tryNormalize(number);
        return e164 == null ? Optional.empty() : Optional.ofNullable(realToSample.get(e164));
    }

    public int size() {
        return sampleToReal.size();
    }
}
