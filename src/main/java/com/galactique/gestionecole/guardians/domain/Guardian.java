package com.galactique.gestionecole.guardians.domain;

import java.time.Instant;
import java.util.UUID;

public record Guardian(UUID id, String firstName, String lastName, String email,
	UUID userAccountId, boolean enabled, Instant createdAt, String phone, String postalAddress, GuardianRelationship relationship) {
    public Guardian(UUID id,String firstName,String lastName,String email,UUID userAccountId,boolean enabled,Instant createdAt) {
        this(id,firstName,lastName,email,userAccountId,enabled,createdAt,null,null,null);
    }
    public Guardian withContact(String phone,String postalAddress,GuardianRelationship relationship) {
        return new Guardian(id,firstName,lastName,email,userAccountId,enabled,createdAt,phone,postalAddress,relationship);
    }
}