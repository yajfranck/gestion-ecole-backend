package com.galactique.gestionecole.admissions.application;

import java.util.List;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionDocument;
import com.galactique.gestionecole.admissions.domain.AdmissionSettings;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.tuition.application.FirstRequiredFeeService.RequiredFee;

/** {@code classes} : classes actives que l'école propose. {@code requiredFees} : premier frais requis, selon l'état et le lecteur. */
public record AdmissionDetail(Admission admission, AdmissionSettings settings, List<SchoolClass> classes,
	List<AdmissionDocument> documents, List<RequiredFee> requiredFees) { }
