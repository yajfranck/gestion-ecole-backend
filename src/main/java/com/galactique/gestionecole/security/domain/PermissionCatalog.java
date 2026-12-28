package com.galactique.gestionecole.security.domain;

import java.util.Set;

/** Permissions that cannot be delegated through an establishment role or position. */
public final class PermissionCatalog {
	public static final Set<String> PLATFORM_ONLY = Set.of(
		"can_employee_assign_administrator", "can_user_read", "can_platform_role_read", "can_platform_role_create", "can_platform_role_update",
		"can_establishment_onboard", "can_establishment_delete",
		"can_license_offer_read", "can_license_offer_create", "can_license_assign",
		"can_license_suspend", "can_license_reactivate", "can_license_end", "can_license_event_read",
		"can_platform_audit_event_read", "can_establishment_module_read", "can_establishment_module_update",
		"can_subscription_read_all", "can_subscription_create", "can_subscription_update",
		"can_saas_invoice_create", "can_saas_payment_record",
		"can_technical_admin_read", "can_technical_admin_create", "can_technical_admin_update");

	/** Réservées au super administrateur : aucune gestion de rôle ne peut les ajouter ou les retirer. */
	public static final Set<String> SUPER_ADMIN_ONLY = Set.of("can_technical_admin_create", "can_technical_admin_update");

	private PermissionCatalog() { }

	public static boolean isPlatformOnly(String code) { return PLATFORM_ONLY.contains(code); }
}
