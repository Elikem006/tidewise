package com.tidewise.momo;

import com.tidewise.common.TideWiseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MoMoConfig {

    private static final Logger log = LoggerFactory.getLogger(MoMoConfig.class);

    @Bean
    public MoMoGateway moMoGateway(TideWiseProperties props) {
        TideWiseProperties.Momo m = props.momo();
        if (m != null && m.mode() != null && m.mode().startsWith("mtn")
                && m.collectionSubscriptionKey() != null && !m.collectionSubscriptionKey().isBlank()) {
            log.info("MoMo: MTN Open API ({})", m.environment());
            return new MtnMoMoGateway(m);
        }
        long secs = m == null ? 4 : m.simulatedApprovalSeconds();
        log.info("MoMo: simulated (approves after {}s; numbers ending 000 decline)", secs);
        return new SimulatedMoMoGateway(secs);
    }
}
