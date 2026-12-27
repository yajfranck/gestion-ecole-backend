package com.galactique.gestionecole.admissions.application;

import java.util.List;

import com.galactique.gestionecole.admissions.domain.Admission;
import com.galactique.gestionecole.admissions.domain.AdmissionDocument;
import com.galactique.gestionecole.admissions.domain.AdmissionSettings;

public record AdmissionDetail(Admission admission, AdmissionSettings settings, List<AdmissionDocument> documents) { }
