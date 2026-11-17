#!/usr/bin/env python3
"""Rappels ciblés après édition, sans modifier le dépôt ni exécuter de tests."""

import json
import os
from pathlib import Path
import sys


def context_for(payload, project_directory):
    if payload.get("hook_event_name") != "PostToolUse":
        return ""
    if payload.get("tool_name") not in {"Edit", "Write", "MultiEdit"}:
        return ""
    tool_input = payload.get("tool_input")
    if not isinstance(tool_input, dict):
        return ""
    file_path = tool_input.get("file_path")
    if not isinstance(file_path, str) or not file_path:
        return ""
    project = Path(project_directory).resolve()
    candidate = Path(file_path)
    if not candidate.is_absolute():
        candidate = Path(payload.get("cwd") or project) / candidate
    try:
        relative = candidate.resolve().relative_to(project)
    except ValueError:
        return ""
    path = relative.as_posix()
    messages = []
    if path.startswith("src/main/java/") and path.endswith(".java"):
        messages.append("Exécuter les tests pertinents avec bash .claude/scripts/maven.sh sous Java 21.")
        if any(part in relative.parts for part in ("api", "application", "security")):
            messages.append(
                "Vérifier si le contrat REST change (DTO, validation, erreurs, permissions ou comportement). "
                "Si oui, mettre à jour doc-api.md et swagger.yaml ; sinon ne pas modifier artificiellement la documentation."
            )
        if any(part in relative.parts for part in ("security", "application", "persistence")):
            messages.append("Vérifier l'isolation établissement/année, les permissions et les licences applicables.")
    elif path.startswith("src/main/resources/db/") and path.endswith(".sql"):
        messages.append(
            "Migration Flyway : ne pas réécrire une migration déjà appliquée. Vérifier la prochaine version libre, "
            "la conservation des données et la compatibilité PostgreSQL ; H2 seul ne prouve pas cette compatibilité."
        )
    elif path.startswith("src/test/") and path.endswith(".java"):
        messages.append("Exécuter les tests modifiés sous Java 21, sans ignorer ni désactiver les tests en échec.")
    return " ".join(messages)


def main():
    try:
        payload = json.load(sys.stdin)
        if not isinstance(payload, dict):
            return
        project_directory = os.environ.get("CLAUDE_PROJECT_DIR") or payload.get("cwd")
        if not project_directory:
            return
        context = context_for(payload, project_directory)
        if context:
            print(json.dumps({"hookSpecificOutput": {
                "hookEventName": "PostToolUse", "additionalContext": context
            }}, ensure_ascii=False))
    except (ValueError, TypeError, OSError) as error:
        print(f"Hook backend : entrée inexploitable ({type(error).__name__}) ; vérification manuelle requise.", file=sys.stderr)


if __name__ == "__main__":
    main()
