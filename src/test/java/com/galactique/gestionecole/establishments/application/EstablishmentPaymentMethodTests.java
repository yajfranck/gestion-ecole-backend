package com.galactique.gestionecole.establishments.application;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.tuition.application.TuitionPaymentMethodProvisioningService;
import com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@SpringBootTest
@ActiveProfiles("local")
class EstablishmentPaymentMethodTests {
	@Autowired private EstablishmentApplicationService establishments;
	@Autowired private EstablishmentRepository repository;
	@Autowired private TuitionRepository tuition;
	@Autowired private TuitionPaymentMethodProvisioningService provisioning;
	@Autowired private PlatformTransactionManager transactions;

	private Establishment create() {
		return establishments.create("PAY-" + UUID.randomUUID().toString().substring(0, 8),
			"Payment Methods School", null, Set.of(EstablishmentType.PRIMAIRE));
	}

	@Test
	void creatingAnEstablishmentSeedsFourEnabledMethodsWithoutALicense() {
		var school = create();
		var methods = tuition.findAllPaymentMethods(school.id());
		assertEquals(Map.of("CASH", "ESPECE", "ORANGE_MONEY", "ORANGE MONEY",
			"MTN_MOBILE_MONEY", "MTN MOBILE MONEY", "BANK_TRANSFER", "VIREMENT BANCAIRE", "OTHER", "AUTRE"),
			methods.stream().collect(Collectors.toMap(TuitionPaymentMethod::code, TuitionPaymentMethod::name)));
		assertTrue(methods.stream().allMatch(TuitionPaymentMethod::enabled));
		assertTrue(methods.stream().allMatch(method -> school.id().equals(method.establishmentId())));
	}

	@Test
	void repeatingProvisioningPreservesIdsLabelsAndDisabledMethods() {
		var school = create();
		var originalIds = tuition.findAllPaymentMethods(school.id()).stream().map(TuitionPaymentMethod::id).collect(Collectors.toSet());
		tuition.updatePaymentMethodLabel(school.id(), "CASH", "Caisse principale");
		tuition.disablePaymentMethod(school.id(), "ORANGE_MONEY");
		provisioning.provision(school.id());
		provisioning.provision(school.id());
		var methods = tuition.findAllPaymentMethods(school.id());
		assertEquals(originalIds, methods.stream().map(TuitionPaymentMethod::id).collect(Collectors.toSet()));
		assertEquals("Caisse principale", methods.stream().filter(method -> method.code().equals("CASH")).findFirst().orElseThrow().name());
		assertFalse(methods.stream().filter(method -> method.code().equals("ORANGE_MONEY")).findFirst().orElseThrow().enabled());
	}

	@Test
	void schoolCataloguesRemainIndependent() {
		var first = create();
		var second = create();
		tuition.disablePaymentMethod(first.id(), "CASH");
		assertEquals(4, tuition.findPaymentMethods(first.id()).size());
		assertEquals(5, tuition.findPaymentMethods(second.id()).size());
		var firstIds = tuition.findAllPaymentMethods(first.id()).stream().map(TuitionPaymentMethod::id).collect(Collectors.toSet());
		assertTrue(tuition.findAllPaymentMethods(second.id()).stream().noneMatch(method -> firstIds.contains(method.id())));
	}

	@Test
	void aFailedCreationRollsBackTheEstablishmentAndItsPaymentMethodsTogether() {
		var schoolId = new AtomicReference<UUID>();
		assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
			schoolId.set(create().id());
			assertEquals(5, tuition.findAllPaymentMethods(schoolId.get()).size());
			throw new IllegalStateException("Creation failed after provisioning");
		}));
		assertTrue(repository.findById(schoolId.get()).isEmpty());
		assertTrue(tuition.findAllPaymentMethods(schoolId.get()).isEmpty());
	}
}
