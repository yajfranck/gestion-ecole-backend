package com.galactique.gestionecole.admissions.api.dto;

import java.util.List;

import com.galactique.gestionecole.admissions.application.AdmissionDetail;

public record AdmissionDetailResponse(AdmissionResponse request, AdmissionSettingsDto file, List<AdmissionDocumentResponse> documents) {
	public static AdmissionDetailResponse from(AdmissionDetail detail) {
		return new AdmissionDetailResponse(AdmissionResponse.from(detail.admission()), AdmissionSettingsDto.from(detail.settings()),
			detail.documents().stream().map(AdmissionDocumentResponse::from).toList());
	}
}
