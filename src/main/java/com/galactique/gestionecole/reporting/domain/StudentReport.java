package com.galactique.gestionecole.reporting.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class StudentReport {
    private StudentReport() { }
    public record Filter(UUID schoolClassId,UUID classroomId,UUID studentId,UUID feeTypeId,UUID feeId,
        String paymentMethodCode,String paymentReason,String search,String paymentStatus,LocalDate from,LocalDate to,int page,int size) { }
    public record Row(UUID studentId,String studentNumber,String firstName,String lastName,UUID schoolClassId,String className,
        UUID classroomId,String classroomName,String enrollmentStatus,UUID chargeId,UUID feeId,String feeName,String feeTypeName,
        String currency,BigDecimal amount,BigDecimal paid,BigDecimal remaining,BigDecimal currentlyDue,BigDecimal filteredPaid,String paymentStatus,boolean overdue) { }
    public record Total(String currency,BigDecimal amount,BigDecimal paid,BigDecimal remaining,BigDecimal currentlyDue,BigDecimal filteredPaid) { }
    public record Page(List<Row> content,int page,int size,long totalElements,long totalStudents,List<Total> totals) { }
}
