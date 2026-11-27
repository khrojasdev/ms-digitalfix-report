package cl.duoc.digitalfix.report.config;

import cl.duoc.digitalfix.report.streaming.PropiedadesKafka;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/** Panel en vivo y detector de SLA: funcionan con o sin Kafka. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(PropiedadesKafka.class)
public class EnVivoConfig {

    /** Reloj inyectable: las pruebas lo fijan para simular el paso del tiempo. */
    @Bean
    @ConditionalOnMissingBean
    public Clock reloj() {
        return Clock.systemUTC();
    }
}
