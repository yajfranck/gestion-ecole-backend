package com.galactique.gestionecole.tuition.application;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionFeeType;
import com.galactique.gestionecole.tuition.domain.TuitionFeeTypeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@Service
public class TuitionFeeTypeProvisioningService {
	private final EstablishmentRepository establishments;
	private final TuitionRepository tuition;

	public TuitionFeeTypeProvisioningService(EstablishmentRepository establishments, TuitionRepository tuition) {
		this.establishments = establishments;
		this.tuition = tuition;
	}

	@Transactional
	public void provisionDefaults(UUID establishmentId) {
		establishments.findByIdForUpdate(establishmentId).orElseThrow();
		var current = tuition.findFeeTypes(establishmentId);
		for (var type : DefaultTuitionFeeType.values()) {
			boolean exists = current.stream().anyMatch(existing -> existing.system()
				&& existing.code().equals(type.code()));
			if (exists) { continue; }
			if (tuition.feeTypeCodeExists(establishmentId, type.code())
				|| tuition.feeTypeNameExists(establishmentId, type.label())) {
				throw new DataIntegrityViolationException("A custom fee type conflicts with a reserved system type");
			}
			tuition.saveFeeType(new TuitionFeeTypeDraft(establishmentId, type.code(), type.label(), true));
		}
	}
}
