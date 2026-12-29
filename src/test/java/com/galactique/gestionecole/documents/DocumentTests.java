package com.galactique.gestionecole.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.galactique.gestionecole.documents.application.DocumentBrandingService;
import com.galactique.gestionecole.documents.application.DocumentType;
import com.galactique.gestionecole.support.SchoolWorld;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class DocumentTests {
	@TempDir
	static Path storage;

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("app.learning.storage-root", () -> storage.toString());
	}

	@Autowired
	private ApplicationContext context;
	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private DocumentBrandingService branding;

	private SchoolWorld world;
	private SchoolWorld.School school;
	private UUID student;

	@BeforeEach
	void setUp() {
		world = new SchoolWorld(context);
		school = world.school();
		student = world.student(school);
	}

	@Test
	void theCertificateCarriesTheLogoAndACodeAnyoneCanVerify() throws Exception {
		upload(school.url() + "/logo", image(1200, 600, "png"), "image/png", "can_establishment_update").andExpect(status().isNoContent());
		UUID enrollment = enrollment();
		world.send(put(school.yearUrl() + "/enrollments/" + enrollment + "/repeating"), "admin-tech", "{\"repeating\":true}",
			"can_enrollment_update").andExpect(status().isOk()).andExpect(jsonPath("$.repeating").value(true));
		jdbc.update("UPDATE students SET gender = 'FEMALE', place_of_birth = 'Bafoussam', national_student_number = ?, "
			+ "date_of_birth = DATE '2012-03-01' WHERE id = ?", "MAT" + student.toString().substring(0, 8).toUpperCase(), student);
		byte[] pdf = world.send(get(school.yearUrl() + "/students/" + student + "/enrollment-certificate/pdf"), "admin-tech", null,
			"can_enrollment_certificate_read").andExpect(status().isOk())
			.andReturn().getResponse().getContentAsByteArray();
		Files.write(Path.of("target", "certificate-with-logo.pdf"), pdf);
		var reader = new org.openpdf.text.pdf.PdfReader(pdf);
		String text = new org.openpdf.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1).replaceAll("[\\s\\u00A0]+", " ");
		assertEquals(1, reader.getNumberOfPages());
		reader.close();
		for (String expected : new String[] {"1er mars 2012 à Bafoussam, sexe féminin", "Matricule national : MAT", "(redoublant(e))"}) {
			assertTrue(text.contains(expected), text);
		}

		var marks = branding.branding(school.id(), DocumentType.ENROLLMENT_CERTIFICATE, enrollment);
		assertEquals(600, marks.logo().getWidth());
		assertEquals(300, marks.logo().getHeight());
		String code = jdbc.queryForObject("SELECT code FROM document_verifications WHERE subject_id = ?", String.class, enrollment);
		assertTrue(decode(marks.qrCode()).endsWith("/verification/" + code));
		mockMvc.perform(get("/api/v1/document-verifications/" + code)).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("VALID")).andExpect(jsonPath("$.type").value("ENROLLMENT_CERTIFICATE"))
			.andExpect(jsonPath("$.academicYearName").value("Year"));
		jdbc.update("UPDATE enrollments SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, cancelled_by = 'x', "
			+ "cancellation_reason = 'x', cancellation_key = id WHERE id = ?", enrollment);
		mockMvc.perform(get("/api/v1/document-verifications/" + code)).andExpect(jsonPath("$.status").value("CANCELLED"));
		mockMvc.perform(get("/api/v1/document-verifications/inconnu")).andExpect(status().isNotFound());
	}

	@Test
	void picturesAreReencodedReplacedAndLimitedToTheSchool() throws Exception {
		String url = school.url() + "/students/" + student + "/photo";
		world.send(get(url), "admin-tech", null, "can_student_read").andExpect(status().isNotFound());
		upload(url, image(300, 400, "jpg"), "image/jpeg", "can_student_update").andExpect(status().isNoContent());
		upload(url, image(900, 1200, "jpg"), "image/jpeg", "can_student_update").andExpect(status().isNoContent());
		byte[] stored = world.send(get(url), "admin-tech", null, "can_student_read").andExpect(status().isOk())
			.andReturn().getResponse().getContentAsByteArray();
		assertEquals(600, ImageIO.read(new ByteArrayInputStream(stored)).getHeight());
		assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM student_photos WHERE student_id = ?", Integer.class, student));

		upload(url, "%PDF-1.4".getBytes(), "image/png", "can_student_update").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_PICTURE"));
		upload(url, new byte[] {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3}, "image/png", "can_student_update").andExpect(status().isBadRequest());
		upload(url, image(10, 10, "png"), "image/png", "can_student_read").andExpect(status().isForbidden());

		var outsider = world.employee(world.school());
		world.send(get(url), outsider.email(), null, "can_student_read").andExpect(status().is4xxClientError());
		world.send(delete(school.url() + "/logo"), outsider.email(), null, "can_establishment_update").andExpect(status().isForbidden());
		world.send(delete(url), "admin-tech", null, "can_student_update").andExpect(status().isNoContent());
		world.send(get(url), "admin-tech", null, "can_student_read").andExpect(status().isNotFound());
	}

	private ResultActions upload(String url, byte[] bytes, String type, String permission) throws Exception {
		var request = multipart(url).file(new MockMultipartFile("file", "image", type, bytes));
		request.with(raw -> {
			raw.setMethod("PUT");
			return raw;
		});
		return mockMvc.perform(request.with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
			.user("admin-tech").authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(permission))));
	}

	private UUID enrollment() {
		return jdbc.queryForObject("SELECT id FROM enrollments WHERE student_id = ?", UUID.class, student);
	}

	private static byte[] image(int width, int height, String format) throws Exception {
		var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		var graphics = image.createGraphics();
		graphics.setColor(java.awt.Color.ORANGE);
		graphics.fillOval(0, 0, width, height);
		graphics.dispose();
		var output = new ByteArrayOutputStream();
		ImageIO.write(image, format, output);
		return output.toByteArray();
	}

	private static String decode(BufferedImage image) throws Exception {
		int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
		return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
			new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels)))).getText();
	}
}
