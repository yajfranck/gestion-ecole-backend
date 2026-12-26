package com.galactique.gestionecole.employees.application;

import java.util.UUID;

public record UpdateEmployeeCommand(String firstName, String lastName, String email, UUID positionId) {
}