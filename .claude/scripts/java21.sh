#!/usr/bin/env bash

# Fichier partagé, à sourcer depuis les scripts Maven et SessionStart.
is_java21() {
  local java_directory="$1"
  [ -x "$java_directory/bin/java" ] || return 1
  "$java_directory/bin/java" -version 2>&1 | awk '
    /version "21([.\"])/ { found = 1 }
    END { exit !found }
  '
}

select_java21() {
  local java_candidate="${JAVA_HOME:-}"
  if [ -n "$java_candidate" ] && is_java21 "$java_candidate"; then
    export JAVA_HOME="$java_candidate"
    return 0
  fi

  if [ -x /usr/libexec/java_home ]; then
    java_candidate="$(/usr/libexec/java_home -v 21 2>/dev/null)" || java_candidate=""
    if [ -n "$java_candidate" ] && is_java21 "$java_candidate"; then
      export JAVA_HOME="$java_candidate"
      return 0
    fi
  fi

  # Permet aussi d'utiliser le dépôt en CI/Linux avec Java 21 dans PATH.
  java_candidate="$(java -XshowSettings:properties -version 2>&1 | awk '
    /^[[:space:]]*java.home = / { sub(/^[[:space:]]*java.home = /, ""); print; exit }
  ')" || java_candidate=""
  if [ -n "$java_candidate" ] && is_java21 "$java_candidate"; then
    export JAVA_HOME="$java_candidate"
    return 0
  fi

  echo "Java 21 est requis. Installer un JDK 21 ou définir JAVA_HOME vers celui-ci ; aucun lancement avec un autre JDK." >&2
  return 1
}
