#!/usr/bin/env bash
#
# Deploie le backend gestion-ecole a partir de l'archive d'image deposee par
# Jenkins, puis redemarre le conteneur et attend qu'il soit sain.
#
# Le pipeline Jenkins ne demarre aucun conteneur : il publie
# <IMAGE_NAME>-<sha12>-<build>.tar.gz dans ARCHIVE_DIR, de facon atomique
# (transfert en .part puis mv). Ce script ferme la boucle.
#
# Installation :
#   install -m 750 deploy-backend.sh /opt/gestion-ecole/bin/deploy-backend.sh
#
# Usage :
#   deploy-backend.sh [--force] [--dry-run] [--archive CHEMIN] [--help]
#
# Reglages par variables d'environnement (valeurs par defaut ci-dessous).

set -euo pipefail

COMPOSE_PROJECT_DIR=${COMPOSE_PROJECT_DIR:-/opt/projects/school_maangeemnt}
ARCHIVE_DIR=${ARCHIVE_DIR:-/opt/gestion-ecole/images/backend}
IMAGE_NAME=${IMAGE_NAME:-gestion-ecole-api}
SERVICE_NAME=${SERVICE_NAME:-backend}
ENV_KEY=${ENV_KEY:-BACKEND_IMAGE_TAG}
# Nombre d'images locales conservees, les plus recentes d'abord. La valeur 2
# garde l'image en service et la precedente, cible d'un retour arriere, et
# rien de plus : une archive pesant ~180 Mo, l'hote ne sert pas d'historique.
KEEP_IMAGES=${KEEP_IMAGES:-2}
# Nombre d'archives conservees dans ARCHIVE_DIR, les plus recentes d'abord. La
# valeur 1 ne garde que le dernier depot du pipeline : l'hote n'accumule plus
# ~180 Mo par build. Un retour arriere passe alors par l'image precedente,
# conservee par KEEP_IMAGES, et non plus par une ancienne archive.
KEEP_ARCHIVES=${KEEP_ARCHIVES:-1}
HEALTH_TIMEOUT=${HEALTH_TIMEOUT:-240}
LOCK_FILE=${LOCK_FILE:-/var/lock/gestion-ecole-deploy.lock}

force=false
dry_run=false
archive=""

log()  { printf '%s  %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"; }
warn() { printf '%s  ATTENTION: %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*" >&2; }
die()  { printf '%s  ERREUR: %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*" >&2; exit 1; }

usage() {
    sed -n '3,16p' "$0" | sed 's/^# \{0,1\}//'
    exit 0
}

while [ $# -gt 0 ]; do
    case $1 in
        --force)   force=true; shift ;;
        --dry-run) dry_run=true; shift ;;
        --archive) [ $# -ge 2 ] || die "--archive attend un chemin."; archive=$2; shift 2 ;;
        --help|-h) usage ;;
        *)         die "Option inconnue : $1 (voir --help)" ;;
    esac
done

# --- Prerequis ---------------------------------------------------------------

command -v docker >/dev/null 2>&1 || die "docker est introuvable dans le PATH."
docker info >/dev/null 2>&1 || die "Le demon Docker est injoignable. Droits insuffisants ?"
# Sans flock, le verrou plus bas ne protegerait rien : on refuse plutot que de
# laisser croire qu'un deploiement concurrent est en cours.
command -v flock >/dev/null 2>&1 || die "flock est introuvable (paquet util-linux)."

if docker compose version >/dev/null 2>&1; then
    compose() { docker compose "$@"; }
elif command -v docker-compose >/dev/null 2>&1; then
    compose() { docker-compose "$@"; }
else
    die "Ni « docker compose » ni « docker-compose » n'est disponible."
fi

[ -d "$COMPOSE_PROJECT_DIR" ] || die "Repertoire de projet absent : $COMPOSE_PROJECT_DIR"
env_file="$COMPOSE_PROJECT_DIR/.env"
[ -f "$env_file" ] || die "Fichier .env absent : $env_file"

case $KEEP_IMAGES in
    ''|*[!0-9]*) die "KEEP_IMAGES doit etre un entier ; valeur lue : $KEEP_IMAGES" ;;
esac
[ "$KEEP_IMAGES" -ge 1 ] || die "KEEP_IMAGES doit valoir au moins 1 pour conserver l'image deployee."
[ "$KEEP_IMAGES" -ge 2 ] || warn "KEEP_IMAGES=1 : aucune image precedente ne sera conservee pour un retour arriere."

case $KEEP_ARCHIVES in
    ''|*[!0-9]*) die "KEEP_ARCHIVES doit etre un entier ; valeur lue : $KEEP_ARCHIVES" ;;
esac
[ "$KEEP_ARCHIVES" -ge 1 ] || die "KEEP_ARCHIVES doit valoir au moins 1 pour conserver l'archive deployee."

# --- Verrou : empeche deux deploiements simultanes ---------------------------

exec 9>"$LOCK_FILE"
if ! flock -n 9; then
    log "Un autre deploiement est en cours ; rien a faire."
    exit 0
fi

# --- Choix de l'archive ------------------------------------------------------

if [ -n "$archive" ]; then
    [ -f "$archive" ] || die "Archive introuvable : $archive"
else
    # Tri par date de depot : le sha de commit n'est pas chronologique.
    # Le motif ne prend que .tar.gz, donc jamais un transfert .part en cours.
    # Les noms viennent du pipeline (nom d'image, sha hexadecimal, numero de
    # build) : sans espace ni retour a la ligne, « ls -1t » est sur ici.
    archive=$(ls -1t "$ARCHIVE_DIR/$IMAGE_NAME"-*.tar.gz 2>/dev/null | head -n 1 || true)
    [ -n "$archive" ] || die "Aucune archive $IMAGE_NAME-*.tar.gz dans $ARCHIVE_DIR"
fi

archive_name=$(basename "$archive")
expected_tag=${archive_name#"$IMAGE_NAME"-}
expected_tag=${expected_tag%.tar.gz}
[ -n "$expected_tag" ] && [ "$expected_tag" != "$archive_name" ] \
    || die "Nom d'archive inattendu : $archive_name (attendu $IMAGE_NAME-<tag>.tar.gz)"

log "Archive retenue : $archive_name"
log "Tag attendu     : $expected_tag"

# --- Etat courant ------------------------------------------------------------

read_env_value() {
    # Lit la derniere affectation de la cle, sans interpreter le fichier.
    sed -n "s/^[[:space:]]*$1=//p" "$env_file" | tail -n 1 | tr -d '"'"'"'' | tr -d '\r'
}

current_tag=$(read_env_value "$ENV_KEY")
log "Tag en service  : ${current_tag:-<aucun>}"

container_healthy() {
    local cid
    cid=$(compose ps -q "$SERVICE_NAME" 2>/dev/null | head -n 1 || true)
    [ -n "$cid" ] || return 1
    [ "$(docker inspect -f '{{.State.Running}}' "$cid" 2>/dev/null || echo false)" = "true" ] || return 1
    local status
    status=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cid" 2>/dev/null || echo none)
    [ "$status" = "healthy" ] || [ "$status" = "none" ]
}

# --- Purge des images locales ------------------------------------------------
# On conserve les KEEP_IMAGES plus recentes, soit
# par defaut l'image en service et la precedente. L'image en service et celle
# qui l'etait avant ce deploiement ne sont jamais candidates, quelle que soit
# la valeur de KEEP_IMAGES.
#
# Appelee aussi quand il n'y a rien a deployer : sinon une image de trop
# subsisterait jusqu'au prochain build, apres un retour arriere manuel ou un
# abaissement de KEEP_IMAGES.

purge_images() {
    local stale_tags tag
    # « docker images » liste de la plus recente a la plus ancienne.
    stale_tags=$(docker images --filter "reference=$IMAGE_NAME" --format '{{.Tag}}' \
        | grep -v '^<none>$' | tail -n +$((KEEP_IMAGES + 1)) || true)

    if [ -z "$stale_tags" ]; then
        log "Aucune image a purger : au plus $KEEP_IMAGES presentes."
        return 0
    fi

    log "Purge des images au-dela des $KEEP_IMAGES plus recentes :"
    while IFS= read -r tag; do
        [ -n "$tag" ] || continue
        [ "$tag" != "$expected_tag" ] || continue
        [ "$tag" != "$current_tag" ] || continue
        if [ "$dry_run" = true ]; then
            log "    [dry-run] docker image rm $IMAGE_NAME:$tag"
        elif docker image rm "$IMAGE_NAME:$tag" >/dev/null 2>&1; then
            log "    supprimee : $IMAGE_NAME:$tag"
        else
            log "    conservee (encore utilisee) : $IMAGE_NAME:$tag"
        fi
    done <<EOF
$stale_tags
EOF
}

# --- Purge des archives ------------------------------------------------------
# Le pipeline purge deja ses propres depots, mais seulement lors d'un build et
# selon sa propre configuration. La retention de l'hote est tranchee ici, pour
# que le backend et le frontend suivent la meme regle meme quand le pipeline
# du front est configure autrement.
#
# L'archive retenue pour ce deploiement n'est jamais candidate, y compris
# lorsqu'elle a ete passee en --archive. Les noms viennent du pipeline (nom
# d'image, sha hexadecimal, numero de build) : sans espace ni retour a la
# ligne, « ls -1t » est sur ici. Le motif ne prend que « .tar.gz », donc jamais
# un transfert « .part » en cours.

purge_archives() {
    local stale_archives stale
    stale_archives=$(ls -1t "$ARCHIVE_DIR/$IMAGE_NAME"-*.tar.gz 2>/dev/null \
        | tail -n +$((KEEP_ARCHIVES + 1)) || true)

    if [ -z "$stale_archives" ]; then
        log "Aucune archive a purger : au plus $KEEP_ARCHIVES dans $ARCHIVE_DIR."
        return 0
    fi

    log "Purge des archives au-dela des $KEEP_ARCHIVES plus recentes :"
    while IFS= read -r stale; do
        [ -n "$stale" ] || continue
        [ "$(basename "$stale")" != "$archive_name" ] || continue
        if [ "$dry_run" = true ]; then
            log "    [dry-run] rm -f $stale"
        elif rm -f -- "$stale" 2>/dev/null; then
            log "    supprimee : $stale"
        else
            log "    conservee (suppression impossible) : $stale"
        fi
    done <<EOF
$stale_archives
EOF
}

cd "$COMPOSE_PROJECT_DIR"

if [ "$expected_tag" = "$current_tag" ] && [ "$force" = false ]; then
    if container_healthy; then
        log "Deja deploye en $expected_tag et conteneur sain ; rien a faire."
        purge_images
        purge_archives
        exit 0
    fi
    log "Tag deja en service mais conteneur non sain : redemarrage."
fi

if [ "$dry_run" = true ]; then
    log "[dry-run] docker load < $archive"
    log "[dry-run] $ENV_KEY=$expected_tag dans $env_file"
    log "[dry-run] compose up -d $SERVICE_NAME, puis attente de l'etat sain"
    exit 0
fi

# --- Chargement de l'image ---------------------------------------------------

log "Chargement de l'image (docker load gere le gzip)..."
load_output=$(docker load --input "$archive")
printf '%s\n' "$load_output" | sed 's/^/    /'

loaded_ref=$(printf '%s\n' "$load_output" | sed -n 's/^Loaded image: *//p' | head -n 1)
[ -n "$loaded_ref" ] \
    || die "L'archive ne contient pas d'image taguee ; docker load n'a rien annonce de reutilisable."
[ "$loaded_ref" = "$IMAGE_NAME:$expected_tag" ] \
    || die "Incoherence : archive $archive_name mais image chargee $loaded_ref"

docker image inspect "$loaded_ref" >/dev/null 2>&1 \
    || die "L'image $loaded_ref est annoncee chargee mais introuvable."
log "Image disponible : $loaded_ref"

# --- Bascule du tag dans .env ------------------------------------------------

write_env_value() {
    local key=$1 value=$2 tmp
    tmp=$(mktemp "$COMPOSE_PROJECT_DIR/.env.XXXXXX")
    chmod --reference="$env_file" "$tmp" 2>/dev/null || chmod 600 "$tmp"
    awk -v k="$key" -v v="$value" '
        $0 ~ "^[[:space:]]*" k "=" { if (!seen) { print k "=" v; seen = 1 } ; next }
        { print }
        END { if (!seen) print k "=" v }
    ' "$env_file" > "$tmp"
    mv "$tmp" "$env_file"
}

restore_env() {
    if [ -n "$current_tag" ]; then
        write_env_value "$ENV_KEY" "$current_tag"
    fi
}

write_env_value "$ENV_KEY" "$expected_tag"
log "$ENV_KEY=$expected_tag ecrit dans $env_file"

# --- Redemarrage et attente de l'etat sain -----------------------------------

wait_for_health() {
    local cid=$1 deadline=$((SECONDS + HEALTH_TIMEOUT)) status running
    while [ "$SECONDS" -lt "$deadline" ]; do
        running=$(docker inspect -f '{{.State.Running}}' "$cid" 2>/dev/null || echo gone)
        case $running in
            gone)  return 1 ;;
            false) return 1 ;;  # un conteneur arrete ne deviendra jamais sain
        esac
        status=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cid" 2>/dev/null || echo none)
        case $status in
            healthy)  return 0 ;;
            none)     return 0 ;;  # image sans healthcheck : « running » suffit
            unhealthy|starting) : ;;
        esac
        sleep 3
    done
    warn "Delai de $HEALTH_TIMEOUT s depasse sans etat sain."
    return 1
}

log "Redemarrage du service $SERVICE_NAME..."
if ! compose up -d "$SERVICE_NAME"; then
    warn "compose up a echoue ; retour au tag ${current_tag:-<aucun>}."
    restore_env
    compose up -d "$SERVICE_NAME" || warn "Le retour arriere a lui aussi echoue."
    die "Deploiement de $expected_tag abandonne."
fi

container_id=$(compose ps -q "$SERVICE_NAME" | head -n 1)
[ -n "$container_id" ] || die "Conteneur $SERVICE_NAME introuvable apres compose up."

log "Attente de l'etat sain (jusqu'a $HEALTH_TIMEOUT s)..."
if ! wait_for_health "$container_id"; then
    warn "Le conteneur $expected_tag n'est pas devenu sain. 50 dernieres lignes :"
    compose logs --tail 50 "$SERVICE_NAME" 2>&1 | sed 's/^/    /' >&2 || true

    warn "Tentative de retour au tag ${current_tag:-<aucun>}."
    warn "Ce retour n'est PAS garanti : si Flyway a deja applique de nouvelles"
    warn "migrations, l'image precedente echouera sur « ddl-auto: validate »."
    warn "Verifier l'etat du schema avant de conclure."
    restore_env
    if compose up -d "$SERVICE_NAME"; then
        rollback_id=$(compose ps -q "$SERVICE_NAME" | head -n 1)
        if [ -n "$rollback_id" ] && wait_for_health "$rollback_id"; then
            warn "Retour arriere en ${current_tag:-<aucun>} effectif et sain."
        else
            warn "Retour arriere demarre mais non sain : intervention requise."
        fi
    else
        warn "Le retour arriere a echoue : le service est arrete."
    fi
    die "Deploiement de $expected_tag en echec."
fi

log "Service $SERVICE_NAME sain en $expected_tag."

purge_images
purge_archives

log "Deploiement termine : $IMAGE_NAME:$expected_tag"
