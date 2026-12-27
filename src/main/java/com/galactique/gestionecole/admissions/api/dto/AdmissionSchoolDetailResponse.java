package com.galactique.gestionecole.admissions.api.dto;

import com.galactique.gestionecole.admissions.application.ParentAdmissionService.SchoolDetail;

public record AdmissionSchoolDetailResponse(AdmissionSchoolResponse school, AdmissionSettingsDto file) {
	public static AdmissionSchoolDetailResponse from(SchoolDetail detail) {
		return new AdmissionSchoolDetailResponse(AdmissionSchoolResponse.from(detail.school()), AdmissionSettingsDto.from(detail.settings()));
	}
}
