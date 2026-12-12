package com.galactique.gestionecole.reporting.api.controller;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.reporting.api.dto.StudentReportQuery;
import com.galactique.gestionecole.reporting.application.StudentReportPdfService;
import com.galactique.gestionecole.reporting.application.StudentReportService;
import com.galactique.gestionecole.reporting.domain.StudentReport;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students")
public class StudentReportController {
    private final StudentReportService service;
    private final StudentReportPdfService pdfService;
    public StudentReportController(StudentReportService service,StudentReportPdfService pdfService) { this.service=service;this.pdfService=pdfService; }
    @GetMapping
    @PreAuthorize("hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')")
    public StudentReport.Page find(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@ModelAttribute StudentReportQuery query,Authentication auth) {
        return service.find(establishmentId,academicYearId,query.toFilter(),new EmployeeActor(auth.getName()));
    }
    @GetMapping(value="/export",produces="text/csv")
    @PreAuthorize("hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')")
    public ResponseEntity<byte[]> export(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@ModelAttribute StudentReportQuery query,Authentication auth) {
        var content=service.export(establishmentId,academicYearId,query.toFilter(),new EmployeeActor(auth.getName()));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=students-finance.csv")
            .contentType(new MediaType("text","csv",java.nio.charset.StandardCharsets.UTF_8)).body(content);
    }
    /** Même périmètre et mêmes permissions que l'export CSV ; seule la mise en forme change. */
    @GetMapping(value="/export/pdf",produces=MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')")
    public ResponseEntity<byte[]> exportPdf(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@ModelAttribute StudentReportQuery query,Authentication auth) {
        var pdf=pdfService.generate(establishmentId,academicYearId,query.toFilter(),new EmployeeActor(auth.getName()));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.fileName(),StandardCharsets.UTF_8).build().toString())
            .contentLength(pdf.content().length).body(pdf.content());
    }
}
