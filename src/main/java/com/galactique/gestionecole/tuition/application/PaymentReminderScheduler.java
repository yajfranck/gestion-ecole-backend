package com.galactique.gestionecole.tuition.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;

@Component
public class PaymentReminderScheduler {
    private static final Logger logger=LoggerFactory.getLogger(PaymentReminderScheduler.class);
    private final PaymentScheduleRepository repository;
    private final PaymentReminderService service;
    public PaymentReminderScheduler(PaymentScheduleRepository repository,PaymentReminderService service) { this.repository=repository;this.service=service; }
    @Scheduled(fixedDelayString="${app.tuition.reminders.interval-ms:3600000}",initialDelayString="${app.tuition.reminders.initial-delay-ms:60000}")
    public void generate() {
        for(var settings:repository.enabledReminders()) {
            try { service.generate(settings.establishmentId()); }
            catch(RuntimeException exception) { logger.error("Payment reminders failed for establishment {}",settings.establishmentId(),exception); }
        }
    }
}
