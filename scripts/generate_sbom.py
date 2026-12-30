#!/usr/bin/env python3
"""Generate a CycloneDX 1.5 JSON SBOM and dependency inventory for iScreen releases."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

try:
    import tomllib  # type: ignore[attr-defined]
except ImportError:  # Python < 3.11
    tomllib = None  # type: ignore[assignment]


def parse_versions_toml(path: Path) -> dict[str, str]:
    if not path.is_file():
        return {}
    if tomllib is not None:
        data = tomllib.loads(path.read_text(encoding="utf-8"))
        return {str(k): str(v) for k, v in data.get("versions", {}).items()}
    versions: dict[str, str] = {}
    in_versions = False
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            in_versions = line == "[versions]"
            continue
        if in_versions:
            m = re.match(r'^([A-Za-z0-9_.-]+)\s*=\s*"([^"]+)"', line)
            if m:
                versions[m.group(1)] = m.group(2)
    return versions


def parse_openssl_version(cmake_path: Path) -> str:
    if not cmake_path.is_file():
        return ""
    text = cmake_path.read_text(encoding="utf-8")
    m = re.search(r'set\(\s*OPENSSL_BUILD_VERSION\s+"([^"]+)"', text)
    return m.group(1) if m else ""


def parse_gitmodules(gitmodules_path: Path) -> list[dict[str, str]]:
    if not gitmodules_path.is_file():
        return []
    modules: list[dict[str, str]] = []
    current: dict[str, str] | None = None
    for raw in gitmodules_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        m = re.match(r'^\[submodule\s+"([^"]+)"\]$', line)
        if m:
            if current:
                modules.append(current)
            current = {"name": Path(m.group(1)).name, "path": "", "url": ""}
            continue
        if current is not None and "=" in line:
            k, v = [p.strip() for p in line.split("=", 1)]
            if k in ("path", "url", "branch"):
                current[k] = v
    if current:
        modules.append(current)
    return modules


def get_submodule_commits(repo_root: Path) -> dict[str, str]:
    try:
        proc = subprocess.run(
            ["git", "submodule", "status"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError:
        return {}
    if proc.returncode != 0:
        return {}
    commits: dict[str, str] = {}
    for line in proc.stdout.splitlines():
        stripped = line.lstrip("+-U ").split()
        if len(stripped) >= 2:
            commits[stripped[1].replace("\\", "/")] = stripped[0]
    return commits


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runtime-deps", type=Path, required=True, help="Gradle runtime-dependencies.json")
    parser.add_argument("--versions-toml", type=Path, default=Path("gradle/libs.versions.toml"))
    parser.add_argument("--cmake", type=Path, default=Path("app/src/main/cpp/CMakeLists.txt"))
    parser.add_argument("--gitmodules", type=Path, default=Path(".gitmodules"))
    parser.add_argument("--out-dir", type=Path, required=True)
    args = parser.parse_args()

    if not args.runtime_deps.is_file():
        print(f"ERROR: Missing runtime dependency export: {args.runtime_deps}", file=sys.stderr)
        return 1

    runtime = json.loads(args.runtime_deps.read_text(encoding="utf-8"))
    deps: list[dict[str, Any]] = runtime.get("dependencies", [])
    if not deps:
        print("ERROR: runtime-dependencies.json contains no dependencies.", file=sys.stderr)
        return 1

    versions = parse_versions_toml(args.versions_toml)
    openssl_version = parse_openssl_version(args.cmake)
    repo_root = args.gitmodules.resolve().parent if args.gitmodules.exists() else Path.cwd()
    submodules = parse_gitmodules(args.gitmodules)
    commits = get_submodule_commits(repo_root)

    components: list[dict[str, Any]] = []
    native_inventory: list[dict[str, Any]] = []

    for dep in deps:
        comp: dict[str, Any] = {
            "type": "library",
            "bom-ref": dep["purl"],
            "group": dep["group"],
            "name": dep["name"],
            "version": dep["version"],
            "purl": dep["purl"],
        }
        if dep.get("sha256"):
            comp["hashes"] = [{"alg": "SHA-256", "content": dep["sha256"]}]
        components.append(comp)

    for mod in submodules:
        path = mod.get("path", "")
        commit = commits.get(path, "")
        url = mod.get("url", "")
        version = commit[:12] if commit else (mod.get("branch") or "unknown")
        bom_ref = f"pkg:generic/iscreen-native/{mod['name']}@{commit or version}"
        comp = {
            "type": "library",
            "bom-ref": bom_ref,
            "name": mod["name"],
            "version": commit or version,
            "properties": [
                {"name": "iscreen:kind", "value": "native-submodule"},
                {"name": "iscreen:path", "value": path},
            ],
        }
        if url:
            comp["externalReferences"] = [{"type": "vcs", "url": url}]
        components.append(comp)
        native_inventory.append({"name": mod["name"], "path": path, "url": url, "commit": commit or None})

    if openssl_version:
        openssl_ref = f"pkg:generic/openssl@{openssl_version}"
        components.append(
            {
                "type": "library",
                "bom-ref": openssl_ref,
                "name": "openssl",
                "version": openssl_version,
                "properties": [{"name": "iscreen:kind", "value": "native-source-build"}],
            }
        )
        native_inventory.append({"name": "openssl", "version": openssl_version, "source": str(args.cmake)})

    timestamp = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    app_id = runtime.get("applicationId", "com.harshgandhi.iscreen")
    version_name = runtime.get("versionName", "")
    version_code = runtime.get("versionCode", 0)

    sbom = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "serialNumber": f"urn:uuid:{uuid.uuid4()}",
        "version": 1,
        "metadata": {
            "timestamp": timestamp,
            "tools": [{"vendor": "iScreen", "name": "generate_sbom.py", "version": "1.0"}],
            "component": {
                "type": "application",
                "bom-ref": f"pkg:generic/{app_id}@{version_name}",
                "name": app_id,
                "version": version_name,
                "properties": [
                    {"name": "android:versionCode", "value": str(version_code)},
                    {"name": "android:ndkVersion", "value": str(runtime.get("ndkVersion", ""))},
                    {"name": "android:compileSdk", "value": str(runtime.get("compileSdk", ""))},
                    {"name": "android:minSdk", "value": str(runtime.get("minSdk", ""))},
                    {"name": "android:targetSdk", "value": str(runtime.get("targetSdk", ""))},
                    {"name": "android:agpVersion", "value": versions.get("agp", "")},
                ],
            },
        },
        "components": components,
    }

    inventory = {
        "generatedAt": timestamp,
        "applicationId": app_id,
        "versionName": version_name,
        "versionCode": version_code,
        "ndkVersion": runtime.get("ndkVersion", ""),
        "agpVersion": versions.get("agp", ""),
        "kotlinVersion": versions.get("kotlin", ""),
        "mavenDependencyCount": len(deps),
        "nativeComponentCount": len(native_inventory),
        "mavenDependencies": deps,
        "nativeComponents": native_inventory,
    }

    args.out_dir.mkdir(parents=True, exist_ok=True)
    sbom_path = args.out_dir / "sbom.cdx.json"
    inv_path = args.out_dir / "dependency-inventory.json"
    sbom_path.write_text(json.dumps(sbom, indent=2) + "\n", encoding="utf-8")
    inv_path.write_text(json.dumps(inventory, indent=2) + "\n", encoding="utf-8")
    print(f"OK: wrote {sbom_path} and {inv_path} ({len(deps)} maven deps, {len(native_inventory)} native components)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
