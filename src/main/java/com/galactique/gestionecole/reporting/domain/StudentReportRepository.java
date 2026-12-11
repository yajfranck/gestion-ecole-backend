package com.galactique.gestionecole.reporting.domain;

import java.time.*;
import java.util.*;

public interface StudentReportRepository {
    StudentReport.Page find(UUID school,UUID year,StudentReport.Filter filter,LocalDate today,ZoneId zone);
    List<StudentReport.Row> export(UUID school,UUID year,StudentReport.Filter filter,LocalDate today,ZoneId zone);
}
