#!/usr/bin/env python3
"""Verify release APK and AAB artifacts: identity, signing cert SHA-256, ABIs, 16K ELF & ZIP alignment."""

from __future__ import annotations

import argparse
import json
import re
import shutil
import struct
import subprocess
import sys
import zipfile
from pathlib import Path
from typing import Any

PAGE_SIZE_16K = 16384
PT_LOAD = 1
EM_ARM = 40
EM_AARCH64 = 183
ANDROID_VERSION_CODE_RES_ID = 0x0101021B
ANDROID_VERSION_NAME_RES_ID = 0x0101021C


def normalize_sha256(raw: str) -> str:
    return re.sub(r"[:\s]", "", raw).lower()


def run_cmd(cmd: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, capture_output=True, text=True, check=False)


# -------------------- Protobuf wire-format reader for AAB manifest --------------------


def _read_varint(buf: bytes, pos: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while pos < len(buf):
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            return result, pos
        shift += 7
        if shift > 70:
            raise ValueError("Invalid varint in protobuf manifest")
    raise ValueError("Truncated varint in protobuf manifest")


def _iter_pb_fields(buf: bytes):
    pos = 0
    length = len(buf)
    while pos < length:
        tag, pos = _read_varint(buf, pos)
        field_num = tag >> 3
        wire_type = tag & 0x07
        if wire_type == 0:  # varint
            val, pos = _read_varint(buf, pos)
            yield field_num, wire_type, val
        elif wire_type == 1:  # 64-bit
            if pos + 8 > length:
                raise ValueError("Truncated 64-bit field")
            yield field_num, wire_type, buf[pos : pos + 8]
            pos += 8
        elif wire_type == 2:  # length-delimited
            size, pos = _read_varint(buf, pos)
            if pos + size > length:
                raise ValueError("Truncated length-delimited field")
            yield field_num, wire_type, buf[pos : pos + size]
            pos += size
        elif wire_type == 5:  # 32-bit
            if pos + 4 > length:
                raise ValueError("Truncated 32-bit field")
            yield field_num, wire_type, buf[pos : pos + 4]
            pos += 4
        else:
            raise ValueError(f"Unsupported protobuf wire type: {wire_type}")


def _decode_int32_varint(val: int) -> int:
    val &= 0xFFFFFFFF
    return val - 0x100000000 if val >= 0x80000000 else val


def _decode_pb_string_value(msg: bytes) -> str:
    for fnum, wtype, val in _iter_pb_fields(msg):
        if fnum == 1 and wtype == 2:
            return val.decode("utf-8", errors="replace")
    return ""


def _decode_compiled_item(item_bytes: bytes) -> str:
    """Decode aapt.pb.Item (Resources.proto): str=2, raw_str=3, prim=7."""
    for fnum, wtype, val in _iter_pb_fields(item_bytes):
        if fnum in (2, 3) and wtype == 2:  # Item.str / Item.raw_str
            return _decode_pb_string_value(val)
        if fnum == 7 and wtype == 2:  # Item.prim
            for pfnum, pwtype, pval in _iter_pb_fields(val):
                if pfnum == 6 and pwtype == 0:  # Primitive.int_decimal_value
                    return str(_decode_int32_varint(pval))
                if pfnum == 7 and pwtype == 0:  # Primitive.int_hexadecimal_value
                    return str(pval & 0xFFFFFFFF)
    return ""


def parse_aab_manifest_metadata(aab_path: Path) -> dict[str, str]:
    bundletool = shutil.which("bundletool")
    if bundletool:
        proc = run_cmd([bundletool, "dump", "manifest", "--bundle", str(aab_path)])
        if proc.returncode != 0:
            raise RuntimeError(f"bundletool failed: {proc.stderr.strip() or proc.stdout.strip()}")
        xml = proc.stdout
        pkg = re.search(r'\bpackage="([^"]+)"', xml)
        vcode = re.search(r'android:versionCode="([^"]+)"', xml)
        vname = re.search(r'android:versionName="([^"]+)"', xml)
        return {
            "applicationId": pkg.group(1) if pkg else "",
            "versionCode": vcode.group(1) if vcode else "",
            "versionName": vname.group(1) if vname else "",
            "source": "bundletool",
        }

    with zipfile.ZipFile(aab_path, "r") as zf:
        raw = zf.read("base/manifest/AndroidManifest.xml")

    element_bytes: bytes | None = None
    for fnum, wtype, val in _iter_pb_fields(raw):
        if fnum == 1 and wtype == 2:  # XmlNode.element
            element_bytes = val
            break
    if element_bytes is None:
        raise ValueError("AAB base/manifest/AndroidManifest.xml missing root element")

    elem_name = ""
    attrs: list[dict[str, Any]] = []
    for fnum, wtype, val in _iter_pb_fields(element_bytes):
        if fnum == 3 and wtype == 2:  # XmlElement.name
            elem_name = val.decode("utf-8", errors="replace")
        elif fnum == 4 and wtype == 2:  # XmlElement.attribute
            attr: dict[str, Any] = {"name": "", "value": "", "resource_id": 0, "compiled_item": b""}
            for afnum, awtype, aval in _iter_pb_fields(val):
                if afnum == 2 and awtype == 2:
                    attr["name"] = aval.decode("utf-8", errors="replace")
                elif afnum == 3 and awtype == 2:
                    attr["value"] = aval.decode("utf-8", errors="replace")
                elif afnum == 5 and awtype == 0:
                    attr["resource_id"] = aval
                elif afnum == 6 and awtype == 2:
                    attr["compiled_item"] = aval
            attrs.append(attr)

    if elem_name != "manifest":
        raise ValueError(f"Expected root element 'manifest', found {elem_name!r}")

    meta = {"applicationId": "", "versionCode": "", "versionName": "", "source": "protobuf"}
    for attr in attrs:
        resolved = attr["value"]
        if not resolved and attr["compiled_item"]:
            resolved = _decode_compiled_item(attr["compiled_item"])
        if attr["name"] == "package":
            meta["applicationId"] = resolved
        elif attr["name"] == "versionCode" or attr["resource_id"] == ANDROID_VERSION_CODE_RES_ID:
            meta["versionCode"] = resolved
        elif attr["name"] == "versionName" or attr["resource_id"] == ANDROID_VERSION_NAME_RES_ID:
            meta["versionName"] = resolved
    return meta


def parse_apk_manifest_metadata(apk_path: Path) -> dict[str, str] | None:
    aapt2 = shutil.which("aapt2")
    if not aapt2:
        return None
    proc = run_cmd([aapt2, "dump", "badging", str(apk_path)])
    if proc.returncode != 0:
        raise RuntimeError(f"aapt2 dump badging failed: {proc.stderr.strip() or proc.stdout.strip()}")
    first_line = proc.stdout.splitlines()[0] if proc.stdout else ""
    pkg = re.search(r"name='([^']+)'", first_line)
    vcode = re.search(r"versionCode='([^']+)'", first_line)
    vname = re.search(r"versionName='([^']+)'", first_line)
    return {
        "applicationId": pkg.group(1) if pkg else "",
        "versionCode": vcode.group(1) if vcode else "",
        "versionName": vname.group(1) if vname else "",
        "source": "aapt2",
    }


# -------------------- ELF alignment checker --------------------


def check_elf_bytes(data: bytes, abi: str, name: str) -> dict[str, Any]:
    if len(data) < 52 or data[:4] != b"\x7fELF":
        raise ValueError(f"{name}: not a valid ELF file")
    ei_class = data[4]
    ei_data = data[5]
    if ei_data == 1:
        endian = "<"
    elif ei_data == 2:
        endian = ">"
    else:
        raise ValueError(f"{name}: unknown ELF endianness {ei_data}")

    if ei_class == 2:
        if len(data) < 64:
            raise ValueError(f"{name}: truncated ELF64 header")
        e_machine = struct.unpack_from(f"{endian}H", data, 18)[0]
        e_phoff = struct.unpack_from(f"{endian}Q", data, 32)[0]
        e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 54)
        if e_phentsize < 56:
            raise ValueError(f"{name}: invalid ELF64 e_phentsize ({e_phentsize} < 56)")
        if abi == "arm64-v8a" and e_machine != EM_AARCH64:
            raise ValueError(f"{name}: expected EM_AARCH64 ({EM_AARCH64}), found {e_machine}")
        loads: list[dict[str, Any]] = []
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            if off + 56 > len(data):
                raise ValueError(f"{name}: truncated ELF64 program header {i}")
            p_type, _p_flags, p_offset, p_vaddr, _p_paddr, _p_filesz, _p_memsz, p_align = struct.unpack_from(
                f"{endian}IIQQQQQQ", data, off
            )
            if p_type == PT_LOAD:
                aligned_16k = (
                    p_align >= PAGE_SIZE_16K
                    and (p_align & (p_align - 1)) == 0
                    and (p_offset % PAGE_SIZE_16K) == (p_vaddr % PAGE_SIZE_16K)
                )
                loads.append(
                    {
                        "offset": p_offset,
                        "vaddr": p_vaddr,
                        "align": p_align,
                        "aligned16k": aligned_16k,
                    }
                )
        if not loads:
            raise ValueError(f"{name}: no PT_LOAD segments found")
        if abi == "arm64-v8a":
            bad = [seg for seg in loads if not seg["aligned16k"]]
            if bad:
                raise ValueError(
                    f"{name}: arm64-v8a PT_LOAD segment(s) not 16K-aligned: {bad}"
                )
        return {"name": name, "abi": abi, "elfClass": 64, "loadSegments": len(loads), "minLoadAlign": min(s["align"] for s in loads)}

    if ei_class == 1:
        e_machine = struct.unpack_from(f"{endian}H", data, 18)[0]
        if abi == "arm64-v8a":
            raise ValueError(f"{name}: arm64-v8a library must be ELF64")
        if abi == "armeabi-v7a" and e_machine != EM_ARM:
            raise ValueError(f"{name}: expected EM_ARM ({EM_ARM}), found {e_machine}")
        return {"name": name, "abi": abi, "elfClass": 32}

    raise ValueError(f"{name}: unsupported ELF class {ei_class}")


def inspect_native_libs(archive_path: Path, lib_prefix: str, expected_abis: set[str], check_zip_align: bool) -> dict[str, Any]:
    found_abis: set[str] = set()
    elf_reports: list[dict[str, Any]] = []
    zip_align_issues: list[str] = []

    with zipfile.ZipFile(archive_path, "r") as zf, archive_path.open("rb") as raw_fh:
        so_entries = [zi for zi in zf.infolist() if zi.filename.startswith(lib_prefix) and zi.filename.endswith(".so")]
        for zi in sorted(so_entries, key=lambda x: x.filename):
            rel = zi.filename[len(lib_prefix) :]
            parts = rel.split("/")
            if len(parts) < 2:
                continue
            abi = parts[0]
            found_abis.add(abi)

            if abi in expected_abis:
                elf_data = zf.read(zi.filename)
                elf_reports.append(check_elf_bytes(elf_data, abi, zi.filename))

            if check_zip_align and abi in expected_abis:
                if zi.compress_type != zipfile.ZIP_STORED:
                    zip_align_issues.append(f"{zi.filename}: expected uncompressed (STORED) entry, got compress_type={zi.compress_type}")
                else:
                    raw_fh.seek(zi.header_offset)
                    lhdr = raw_fh.read(30)
                    if len(lhdr) != 30 or lhdr[:4] != b"PK\x03\x04":
                        zip_align_issues.append(f"{zi.filename}: invalid ZIP local header")
                    else:
                        fname_len, extra_len = struct.unpack_from("<HH", lhdr, 26)
                        data_offset = zi.header_offset + 30 + fname_len + extra_len
                        required_align = PAGE_SIZE_16K if abi == "arm64-v8a" else 4
                        if data_offset % required_align != 0:
                            zip_align_issues.append(
                                f"{zi.filename}: data offset {data_offset} is not {required_align}-byte aligned "
                                f"(mod={data_offset % required_align})"
                            )

    if found_abis != expected_abis:
        raise ValueError(
            f"{archive_path.name}: ABI mismatch: expected {sorted(expected_abis)}, found {sorted(found_abis)}"
        )
    if not any(r["abi"] == "arm64-v8a" for r in elf_reports):
        raise ValueError(f"{archive_path.name}: no arm64-v8a .so libraries found")
    if zip_align_issues:
        raise ValueError(f"{archive_path.name}: ZIP alignment failure(s): {zip_align_issues}")

    return {"abis": sorted(found_abis), "libraries": elf_reports}


# -------------------- Signing certificate SHA-256 checks --------------------


_JARSIGNER_ENTRY_RE = re.compile(
    r"^(?P<flags>[smkix? ]{1,6})\s+\d+\s+[A-Z][a-z]{2}\s+[A-Z][a-z]{2}\s+\d{1,2}\s+"
    r"\d{2}:\d{2}:\d{2}\s+\S+\s+\d{4}\s(?P<name>.+)$"
)


def _is_jar_signature_file(entry_name: str) -> bool:
    upper = entry_name.upper()
    if not upper.startswith("META-INF/"):
        return False
    rest = upper[len("META-INF/") :]
    if "/" in rest:
        return False
    return (
        rest == "MANIFEST.MF"
        or rest.endswith((".SF", ".DSA", ".RSA", ".EC"))
        or rest.startswith("SIG-")
    )


def verify_aab_jar_signature(aab_path: Path) -> int:
    jarsigner = shutil.which("jarsigner")
    if not jarsigner:
        raise RuntimeError("jarsigner not found on PATH; cannot verify AAB JAR signature")

    with zipfile.ZipFile(aab_path, "r") as zf:
        all_names = [zi.filename for zi in zf.infolist()]
    if len(all_names) != len(set(all_names)):
        raise ValueError(f"AAB contains duplicate ZIP entry names: {aab_path.name}")
    payload_entries = [
        name for name in all_names if not name.endswith("/") and not _is_jar_signature_file(name)
    ]
    if not payload_entries:
        raise ValueError(f"AAB contains no payload entries: {aab_path.name}")

    proc = run_cmd([jarsigner, "-verify", "-verbose", str(aab_path)])
    combined = f"{proc.stdout}\n{proc.stderr}"
    if proc.returncode != 0:
        raise RuntimeError(f"jarsigner -verify failed for {aab_path.name}: {proc.stderr.strip() or proc.stdout.strip()}")
    if "jar is unsigned." in combined:
        raise RuntimeError(f"AAB is unsigned: {aab_path.name}")
    if "jar verified." not in proc.stdout:
        raise RuntimeError(f"jarsigner did not confirm 'jar verified.' for {aab_path.name}")
    if re.search(r"contains unsigned entries", combined, re.IGNORECASE):
        raise RuntimeError(f"AAB contains unsigned entries according to jarsigner: {aab_path.name}")

    entry_flags: dict[str, str] = {}
    for line in proc.stdout.splitlines():
        m = _JARSIGNER_ENTRY_RE.match(line)
        if m:
            entry_flags[m.group("name")] = m.group("flags")

    unsigned_or_missing: list[str] = []
    for name in payload_entries:
        flags = entry_flags.get(name)
        if flags is None or "s" not in flags or "m" not in flags:
            unsigned_or_missing.append(name)

    if unsigned_or_missing:
        sample = unsigned_or_missing[:10]
        extra = f" (+{len(unsigned_or_missing) - 10} more)" if len(unsigned_or_missing) > 10 else ""
        raise RuntimeError(
            f"AAB has unsigned or unverified payload entries ({len(unsigned_or_missing)}): {sample}{extra}"
        )

    return len(payload_entries)


def get_apk_cert_sha256(apk_path: Path) -> list[str]:
    apksigner = shutil.which("apksigner")
    if not apksigner:
        raise RuntimeError("apksigner not found on PATH; cannot verify APK signature")
    proc = run_cmd([apksigner, "verify", "--print-certs", str(apk_path)])
    if proc.returncode != 0:
        raise RuntimeError(f"apksigner verify failed for {apk_path.name}: {proc.stderr.strip() or proc.stdout.strip()}")
    if re.search(r"^Signer #2\b", proc.stdout, re.MULTILINE):
        raise RuntimeError(f"Multiple signers detected in APK {apk_path.name}; expected exactly one")
    digests = [
        normalize_sha256(m)
        for m in re.findall(r"Signer #\d+ certificate SHA-256 digest:\s*([0-9A-Fa-f:]+)", proc.stdout)
    ]
    if len(digests) != 1:
        raise RuntimeError(
            f"Expected exactly 1 signer SHA-256 certificate digest in apksigner output for {apk_path.name}, found {len(digests)}"
        )
    return digests


def get_aab_cert_sha256(aab_path: Path) -> list[str]:
    keytool = shutil.which("keytool")
    if not keytool:
        raise RuntimeError("keytool not found on PATH; cannot verify AAB signature")
    proc = run_cmd([keytool, "-printcert", "-jarfile", str(aab_path)])
    if proc.returncode != 0:
        raise RuntimeError(f"keytool -printcert failed for {aab_path.name}: {proc.stderr.strip() or proc.stdout.strip()}")
    if "Not a signed jar file" in proc.stdout or "Not a signed jar file" in proc.stderr:
        raise RuntimeError(f"AAB is not signed: {aab_path.name}")
    if re.search(r"^Signer #2\b", proc.stdout, re.MULTILINE):
        raise RuntimeError(f"Multiple signers detected in AAB {aab_path.name}; expected exactly one")
    digests = [normalize_sha256(m) for m in re.findall(r"\bSHA256:\s*([0-9A-Fa-f:]+)", proc.stdout)]
    if not digests:
        raise RuntimeError(f"No SHA256 certificate fingerprint found in keytool output for {aab_path.name}")
    # First certificate in Signer #1 is the leaf signing certificate (chain certs may follow).
    return [digests[0]]


def check_zipalign_tool(apk_path: Path, allow_unsigned: bool) -> str:
    zipalign = shutil.which("zipalign")
    if not zipalign:
        if not allow_unsigned:
            raise RuntimeError("zipalign not found on PATH; cannot verify APK ZIP alignment")
        print("WARN: zipalign not on PATH; relying on Python local-header alignment check only.", file=sys.stderr)
        return "skipped (zipalign not on PATH; Python local-header check passed)"
    proc = run_cmd([zipalign, "-c", "-P", "16", "4", str(apk_path)])
    if proc.returncode != 0:
        raise RuntimeError(f"zipalign -c -P 16 4 failed for {apk_path.name}: {proc.stderr.strip() or proc.stdout.strip()}")
    return "passed (zipalign -c -P 16 4)"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, help="Path to release APK")
    parser.add_argument("--aab", type=Path, help="Path to release AAB")
    parser.add_argument("--mapping", type=Path, help="Path to R8 mapping.txt")
    parser.add_argument("--expected-app-id", default="com.harshgandhi.iscreen")
    parser.add_argument("--expected-version-name", default="0.0.23")
    parser.add_argument("--expected-version-code", type=int, default=23)
    parser.add_argument("--expected-abis", default="armeabi-v7a,arm64-v8a")
    parser.add_argument("--expected-cert-sha256", default="")
    parser.add_argument("--allow-unsigned", action="store_true")
    parser.add_argument("--report", type=Path, help="Optional JSON report output path")
    args = parser.parse_args()

    if not args.apk and not args.aab:
        print("ERROR: Provide at least one of --apk or --aab.", file=sys.stderr)
        return 1

    expected_abis = {a.strip() for a in args.expected_abis.split(",") if a.strip()}
    expected_cert = normalize_sha256(args.expected_cert_sha256) if args.expected_cert_sha256 else ""

    if not args.allow_unsigned:
        if not expected_cert:
            print("ERROR: --expected-cert-sha256 is required unless --allow-unsigned is set.", file=sys.stderr)
            return 1
        if not re.fullmatch(r"[0-9a-f]{64}", expected_cert):
            print("ERROR: --expected-cert-sha256 must be a valid 64-char hex SHA-256 fingerprint.", file=sys.stderr)
            return 1

    report: dict[str, Any] = {
        "expectedAppId": args.expected_app_id,
        "expectedVersionName": args.expected_version_name,
        "expectedVersionCode": args.expected_version_code,
        "expectedAbis": sorted(expected_abis),
        "expectedCertSha256": expected_cert or None,
        "allowUnsigned": args.allow_unsigned,
    }
    errors: list[str] = []

    if args.mapping:
        if not args.mapping.is_file() or args.mapping.stat().st_size == 0:
            errors.append(f"Mapping file missing or empty: {args.mapping}")
        else:
            report["mappingBytes"] = args.mapping.stat().st_size

    if args.aab:
        try:
            if not args.aab.is_file():
                raise FileNotFoundError(f"AAB not found: {args.aab}")
            meta = parse_aab_manifest_metadata(args.aab)
            if meta["applicationId"] != args.expected_app_id:
                raise ValueError(f"AAB applicationId mismatch: expected {args.expected_app_id}, found {meta['applicationId']!r}")
            if meta["versionName"] != args.expected_version_name:
                raise ValueError(f"AAB versionName mismatch: expected {args.expected_version_name}, found {meta['versionName']!r}")
            if meta["versionCode"] != str(args.expected_version_code):
                raise ValueError(f"AAB versionCode mismatch: expected {args.expected_version_code}, found {meta['versionCode']!r}")
            libs = inspect_native_libs(args.aab, "base/lib/", expected_abis, check_zip_align=False)
            aab_info: dict[str, Any] = {
                "path": str(args.aab),
                "bytes": args.aab.stat().st_size,
                "metadata": meta,
                "nativeLibs": libs,
            }
            if not args.allow_unsigned:
                verified_entries = verify_aab_jar_signature(args.aab)
                certs = get_aab_cert_sha256(args.aab)
                if expected_cert not in certs or len(certs) != 1:
                    raise ValueError(f"AAB cert SHA-256 mismatch: expected [{expected_cert}], found {certs}")
                aab_info["jarVerifiedEntries"] = verified_entries
                aab_info["certSha256"] = certs
            report["aab"] = aab_info
        except Exception as exc:
            errors.append(f"AAB check failed: {exc}")

    if args.apk:
        try:
            if not args.apk.is_file():
                raise FileNotFoundError(f"APK not found: {args.apk}")
            meta = parse_apk_manifest_metadata(args.apk)
            if meta is not None:
                if meta["applicationId"] != args.expected_app_id:
                    raise ValueError(f"APK applicationId mismatch: expected {args.expected_app_id}, found {meta['applicationId']!r}")
                if meta["versionName"] != args.expected_version_name:
                    raise ValueError(f"APK versionName mismatch: expected {args.expected_version_name}, found {meta['versionName']!r}")
                if meta["versionCode"] != str(args.expected_version_code):
                    raise ValueError(f"APK versionCode mismatch: expected {args.expected_version_code}, found {meta['versionCode']!r}")
            elif not args.allow_unsigned:
                raise RuntimeError("aapt2 not found on PATH; cannot verify APK manifest metadata")
            else:
                print("WARN: aapt2 not on PATH; skipping APK manifest metadata check.", file=sys.stderr)
            libs = inspect_native_libs(args.apk, "lib/", expected_abis, check_zip_align=True)
            zipalign_status = check_zipalign_tool(args.apk, allow_unsigned=args.allow_unsigned)
            apk_info: dict[str, Any] = {
                "path": str(args.apk),
                "bytes": args.apk.stat().st_size,
                "metadata": meta or "skipped (aapt2 not on PATH)",
                "nativeLibs": libs,
                "zipalign": zipalign_status,
            }
            if not args.allow_unsigned:
                certs = get_apk_cert_sha256(args.apk)
                if expected_cert not in certs or len(certs) != 1:
                    raise ValueError(f"APK cert SHA-256 mismatch: expected [{expected_cert}], found {certs}")
                apk_info["certSha256"] = certs
            report["apk"] = apk_info
        except Exception as exc:
            errors.append(f"APK check failed: {exc}")

    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        report["status"] = "failed" if errors else "passed"
        if errors:
            report["errors"] = errors
        args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    print(
        f"OK: verified release artifacts (appId={args.expected_app_id}, "
        f"versionName={args.expected_version_name}, versionCode={args.expected_version_code}, "
        f"abis={sorted(expected_abis)}, certVerified={not args.allow_unsigned})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
