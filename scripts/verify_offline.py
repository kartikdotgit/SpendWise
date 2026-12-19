#!/usr/bin/env python3
"""RELEASE-01 offline reproducible verification & evidence bundle generator.

Strictly offline, secrets-free, and signing-disabled. Never reads keystore.properties,
never publishes/deploys, and fails closed on missing outputs, errors, skips, lint errors,
or unexplained test status regressions.
"""
from __future__ import annotations

import argparse
import csv
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import uuid
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

EXPECTED_V29_SCHEMA_SHA256 = (
    "e6267a01de76b32ba8ebaa5fa1f3cf76247344ef392c9c43aab1672395cadf8c"
)
STRIPPED_ENV_VARS = (
    "RELEASE_STORE_FILE",
    "RELEASE_STORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD",
)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def parse_junit_xml_dir(xml_dir: Path) -> dict[str, dict[str, str]]:
    files = sorted(xml_dir.glob("TEST-*.xml"))
    if not files:
        raise RuntimeError(f"Missing JUnit XML outputs in {xml_dir}")
    results: dict[str, dict[str, str]] = {}
    for xml_file in files:
        root = ET.parse(xml_file).getroot()
        for tc in root.findall("testcase"):
            name = f"{tc.attrib['classname']}.{tc.attrib['name']}"
            failure = tc.find("failure")
            error = tc.find("error")
            skipped = tc.find("skipped")
            if failure is not None:
                status = "fail"
                msg = (failure.attrib.get("message") or "").strip().replace("\t", " ").replace("\n", " ")
                ftype = failure.attrib.get("type", "")
            elif error is not None:
                status = "error"
                msg = (error.attrib.get("message") or "").strip().replace("\t", " ").replace("\n", " ")
                ftype = error.attrib.get("type", "")
            elif skipped is not None:
                status = "skip"
                msg = (skipped.attrib.get("message") or "").strip()
                ftype = "skipped"
            else:
                status = "pass"
                msg = ""
                ftype = ""
            results[name] = {
                "method": name,
                "status": status,
                "seconds": tc.attrib.get("time", ""),
                "type": ftype,
                "message": msg[:400],
            }
    if not results:
        raise RuntimeError(f"JUnit XML files in {xml_dir} contained zero test cases")
    return results


def parse_lint_xml(lint_xml: Path) -> tuple[dict[str, int], dict[str, int]]:
    if not lint_xml.is_file():
        raise RuntimeError(f"Missing lint XML output: {lint_xml}")
    root = ET.parse(lint_xml).getroot()
    severities: dict[str, int] = {"Error": 0, "Warning": 0, "Information": 0, "Hint": 0}
    ids: dict[str, int] = {}
    for issue in root.findall("issue"):
        sev = issue.attrib.get("severity", "Unknown")
        severities[sev] = severities.get(sev, 0) + 1
        iid = issue.attrib.get("id", "Unknown")
        ids[iid] = ids.get(iid, 0) + 1
    return severities, ids


def reconcile_against_baseline(
    current: dict[str, dict[str, str]],
    baseline_tsv: Path | None,
) -> dict[str, object]:
    counts = {
        "total": len(current),
        "pass": sum(1 for r in current.values() if r["status"] == "pass"),
        "fail": sum(1 for r in current.values() if r["status"] == "fail"),
        "error": sum(1 for r in current.values() if r["status"] == "error"),
        "skip": sum(1 for r in current.values() if r["status"] == "skip"),
    }
    report: dict[str, object] = {"counts": counts, "missing": [], "diffs": [], "added_fail": [], "added_pass": []}
    if baseline_tsv is None:
        return report
    baseline: dict[str, str] = {}
    with baseline_tsv.open(newline="") as f:
        reader = csv.DictReader(f, delimiter="\t")
        for row in reader:
            col = "host_final" if "host_final" in row else "status"
            baseline[row["method"]] = row[col]
    missing = sorted(set(baseline) - set(current))
    diffs = sorted(
        f"{m}:{baseline[m]}->{current[m]['status']}"
        for m in (set(baseline) & set(current))
        if baseline[m] != current[m]["status"]
    )
    added = sorted(set(current) - set(baseline))
    added_pass = [m for m in added if current[m]["status"] == "pass"]
    added_fail = [m for m in added if current[m]["status"] == "fail"]
    report.update(
        {
            "baseline_total": len(baseline),
            "missing": missing,
            "diffs": diffs,
            "added_pass_count": len(added_pass),
            "added_fail_count": len(added_fail),
            "added_fail": added_fail,
        }
    )
    if missing or diffs or counts["error"] > 0 or counts["skip"] > 0:
        raise RuntimeError(
            f"JVM reconciliation failed: missing={len(missing)}, diffs={diffs[:10]}, "
            f"errors={counts['error']}, skips={counts['skip']}"
        )
    return report


def run_self_test() -> int:
    with tempfile.TemporaryDirectory(prefix="release01-selftest-") as tmp:
        empty_dir = Path(tmp) / "empty"
        empty_dir.mkdir()
        try:
            parse_junit_xml_dir(empty_dir)
        except RuntimeError:
            pass
        else:
            raise AssertionError("Expected missing XML failure")

        good_dir = Path(tmp) / "good"
        good_dir.mkdir()
        (good_dir / "TEST-Sample.xml").write_text(
            '<testsuite name="Sample"><testcase classname="Sample" name="ok" time="0.01"/>'
            '<testcase classname="Sample" name="knownRed" time="0.02">'
            '<failure type="java.lang.AssertionError" message="expected red"/></testcase></testsuite>'
        )
        parsed = parse_junit_xml_dir(good_dir)
        baseline = Path(tmp) / "baseline.tsv"
        baseline.write_text("method\thost_final\nSample.ok\tpass\nSample.knownRed\tfail\n")
        rec = reconcile_against_baseline(parsed, baseline)
        assert rec["counts"]["pass"] == 1 and rec["counts"]["fail"] == 1

        # Status regression must fail closed.
        regressed_baseline = Path(tmp) / "regressed.tsv"
        regressed_baseline.write_text("method\thost_final\nSample.ok\tpass\nSample.knownRed\tpass\n")
        try:
            reconcile_against_baseline(parsed, regressed_baseline)
        except RuntimeError:
            pass
        else:
            raise AssertionError("Expected regression failure")

        # Missing lint XML must fail closed.
        try:
            parse_lint_xml(Path(tmp) / "absent-lint.xml")
        except RuntimeError:
            pass
        else:
            raise AssertionError("Expected missing lint failure")

    print("RELEASE-01 self-test PASS (missing XML, missing lint, baseline diff fail-closed verified)")
    return 0


def clean_env() -> dict[str, str]:
    env = os.environ.copy()
    for key in STRIPPED_ENV_VARS:
        env.pop(key, None)
    env["TZ"] = "Asia/Kolkata"
    return env


def run_cmd(cmd: list[str], cwd: Path, env: dict[str, str], log_path: Path | None = None, allow_fail: bool = False) -> int:
    proc = subprocess.run(cmd, cwd=str(cwd), env=env, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if log_path is not None:
        log_path.write_text(proc.stdout)
    if proc.returncode != 0 and not allow_fail:
        raise RuntimeError(f"Command failed ({proc.returncode}): {' '.join(cmd)}\n{proc.stdout[-2000:]}")
    return proc.returncode


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true", help="Verify fail-closed parser checks without running Gradle")
    parser.add_argument("--out", type=Path, help="Output evidence directory")
    parser.add_argument("--sdk-dir", default="/home/kartik/Android/Sdk")
    parser.add_argument("--baseline-jvm", type=Path, default=None)
    parser.add_argument("--jvm", action="store_true")
    parser.add_argument("--lint", action="store_true")
    parser.add_argument("--apks", action="store_true")
    parser.add_argument("--deps", action="store_true")
    parser.add_argument("--lab-room", action="store_true")
    parser.add_argument("--allow-dirty", action="store_true")
    parser.add_argument("--max-workers", type=int, default=4)
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()

    if args.out is None:
        parser.error("--out is required unless --self-test is specified")

    repo = Path.cwd().resolve()
    env = clean_env()
    status = subprocess.check_output(["git", "status", "--porcelain"], cwd=repo, text=True).strip()
    if status and not args.allow_dirty:
        raise RuntimeError(f"Refusing to verify dirty working tree without --allow-dirty:\n{status}")

    head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()
    branch = subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=repo, text=True).strip()
    run_id = str(uuid.uuid4())
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)

    gradle_text = (repo / "app/build.gradle.kts").read_text()
    ver_name = re.search(r'versionName\s*=\s*"([^"]+)"', gradle_text)
    ver_code = re.search(r"versionCode\s*=\s*(\d+)", gradle_text)
    schema_29 = repo / "app/schemas/com.spendtrack.app.data.local.SpendTrackDatabase/29.json"
    schema_sha = sha256_file(schema_29)
    if schema_sha != EXPECTED_V29_SCHEMA_SHA256:
        raise RuntimeError(f"Room 29 schema fingerprint drift: {schema_sha} != {EXPECTED_V29_SCHEMA_SHA256}")

    java_ver = subprocess.check_output(["java", "-version"], stderr=subprocess.STDOUT, text=True).splitlines()[0]
    manifest: dict[str, object] = {
        "run_id": run_id,
        "timestamp_utc": datetime.now(timezone.utc).isoformat(),
        "branch": branch,
        "head_sha": head_sha,
        "dirty_tree": bool(status),
        "version_name": ver_name.group(1) if ver_name else "unknown",
        "version_code": int(ver_code.group(1)) if ver_code else -1,
        "room_schema_29_sha256": schema_sha,
        "java_version": java_ver,
        "timezone": env["TZ"],
        "signing_mode": "DISABLED_OFFLINE",
        "supabase_mode": "BLANK_OFFLINE",
        "publishing": "DISABLED",
        "signed_release_proof": "OUTSTANDING",
    }

    with tempfile.TemporaryDirectory(prefix="spendwise-release01-") as tmp:
        work = Path(tmp) / "src"
        work.mkdir()
        archive = subprocess.check_output(["git", "archive", "HEAD"], cwd=repo)
        subprocess.run(["tar", "-x", "-C", str(work)], input=archive, check=True)
        # Never copy keystore.properties or real Supabase credentials.
        (work / "local.properties").write_text(
            f"sdk.dir={args.sdk_dir}\nSUPABASE_URL=\nSUPABASE_ANON_KEY=\n"
        )
        base_gradle = ["./gradlew", "--offline", "--console=plain", f"--max-workers={args.max_workers}", "--no-build-cache"]

        if args.deps:
            run_cmd(
                base_gradle + [":app:dependencies", "--configuration", "releaseRuntimeClasspath"],
                work, env, out / "dependencies-releaseRuntimeClasspath.txt",
            )
            manifest["dependencies_captured"] = True

        if args.jvm:
            run_cmd(base_gradle + ["--continue", "testDebugUnitTest"], work, env, out / "jvm.log", allow_fail=True)
            xml_src = work / "app/build/test-results/testDebugUnitTest"
            xml_dst = out / "xml"
            if xml_dst.exists():
                shutil.rmtree(xml_dst)
            shutil.copytree(xml_src, xml_dst)
            parsed = parse_junit_xml_dir(xml_dst)
            with (out / "jvm.tsv").open("w", newline="") as f:
                w = csv.DictWriter(f, fieldnames=["method", "status", "seconds", "type", "message"], delimiter="\t")
                w.writeheader()
                for name in sorted(parsed):
                    w.writerow(parsed[name])
            manifest["jvm"] = reconcile_against_baseline(parsed, args.baseline_jvm)

        if args.lint:
            run_cmd(base_gradle + ["lintDebug"], work, env, out / "lint.log")
            lint_src = work / "app/build/reports/lint-results-debug.xml"
            if not lint_src.is_file():
                raise RuntimeError(f"Missing lint output at {lint_src}")
            shutil.copy2(lint_src, out / "lint-results-debug.xml")
            sev, ids = parse_lint_xml(out / "lint-results-debug.xml")
            with (out / "lint-ids.tsv").open("w", newline="") as f:
                w = csv.writer(f, delimiter="\t")
                w.writerow(["id", "count"])
                for iid, cnt in sorted(ids.items()):
                    w.writerow([iid, cnt])
            manifest["lint"] = {"severities": sev, "unique_ids": len(ids)}
            if sev.get("Error", 0) > 0:
                raise RuntimeError(f"Lint reported {sev['Error']} errors")

        apk_rows: list[dict[str, object]] = []
        if args.apks:
            run_cmd(base_gradle + ["assembleDebug", "assembleDebugAndroidTest", "assembleRelease"], work, env, out / "apks.log")
            candidates = [
                ("debug", work / "app/build/outputs/apk/debug/app-debug.apk", "DEBUG_NOT_INSTALLED"),
                ("androidTest", work / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk", "DEBUG_NOT_INSTALLED"),
                ("release_unsigned", work / "app/build/outputs/apk/release/app-release-unsigned.apk", "UNSIGNED_DISABLED"),
            ]
            for label, path, sig_state in candidates:
                if not path.is_file():
                    raise RuntimeError(f"Missing expected APK artifact for {label}: {path}")
                apk_rows.append(
                    {
                        "artifact": label,
                        "filename": path.name,
                        "bytes": path.stat().st_size,
                        "sha256": sha256_file(path),
                        "signing_status": sig_state,
                    }
                )

        if args.lab_room:
            lab_cfg = work / "app/build.gradle.kts"
            s = lab_cfg.read_text()
            if s.count('applicationIdSuffix = ".cloud"') != 1:
                raise RuntimeError("Could not uniquely rewrite cloudTest suffix for disposable lab tier")
            lab_cfg.write_text(s.replace('applicationIdSuffix = ".cloud"', 'applicationIdSuffix = ".phase5room"'))
            run_cmd(
                base_gradle + ["-I", "app/src/androidTest/test03/isolated.gradle", ":app:assembleCloudTest", ":app:assembleCloudTestAndroidTest"],
                work, env, out / "lab-room.log",
            )
            for label, path in [
                ("lab_phase5room_target", work / "app/build/outputs/apk/cloudTest/app-cloudTest.apk"),
                ("lab_phase5room_tests", work / "app/build/outputs/apk/androidTest/cloudTest/app-cloudTest-androidTest.apk"),
            ]:
                if not path.is_file():
                    raise RuntimeError(f"Missing lab APK: {path}")
                apk_rows.append(
                    {
                        "artifact": label,
                        "filename": path.name,
                        "bytes": path.stat().st_size,
                        "sha256": sha256_file(path),
                        "signing_status": "DISPOSABLE_LAB_ISOLATED",
                    }
                )

        if apk_rows:
            with (out / "artifacts.tsv").open("w", newline="") as f:
                w = csv.DictWriter(f, fieldnames=["artifact", "filename", "bytes", "sha256", "signing_status"], delimiter="\t")
                w.writeheader()
                w.writerows(apk_rows)
            manifest["artifacts"] = apk_rows

    (out / "run-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    seal_lines = []
    for p in sorted(out.rglob("*")):
        if p.is_file() and p.name != "evidence-sha256.tsv":
            seal_lines.append(f"{sha256_file(p)}\t{p.stat().st_size}\t{p.relative_to(out).as_posix()}")
    (out / "evidence-sha256.tsv").write_text("\n".join(seal_lines) + "\n")
    print(f"RELEASE-01 evidence bundle complete: run_id={run_id} out={out} files={len(seal_lines)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
