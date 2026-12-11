package com.galactique.gestionecole.reporting.api.dto;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import com.galactique.gestionecole.reporting.domain.StudentReport;

public record StudentReportQuery(UUID schoolClassId,UUID classroomId,UUID studentId,UUID feeTypeId,UUID feeId,
    String paymentMethodCode,String paymentReason,String search,String paymentStatus,
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,@DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,Integer page,Integer size) {
    public StudentReport.Filter toFilter() { return new StudentReport.Filter(schoolClassId,classroomId,studentId,feeTypeId,feeId,
        paymentMethodCode,paymentReason,search,paymentStatus,from,to,page==null?0:page,size==null?25:size); }
}
