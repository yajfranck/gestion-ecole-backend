package com.galactique.gestionecole.assessments.application;

import java.time.Clock;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradeRepository.Room;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.security.application.CallerScopeService;

@Component
class GradeAccess {
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final AcademicYearRepository years;
	private final GradeRepository grades;
	private final Clock clock;

	GradeAccess(CallerScopeService callerScope, LicenseApplicationService licenses, AcademicYearRepository years,
		GradeRepository grades, Clock clock) {
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.years = years;
		this.grades = grades;
		this.clock = clock;
	}

	void requireModule(UUID establishmentId) {
		if (!licenses.canUseModule(establishmentId, SchoolModule.GRADES, clock.instant())) {
			throw new AccessDeniedException("Grades module or license is not available");
		}
	}

	AcademicYear requireYear(UUID establishmentId, UUID academicYearId, GradeActor actor) {
		callerScope.requireEstablishment(actor.username(), establishmentId);
		requireModule(establishmentId);
		return years.findByIdAndEstablishmentId(academicYearId, establishmentId).filter(AcademicYear::enabled)
			.orElseThrow(GradeNotFoundException::new);
	}

	Room requireRoom(UUID establishmentId, UUID academicYearId, UUID classroomId, GradeActor actor) {
		requireYear(establishmentId, academicYearId, actor);
		return grades.findRoom(establishmentId, academicYearId, classroomId).orElseThrow(GradeNotFoundException::new);
	}
}
