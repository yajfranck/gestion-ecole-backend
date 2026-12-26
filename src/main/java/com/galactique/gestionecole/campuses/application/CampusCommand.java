package com.galactique.gestionecole.campuses.application;

/** À la création, code et nom sont obligatoires ; à la modification, un champ nul reste inchangé et un texte vide efface un champ facultatif. */
public record CampusCommand(String code, String name, String address, String city, String phone) {
}
