package com.galactique.gestionecole.tuition.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.galactique.gestionecole.notifications.application.GuardianNotice;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

@Service
public class PaymentReminderService {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final PaymentScheduleRepository repository;
    private final AcademicYearRepository years;
    private final EstablishmentRepository establishments;
    private final LicenseApplicationService licenses;
    private final Clock clock;
    private final org.springframework.context.ApplicationEventPublisher events;
    public PaymentReminderService(PaymentScheduleRepository repository,AcademicYearRepository years,
        EstablishmentRepository establishments,LicenseApplicationService licenses,Clock clock,org.springframework.context.ApplicationEventPublisher events) {
        this.events=events;
        this.repository=repository;this.years=years;this.establishments=establishments;this.licenses=licenses;this.clock=clock;
    }
    @Transactional public int generate(UUID school) {
        // Serialize workers across application instances; notification uniqueness is an additional safeguard.
        var establishment=establishments.findByIdForUpdate(school);
        var settings=repository.reminderSettings(school);
        if(establishment.isEmpty() || !establishment.get().enabled() || !settings.enabled()
            || !licenses.canAccessFeature(school,LicenseFeature.TUITION,clock.instant())) { return 0; }
        LocalDate today=LocalDate.now(clock.withZone(ZoneId.of(settings.zoneId())));
        int count=0;
        for(var year:years.findAllByEstablishmentId(school)) {
            for(int page=0;;page++) {
                var items=repository.installments(school,year.id(),new Filter(null,null,null,null,today.plusDays(settings.daysBefore()),null,false,today,page,100));
                for(var item:items) {
                    if(!item.lifecycle().equals("ACTIVE") || item.balance().signum()<=0 || item.dueOn()==null) { continue; }
                    String kind;
                    if(item.overdue(today)) {
                        long days=ChronoUnit.DAYS.between(item.graceEndsOn().plusDays(1),today);
                        if(days%settings.repeatDays()!=0) { continue; }
                        kind="OVERDUE";
                    } else {
                        long days=ChronoUnit.DAYS.between(today,item.dueOn());
                        if(days<0 || days>settings.daysBefore() || (settings.daysBefore()-days)%settings.repeatDays()!=0) { continue; }
                        kind="DUE_SOON";
                    }
                    String message=item.feeName()+" · "+item.label()+" : solde "+com.galactique.gestionecole.shared.DisplayMoney.format(item.balance(),item.currency())+", échéance le "+item.dueOn().format(DATE)+(kind.equals("OVERDUE")?" (délai de grâce expiré)":"");
                    repository.notification(new Notification(UUID.randomUUID(),item.id(),school,item.studentId(),item.studentName(),kind,today,message,clock.instant()));
                    events.publishEvent(new GuardianNotice(school,item.studentId(),GuardianNotice.Kind.PAYMENT_REMINDER,"{eleve} - "+message,item.id()+":"+today));
                    count++;
                }
                if(items.size()<100) { break; }
            }
        }
        return count;
    }
}
