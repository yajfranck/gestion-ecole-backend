#!/usr/bin/env bash
set -euo pipefail

script_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
project_directory="$(cd -- "$script_directory/../.." && pwd)"
source "$script_directory/java21.sh"
select_java21
export PATH="$JAVA_HOME/bin:$PATH"
cd "$project_directory"
exec bash ./mvnw "$@"
