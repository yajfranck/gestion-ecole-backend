"""Vérifications locales sans dépendance tierce ni appel à Claude."""

import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


CLAUDE_DIRECTORY = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location(
    "backend_context", CLAUDE_DIRECTORY / "hooks/backend-context.py"
)
backend_context = importlib.util.module_from_spec(spec)
spec.loader.exec_module(backend_context)


class BackendContextTests(unittest.TestCase):
    def setUp(self):
        self.project = Path(tempfile.mkdtemp(prefix="claude backend "))
        self.addCleanup(shutil.rmtree, self.project)

    def payload(self, path, **overrides):
        event = {
            "hook_event_name": "PostToolUse",
            "tool_name": "Edit",
            "cwd": str(self.project),
            "tool_input": {"file_path": path},
        }
        event.update(overrides)
        return event

    def context(self, path, **overrides):
        return backend_context.context_for(self.payload(path, **overrides), self.project)

    def test_controller_and_dto_edits_remind_api_contract(self):
        for part in ["controller/StudentController", "dto/CreateStudentRequest", "exception/StudentExceptionHandler"]:
            with self.subTest(part=part):
                context = self.context(f"src/main/java/example/students/api/{part}.java")
                self.assertIn("doc-api.md", context)
                self.assertIn("swagger.yaml", context)

    def test_application_and_security_edits_include_access_checks(self):
        for path in ["application/StudentService", "security/infrastructure/Converter", "infrastructure/persistence/Adapter"]:
            with self.subTest(path=path):
                self.assertIn("isolation", self.context(f"src/main/java/example/{path}.java"))

    def test_domain_edit_requires_tests_without_forcing_documentation(self):
        context = self.context("src/main/java/example/domain/Student.java")
        self.assertIn("tests", context)
        self.assertNotIn("doc-api.md", context)

    def test_migration_checks_both_locations(self):
        for directory in ["migration", "migration-local"]:
            with self.subTest(directory=directory):
                context = self.context(f"src/main/resources/db/{directory}/V99__example.sql")
                self.assertIn("Flyway", context)
                self.assertIn("PostgreSQL", context)

    def test_test_edit_reminds_to_execute_tests(self):
        self.assertIn("Java 21", self.context("src/test/java/example/ExampleTests.java"))

    def test_absolute_path_and_subdirectory_cwd(self):
        absolute = self.project / "src/main/java/example/api/dto/Request.java"
        self.assertIn("doc-api.md", self.context(str(absolute)))
        self.assertIn("doc-api.md", self.context("dto/Request.java", cwd=str(absolute.parent.parent)))

    def test_unrelated_and_outside_paths_are_ignored(self):
        for path in ["README.md", ".claude/settings.json", "../other/src/main/java/example/api/C.java"]:
            with self.subTest(path=path):
                self.assertEqual("", self.context(path))

    def test_symlink_outside_project_is_ignored(self):
        with tempfile.TemporaryDirectory() as other:
            (self.project / "src").symlink_to(other, target_is_directory=True)
            self.assertEqual("", self.context("src/main/java/example/api/Controller.java"))

    def test_other_events_and_missing_inputs_are_ignored(self):
        path = "src/main/java/example/api/C.java"
        self.assertEqual("", self.context(path, hook_event_name="Stop"))
        self.assertEqual("", self.context(path, tool_name="Bash"))
        self.assertEqual("", self.context(path, tool_input=None))
        self.assertEqual("", self.context(path, tool_input={}))

    def test_hook_returns_claude_json_protocol(self):
        environment = dict(os.environ, CLAUDE_PROJECT_DIR=str(self.project))
        result = subprocess.run(
            ["bash", str(CLAUDE_DIRECTORY / "hooks/check-api-doc.sh")],
            input=json.dumps(self.payload("src/main/java/example/api/C.java")),
            text=True, capture_output=True, env=environment, check=True,
        )
        output = json.loads(result.stdout)["hookSpecificOutput"]
        self.assertEqual("PostToolUse", output["hookEventName"])
        self.assertIn("doc-api.md", output["additionalContext"])

    def test_invalid_json_does_not_block_session(self):
        result = subprocess.run(
            ["bash", str(CLAUDE_DIRECTORY / "hooks/check-api-doc.sh")],
            input="not json", text=True, capture_output=True, check=True,
        )
        self.assertEqual("", result.stdout)
        self.assertIn("entrée inexploitable", result.stderr)


class JavaScriptsTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="claude java ")
        self.addCleanup(self.temporary.cleanup)
        self.project = Path(self.temporary.name)
        scripts = self.project / ".claude/scripts"
        shutil.copytree(CLAUDE_DIRECTORY / "scripts", scripts)
        self.scripts = scripts

    def fake_jdk(self, version):
        directory = self.project / f"jdk {version}"
        (directory / "bin").mkdir(parents=True)
        java = directory / "bin/java"
        java.write_text(f'#!/bin/bash\necho \'openjdk version "{version}.0.1"\' >&2\n')
        java.chmod(0o755)
        return directory

    def test_java_version_check_rejects_other_major_versions(self):
        for version in [17, 21, 25, 210]:
            with self.subTest(version=version):
                directory = self.fake_jdk(version)
                result = subprocess.run([
                    "bash", "-c", 'source "$1"; is_java21 "$2"',
                    "java-check", str(self.scripts / "java21.sh"), str(directory),
                ])
                self.assertEqual(0 if version == 21 else 1, result.returncode)

    def test_maven_receives_java21_project_directory_and_literal_arguments(self):
        jdk = self.fake_jdk(21)
        (self.project / "mvnw").write_text('#!/bin/bash\nprintf "%s\\n" "$JAVA_HOME" "$PWD" "$@"\n')
        arguments = ["-Plocal", "-Dexample=value with spaces", "-Dliteral=$(no-execution)", "test"]
        result = subprocess.run(
            ["bash", str(self.scripts / "maven.sh"), *arguments],
            text=True, capture_output=True, check=True,
            env=dict(os.environ, JAVA_HOME=str(jdk)), cwd="/",
        )
        output = result.stdout.splitlines()
        self.assertEqual(str(jdk), output[0])
        self.assertEqual(self.project.resolve(), Path(output[1]).resolve())
        self.assertEqual(arguments, output[2:])

    def test_session_appends_environment_and_handles_paths_with_spaces(self):
        jdk = self.fake_jdk(21)
        hooks = self.project / ".claude/hooks"
        hooks.mkdir()
        shutil.copy(CLAUDE_DIRECTORY / "hooks/session-start.sh", hooks)
        environment_file = self.project / "session env"
        environment_file.write_text("export EXISTING_VALUE=preserved\n")
        subprocess.run(
            ["bash", str(hooks / "session-start.sh")], check=True, capture_output=True,
            env=dict(os.environ, JAVA_HOME=str(jdk), CLAUDE_ENV_FILE=str(environment_file)),
        )
        result = subprocess.run([
            "bash", "-c", 'source "$1"; printf "%s\\n" "$EXISTING_VALUE" "$JAVA_HOME" "${PATH%%:*}"',
            "env-check", str(environment_file),
        ], text=True, capture_output=True, check=True)
        self.assertEqual(["preserved", str(jdk), str(jdk / "bin")], result.stdout.splitlines())


if __name__ == "__main__":
    unittest.main()
