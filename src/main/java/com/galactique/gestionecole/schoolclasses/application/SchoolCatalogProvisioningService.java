package com.galactique.gestionecole.schoolclasses.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.schoolclasses.domain.CameroonEducationCatalog;
import com.galactique.gestionecole.schoolclasses.domain.CameroonEducationCatalog.CatalogEntry;
import com.galactique.gestionecole.schoolclasses.domain.CameroonEducationCatalog.ClassGroup;
import com.galactique.gestionecole.schoolclasses.domain.ClassSubjectRepository;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.schoolclasses.domain.Subject;
import com.galactique.gestionecole.schoolclasses.domain.SubjectRepository;

/**
 * Amorce les classes et les matières d’un établissement à partir des cycles qu’il déclare.
 *
 * <p>L’opération est synchrone et participe à la transaction de création : un établissement n’est
 * jamais visible sans son catalogue. Le volume reste de l’ordre de la centaine de lignes.</p>
 */
@Service
public class SchoolCatalogProvisioningService {
	private final SchoolClassRepository schoolClassRepository;
	private final SubjectRepository subjectRepository;
	private final ClassSubjectRepository classSubjectRepository;

	public SchoolCatalogProvisioningService(SchoolClassRepository schoolClassRepository,
		SubjectRepository subjectRepository, ClassSubjectRepository classSubjectRepository) {
		this.schoolClassRepository = schoolClassRepository;
		this.subjectRepository = subjectRepository;
		this.classSubjectRepository = classSubjectRepository;
	}

	/**
	 * Crée les classes de chaque cycle, les matières correspondantes et leurs affectations.
	 * Une matière partagée par plusieurs cycles n’est créée qu’une fois, son code étant unique
	 * dans l’établissement.
	 */
	@Transactional
	public void provision(UUID establishmentId, Set<EstablishmentType> types) {
		Map<String, Subject> subjectsByCode = new LinkedHashMap<>();
		List<ClassGroup> groups = types.stream()
			.flatMap(type -> CameroonEducationCatalog.classGroupsFor(type).stream()).toList();
		for (ClassGroup group : groups) {
			var subjects = group.subjects().stream()
				.map(entry -> subjectsByCode.computeIfAbsent(entry.code(),
					code -> subjectRepository.save(establishmentId, code, entry.name())))
				.toList();
			for (CatalogEntry entry : group.classes()) {
				SchoolClass schoolClass = schoolClassRepository.save(
					establishmentId, entry.code(), entry.name(), null);
				subjects.forEach(subject ->
					classSubjectRepository.save(establishmentId, schoolClass.id(), subject.id()));
			}
		}
	}
}
