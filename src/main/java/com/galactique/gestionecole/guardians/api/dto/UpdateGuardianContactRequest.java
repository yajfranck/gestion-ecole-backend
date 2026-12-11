package com.galactique.gestionecole.guardians.api.dto;

import jakarta.validation.constraints.Size;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;

public record UpdateGuardianContactRequest(@Size(max=40) String phone,@Size(max=254) String postalAddress,GuardianRelationship relationship) { }
