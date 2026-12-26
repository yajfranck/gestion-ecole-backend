package com.galactique.gestionecole.establishments.infrastructure.persistence;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "establishments")
public class EstablishmentEntity {
	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, unique = true, length = 40)
	private String code;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(length = 100)
	private String city;

	// Table de liaison sans donnée propre : une collection d’éléments suffit et évite une entité dédiée.
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "establishment_types",
		joinColumns = @JoinColumn(name = "establishment_id", nullable = false))
	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, length = 32)
	private Set<EstablishmentType> types = EnumSet.noneOf(EstablishmentType.class);

	@Column(nullable = false)
	private boolean enabled = true;

	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	@Column(nullable = false)
	private Instant updatedAt;

	protected EstablishmentEntity() {
	}

	public EstablishmentEntity(String code, String name, String city, Set<EstablishmentType> types) {
		this.code = code;
		this.name = name;
		this.city = city;
		this.types = copyOf(types);
	}

	@PrePersist
	void onCreate() {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	void onUpdate() {
		updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

	public UUID getId() {
		return id;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public String getCity() {
		return city;
	}

	public Set<EstablishmentType> getTypes() {
		return types;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void disable() {
		this.enabled = false;
	}

	public void enable() {
		this.enabled = true;
	}

	public void update(String code, String name, String city, Set<EstablishmentType> types) {
		this.code = code;
		this.name = name;
		this.city = city;
		// Vider puis recharger la collection gérée par Hibernate plutôt que remplacer sa référence.
		this.types.clear();
		this.types.addAll(types);
	}

	private static Set<EstablishmentType> copyOf(Set<EstablishmentType> types) {
		return types.isEmpty() ? EnumSet.noneOf(EstablishmentType.class) : EnumSet.copyOf(types);
	}
}