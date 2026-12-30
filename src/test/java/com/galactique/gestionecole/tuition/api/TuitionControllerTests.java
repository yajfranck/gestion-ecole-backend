package com.galactique.gestionecole.tuition.api;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.support.LicensedEstablishmentFixture;
import com.galactique.gestionecole.tuition.domain.TuitionFeeTypeDraft;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TuitionControllerTests {
	private final MockMvc mockMvc;
	private final EstablishmentRepository establishmentRepository;
	private final LicenseApplicationService licenseApplicationService;
	@Autowired private TuitionRepository tuitionRepository;
	@Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@Autowired
	TuitionControllerTests(MockMvc mockMvc, EstablishmentRepository establishmentRepository,
		LicenseApplicationService licenseApplicationService) {
		this.mockMvc = mockMvc;
		this.establishmentRepository = establishmentRepository;
		this.licenseApplicationService = licenseApplicationService;
	}

	@Test
	void appliesFeesCollectsPartialPaymentsAndRetainsReceiptsAndBalances() throws Exception {
		Establishment establishment = LicensedEstablishmentFixture.create(establishmentRepository,
			licenseApplicationService, "TUI-" + UUID.randomUUID().toString().substring(0, 8), "Tuition Test School");
		String base = "/api/v1/establishments/" + establishment.id();
		String studentId = createStudent(base);
		String otherStudentId = createStudent(base);
		String academicYearId = createAcademicYear(base);
		String schoolClassId = createClass(base, academicYearId, "P1-A");
		String otherClassId = createClass(base, academicYearId, "P1-B");
		createEnrollment(base, academicYearId, studentId, schoolClassId);
		createEnrollment(base, academicYearId, otherStudentId, otherClassId);

		mockMvc.perform(put(base + "/payment-methods")
			.with(admin("can_payment_method_update"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"methods\":[{\"code\":\"CASH\",\"name\":\"Cash\"}]}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)));
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
			base + "/payment-methods/CASH")
			.with(admin("can_payment_method_update"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Cash desk\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Cash desk"));

		String feeTypeId = createFeeType(base);

		MvcResult feeResult = mockMvc.perform(post(base + "/school-years/" + academicYearId + "/tuition-fees")
			.with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Tuition\",\"amount\":100.00,\"currency\":\"USD\","
				+ "\"feeTypeId\":\"" + feeTypeId + "\","
				+ "\"dueDate\":\"2026-01-31\",\"schoolClassId\":\"" + schoolClassId + "\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.chargesCreated").value(1))
			.andReturn();
		String feeId = JsonPath.read(feeResult.getResponse().getContentAsString(), "$.fee.id");
		assertClassFeeScope(feeResult, base, academicYearId, schoolClassId, otherStudentId);
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
			base + "/tuition-fee-types/" + feeTypeId)
			.with(admin("can_tuition_fee_type_update"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Renamed Tuition Type\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Renamed Tuition Type"));
		mockMvc.perform(get(base + "/school-years/" + academicYearId + "/tuition-fees")
			.with(admin("can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].feeTypeName").value("Tuition"));

		String chargesUrl = base + "/school-years/" + academicYearId + "/students/" + studentId + "/tuition-fees";
		MvcResult charges = mockMvc.perform(get(chargesUrl).with(admin("can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].balance").value(100.00))
			.andReturn();
		String chargeId = JsonPath.read(charges.getResponse().getContentAsString(), "$[0].id");

		MvcResult firstPayment = recordPayment(base, academicYearId, studentId, chargeId, "30.00");
		mockMvc.perform(post(base + "/school-years/" + academicYearId + "/students/" + studentId + "/tuition-fees/" + chargeId + "/payments")
			.with(admin("can_payment_record"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"amount\":20.00,\"paymentMethodCode\":\"CASH\",\"reference\":\"cash-002\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.receiptNumber").isNotEmpty());

		String firstPaymentId = JsonPath.read(firstPayment.getResponse().getContentAsString(), "$.id");
		String firstReceiptNumber = JsonPath.read(firstPayment.getResponse().getContentAsString(), "$.receiptNumber");
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
			base + "/students/" + studentId)
			.with(admin("can_student_update"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"Augusta\"}"))
			.andExpect(status().isOk());
		mockMvc.perform(get(base + "/school-years/" + academicYearId + "/payments/" + firstPaymentId + "/receipt")
			.with(admin("can_payment_receipt_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.receiptNumber").value(firstReceiptNumber))
			.andExpect(jsonPath("$.studentNumber").value(matchesPattern("STU-[0-9]{8,}")))
			.andExpect(jsonPath("$.studentFirstName").value("Ada"))
			.andExpect(jsonPath("$.paymentMethodName").value("Cash desk"))
			.andExpect(jsonPath("$.balanceAfterPayment").value(70.00));

        String pdfUrl = base + "/school-years/" + academicYearId + "/payments/" + firstPaymentId + "/receipt/pdf";
        MvcResult pdf = mockMvc.perform(get(pdfUrl).with(admin("can_payment_receipt_read")))
            .andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentType(MediaType.APPLICATION_PDF))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", "no-store"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Content-Disposition", org.hamcrest.Matchers.containsString("recu-")))
            .andReturn();
        var pdfReader = new org.openpdf.text.pdf.PdfReader(pdf.getResponse().getContentAsByteArray());
        try {
            assertEquals(1, pdfReader.getNumberOfPages());
            String pdfText = new org.openpdf.text.pdf.parser.PdfTextExtractor(pdfReader).getTextFromPage(1);
            org.junit.jupiter.api.Assertions.assertTrue(pdfText.contains(firstReceiptNumber));
            org.junit.jupiter.api.Assertions.assertTrue(pdfText.contains("Ada"));
            org.junit.jupiter.api.Assertions.assertFalse(pdfText.contains("Augusta"));
            org.junit.jupiter.api.Assertions.assertTrue(pdfText.contains("Cash desk"));
            org.junit.jupiter.api.Assertions.assertTrue(pdfText.contains("70,00 USD"));
        } finally { pdfReader.close(); }
        mockMvc.perform(get(pdfUrl)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(pdfUrl).with(admin("can_tuition_read"))).andExpect(status().isForbidden());
        mockMvc.perform(get(base + "/school-years/" + UUID.randomUUID() + "/payments/" + firstPaymentId + "/receipt/pdf")
            .with(admin("can_payment_receipt_read"))).andExpect(status().isNotFound());
        mockMvc.perform(get(newSchoolBase() + "/school-years/" + academicYearId + "/payments/" + firstPaymentId + "/receipt/pdf")
            .with(admin("can_payment_receipt_read"))).andExpect(status().isNotFound());
        mockMvc.perform(get(base + "/school-years/" + academicYearId + "/payments/" + UUID.randomUUID() + "/receipt/pdf")
            .with(admin("can_payment_receipt_read"))).andExpect(status().isNotFound());

		mockMvc.perform(get(chargesUrl).with(admin("can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].totalPaid").value(50.00))
			.andExpect(jsonPath("$[0].balance").value(50.00))
			.andExpect(jsonPath("$[0].overdue").value(true))
			.andExpect(jsonPath("$[0].payments", hasSize(2)));

		mockMvc.perform(get(base + "/school-years/" + academicYearId + "/tuition-fees/outstanding")
			.with(admin("can_tuition_outstanding_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content", hasSize(1)))
			.andExpect(jsonPath("$.content[0].balance").value(50.00))
			.andExpect(jsonPath("$.totals[0].balance").value(50.00));

		mockMvc.perform(post(base + "/school-years/" + academicYearId + "/students/" + studentId + "/tuition-fees/" + chargeId + "/payments")
			.with(admin("can_payment_record"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"amount\":50.01,\"paymentMethodCode\":\"CASH\"}"))
			.andExpect(status().isConflict());

		mockMvc.perform(post(base + "/school-years/" + academicYearId + "/tuition-fees/" + feeId + "/apply")
			.with(admin("can_tuition_apply")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.chargesCreated").value(0));

		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
			base + "/payment-methods/CASH").with(admin("can_payment_method_delete")))
			.andExpect(status().isNoContent());
		mockMvc.perform(get(base + "/payment-methods").with(admin("can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(0)));

		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
			base + "/tuition-fee-types/" + feeTypeId).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isConflict());
		mockMvc.perform(get(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(7)))
			.andExpect(jsonPath("$[?(@.code == 'TUITION')].name", containsInAnyOrder("Renamed Tuition Type")));
	}

	@Test
	void createsSixProtectedTypesAndReusesThemAcrossYears() throws Exception {
		String base = newSchoolBase();
		createAcademicYear(base);
		MvcResult initial = mockMvc.perform(get(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(6)))
			.andExpect(jsonPath("$[*].code", containsInAnyOrder("PREINSCRIPTION", "INSCRIPTION", "SCOLARITE", "EXAMEN", "DOSSIER", "AUTRES")))
			.andExpect(jsonPath("$[*].name", containsInAnyOrder("Préinscription", "Inscription", "Scolarité", "Frais d’examen", "Frais de dossier", "Autres")))
			.andExpect(jsonPath("$[?(@.system == true)]", hasSize(6))).andReturn();
		java.util.List<String> ids = JsonPath.read(initial.getResponse().getContentAsString(), "$[*].id");
		for (String id : ids) {
			mockMvc.perform(patch(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_update"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value("System fee types cannot be modified or deleted"));
			mockMvc.perform(delete(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_delete")))
				.andExpect(status().isConflict());
		}
		mockMvc.perform(post(base + "/school-years").with(admin("can_academic_year_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"2026-2027\",\"startsOn\":\"2026-09-01\",\"endsOn\":\"2027-06-30\"}"))
			.andExpect(status().isCreated());
		mockMvc.perform(get(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].id", containsInAnyOrder(ids.toArray())))
			.andExpect(jsonPath("$[*].name", containsInAnyOrder("Préinscription", "Inscription", "Scolarité", "Frais d’examen", "Frais de dossier", "Autres")));
	}

	@Test
	void customTypesCanBeRenamedAndDeletedUntilUsed() throws Exception {
		String base = newSchoolBase();
		String id = createFeeType(base);
		createAcademicYear(base);
		mockMvc.perform(patch(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_update"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Transport\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Transport"))
			.andExpect(jsonPath("$.system").value(false));
		mockMvc.perform(delete(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isNoContent());
		mockMvc.perform(get(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(6)));
		mockMvc.perform(patch(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_update"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Deleted\"}"))
			.andExpect(status().isNotFound());
		mockMvc.perform(delete(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isNotFound());
	}

	@Test
	void usagePreventsDeletionWithoutChargesAndAfterArchivingYearAndFee() throws Exception {
		String base = newSchoolBase();
		String year = createAcademicYear(base);
		String type = createFeeType(base);
		mockMvc.perform(post(base + "/school-years/" + year + "/tuition-fees").with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON).content(feeRequest(type, "\"schoolClassIds\":null")))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.chargesCreated").value(0));
		mockMvc.perform(delete(base + "/tuition-fee-types/" + type).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("A fee type already used by a fee cannot be deleted"));
		jdbc.update("UPDATE tuition_fee_definitions SET enabled = FALSE WHERE fee_type_id = ?", UUID.fromString(type));
		mockMvc.perform(delete(base + "/school-years/" + year).with(admin("can_academic_year_delete")))
			.andExpect(status().isNoContent());
		mockMvc.perform(delete(base + "/tuition-fee-types/" + type).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isConflict());
	}

	@Test
	void reservedCodesAndNamesCannotBeClaimedByUsersBeforeYearCreation() throws Exception {
		String base = newSchoolBase();
		for (String body : java.util.List.of("{\"code\":\"scolarite\",\"name\":\"Custom\"}",
			"{\"code\":\"CUSTOM\",\"name\":\"scolarité\"}")) {
			mockMvc.perform(post(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_create"))
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
		}
		String id = createFeeType(base);
		mockMvc.perform(patch(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_update"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Inscription\"}"))
			.andExpect(status().isConflict());
		createAcademicYear(base);
		mockMvc.perform(get(base + "/tuition-fee-types").with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(7)));
	}

	@Test
	void failedProvisioningRollsBackYearAndNewTypesWithoutChangingLegacyCustomTypes() throws Exception {
		String base = newSchoolBase();
		UUID school = UUID.fromString(base.substring(base.lastIndexOf('/') + 1));
		var legacy = tuitionRepository.saveFeeType(new TuitionFeeTypeDraft(school, "SCOLARITE", "Legacy tuition"));
		mockMvc.perform(post(base + "/school-years").with(admin("can_academic_year_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"2025-2026\",\"startsOn\":\"2025-09-01\",\"endsOn\":\"2026-06-30\"}"))
			.andExpect(status().isConflict());
		mockMvc.perform(get(base + "/school-years").with(admin("can_academic_year_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		var remaining = tuitionRepository.findFeeTypes(school);
		assertEquals(1, remaining.size());
		assertEquals(legacy.id(), remaining.getFirst().id());
		assertEquals("Legacy tuition", remaining.getFirst().name());
		assertEquals(false, remaining.getFirst().system());
	}

	@Test
	void typesCannotBeModifiedFromAnotherEstablishmentOrWithoutPermission() throws Exception {
		String base = newSchoolBase();
		String other = newSchoolBase();
		String id = createFeeType(base);
		mockMvc.perform(patch(other + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_update"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed\"}"))
			.andExpect(status().isNotFound());
		mockMvc.perform(delete(other + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_delete")))
			.andExpect(status().isNotFound());
		mockMvc.perform(delete(base + "/tuition-fee-types/" + id).with(admin("can_tuition_fee_type_read")))
			.andExpect(status().isForbidden());
	}

	private String newSchoolBase() {
		var school = LicensedEstablishmentFixture.create(establishmentRepository, licenseApplicationService,
			"FTP-" + UUID.randomUUID().toString().substring(0, 8), "Fee Types School");
		return "/api/v1/establishments/" + school.id();
	}

	@Test
	void staffWithoutTuitionPermissionsCannotReadFees() throws Exception {
		Establishment establishment = LicensedEstablishmentFixture.create(establishmentRepository,
			licenseApplicationService, "TUP-" + UUID.randomUUID().toString().substring(0, 8), "Tuition Permission School");
		mockMvc.perform(get("/api/v1/establishments/" + establishment.id()
			+ "/school-years/" + UUID.randomUUID() + "/tuition-fees")
			.with(user("teacher@example.org").authorities(new SimpleGrantedAuthority("STAFF_ACCESS"))))
			.andExpect(status().isForbidden());
	}

	@Test
	void oneFeeTargetsMultipleClassesAndFutureEnrollmentsWithoutChargingOtherClasses() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String firstClassId = createClass(base, yearId, "MULTI-A");
		String secondClassId = createClass(base, yearId, "MULTI-B");
		String excludedClassId = createClass(base, yearId, "EXCLUDED");
		String firstStudentId = createStudent(base);
		String secondStudentId = createStudent(base);
		String excludedStudentId = createStudent(base);
		createEnrollment(base, yearId, firstStudentId, firstClassId);
		createEnrollment(base, yearId, secondStudentId, secondClassId);
		createEnrollment(base, yearId, excludedStudentId, excludedClassId);
		String feeTypeId = createFeeType(base);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		MvcResult result = mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content(feeRequest(feeTypeId, "\"schoolClassIds\":[\"" + firstClassId + "\",\"" + secondClassId + "\"]")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.chargesCreated").value(2))
			.andExpect(jsonPath("$.fee.scope").value("SCHOOL_CLASS"))
			.andExpect(jsonPath("$.fee.schoolClassId").isEmpty())
			.andExpect(jsonPath("$.fee.schoolClassIds", containsInAnyOrder(firstClassId, secondClassId)))
			.andReturn();
		String feeId = JsonPath.read(result.getResponse().getContentAsString(), "$.fee.id");
		mockMvc.perform(get(feesUrl).with(admin("can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].schoolClassIds", containsInAnyOrder(firstClassId, secondClassId)));
		String newStudentId = createStudent(base);
		mockMvc.perform(post(base + "/school-years/" + yearId + "/enrollments")
			.with(user("admin-tech").authorities(new SimpleGrantedAuthority("ADMIN_ACCESS"),
				new SimpleGrantedAuthority("can_enrollment_create")))
			.contentType(MediaType.APPLICATION_JSON).content("{\"studentId\":\"" + newStudentId
				+ "\",\"schoolClassId\":\"" + secondClassId + "\"}"))
			.andExpect(status().isCreated());
		String newExcludedStudentId = createStudent(base);
		createEnrollment(base, yearId, newExcludedStudentId, excludedClassId);
		for (String studentId : java.util.List.of(firstStudentId, secondStudentId, newStudentId)) {
			mockMvc.perform(get(base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees").with(admin("can_tuition_read")))
				.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].feeId").value(feeId))
				.andExpect(jsonPath("$[0].amount").value(100.00));
		}
		for (String studentId : java.util.List.of(excludedStudentId, newExcludedStudentId)) {
			mockMvc.perform(get(base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees").with(admin("can_tuition_read")))
				.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		}
		mockMvc.perform(post(feesUrl + "/" + feeId + "/apply").with(admin("can_tuition_apply")))
			.andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(0));
	}

	@Test
	void addingClassesToAFeeChargesOnlyTheirStudentsAndKeepsTheExistingCharges() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String firstClassId = createClass(base, yearId, "EXT-A");
		String addedClassId = createClass(base, yearId, "EXT-B");
		String firstStudentId = createStudent(base);
		String addedStudentId = createStudent(base);
		createEnrollment(base, yearId, firstStudentId, firstClassId);
		createEnrollment(base, yearId, addedStudentId, addedClassId);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		String feeTypeId = createFeeType(base);
		String feeId = JsonPath.read(mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON).content(feeRequest(feeTypeId, "\"schoolClassIds\":[\"" + firstClassId + "\"]")))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.chargesCreated").value(1)).andReturn().getResponse().getContentAsString(), "$.fee.id");
		String url = feesUrl + "/" + feeId + "/classes";
		String request = "{\"schoolClassIds\":[\"" + firstClassId + "\",\"" + addedClassId + "\"]}";

		mockMvc.perform(post(url).with(admin("can_tuition_read")).contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isForbidden());
		mockMvc.perform(post(url).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON).content("{\"schoolClassIds\":[]}"))
			.andExpect(status().isBadRequest());
		String foreignBase = "/api/v1/establishments/" + createEstablishment().id();
		String foreignClassId = createClass(foreignBase, createAcademicYear(foreignBase), "EXT-C");
		mockMvc.perform(post(url).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON)
			.content("{\"schoolClassIds\":[\"" + foreignClassId + "\"]}")).andExpect(status().isNotFound());

		mockMvc.perform(post(url).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(1))
			.andExpect(jsonPath("$.fee.schoolClassIds", containsInAnyOrder(firstClassId, addedClassId)));
		mockMvc.perform(post(url).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON).content(request))
			.andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(0));
		String laterStudentId = createStudent(base);
		createEnrollment(base, yearId, laterStudentId, addedClassId);
		for (String studentId : java.util.List.of(firstStudentId, addedStudentId, laterStudentId)) {
			mockMvc.perform(get(base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees").with(admin("can_tuition_read")))
				.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].feeId").value(feeId));
		}

		String annualId = JsonPath.read(mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Annual\",\"feeTypeId\":\"" + feeTypeId
				+ "\",\"amount\":10,\"currency\":\"XAF\",\"dueDate\":\"2026-01-31\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.fee.id");
		mockMvc.perform(post(feesUrl + "/" + annualId + "/classes").with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isBadRequest());
	}

	@Test
	void aFeeIsFullyEditableUntilAStudentOwesIt() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String firstClassId = createClass(base, yearId, "UPD-A");
		String secondClassId = createClass(base, yearId, "UPD-B");
		String studentId = createStudent(base);
		createEnrollment(base, yearId, studentId, secondClassId);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		String feeTypeId = createFeeType(base);
		String feeId = JsonPath.read(mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
			.contentType(MediaType.APPLICATION_JSON).content(feeRequest(feeTypeId, "\"schoolClassIds\":[\"" + firstClassId + "\"]")))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.fee.id");
		mockMvc.perform(post(feesUrl).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Taken\",\"feeTypeId\":\"" + feeTypeId + "\",\"amount\":10,\"currency\":\"USD\",\"dueDate\":\"2026-03-31\"}"))
			.andExpect(status().isCreated());
		mockMvc.perform(get(feesUrl).with(admin("can_tuition_read"))).andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.id=='" + feeId + "')].billed").value(false));

		updateFee(feesUrl, feeId, "can_tuition_read", feeUpdate(feeTypeId, "Renamed", "100", "2026-01-31", firstClassId)).andExpect(status().isForbidden());
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Taken", "100", "2026-01-31", firstClassId)).andExpect(status().isConflict());
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Renamed", "100", "2030-01-31", firstClassId)).andExpect(status().isBadRequest());
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Renamed", "100", "2026-01-31", firstClassId, UUID.randomUUID().toString()))
			.andExpect(status().isNotFound());
		updateFee(feesUrl, UUID.randomUUID().toString(), "can_tuition_create", feeUpdate(feeTypeId, "Renamed", "100", "2026-01-31", firstClassId))
			.andExpect(status().isNotFound());

		// Personne ne doit le frais : la classe est remplacée, puis son élève est facturé au nouveau montant.
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Renamed", "250.50", "2026-02-15", secondClassId))
			.andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(1))
			.andExpect(jsonPath("$.fee.name").value("Renamed")).andExpect(jsonPath("$.fee.description").value("Details"))
			.andExpect(jsonPath("$.fee.schoolClassIds", containsInAnyOrder(secondClassId)));
		String chargesUrl = base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees";
		mockMvc.perform(get(chargesUrl).with(admin("can_tuition_read"))).andExpect(jsonPath("$[0].amount").value(250.50))
			.andExpect(jsonPath("$[0].dueDate").value("2026-02-15"));
		mockMvc.perform(get(feesUrl).with(admin("can_tuition_read")))
			.andExpect(jsonPath("$[?(@.id=='" + feeId + "')].billed").value(true));

		for (String refused : java.util.List.of(feeUpdate(feeTypeId, "Renamed", "300", "2026-02-15", secondClassId),
			feeUpdate(feeTypeId, "Renamed", "250.50", "2026-02-16", secondClassId), feeUpdate(feeTypeId, "Renamed", "250.50", "2026-02-15", firstClassId),
			feeUpdate(feeTypeId, "Renamed", "250.50", "2026-02-15"), feeUpdate(createFeeType(base, "OTHERTYPE"), "Renamed", "250.50", "2026-02-15", secondClassId),
			feeUpdate(feeTypeId, "Renamed", "250.50", "2026-02-15", secondClassId).replace("USD", "XAF"))) {
			updateFee(feesUrl, feeId, "can_tuition_create", refused).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("FEE_ALREADY_BILLED"));
		}
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Final", "250.5", "2026-02-15", firstClassId, secondClassId))
			.andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(0))
			.andExpect(jsonPath("$.fee.schoolClassIds", containsInAnyOrder(firstClassId, secondClassId)));
		mockMvc.perform(get(chargesUrl).with(admin("can_tuition_read"))).andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].name").value("Renamed"));
	}

	@Test
	void anAmountThatTheFeesOwnInstallmentsCannotSplitIsRefused() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		String feeTypeId = createFeeType(base);
		String item = "{\"label\":\"Part\",\"value\":{\"amount\":50},\"due\":{\"anchor\":\"FIXED\",\"date\":\"2026-01-31\"}}";
		String feeId = JsonPath.read(mockMvc.perform(post(feesUrl).with(user("admin-tech").authorities(new SimpleGrantedAuthority("ADMIN_ACCESS"),
				new SimpleGrantedAuthority("can_tuition_create"), new SimpleGrantedAuthority("can_payment_plan_create")))
			.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Split\",\"feeTypeId\":\"" + feeTypeId
				+ "\",\"amount\":100,\"currency\":\"USD\",\"dueDate\":\"2026-01-31\",\"paymentTerms\":{\"mode\":\"INSTALLMENTS\",\"chargeMode\":\"ANNUAL\",\"installments\":["
				+ item + "," + item + "]}}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.fee.id");
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Split", "120", "2026-01-31")).andExpect(status().isBadRequest());
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(feeTypeId, "Split again", "100", "2026-01-31")).andExpect(status().isOk());

		// Le règlement propre suit le frais vers son nouveau type, puis se remplace et se retire avec les droits voulus.
		String otherTypeId = createFeeType(base, "OTHERTYPE");
		updateFee(feesUrl, feeId, "can_tuition_create", feeUpdate(otherTypeId, "Split", "100", "2026-01-31")).andExpect(status().isOk())
			.andExpect(jsonPath("$.fee.feeTypeId").value(otherTypeId));
		String plansUrl = base + "/payment-plans";
		String active = "$[?(@.feeId=='" + feeId + "' && @.enabled==true)]";
		mockMvc.perform(get(plansUrl).with(admin("can_payment_plan_read"))).andExpect(status().isOk())
			.andExpect(jsonPath(active, hasSize(1))).andExpect(jsonPath(active + ".feeTypeId").value(otherTypeId));
		String full = feeUpdate(otherTypeId, "Split", "120", "2026-01-31").replace("}", ",\"paymentTerms\":{\"mode\":\"FULL\",\"chargeMode\":\"ANNUAL\"}}");
		updateFee(feesUrl, feeId, "can_tuition_create", full).andExpect(status().isForbidden());
		updateFeeAs(feesUrl, feeId, full, "can_tuition_create", "can_payment_plan_create").andExpect(status().isOk());
		mockMvc.perform(get(plansUrl).with(admin("can_payment_plan_read")))
			.andExpect(jsonPath(active, hasSize(1))).andExpect(jsonPath(active + ".terms.mode").value("FULL"));
		String removed = feeUpdate(otherTypeId, "Split", "120", "2026-01-31").replace("}", ",\"removePaymentTerms\":true}");
		updateFee(feesUrl, feeId, "can_tuition_create", removed).andExpect(status().isForbidden());
		updateFeeAs(feesUrl, feeId, removed, "can_tuition_create", "can_payment_plan_delete").andExpect(status().isOk());
		mockMvc.perform(get(plansUrl).with(admin("can_payment_plan_read"))).andExpect(jsonPath(active, hasSize(0)));
	}

	@Test
	void changingTheScopeChargesTheNewlyTargetedStudents() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String emptyClassId = createClass(base, yearId, "SCP-A");
		String classId = createClass(base, yearId, "SCP-B");
		String studentId = createStudent(base);
		String unenrolledId = createStudent(base);
		createEnrollment(base, yearId, studentId, classId);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		String feeTypeId = createFeeType(base);
		for (String target : java.util.List.of("ANNUAL", "STUDENT")) {
			String feeId = JsonPath.read(mockMvc.perform(post(feesUrl).with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON)
				.content(feeRequest(feeTypeId, "\"schoolClassIds\":[\"" + emptyClassId + "\"]").replace("Multi-class tuition", target)))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.fee.id");
			String update = feeUpdate(feeTypeId, target, "100", "2026-01-31");
			if (target.equals("STUDENT")) {
				updateFee(feesUrl, feeId, "can_tuition_create", update.replace("}", ",\"studentId\":\"" + unenrolledId + "\"}")).andExpect(status().isBadRequest());
				update = update.replace("}", ",\"studentId\":\"" + studentId + "\"}");
			}
			updateFee(feesUrl, feeId, "can_tuition_create", update).andExpect(status().isOk()).andExpect(jsonPath("$.chargesCreated").value(1))
				.andExpect(jsonPath("$.fee.scope").value(target.equals("STUDENT") ? "STUDENT" : "ACADEMIC_YEAR"))
				.andExpect(jsonPath("$.fee.schoolClassIds", hasSize(0)));
		}
	}

	private org.springframework.test.web.servlet.ResultActions updateFee(String feesUrl, String feeId, String permission, String body) throws Exception {
		return updateFeeAs(feesUrl, feeId, body, permission);
	}

	private org.springframework.test.web.servlet.ResultActions updateFeeAs(String feesUrl, String feeId, String body, String... permissions) throws Exception {
		var authorities = java.util.stream.Stream.concat(java.util.stream.Stream.of("ADMIN_ACCESS"), java.util.Arrays.stream(permissions))
			.map(SimpleGrantedAuthority::new).toList();
		return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(feesUrl + "/" + feeId)
			.with(user("admin-tech").authorities(authorities)).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static String feeUpdate(String feeTypeId, String name, String amount, String dueDate, String... classIds) {
		return "{\"name\":\"" + name + "\",\"feeTypeId\":\"" + feeTypeId + "\",\"currency\":\"USD\",\"description\":\"Details\",\"amount\":" + amount + ",\"dueDate\":\"" + dueDate + "\",\"schoolClassIds\":["
			+ java.util.Arrays.stream(classIds).map(id -> "\"" + id + "\"").collect(java.util.stream.Collectors.joining(",")) + "]}";
	}

	@Test
	void invalidClassSelectionsDoNotCreateFeesOrCharges() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String classId = createClass(base, yearId, "VALIDATION");
		String studentId = createStudent(base);
		createEnrollment(base, yearId, studentId, classId);
		String feeTypeId = createFeeType(base);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		for (String selection : java.util.List.of(
			"\"schoolClassIds\":[]",
			"\"schoolClassIds\":[null]",
			"\"schoolClassIds\":[\"" + classId + "\",\"" + classId + "\"]",
			"\"schoolClassId\":\"" + classId + "\",\"schoolClassIds\":[\"" + classId + "\"]",
			"\"studentId\":\"" + studentId + "\",\"schoolClassIds\":[\"" + classId + "\"]")) {
			mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
				.contentType(MediaType.APPLICATION_JSON).content(feeRequest(feeTypeId, selection)))
				.andExpect(status().isBadRequest());
		}
		mockMvc.perform(get(feesUrl).with(admin("can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		mockMvc.perform(get(base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees").with(admin("can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
	}

	@Test
	void allSelectedClassesMustBeActiveAndBelongToTheRequestedSchoolAndYear() throws Exception {
		Establishment school = createEstablishment();
		String base = "/api/v1/establishments/" + school.id();
		String yearId = createAcademicYear(base);
		String validClassId = createClass(base, yearId, "VALID");
		String studentId = createStudent(base);
		createEnrollment(base, yearId, studentId, validClassId);
		String archivedClassId = createClass(base, yearId, "ARCHIVED");
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
			base + "/classes/" + archivedClassId)
			.with(admin("can_school_class_delete"))).andExpect(status().isNoContent());
		String otherYearResponse = mockMvc.perform(post(base + "/school-years")
			.with(admin("can_academic_year_create")).contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"2026-2027\",\"startsOn\":\"2026-09-01\",\"endsOn\":\"2027-06-30\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String otherYearClassId = createClass(base, JsonPath.read(otherYearResponse, "$.id"), "OTHER-YEAR");
		Establishment otherSchool = createEstablishment();
		String otherBase = "/api/v1/establishments/" + otherSchool.id();
		String foreignClassId = createClass(otherBase, createAcademicYear(otherBase), "FOREIGN");
		String feeTypeId = createFeeType(base);
		String feesUrl = base + "/school-years/" + yearId + "/tuition-fees";
		for (String invalidClassId : java.util.List.of(archivedClassId, foreignClassId, UUID.randomUUID().toString())) {
			mockMvc.perform(post(feesUrl).with(admin("can_tuition_create"))
				.contentType(MediaType.APPLICATION_JSON).content(feeRequest(feeTypeId,
					"\"schoolClassIds\":[\"" + validClassId + "\",\"" + invalidClassId + "\"]")))
				.andExpect(status().isNotFound());
		}
		mockMvc.perform(get(feesUrl).with(admin("can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
		mockMvc.perform(get(base + "/school-years/" + yearId + "/students/" + studentId + "/tuition-fees").with(admin("can_tuition_read")))
			.andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
	}

	private Establishment createEstablishment() {
		return LicensedEstablishmentFixture.create(establishmentRepository, licenseApplicationService,
			"TUI-" + UUID.randomUUID().toString().substring(0, 8), "Tuition Test School");
	}

	private static String feeRequest(String feeTypeId, String selection) {
		return "{\"name\":\"Multi-class tuition\",\"feeTypeId\":\"" + feeTypeId
			+ "\",\"amount\":100.00,\"currency\":\"USD\",\"dueDate\":\"2026-01-31\"," + selection + "}";
	}

	private String createStudent(String establishmentUrl) throws Exception {
		MvcResult result = mockMvc.perform(post(establishmentUrl + "/students")
			.with(admin("can_student_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"Ada\",\"lastName\":\"Lovelace\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
	}

	private void assertClassFeeScope(MvcResult feeResult, String establishmentUrl, String yearId,
		String schoolClassId, String otherStudentId) throws Exception {
		String response = feeResult.getResponse().getContentAsString();
		org.junit.jupiter.api.Assertions.assertEquals("SCHOOL_CLASS", JsonPath.read(response, "$.fee.scope"));
		org.junit.jupiter.api.Assertions.assertEquals(schoolClassId, JsonPath.read(response, "$.fee.schoolClassId"));
		org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(schoolClassId), JsonPath.read(response, "$.fee.schoolClassIds"));
		mockMvc.perform(get(establishmentUrl + "/school-years/" + yearId + "/students/" + otherStudentId + "/tuition-fees")
			.with(admin("can_tuition_read")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(0)));
	}


    @Test
    void createsFeeAndSplitScheduleAtomicallyForCurrentEnrollments() throws Exception {
        var school = LicensedEstablishmentFixture.create(establishmentRepository, licenseApplicationService,
            "FEE-" + UUID.randomUUID().toString().substring(0, 8), "Integrated fee");
        String base = "/api/v1/establishments/" + school.id();
        String year = createAcademicYear(base);
        String student = createStudent(base);
        String schoolClass = createClass(base, year, "INTEGRATED");
        createEnrollment(base, year, student, schoolClass);
        String type = createFeeType(base);
        String body = """
            {"name":"Integrated tuition","feeTypeId":"%s","amount":100,"currency":"XOF","dueDate":"2026-06-30",
             "paymentTerms":{"mode":"INSTALLMENTS","chargeMode":"ANNUAL","deposit":{"amount":25},"depositRequired":true,
              "installments":[{"label":"First","value":{"amount":25},"due":{"anchor":"FIXED","date":"2026-01-15"}},
                              {"label":"Second","value":{"amount":50},"due":{"anchor":"FIXED","date":"2026-06-30"}}]}}
            """.formatted(type);
        mockMvc.perform(post(base + "/school-years/" + year + "/tuition-fees")
            .with(feeScheduleAdmin()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.chargesCreated").value(1));
        mockMvc.perform(get(base + "/school-years/" + year + "/students/" + student + "/financial-summary")
            .with(admin("can_payment_schedule_read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.schedules[0].schedule.legacy").value(false))
            .andExpect(jsonPath("$.schedules[0].schedule.terms.mode").value("INSTALLMENTS"))
            .andExpect(jsonPath("$.schedules[0].schedule.minimumAtEnrollment").value(25))
            .andExpect(jsonPath("$.schedules[0].installments", hasSize(3)))
            .andExpect(jsonPath("$.schedules[0].installments[2].installment.amount").value(50));
    }

    @Test
    void rollsBackFeeAndPlanWhenIntegratedScheduleIsInvalid() throws Exception {
        var school = LicensedEstablishmentFixture.create(establishmentRepository, licenseApplicationService,
            "BAD-" + UUID.randomUUID().toString().substring(0, 8), "Invalid fee schedule");
        String base = "/api/v1/establishments/" + school.id();
        String year = createAcademicYear(base);
        String type = createFeeType(base);
        String body = """
            {"name":"Invalid split","feeTypeId":"%s","amount":100,"currency":"XOF","dueDate":"2026-06-30",
             "paymentTerms":{"mode":"INSTALLMENTS","chargeMode":"ANNUAL",
              "installments":[{"label":"Incomplete","value":{"amount":60},"due":{"anchor":"FIXED","date":"2026-06-30"}}]}}
            """.formatted(type);
        mockMvc.perform(post(base + "/school-years/" + year + "/tuition-fees")
            .with(feeScheduleAdmin()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get(base + "/school-years/" + year + "/tuition-fees").with(admin("can_tuition_read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get(base + "/payment-plans").with(admin("can_payment_plan_read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void requiresPlanCreationPermissionForIntegratedRules() throws Exception {
        var school = LicensedEstablishmentFixture.create(establishmentRepository, licenseApplicationService,
            "AUTH-" + UUID.randomUUID().toString().substring(0, 8), "Fee rules permissions");
        String base = "/api/v1/establishments/" + school.id();
        String year = createAcademicYear(base);
        String type = createFeeType(base);
        String body = """
            {"name":"Deferred fee","feeTypeId":"%s","amount":100,"currency":"XOF","dueDate":"2026-06-30",
             "paymentTerms":{"mode":"DEFERRED","chargeMode":"ANNUAL"}}
            """.formatted(type);
        mockMvc.perform(post(base + "/school-years/" + year + "/tuition-fees")
            .with(admin("can_tuition_create")).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isForbidden());
        mockMvc.perform(get(base + "/school-years/" + year + "/tuition-fees").with(admin("can_tuition_read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(post(base + "/school-years/" + year + "/tuition-fees")
            .with(feeScheduleAdmin()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated());
        String student = createStudent(base);
        String schoolClass = createClass(base, year, "DEFERRED");
        createEnrollment(base, year, student, schoolClass);
        mockMvc.perform(get(base + "/school-years/" + year + "/students/" + student + "/financial-summary")
            .with(admin("can_payment_schedule_read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.schedules[0].schedule.terms.mode").value("DEFERRED"))
            .andExpect(jsonPath("$.schedules[0].schedule.minimumAtEnrollment").value(0));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor feeScheduleAdmin() {
        return user("admin-tech").authorities(new SimpleGrantedAuthority("ADMIN_ACCESS"),
            new SimpleGrantedAuthority("can_tuition_create"), new SimpleGrantedAuthority("can_payment_plan_create"));
    }

	private String createFeeType(String establishmentUrl) throws Exception {
		return createFeeType(establishmentUrl, "TUITION");
	}

	private String createFeeType(String establishmentUrl, String code) throws Exception {
		MvcResult response = mockMvc.perform(post(establishmentUrl + "/tuition-fee-types")
			.with(admin("can_tuition_fee_type_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"" + code + "\",\"name\":\"" + ("TUITION".equals(code) ? "Tuition" : code) + "\"}"))
			.andExpect(status().isCreated())
			.andReturn();
		return JsonPath.read(response.getResponse().getContentAsString(), "$.id");
	}

	private String createAcademicYear(String establishmentUrl) throws Exception {
		MvcResult result = mockMvc.perform(post(establishmentUrl + "/school-years")
			.with(admin("can_academic_year_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"2025-2026\",\"startsOn\":\"2025-09-01\",\"endsOn\":\"2026-06-30\"}"))
			.andExpect(status().isCreated()).andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
	}

	private String createClass(String establishmentUrl, String yearId, String code) throws Exception {
		MvcResult result = mockMvc.perform(post(establishmentUrl + "/classes")
			.with(admin("can_school_class_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"" + code + "\",\"name\":\"Class " + code + "\"}"))
			.andExpect(status().isCreated()).andReturn();
		String classId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
		mockMvc.perform(post(establishmentUrl + "/school-years/" + yearId + "/classes/" + classId + "/classrooms")
			.with(admin("can_school_class_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"A\",\"name\":\"Class " + code + "\",\"maxStudents\":40}"))
			.andExpect(status().isCreated());
		return classId;
	}

	private void createEnrollment(String establishmentUrl, String yearId, String studentId, String schoolClassId)
		throws Exception {
		mockMvc.perform(post(establishmentUrl + "/school-years/" + yearId + "/enrollments")
			.with(admin("can_enrollment_create"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"studentId\":\"" + studentId + "\",\"schoolClassId\":\"" + schoolClassId + "\"}"))
			.andExpect(status().isCreated());
	}

	private MvcResult recordPayment(String establishmentUrl, String yearId, String studentId, String chargeId, String amount)
		throws Exception {
		return mockMvc.perform(post(establishmentUrl + "/school-years/" + yearId + "/students/" + studentId
			+ "/tuition-fees/" + chargeId + "/payments")
			.with(admin("can_payment_record"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"amount\":" + amount + ",\"paymentMethodCode\":\"CASH\",\"reference\":\"cash-001\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.receiptNumber").isNotEmpty())
			.andReturn();
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor admin(String permission) {
		return user("admin-tech").authorities(new SimpleGrantedAuthority("ADMIN_ACCESS"),
			new SimpleGrantedAuthority(permission));
	}
}
