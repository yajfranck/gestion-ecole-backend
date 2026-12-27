package com.galactique.gestionecole.admissions.application;

import java.io.InputStream;

import com.galactique.gestionecole.admissions.domain.AdmissionDocument;

public record AdmissionDownload(AdmissionDocument document, InputStream stream) { }
