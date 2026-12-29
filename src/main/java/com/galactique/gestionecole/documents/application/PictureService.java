package com.galactique.gestionecole.documents.application;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.shared.files.PrivateDocumentStorage;
import com.galactique.gestionecole.shared.files.PrivateDocumentStorage.Folder;
import com.galactique.gestionecole.students.application.StudentApplicationService;

/** Logo de l'école et photo de l'élève, une seule image chacun ; en envoyer une remplace la précédente. */
@Service
public class PictureService {
	public record Picture(byte[] content, String mediaType) { }

	private static final Logger logger = LoggerFactory.getLogger(PictureService.class);

	private final JdbcTemplate jdbc;
	private final PrivateDocumentStorage storage;
	private final CallerScopeService callerScope;
	private final StudentApplicationService students;
	private final Clock clock;

	public PictureService(JdbcTemplate jdbc, PrivateDocumentStorage storage, CallerScopeService callerScope,
		StudentApplicationService students, Clock clock) {
		this.jdbc = jdbc;
		this.storage = storage;
		this.callerScope = callerScope;
		this.students = students;
		this.clock = clock;
	}

	@Transactional
	public void saveLogo(UUID establishmentId, byte[] bytes, String mediaType, String username) {
		callerScope.requireEstablishment(username, establishmentId);
		// PNG : un logo garde sa transparence.
		replace(Slot.LOGO, establishmentId, PictureNormalizer.normalize(bytes, mediaType, "png"), "image/png", username);
	}

	@Transactional
	public void deleteLogo(UUID establishmentId, String username) {
		callerScope.requireEstablishment(username, establishmentId);
		delete(Slot.LOGO, establishmentId);
	}

	@Transactional(readOnly = true)
	public Picture findLogo(UUID establishmentId, String username) {
		callerScope.requireEstablishment(username, establishmentId);
		return findLogo(establishmentId).orElseThrow(DocumentNotFoundException::new);
	}

	/** Pour l'impression : un fichier illisible n'empêche pas de délivrer le document. */
	@Transactional(readOnly = true)
	public Optional<Picture> findLogo(UUID establishmentId) {
		return find(Slot.LOGO, establishmentId);
	}

	@Transactional
	public void savePhoto(UUID establishmentId, UUID studentId, byte[] bytes, String mediaType, EmployeeActor actor) {
		students.findById(establishmentId, studentId, actor);
		replace(Slot.PHOTO, studentId, PictureNormalizer.normalize(bytes, mediaType, "jpg"), "image/jpeg", actor.username());
	}

	@Transactional
	public void deletePhoto(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		students.findIncludingArchived(establishmentId, studentId, actor);
		delete(Slot.PHOTO, studentId);
	}

	@Transactional(readOnly = true)
	public Picture findPhoto(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		students.findIncludingArchived(establishmentId, studentId, actor);
		return find(Slot.PHOTO, studentId).orElseThrow(DocumentNotFoundException::new);
	}

	private enum Slot {
		LOGO(Folder.LOGOS, "establishment_logos", "establishment_id"), PHOTO(Folder.STUDENT_PHOTOS, "student_photos", "student_id");

		private final Folder folder;
		private final String table;
		private final String key;

		Slot(Folder folder, String table, String key) {
			this.folder = folder;
			this.table = table;
			this.key = key;
		}
	}

	private void replace(Slot slot, UUID owner, byte[] bytes, String mediaType, String username) {
		delete(slot, owner);
		var stored = storage.store(slot.folder, bytes, "image" + ("image/png".equals(mediaType) ? ".png" : ".jpg"), mediaType);
		jdbc.update("INSERT INTO " + slot.table + " (" + slot.key + ", storage_key, media_type, updated_by, updated_at) VALUES (?, ?, ?, ?, ?)",
			owner, stored.storageKey(), mediaType, username, OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
	}

	private void delete(Slot slot, UUID owner) {
		jdbc.queryForList("SELECT storage_key FROM " + slot.table + " WHERE " + slot.key + " = ? FOR UPDATE", String.class, owner)
			.forEach(storageKey -> storage.deleteOnCommit(slot.folder, storageKey));
		jdbc.update("DELETE FROM " + slot.table + " WHERE " + slot.key + " = ?", owner);
	}

	private Optional<Picture> find(Slot slot, UUID owner) {
		record Stored(String storageKey, String mediaType) { }
		return jdbc.query("SELECT storage_key, media_type FROM " + slot.table + " WHERE " + slot.key + " = ?",
			(rs, row) -> new Stored(rs.getString(1), rs.getString(2)), owner).stream().findFirst().flatMap(stored -> {
				try (var input = storage.open(slot.folder, stored.storageKey())) {
					return Optional.of(new Picture(input.readAllBytes(), stored.mediaType()));
				} catch (IOException | RuntimeException exception) {
					logger.warn("Stored picture could not be read: table={}", slot.table, exception);
					return Optional.empty();
				}
			});
	}
}
