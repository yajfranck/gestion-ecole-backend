#!/usr/bin/env bash
set -eu

# Le rappel cible le fichier qui vient d'être modifié, sans bloquer la session.
hook_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
if ! command -v python3 >/dev/null 2>&1; then
  echo "Hook backend : Python 3 absent. Vérifier manuellement les tests et la documentation API." >&2
  exit 0
fi
exec python3 "$hook_directory/backend-context.py"
