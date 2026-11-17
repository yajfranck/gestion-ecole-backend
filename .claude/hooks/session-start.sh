#!/usr/bin/env bash
set -euo pipefail

hook_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
source "$hook_directory/../scripts/java21.sh"

if select_java21; then
  if [ -n "${CLAUDE_ENV_FILE:-}" ]; then
    # %q protège notamment les espaces des chemins macOS.
    printf 'export JAVA_HOME=%q\n' "$JAVA_HOME" >> "$CLAUDE_ENV_FILE"
    printf 'export PATH=%q/bin:"$PATH"\n' "$JAVA_HOME" >> "$CLAUDE_ENV_FILE"
  fi
  echo "Backend : Java 21 sélectionné. Utiliser bash .claude/scripts/maven.sh pour Maven."
else
  echo "Backend : Java 21 introuvable ; ne pas compiler, tester ou démarrer avec le JDK par défaut."
fi
echo "Lire README.md avant la tâche, puis afficher CONSULTATION README TERMINÉ. Respecter AGENTS.md et préserver les modifications existantes."
