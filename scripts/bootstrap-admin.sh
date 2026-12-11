#!/usr/bin/env bash
# Cree le premier compte administrateur de plateforme dans la base de production.
#
# Pourquoi ce script existe : les migrations de production ne creent aucun compte.
# application-production.yaml fixe « locations: classpath:db/migration », et le
# seul amorcage de compte du projet est
# db/migration-local/V2__seed_local_admin_account.sql, qui ne s'execute jamais
# hors du profil local. Une base neuve n'a donc aucune ligne dans
# security_user_accounts, et toute tentative de connexion echoue en
# BadCredentialsException : Spring Security convertit UsernameNotFoundException
# en BadCredentialsException (hideUserNotFoundExceptions, actif par defaut), si
# bien que « compte absent » et « mot de passe faux » produisent le meme journal.
#
# Ce travail reste volontairement hors des migrations Flyway : un hash de mot de
# passe est un secret, il n'a pas sa place dans un fichier versionne.
#
# Le role ADMIN, lui, existe deja en production (V1, V18 et V19 l'amorcent avec
# le perimetre PLATFORM et ses permissions). Il suffit donc de creer le compte et
# de le rattacher a ce role. Aucune ligne « employees » n'est requise : le compte
# admin-tech du profil local n'en a pas non plus.
#
# Usage :
#   sudo bash bootstrap-admin.sh [nom-utilisateur]           # creer le compte
#   sudo bash bootstrap-admin.sh --reset [nom-utilisateur]   # changer son mot de passe
#
# Les deux modes existent parce que le journal ne permet pas de les distinguer :
# « Login rejected (BadCredentialsException) » signifie indifferemment compte
# absent ou mot de passe faux. Le mode creation refuse un compte existant et le
# mode --reset refuse un compte absent : aucun des deux ne peut agir par erreur.
#
# Le mot de passe est demande de facon masquee : il ne passe ni par argv ni par
# l'historique du shell, et n'apparait dans aucun journal.
set -euo pipefail

COMPOSE_PROJECT_DIR="${COMPOSE_PROJECT_DIR:-/opt/projects/school_maangeemnt}"
POSTGRES_SERVICE="${POSTGRES_SERVICE:-postgres}"
ROLE_CODE="${ROLE_CODE:-ADMIN}"

die() {
	echo "Erreur : $*" >&2
	exit 1
}

[ -d "$COMPOSE_PROJECT_DIR" ] || die "repertoire projet introuvable : $COMPOSE_PROJECT_DIR"
command -v docker >/dev/null 2>&1 || die "docker est introuvable."
command -v python3 >/dev/null 2>&1 || die "python3 est introuvable."
python3 -c 'import bcrypt' 2>/dev/null || die "le module python3 bcrypt est absent (paquet python3-bcrypt)."

# Compose v2 (plugin) ou v1 (binaire autonome).
if docker compose version >/dev/null 2>&1; then
	compose() { docker compose "$@"; }
elif command -v docker-compose >/dev/null 2>&1; then
	compose() { docker-compose "$@"; }
else
	die "ni « docker compose » ni « docker-compose » n'est disponible."
fi

cd "$COMPOSE_PROJECT_DIR"
[ -f .env ] || die "fichier .env introuvable dans $COMPOSE_PROJECT_DIR"

# POSTGRES_USER et POSTGRES_DB alimentent deja le service postgres et le backend.
# shellcheck disable=SC1091
set -a
. ./.env
set +a
: "${POSTGRES_USER:?POSTGRES_USER est absent du .env}"
: "${POSTGRES_DB:?POSTGRES_DB est absent du .env}"

reset_mode=0
if [ "${1:-}" = "--reset" ]; then
	reset_mode=1
	shift
fi

username="${1:-}"
if [ -z "$username" ]; then
	printf "Nom d'utilisateur du compte administrateur : "
	read -r username
fi
[ -n "$username" ] || die "le nom d'utilisateur est obligatoire."
# La colonne username est VARCHAR(100) NOT NULL UNIQUE (V1).
[ "${#username}" -le 100 ] || die "le nom d'utilisateur depasse 100 caracteres."
# Le nom est interpole dans les requetes de controle ci-dessous : le restreindre
# a un jeu sans quote ni espace ferme toute injection SQL par ce chemin. Les
# formes utilisees par le projet restent acceptees (« admin-tech », une adresse).
case "$username" in
	*[!A-Za-z0-9._@-]*)
		die "nom d'utilisateur invalide ; caracteres autorises : lettres, chiffres, point, tiret, souligne, arobase." ;;
esac

# psql dans le conteneur, sans mot de passe : la connexion locale par socket
# Unix est deja approuvee pour le superutilisateur de l'image.
psql_run() {
	compose exec -T "$POSTGRES_SERVICE" \
		psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" "$@"
}
psql_value() {
	psql_run --no-align --tuples-only --quiet --command "$1" | tr -d '[:space:]'
}

psql_run --quiet --command 'SELECT 1' >/dev/null 2>&1 \
	|| die "connexion impossible a la base « $POSTGRES_DB » via le service « $POSTGRES_SERVICE »."

existing_accounts=$(psql_value 'SELECT COUNT(*) FROM security_user_accounts')
echo "Comptes presents dans security_user_accounts : $existing_accounts"

account_exists=$(psql_value "SELECT COUNT(*) FROM security_user_accounts WHERE username = '$username'")

if [ "$reset_mode" = "1" ]; then
	[ "$account_exists" = "1" ] \
		|| die "le compte « $username » n'existe pas ; relancer sans --reset pour le creer."
	# enabled et locked sont lus a chaque connexion : un compte desactive ou
	# verrouille echouerait en DisabledException ou LockedException, pas en
	# BadCredentialsException. Le signaler plutot que de le corriger en silence.
	account_state=$(psql_value "
		SELECT enabled || '/' || locked
		FROM security_user_accounts WHERE username = '$username'
	")
	echo "Compte « $username » trouve (enabled/locked : $account_state)."
	case "$account_state" in
		t/f|true/false) : ;;
		*) echo "Attention : ce compte est desactive ou verrouille ; changer le mot de passe ne suffira pas." >&2 ;;
	esac
else
	[ "$account_exists" = "0" ] \
		|| die "le compte « $username » existe deja ; relancer avec --reset pour changer son mot de passe."

	# Le role doit exister et etre un role de plateforme (establishment_id IS NULL),
	# sinon le compte serait cree sans aucune autorite utile.
	role_count=$(psql_value "SELECT COUNT(*) FROM security_roles WHERE code = '$ROLE_CODE' AND establishment_id IS NULL")
	[ "$role_count" = "1" ] || die "role de plateforme « $ROLE_CODE » introuvable ou ambigu (trouve : $role_count)."
fi

printf 'Mot de passe (masque, 12 a 72 caracteres) : '
read -rs password
echo
printf 'Confirmation : '
read -rs password_confirmation
echo
[ "$password" = "$password_confirmation" ] || die "les deux saisies different."
unset password_confirmation

# Memes bornes que l'application : AcceptEmployeeInvitationRequest impose
# @Size(min = 12, max = 72). 72 est aussi la limite de bcrypt, qui tronque
# au-dela, et un caractere non ASCII compte plusieurs octets.
password_bytes=$(printf '%s' "$password" | wc -c | tr -d '[:space:]')
[ "$password_bytes" -ge 12 ] || die "mot de passe trop court : 12 octets au minimum."
[ "$password_bytes" -le 72 ] || die "mot de passe trop long : 72 octets au maximum (limite de bcrypt)."

# Hash genere hors de la ligne de commande : le mot de passe arrive par stdin,
# il n'apparait donc pas dans « ps ». BCryptPasswordEncoder accepte les
# prefixes $2a$, $2y$ et $2b$ ; python-bcrypt produit $2b$.
password_hash=$(printf '%s' "$password" | python3 -c '
import bcrypt, sys
secret = sys.stdin.buffer.read()
sys.stdout.write(bcrypt.hashpw(secret, bcrypt.gensalt(rounds=10)).decode("ascii"))
')
unset password
case "$password_hash" in
	'$2b$10$'*) : ;;
	*) die "hash bcrypt inattendu ; abandon sans ecriture." ;;
esac

# Le hash passe par une variable psql et « :'hash' » le cite correctement : il
# n'est jamais interpole dans la chaine SQL par le shell.
if [ "$reset_mode" = "1" ]; then
	psql_run --quiet --set=ON_ERROR_STOP=1 \
		--variable="account_username=$username" \
		--variable="password_hash=$password_hash" \
		--file - <<'SQL_EOF'
BEGIN;

UPDATE security_user_accounts
SET password_hash = :'password_hash', updated_at = CURRENT_TIMESTAMP
WHERE username = :'account_username';

-- Les refresh tokens sont persistes dans security_refresh_tokens : sans cette
-- suppression, une session ouverte avec l'ancien mot de passe continuerait a se
-- renouveler. Les roles et les liens du compte ne sont pas touches.
DELETE FROM security_refresh_tokens
WHERE user_account_id IN (
	SELECT id FROM security_user_accounts WHERE username = :'account_username'
);

COMMIT;
SQL_EOF

	echo "Mot de passe du compte « $username » remplace ; ses refresh tokens sont revoques."
else
	psql_run --quiet --set=ON_ERROR_STOP=1 \
		--variable="account_username=$username" \
		--variable="password_hash=$password_hash" \
		--variable="role_code=$ROLE_CODE" \
		--file - <<'SQL_EOF'
BEGIN;

INSERT INTO security_user_accounts (
	id, username, password_hash, enabled, locked, created_at, updated_at
)
VALUES (
	gen_random_uuid(), :'account_username', :'password_hash',
	TRUE, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
);

INSERT INTO security_user_roles (user_account_id, role_id)
SELECT account.id, role.id
FROM security_user_accounts account
JOIN security_roles role
	ON role.code = :'role_code' AND role.establishment_id IS NULL
WHERE account.username = :'account_username';

COMMIT;
SQL_EOF

	granted_roles=$(psql_value "
		SELECT COUNT(*)
		FROM security_user_roles link
		JOIN security_user_accounts account ON account.id = link.user_account_id
		WHERE account.username = '$username'
	")
	[ "$granted_roles" = "1" ] \
		|| die "le compte a ete cree mais le rattachement au role a echoue (liens : $granted_roles)."

	echo "Compte « $username » cree et rattache au role $ROLE_CODE."
fi
echo "Verifier la connexion :"
echo "  curl -sS -o /dev/null -w '%{http_code}\\n' -X POST http://127.0.0.1:8080/api/v1/login \\"
echo "    -H 'Content-Type: application/json' \\"
echo "    -d '{\"login\":\"$username\",\"password\":\"<le mot de passe saisi>\"}'"
