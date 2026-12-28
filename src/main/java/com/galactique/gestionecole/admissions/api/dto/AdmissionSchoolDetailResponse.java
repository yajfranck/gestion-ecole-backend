package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;

import com.galactique.gestionecole.admissions.application.ParentAdmissionService.SchoolDetail;

public record AdmissionSchoolDetailResponse(AdmissionSchoolResponse school, AdmissionSettingsDto file,
	List<AdmissionClassResponse> classes, String guardianPhone) {
	public static AdmissionSchoolDetailResponse from(SchoolDetail detail) {
		return new AdmissionSchoolDetailResponse(AdmissionSchoolResponse.from(detail.school()), AdmissionSettingsDto.from(detail.settings()),
			AdmissionClassResponse.from(detail.classes()), detail.guardianPhone());
	}
}
