package com.galactique.gestionecole.guardians.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "guardian_student_links")
public class GuardianStudentLinkEntity {
	@Id
	private UUID id;
	@Column(nullable = false)
	private UUID guardianId;
	@Column(nullable = false)
	private UUID studentId;
	@Column(nullable = false, updatable = false)
	private Instant createdAt;
    @Column(length=40) private String phone;
    @Column(length=254) private String postalAddress;
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(length=16) private com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship;
    public String getPhone() { return phone; }
    public String getPostalAddress() { return postalAddress; }
    public com.galactique.gestionecole.guardians.domain.GuardianRelationship getRelationship() { return relationship; }
    public void updateContact(String phone,String postalAddress,com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship) {
        this.phone=phone;this.postalAddress=postalAddress;this.relationship=relationship;
    }

	protected GuardianStudentLinkEntity() {
	}

	public GuardianStudentLinkEntity(UUID guardianId, UUID studentId) {
		this.id = UUID.randomUUID();
		this.guardianId = guardianId;
		this.studentId = studentId;
		this.createdAt = Instant.now();
	}
}