package com.galactique.gestionecole.reporting.application;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.reporting.domain.*;
import com.galactique.gestionecole.schoolclasses.domain.*;
import com.galactique.gestionecole.tuition.application.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;

@Service
public class StudentReportService {
    private final StudentReportRepository repository;
    private final PaymentScheduleApplicationService access;
    private final AcademicYearRepository years;
    private final PaymentScheduleRepository schedules;
    private final Clock clock;
    public StudentReportService(StudentReportRepository repository,PaymentScheduleApplicationService access,AcademicYearRepository years,PaymentScheduleRepository schedules,Clock clock) {
        this.repository=repository;this.access=access;this.years=years;this.schedules=schedules;this.clock=clock;
    }
    private ZoneId validate(UUID school,UUID year,StudentReport.Filter f,EmployeeActor actor) {
        access.requireSchool(school,actor);
        years.findByIdAndEstablishmentId(year,school).orElseThrow(TuitionNotFoundException::new);
        if(f.page()<0 || f.size()<1 || f.size()>100 || f.from()!=null && f.to()!=null && f.from().isAfter(f.to())
            || f.from()!=null && f.from().getYear()<1900 || f.to()!=null && f.to().getYear()>9998
            || f.paymentStatus()!=null && !Set.of("UNPAID","PARTIALLY_PAID","PAID","OVERDUE","NO_FEES").contains(f.paymentStatus())
            || tooLong(f.paymentMethodCode(),40) || tooLong(f.search(),100) || tooLong(f.paymentReason(),500)) {
            throw new TuitionValidationException("Invalid student report filters");
        }
        return ZoneId.of(schedules.reminderSettings(school).zoneId());
    }
    private static boolean tooLong(String value,int maximum) { return value!=null && (value.isBlank() || value.length()>maximum); }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public StudentReport.Page find(UUID school,UUID year,StudentReport.Filter f,EmployeeActor actor) {
        var zone=validate(school,year,f,actor);return repository.find(school,year,f,LocalDate.now(clock.withZone(zone)),zone);
    }
    /** Lignes exportables plafonnées, avec le fuseau de l'établissement. */
    public record ExportRows(List<StudentReport.Row> rows,ZoneId zoneId) { }

    /** Point d'entrée des exports : mêmes contrôles d'accès, de filtres et de plafond que le CSV. */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ExportRows exportRows(UUID school,UUID year,StudentReport.Filter f,EmployeeActor actor) {
        return fetch(school,year,f,actor);
    }

    private ExportRows fetch(UUID school,UUID year,StudentReport.Filter f,EmployeeActor actor) {
        var zone=validate(school,year,f,actor);var rows=repository.export(school,year,f,LocalDate.now(clock.withZone(zone)),zone);
        if(rows.size()>10000) { throw new TuitionValidationException("Narrow the report filters to export at most 10000 rows"); }
        return new ExportRows(rows,zone);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public byte[] export(UUID school,UUID year,StudentReport.Filter f,EmployeeActor actor) {
        var rows=fetch(school,year,f,actor).rows();
        var csv=new StringBuilder("\ufeffMatricule;Prénom;Nom;Classe;Salle;Type de frais;Frais;Devise;Net facturé;Net payé;Restant;Exigible;Payé selon filtres;État;Retard\r\n");
        for(var row:rows) {
            var cells=Arrays.asList(row.studentNumber(),row.firstName(),row.lastName(),row.className(),row.classroomName(),row.feeTypeName(),row.feeName(),row.currency(),row.amount(),row.paid(),row.remaining(),row.currentlyDue(),row.filteredPaid(),row.paymentStatus(),row.overdue());
            csv.append(cells.stream().map(StudentReportService::cell).collect(java.util.stream.Collectors.joining(";"))).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static String cell(Object value) {
        String text=value==null?"":value.toString();String stripped=text.stripLeading();
        if(!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0))>=0 || text.startsWith("\t") || text.startsWith("\r")) { text="'"+text; }
        return "\""+text.replace("\"","\"\"")+"\"";
    }
}
