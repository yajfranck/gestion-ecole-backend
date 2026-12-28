package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;

import com.galactique.gestionecole.admissions.application.AdmissionDetail;

public record AdmissionDetailResponse(AdmissionResponse request, AdmissionSettingsDto file,
	List<AdmissionClassResponse> classes, List<AdmissionDocumentResponse> documents,
	List<RequiredFeeResponse> requiredFees) {
	public static AdmissionDetailResponse from(AdmissionDetail detail) {
		return new AdmissionDetailResponse(AdmissionResponse.from(detail.admission()), AdmissionSettingsDto.from(detail.settings()),
			AdmissionClassResponse.from(detail.classes()), detail.documents().stream().map(AdmissionDocumentResponse::from).toList(),
			detail.requiredFees().stream().map(RequiredFeeResponse::from).toList());
	}
}
