package com.galactique.gestionecole.tuition.infrastructure.persistence;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class PaymentScheduleConfiguration {
    @Bean public Clock financialClock() { return Clock.systemUTC(); }
}
