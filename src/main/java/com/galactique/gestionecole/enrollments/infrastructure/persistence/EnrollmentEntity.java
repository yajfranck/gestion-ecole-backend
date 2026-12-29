package com.galactique.gestionecole.enrollments.infrastructure.persistence;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import com.galactique.gestionecole.enrollments.domain.Enrollment;

@Entity
@Table(name = "enrollments", uniqueConstraints = @UniqueConstraint(
	name = "uq_enrollments_student_year", columnNames = {"student_id", "academic_year_id", "cancellation_key"}))
public class EnrollmentEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false)
	private UUID establishmentId;

	@Column(nullable = false)
	private UUID studentId;

	@Column(nullable = false)
	private UUID academicYearId;

	@Column(nullable = false)
	private UUID schoolClassId;

	private UUID classroomId;

	@Column(nullable = false, updatable = false)
	private boolean advanceAccepted;

	@Column(length = 255, updatable = false)
	private String paymentDecisionBy;

	@Column(nullable = false, updatable = false)
	private Instant createdAt;

    @Column(nullable=false,length=16)
    private String status = "ACTIVE";
    private Instant cancelledAt;
    @Column(length=100)
    private String cancelledBy;
    @Column(length=1000)
    private String cancellationReason;
	private Boolean repeating;
    /** Zéro tant que l’inscription est active, puis son propre identifiant : l’unicité ne porte que sur les inscriptions actives. */
    @Column(nullable=false)
    private UUID cancellationKey = new UUID(0, 0);

    public void cancel(Instant at,String actor,String reason) {
        status="CANCELLED";cancelledAt=at;cancelledBy=actor;cancellationReason=reason;cancellationKey=id;
    }
	protected EnrollmentEntity() {
	}

	public EnrollmentEntity(UUID establishmentId, UUID studentId, UUID academicYearId, UUID schoolClassId, UUID classroomId,
		boolean advanceAccepted, String paymentDecisionBy) {
		this.establishmentId = establishmentId;
		this.studentId = studentId;
		this.academicYearId = academicYearId;
		this.schoolClassId = schoolClassId;
		this.classroomId = classroomId;
		this.advanceAccepted = advanceAccepted;
		this.paymentDecisionBy = paymentDecisionBy;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

	public Enrollment toDomain() {
		return new Enrollment(id, establishmentId, studentId, academicYearId, schoolClassId, classroomId,
			advanceAccepted, paymentDecisionBy, createdAt, status, cancelledAt, cancelledBy, cancellationReason, repeating);
	}

	public void changeRepeating(Boolean repeating) { this.repeating = repeating; }

	public void changeClassroom(UUID classroomId) { this.classroomId = classroomId; }
}
