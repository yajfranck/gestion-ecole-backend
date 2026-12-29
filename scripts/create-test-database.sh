#!/usr/bin/env bash
# Crée sur le serveur une copie isolée de la base PostgreSQL, pour les tests.
#
#   sudo bash create-test-database.sh            # créer la copie
#   sudo bash create-test-database.sh --refresh  # écraser la copie avec les données actuelles
#
# Le conteneur est le service « postgres-test » du docker-compose.yml du serveur.
# La base source est seulement lue (pg_dump, sans arrêt de service). La copie a
# son conteneur, son volume et ses identifiants, et n'écoute que sur 127.0.0.1 :
# y accéder par tunnel SSH. Elle contient les données réelles des familles.
#
# ENV_FILE fournit POSTGRES_DB, POSTGRES_USER et POSTGRES_PASSWORD de la copie.
set -euo pipefail

COMPOSE_PROJECT_DIR=${COMPOSE_PROJECT_DIR:-/opt/projects/school_maangeemnt}
ENV_FILE=${ENV_FILE:-/home/claude-admin/ge-postgres-test.env}
TEST_CONTAINER=ge-postgres-test
TEST_VOLUME=ge_postgres_test_data
TEST_SERVICE=postgres-test
TEST_PORT=5433
TEST_LABEL=com.galactique.gestionecole.test-database

log() { printf '%s\n' "$*"; }
die() { printf 'ERREUR : %s\n' "$*" >&2; exit 1; }

refresh=false
case "${1:-}" in
    "") ;;
    --refresh) refresh=true ;;
    *) die "option inconnue : $1 (attendu : --refresh)" ;;
esac

docker info >/dev/null 2>&1 || die "Docker inaccessible : lancer ce script avec sudo."

source_id=$(docker ps -q \
    --filter label=com.docker.compose.service=postgres \
    --filter "label=com.docker.compose.project.working_dir=$COMPOSE_PROJECT_DIR")
[ -n "$source_id" ] || die "conteneur postgres introuvable pour $COMPOSE_PROJECT_DIR."
[ "$(printf '%s\n' "$source_id" | wc -l)" -eq 1 ] || die "plusieurs conteneurs postgres trouvés."

# Exécute une commande shell dans la copie ; les variables viennent du conteneur.
in_test() { docker exec -i "$TEST_CONTAINER" sh -c "$1"; }

if docker container inspect "$TEST_CONTAINER" >/dev/null 2>&1; then
    $refresh || die "$TEST_CONTAINER existe déjà ; utiliser --refresh pour écraser ses données."
    [ "$(docker inspect -f "{{ index .Config.Labels \"$TEST_LABEL\" }}" "$TEST_CONTAINER")" = true ] \
        || die "$TEST_CONTAINER n'a pas été créé par ce script : abandon."
    docker start "$TEST_CONTAINER" >/dev/null
else
    $refresh && die "$TEST_CONTAINER n'existe pas ; relancer sans --refresh."
    [ -f "$ENV_FILE" ] || die "fichier d'identifiants introuvable : $ENV_FILE"
    docker volume inspect "$TEST_VOLUME" >/dev/null 2>&1 \
        && die "le volume $TEST_VOLUME existe déjà : le vérifier avant de continuer."
    export POSTGRES_TEST_ENV_FILE=$ENV_FILE
    compose() { (cd "$COMPOSE_PROJECT_DIR" && docker compose --profile test "$@"); }
    compose config --services | grep -qx "$TEST_SERVICE" \
        || die "service $TEST_SERVICE absent de $COMPOSE_PROJECT_DIR/docker-compose.yml."
    log "Création de $TEST_CONTAINER sur 127.0.0.1:$TEST_PORT"
    compose up -d --no-deps "$TEST_SERVICE"
fi

# En TCP : pendant l'initialisation, l'image n'écoute que sur le socket local.
ready=false
for _ in $(seq 1 60); do
    if in_test 'pg_isready -q -h 127.0.0.1 -U "$POSTGRES_USER" -d postgres' </dev/null; then
        ready=true
        break
    fi
    sleep 1
done
$ready || die "la copie ne répond pas ; voir : docker logs $TEST_CONTAINER"

log "Copie des données"
in_test 'dropdb --force --if-exists -U "$POSTGRES_USER" --maintenance-db=postgres "$POSTGRES_DB" &&
    createdb -U "$POSTGRES_USER" --maintenance-db=postgres "$POSTGRES_DB"' </dev/null
docker exec "$source_id" sh -c \
    'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc --no-owner --no-privileges' \
    | in_test 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --no-privileges --exit-on-error'

count_sql="select count(*) from information_schema.tables where table_schema = 'public'"
count='psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "'"$count_sql"'"'
source_tables=$(docker exec "$source_id" sh -c "$count")
test_tables=$(in_test "$count" </dev/null)
[ "$source_tables" = "$test_tables" ] \
    || die "copie incomplète : $test_tables tables sur $source_tables."
log "Terminé : $test_tables tables copiées dans $TEST_CONTAINER (127.0.0.1:$TEST_PORT)."
