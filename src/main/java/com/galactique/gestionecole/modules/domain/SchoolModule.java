package com.galactique.gestionecole.modules.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.galactique.gestionecole.licenses.domain.LicenseFeature;

/**
 * Module qu'un administrateur de la plateforme peut couper pour une école. Un module coupé retire ses permissions dans
 * cette école ; l'activer n'accorde rien de plus que l'offre de licence.
 */
public enum SchoolModule {
	TUITION(LicenseFeature.TUITION, "can_tuition_", "can_payment_"),
	ATTENDANCE(LicenseFeature.ATTENDANCE, "can_attendance_"),
	LEARNING_CONTENT(LicenseFeature.LEARNING_CONTENT, "can_learning_content_"),
	REMOTE_SESSIONS(LicenseFeature.LEARNING_CONTENT, "can_remote_session_"),
	/** Évaluations, notes et bulletins. */
	GRADES(LicenseFeature.STUDENT_RECORDS, "can_grade_"),
	/** Examens officiels : sessions, candidats et résultats. */
	EXAMS(LicenseFeature.STUDENT_RECORDS, "can_exam_"),
	TIMETABLE(LicenseFeature.SCHOOL_MANAGEMENT, "can_timetable_"),
	COMMUNICATION(LicenseFeature.SCHOOL_MANAGEMENT, "can_announcement_", "can_conversation_"),
	/** Aucune permission propre : l'accès des tuteurs est contrôlé par les services du portail. */
	PARENT_PORTAL(LicenseFeature.PARENT_PORTAL),
	MULTI_CAMPUS(LicenseFeature.MULTI_CAMPUS, "can_campus_"),
	STUDENT_IMPORT(LicenseFeature.STUDENT_RECORDS, "can_student_import"),
	/** Couvre l'école ; les demandes du parent sont contrôlées par le service des admissions. */
	ADMISSIONS(LicenseFeature.STUDENT_RECORDS, "can_admission_"),
	/** Rapports financiers des élèves : ils exigent aussi le module TUITION. */
	STUDENT_REPORTS(LicenseFeature.TUITION, "can_student_report_");

	private final LicenseFeature feature;
	private final List<String> permissionPrefixes;

	SchoolModule(LicenseFeature feature, String... permissionPrefixes) {
		this.feature = feature;
		this.permissionPrefixes = List.of(permissionPrefixes);
	}

	/** Fonctionnalité que l'offre de licence doit inclure pour que le module soit utilisable. */
	public LicenseFeature feature() {
		return feature;
	}

	public boolean covers(String permission) {
		return permissionPrefixes.stream().anyMatch(permission::startsWith);
	}

	/** Module qui porte à lui seul la fonctionnalité ; vide pour les fonctionnalités de base, toujours actives. */
	public static Optional<SchoolModule> governing(LicenseFeature feature) {
		return Arrays.stream(values()).filter(module -> module.name().equals(feature.name())).findFirst();
	}
}
