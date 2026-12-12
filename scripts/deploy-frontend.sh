#!/usr/bin/env bash
# Deploie la derniere archive Jenkins du frontend avec le moteur deja utilise
# par deploy-backend.sh. Installer les deux scripts dans le meme repertoire.
# Usage : deploy-frontend.sh [--force] [--dry-run] [--archive CHEMIN] [--help]
set -euo pipefail

for argument in "$@"; do
    case "$argument" in
        --help|-h)
            printf '%s\n' 'Usage : deploy-frontend.sh [--force] [--dry-run] [--archive CHEMIN] [--help]'
            exit 0
            ;;
    esac
done

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
deployment_script="$script_dir/deploy-backend.sh"
if [ ! -f "$deployment_script" ]; then
    printf 'ERREUR : installer deploy-backend.sh dans %s avant de lancer ce script.\n' "$script_dir" >&2
    exit 1
fi

export COMPOSE_PROJECT_DIR=${COMPOSE_PROJECT_DIR:-/opt/projects/school_maangeemnt}
export ARCHIVE_DIR=${ARCHIVE_DIR:-/opt/gestion-ecole/images/frontend}
export IMAGE_NAME=${IMAGE_NAME:-gestion-ecole-front}
export SERVICE_NAME=${SERVICE_NAME:-gestion-ecole-front}
export ENV_KEY=${ENV_KEY:-FRONTEND_IMAGE_TAG}
# Retention des images locales du front, heritee du moteur si elle n'est pas
# fournie : image en service et precedente, cible d'un retour arriere.
export KEEP_IMAGES=${KEEP_IMAGES:-2}
# Retention des archives du front : seul le dernier depot du pipeline reste sur
# l'hote, comme pour le backend.
export KEEP_ARCHIVES=${KEEP_ARCHIVES:-1}
# Le backend et le front modifient le meme .env : conserver le meme verrou.
export LOCK_FILE=${LOCK_FILE:-/var/lock/gestion-ecole-deploy.lock}

exec bash "$deployment_script" "$@"
