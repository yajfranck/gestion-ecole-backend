package com.galactique.gestionecole.studentimports.application;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;

/**
 * Le fichier n’étant pas conservé, un import interrompu par un arrêt ne peut pas reprendre : il est clos au
 * démarrage. Suppose une seule instance du backend, comme dans le docker-compose de déploiement.
 */
@Component
class InterruptedStudentImportCleaner implements ApplicationRunner {
	private static final Logger logger = LoggerFactory.getLogger(InterruptedStudentImportCleaner.class);

	private final StudentImportRepository imports;
	private final Clock clock;

	InterruptedStudentImportCleaner(StudentImportRepository imports, Clock clock) {
		this.imports = imports;
		this.clock = clock;
	}

	@Override
	public void run(ApplicationArguments arguments) {
		int count = imports.failUnfinished(clock.instant());
		if (count > 0) {
			logger.warn("{} import(s) d’élèves interrompu(s) par l’arrêt précédent", count);
		}
	}
}
