#!/usr/bin/env python3
"""Verify release version, package IDs, NDK/AGP pins, and build guardrails."""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path


def fail(errors: list[str], message: str) -> None:
    errors.append(message)


def parse_agp_version(versions_toml: Path) -> str | None:
    text = versions_toml.read_text(encoding="utf-8")
    in_versions = False
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            in_versions = line == "[versions]"
            continue
        if in_versions:
            m = re.match(r'^agp\s*=\s*"([^"]+)"', line)
            if m:
                return m.group(1)
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle", type=Path, default=Path("app/build.gradle.kts"))
    parser.add_argument("--versions-toml", type=Path, default=Path("gradle/libs.versions.toml"))
    parser.add_argument("--expected-app-id", default="com.harshgandhi.iscreen")
    parser.add_argument("--expected-tv-app-id", default="local.iscreen.tv")
    parser.add_argument("--expected-version-name", default="0.0.23")
    parser.add_argument("--expected-version-code", type=int, default=23)
    parser.add_argument("--expected-ndk", default="28.2.13676358")
    parser.add_argument("--expected-agp", default="8.7.3")
    parser.add_argument("--expected-abis", default="armeabi-v7a,arm64-v8a")
    parser.add_argument("--tag", default="")
    args = parser.parse_args()

    errors: list[str] = []

    if not args.gradle.is_file():
        print(f"ERROR: Missing Gradle file: {args.gradle}", file=sys.stderr)
        return 1
    if not args.versions_toml.is_file():
        print(f"ERROR: Missing version catalog: {args.versions_toml}", file=sys.stderr)
        return 1

    gradle_text = args.gradle.read_text(encoding="utf-8")

    # defaultConfig.applicationId
    m = re.search(r'\bapplicationId\s*=\s*"([^"]+)"', gradle_text)
    if not m or m.group(1) != args.expected_app_id:
        found = m.group(1) if m else "<missing>"
        fail(errors, f"defaultConfig applicationId mismatch: expected {args.expected_app_id}, found {found}")

    # versionCode
    m = re.search(r'\bversionCode\s*=\s*(\d+)', gradle_text)
    if not m or int(m.group(1)) != args.expected_version_code:
        found = m.group(1) if m else "<missing>"
        fail(errors, f"versionCode mismatch: expected {args.expected_version_code}, found {found}")

    # versionName
    m = re.search(r'\bversionName\s*=\s*"([^"]+)"', gradle_text)
    if not m or m.group(1) != args.expected_version_name:
        found = m.group(1) if m else "<missing>"
        fail(errors, f"versionName mismatch: expected {args.expected_version_name}, found {found}")

    # ndkVersion
    m = re.search(r'\bndkVersion\s*=\s*"([^"]+)"', gradle_text)
    if not m or m.group(1) != args.expected_ndk:
        found = m.group(1) if m else "<missing>"
        fail(errors, f"ndkVersion mismatch: expected {args.expected_ndk}, found {found}")

    # AGP version in libs.versions.toml
    agp = parse_agp_version(args.versions_toml)
    if agp != args.expected_agp:
        fail(errors, f"AGP version mismatch: expected {args.expected_agp}, found {agp or '<missing>'}")

    # Tag check when provided
    if args.tag:
        if not re.fullmatch(r"v\d+\.\d+\.\d+", args.tag):
            fail(errors, f"Invalid release tag format: {args.tag!r} (expected v<major>.<minor>.<patch>)")
        elif args.tag[1:] != args.expected_version_name:
            fail(
                errors,
                f"Release tag {args.tag} does not match expected versionName {args.expected_version_name}",
            )

    # Local tv sideload ID & debug signing preservation
    if not re.search(
        r'onVariants\(\s*selector\(\)\.withBuildType\("tv"\)\s*\)\s*\{\s*variant\s*->\s*'
        r'variant\.applicationId\.set\("' + re.escape(args.expected_tv_app_id) + r'"\)',
        gradle_text,
    ):
        fail(errors, f"tv buildType must keep applicationId override {args.expected_tv_app_id}")

    tv_block = re.search(r'create\("tv"\)\s*\{([^}]*)\}', gradle_text, re.DOTALL)
    if not tv_block or 'signingConfigs.getByName("debug")' not in tv_block.group(1):
        fail(errors, "tv buildType must keep debug signingConfig")

    # Separate debug applicationId
    debug_block = re.search(r'\bdebug\s*\{([^}]*)\}', gradle_text, re.DOTALL)
    if not debug_block or not re.search(r'applicationIdSuffix\s*=\s*"\.debug"', debug_block.group(1)):
        fail(errors, "debug buildType must keep applicationIdSuffix = \".debug\" to stay separate")

    # Release optimizations
    release_block = re.search(r'\brelease\s*\{([^}]*)\}', gradle_text, re.DOTALL)
    if not release_block or not re.search(r'isMinifyEnabled\s*=\s*true', release_block.group(1)):
        fail(errors, "release buildType must keep isMinifyEnabled = true")

    # Both ARM ABIs
    abi_block = re.search(r'abiFilters\s*\+=\s*listOf\(([^)]*)\)', gradle_text)
    found_abis = set(re.findall(r'"([^"]+)"', abi_block.group(1))) if abi_block else set()
    expected_abis = {a.strip() for a in args.expected_abis.split(",") if a.strip()}
    if found_abis != expected_abis:
        fail(errors, f"abiFilters mismatch: expected {sorted(expected_abis)}, found {sorted(found_abis)}")

    # Dependency metadata enabled
    dep_info = re.search(r'dependenciesInfo\s*\{([^}]*)\}', gradle_text, re.DOTALL)
    if not dep_info:
        fail(errors, "Missing dependenciesInfo block")
    else:
        body = dep_info.group(1)
        if not re.search(r'\bincludeInApk\s*=\s*true\b', body):
            fail(errors, "dependenciesInfo.includeInApk must be true")
        if not re.search(r'\bincludeInBundle\s*=\s*true\b', body):
            fail(errors, "dependenciesInfo.includeInBundle must be true")

    # Artwork check preserved
    if "checkLauncherArtwork" not in gradle_text or "dependsOn(checkLauncherArtwork)" not in gradle_text:
        fail(errors, "checkLauncherArtwork task and Test dependency must be preserved")

    # Uncompressed native libs for 16K ZIP alignment
    if not re.search(r'useLegacyPackaging\s*=\s*false\b', gradle_text):
        fail(errors, "packaging.jniLibs.useLegacyPackaging must be false for 16K ZIP alignment")

    # Reject literal hardcoded signing password/alias assignments
    for field in ("storePassword", "keyPassword"):
        if re.search(rf'\b{field}\s*=\s*"[^"]+"', gradle_text):
            fail(errors, f"Hardcoded {field} string detected in {args.gradle}")

    # Confirm required signing env var names are referenced
    for env_name in (
        "ISCREEN_KEYSTORE",
        "ISCREEN_STORE_PASSWORD",
        "ISCREEN_KEY_ALIAS",
        "ISCREEN_KEY_PASSWORD",
    ):
        if env_name not in gradle_text:
            fail(errors, f"Expected signing environment variable reference missing: {env_name}")

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    print(
        f"OK: appId={args.expected_app_id}, tvAppId={args.expected_tv_app_id}, "
        f"versionName={args.expected_version_name}, versionCode={args.expected_version_code}, "
        f"ndk={args.expected_ndk}, agp={agp}, abis={sorted(found_abis)}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
