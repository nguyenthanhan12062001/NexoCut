#!/usr/bin/env python3
"""NexoTool GitHub Workflow Lifecycle Manager.

Validates workflow YAML files, job DAG dependencies, permissions, secrets,
concurrency rules, external action pinning, diff classification (PATCH/MINOR/MAJOR),
independent workflow rollback (without touching app source or release tags),
and provenance manifest generation.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

USES_RE = re.compile(r"uses:\s*['\"]?([^'\"\s#]+)['\"]?")
SECRET_REF_RE = re.compile(r"secrets\.([A-Za-z0-9_]+)")
PINNED_SHA_RE = re.compile(r"@[0-9a-f]{40}$")
SEMVER_RE = re.compile(r"^\d+\.\d+\.\d+$")


def run_git(repo_root: Path, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args],
        cwd=str(repo_root),
        text=True,
        capture_output=True,
        check=False,
    )


def try_parse_yaml(path: Path) -> tuple[dict[str, Any] | None, list[str]]:
    errors: list[str] = []
    text = path.read_text(encoding="utf-8")
    if "\t" in text:
        errors.append(f"{path.name}: Contains tab characters in YAML indentation.")

    # Use PyYAML when available for full syntax verification.
    try:
        import yaml  # type: ignore

        loaded = yaml.safe_load(text)
        if not isinstance(loaded, dict):
            errors.append(f"{path.name}: YAML root must be a mapping object.")
            return None, errors
        return loaded, errors
    except ImportError:
        pass
    except Exception as exc:
        errors.append(f"{path.name}: YAML parse error: {exc}")
        return None, errors

    # Strict fallback structural parser when PyYAML is not installed.
    return parse_workflow_yaml_fallback(text, path.name, errors)


def parse_workflow_yaml_fallback(text: str, name: str, errors: list[str]) -> tuple[dict[str, Any], list[str]]:
    top_keys: set[str] = set()
    jobs: dict[str, dict[str, Any]] = {}
    in_jobs = False
    current_job: str | None = None
    in_steps = False
    in_needs_block = False
    seen_steps_count = 0

    for lineno, raw in enumerate(text.splitlines(), start=1):
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        if indent % 2 != 0:
            # Allow multi-line list continuations inside run blocks.
            pass
        if indent == 0:
            in_needs_block = False
            in_steps = False
            current_job = None
            m = re.match(r"^(['\"]?[A-Za-z0-9_-]+['\"]?):", raw)
            if not m:
                errors.append(f"{name}:{lineno}: Invalid top-level YAML entry '{stripped}'.")
                continue
            key = m.group(1).strip("'\"")
            if key in top_keys:
                errors.append(f"{name}:{lineno}: Duplicate top-level key '{key}'.")
            top_keys.add(key)
            in_jobs = key == "jobs"
        elif in_jobs and indent == 2:
            in_needs_block = False
            in_steps = False
            m = re.match(r"^  ([A-Za-z0-9_-]+):\s*$", raw)
            if m:
                current_job = m.group(1)
                if current_job in jobs:
                    errors.append(f"{name}:{lineno}: Duplicate job id '{current_job}'.")
                jobs[current_job] = {"needs": [], "steps_count": 0, "has_permissions": False, "uses": None}
        elif in_jobs and current_job and indent == 4:
            if stripped.startswith("steps:"):
                in_steps = True
                in_needs_block = False
            elif stripped.startswith("permissions:"):
                jobs[current_job]["has_permissions"] = True
                in_needs_block = False
                in_steps = False
            elif stripped.startswith("uses:"):
                jobs[current_job]["uses"] = stripped.split(":", 1)[1].strip().strip("'\"")
                in_needs_block = False
            elif stripped.startswith("needs:"):
                rhs = stripped.split(":", 1)[1].strip()
                in_steps = False
                if rhs.startswith("[") and rhs.endswith("]"):
                    inner = rhs[1:-1].strip()
                    jobs[current_job]["needs"] = [x.strip().strip("'\"") for x in inner.split(",") if x.strip()]
                    in_needs_block = False
                elif rhs:
                    jobs[current_job]["needs"] = [rhs.strip("'\"")]
                    in_needs_block = False
                else:
                    in_needs_block = True
            else:
                in_needs_block = False
                if not stripped.startswith("-"):
                    in_steps = False
        elif in_jobs and current_job and indent == 6:
            if in_needs_block and stripped.startswith("- "):
                jobs[current_job]["needs"].append(stripped[2:].strip().strip("'\""))
            elif in_steps and stripped.startswith("- "):
                jobs[current_job]["steps_count"] += 1
                seen_steps_count += 1

    result: dict[str, Any] = {"_raw_keys": sorted(top_keys), "_fallback": True, "jobs": jobs}
    if "on" in top_keys or "true" in top_keys:
        result["on"] = True
    if "name" in top_keys:
        result["name"] = name
    if "permissions" in top_keys:
        result["permissions"] = True
    if "concurrency" in top_keys:
        result["concurrency"] = True
    return result, errors


def detect_dag_cycles(job_deps: dict[str, list[str]]) -> list[str]:
    errors: list[str] = []
    visiting: set[str] = set()
    visited: set[str] = set()

    def dfs(node: str, trail: list[str]) -> None:
        if node in visiting:
            errors.append(f"Cycle detected in job dependencies: {' -> '.join(trail + [node])}")
            return
        if node in visited:
            return
        visiting.add(node)
        for dep in job_deps.get(node, []):
            if dep not in job_deps:
                errors.append(f"Job '{node}' depends on unknown job '{dep}'.")
            else:
                dfs(dep, trail + [node])
        visiting.remove(node)
        visited.add(node)

    for j in sorted(job_deps.keys()):
        dfs(j, [])
    return errors


def validate_workflows(repo_root: Path, strict_sha: bool = False) -> tuple[list[str], list[str]]:
    errors: list[str] = []
    warnings: list[str] = []

    meta_path = repo_root / ".github" / "workflow-version.json"
    if not meta_path.exists():
        return [f"Missing workflow metadata file: {meta_path}"], warnings

    try:
        meta = json.loads(meta_path.read_text(encoding="utf-8"))
    except Exception as exc:
        return [f"Invalid JSON in workflow-version.json: {exc}"], warnings

    wf_ver = meta.get("workflowSystemVersion", "")
    if not SEMVER_RE.match(str(wf_ver)):
        errors.append(f"workflowSystemVersion '{wf_ver}' must be semantic MAJOR.MINOR.PATCH.")

    tag_prefix = meta.get("tagPrefix", "")
    if not tag_prefix or tag_prefix == "v":
        errors.append("Workflow tagPrefix must be distinct from app release tag prefix 'v' (e.g. 'wf/v').")

    allowed_secrets = set(meta.get("allowedSecrets", []))
    workflows_meta = meta.get("workflows", [])
    if not isinstance(workflows_meta, list) or not workflows_meta:
        errors.append("workflow-version.json must declare tracked workflows.")
        return errors, warnings

    declared_files = {entry["file"] for entry in workflows_meta if isinstance(entry, dict) and "file" in entry}
    wf_dir = repo_root / ".github" / "workflows"
    if not wf_dir.exists():
        return [f"Missing workflows directory: {wf_dir}"], warnings

    actual_files = {
        str(p.relative_to(repo_root)).replace("\\", "/")
        for p in sorted(wf_dir.glob("*.y*ml"))
    }
    untracked = actual_files - declared_files
    for u in sorted(untracked):
        errors.append(f"Workflow file '{u}' is not registered in .github/workflow-version.json.")
    missing = declared_files - actual_files
    for m in sorted(missing):
        errors.append(f"Registered workflow file '{m}' does not exist.")

    # Validate composite actions too.
    actions_dir = repo_root / ".github" / "actions"
    if actions_dir.exists():
        for action_file in sorted(actions_dir.rglob("action.y*ml")):
            _, act_errs = try_parse_yaml(action_file)
            errors.extend(act_errs)
            act_text = action_file.read_text(encoding="utf-8")
            for m_sec in SECRET_REF_RE.findall(act_text):
                if m_sec not in allowed_secrets:
                    errors.append(f"{action_file.relative_to(repo_root)}: Undeclared secret reference 'secrets.{m_sec}'.")

    # Validate each registered workflow.
    for entry in workflows_meta:
        rel = entry.get("file", "")
        full = repo_root / rel
        if not full.exists():
            continue
        text = full.read_text(encoding="utf-8")
        parsed, parse_errs = try_parse_yaml(full)
        errors.extend(parse_errs)
        if parsed is None:
            continue

        # Required top-level sections.
        has_on = ("on" in parsed) or (True in parsed) or re.search(r"(?m)^on:", text)
        if not has_on:
            errors.append(f"{rel}: Missing 'on:' trigger definition.")
        if "jobs" not in parsed or not parsed["jobs"]:
            errors.append(f"{rel}: Missing non-empty 'jobs:' section.")
        if "permissions" not in parsed and not re.search(r"(?m)^permissions:", text):
            errors.append(f"{rel}: Missing explicit top-level 'permissions:' block (least-privilege rule).")

        # Job dependency DAG validation.
        job_deps: dict[str, list[str]] = {}
        jobs_obj = parsed.get("jobs", {})
        if isinstance(jobs_obj, dict):
            for job_id, job_body in jobs_obj.items():
                if not isinstance(job_body, dict):
                    continue
                needs = job_body.get("needs", [])
                if isinstance(needs, str):
                    needs = [needs]
                elif not isinstance(needs, list):
                    needs = []
                job_deps[job_id] = [str(n) for n in needs]
        errors.extend(f"{rel}: {e}" for e in detect_dag_cycles(job_deps))

        # Concurrency guard for mutating release workflows.
        if entry.get("requiresConcurrency") and "concurrency" not in parsed and not re.search(r"(?m)^concurrency:", text):
            errors.append(f"{rel}: Release workflow must define a 'concurrency:' group to prevent parallel release collisions.")

        # Full Git history requirement check.
        if entry.get("requiresFullHistory") and "fetch-depth: 0" not in text and "uses: ./.github/workflows/" not in text:
            warnings.append(f"{rel}: Requires full Git history; ensure checkout uses fetch-depth: 0.")

        # Check secret references against allowlist.
        for sec in sorted(set(SECRET_REF_RE.findall(text))):
            if sec not in allowed_secrets:
                errors.append(f"{rel}: References unapproved secret 'secrets.{sec}'. Update allowedSecrets in workflow-version.json if intended.")

        # External action pinning audit.
        for use in USES_RE.findall(text):
            if use.startswith("./"):
                # Verify local composite action or reusable workflow exists.
                local_target = repo_root / use[2:]
                if not local_target.exists():
                    errors.append(f"{rel}: Local action/workflow target '{use}' does not exist.")
            else:
                if not PINNED_SHA_RE.search(use):
                    msg = f"{rel}: External action '{use}' is not pinned to a 40-char commit SHA."
                    if strict_sha:
                        errors.append(msg)
                    else:
                        warnings.append(msg)

    return errors, warnings


def classify_workflow_diff(repo_root: Path, base_ref: str, target_ref: str) -> dict[str, Any]:
    meta = json.loads((repo_root / ".github" / "workflow-version.json").read_text(encoding="utf-8"))
    tracked_paths = meta.get("trackedPaths", [".github/workflows/", ".github/actions/", ".github/workflow-version.json", "scripts/versioning/"])

    name_status = run_git(repo_root, "diff", "--name-status", base_ref, target_ref, "--", *tracked_paths)
    if name_status.returncode != 0:
        raise RuntimeError(f"git diff failed: {name_status.stderr.strip()}")

    changed_files = [line.strip() for line in name_status.stdout.splitlines() if line.strip()]
    diff_text = run_git(repo_root, "diff", base_ref, target_ref, "--", *tracked_paths).stdout

    breaking_markers = []
    minor_markers = []
    current_section = ""
    breaking_key_re = re.compile(r"^(permissions|secrets|inputs|outputs|workflow_call|concurrency):")
    permission_scope_re = re.compile(r"^(contents|packages|id-token|actions|issues|pull-requests|deployments|security-events|statuses|checks):\s*(read|write|none)")
    for line in diff_text.splitlines():
        if line.startswith(("+++", "---")):
            continue
        if line.startswith("@@"):
            if breaking_key_re.search(line):
                current_section = "breaking"
            else:
                current_section = ""
            continue
        stripped = line[1:].strip() if line else ""
        if line.startswith(" "):
            if breaking_key_re.match(stripped):
                current_section = "breaking"
            elif line and not line.startswith("  ") and stripped.endswith(":"):
                current_section = ""
            continue
        if line.startswith(("+", "-")):
            if breaking_key_re.match(stripped) or permission_scope_re.match(stripped) or current_section == "breaking":
                breaking_markers.append(stripped)
            elif line.startswith("+") and re.match(r"^(- name:|uses:|[a-zA-Z0-9_-]+:)$", stripped):
                minor_markers.append(stripped)

    if not changed_files:
        level = "NONE"
    elif breaking_markers:
        level = "MAJOR"
    elif any(f.startswith("A\t") for f in changed_files) or minor_markers:
        level = "MINOR"
    else:
        level = "PATCH"

    return {
        "from": base_ref,
        "to": target_ref,
        "classification": level,
        "changedFiles": changed_files,
        "breakingIndicators": breaking_markers[:20],
        "requiresMilestoneTag": level in ("MAJOR", "MINOR"),
    }


def rollback_workflows(repo_root: Path, target_ref: str, apply: bool) -> dict[str, Any]:
    meta_path = repo_root / ".github" / "workflow-version.json"
    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    tracked_paths = meta.get("trackedPaths", [".github/workflows/", ".github/actions/", ".github/workflow-version.json", "scripts/versioning/"])

    before_sha_res = run_git(repo_root, "rev-parse", "HEAD")
    target_sha_res = run_git(repo_root, "rev-parse", "--verify", f"{target_ref}^{{commit}}")
    if target_sha_res.returncode != 0:
        raise RuntimeError(f"Target ref '{target_ref}' is not a valid commit or tag.")
    before_sha = before_sha_res.stdout.strip()
    target_sha = target_sha_res.stdout.strip()

    diff_summary = classify_workflow_diff(repo_root, before_sha, target_sha)

    if apply:
        # Checkout ONLY tracked CI/CD paths. Never touches app source code, never rewrites history, never moves tags.
        checkout = run_git(repo_root, "checkout", target_sha, "--", *tracked_paths)
        if checkout.returncode != 0:
            raise RuntimeError(f"Workflow rollback failed: {checkout.stderr.strip()}")

    return {
        "applied": apply,
        "beforeCommit": before_sha,
        "targetCommit": target_sha,
        "trackedPaths": tracked_paths,
        "diff": diff_summary,
        "note": "Only tracked CI/CD files are restored; app source files and existing Git tags are untouched.",
    }


def generate_provenance(
    repo_root: Path,
    workflow_file: str,
    git_ref: str,
    source_sha: str,
    app_channel: str | None,
    artifacts: list[str],
    job_results: str,
    output_path: Path,
) -> dict[str, Any]:
    wf_meta = json.loads((repo_root / ".github" / "workflow-version.json").read_text(encoding="utf-8"))
    app_info: dict[str, Any] | None = None
    version_path = repo_root / "version.json"
    if app_channel and version_path.exists():
        vdata = json.loads(version_path.read_text(encoding="utf-8"))
        ch = vdata.get("channels", {}).get(app_channel)
        if ch:
            app_info = {
                "channel": app_channel,
                "versionName": ch.get("versionName"),
                "versionCode": ch.get("versionCode"),
                "releaseTag": ch.get("releaseTag"),
            }

    actions_used: list[str] = []
    wf_full = repo_root / workflow_file
    if wf_full.exists():
        actions_used = sorted(set(USES_RE.findall(wf_full.read_text(encoding="utf-8"))))

    artifact_records = []
    for art in artifacts:
        ap = Path(art)
        if ap.exists() and ap.is_file():
            digest = hashlib.sha256(ap.read_bytes()).hexdigest()
            artifact_records.append({"name": ap.name, "sha256": digest, "bytes": ap.stat().st_size})
        else:
            artifact_records.append({"name": art, "sha256": None, "bytes": None})

    manifest = {
        "schemaVersion": 1,
        "generatedAtUtc": datetime.now(timezone.utc).isoformat(),
        "workflow": {
            "file": workflow_file,
            "systemVersion": wf_meta.get("workflowSystemVersion"),
            "milestoneTag": wf_meta.get("milestoneTag"),
            "actionsReferenced": actions_used,
        },
        "source": {
            "commitSha": source_sha,
            "gitRef": git_ref,
        },
        "appVersion": app_info,
        "jobResults": job_results,
        "artifacts": artifact_records,
    }
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description="NexoTool GitHub Workflow Lifecycle Manager")
    sub = parser.add_subparsers(dest="command", required=True)

    p_val = sub.add_parser("validate")
    p_val.add_argument("--repo-root", default=".")
    p_val.add_argument("--strict-sha", action="store_true", default=False)

    p_diff = sub.add_parser("diff")
    p_diff.add_argument("--repo-root", default=".")
    p_diff.add_argument("--from-ref", required=True)
    p_diff.add_argument("--to-ref", default="HEAD")

    p_rb = sub.add_parser("rollback")
    p_rb.add_argument("--repo-root", default=".")
    p_rb.add_argument("--target", required=True)
    p_rb.add_argument("--apply", action="store_true", default=False)

    p_prov = sub.add_parser("provenance")
    p_prov.add_argument("--repo-root", default=".")
    p_prov.add_argument("--workflow-file", required=True)
    p_prov.add_argument("--git-ref", required=True)
    p_prov.add_argument("--source-sha", required=True)
    p_prov.add_argument("--app-channel", choices=["stable", "beta"], default=None)
    p_prov.add_argument("--job-results", default="unknown")
    p_prov.add_argument("--artifact", action="append", default=[])
    p_prov.add_argument("--output", required=True)

    args = parser.parse_args()
    repo_root = Path(args.repo_root).resolve()

    if args.command == "validate":
        errors, warnings = validate_workflows(repo_root, strict_sha=args.strict_sha)
        for w in warnings:
            print(f"[WARN] {w}", file=sys.stderr)
        if errors:
            for e in errors:
                print(f"[ERROR] {e}", file=sys.stderr)
            return 1
        print("[OK] All GitHub workflows and composite actions passed lifecycle validation.")
        return 0

    if args.command == "diff":
        report = classify_workflow_diff(repo_root, args.from_ref, args.to_ref)
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 0

    if args.command == "rollback":
        report = rollback_workflows(repo_root, args.target, apply=args.apply)
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 0

    if args.command == "provenance":
        manifest = generate_provenance(
            repo_root=repo_root,
            workflow_file=args.workflow_file,
            git_ref=args.git_ref,
            source_sha=args.source_sha,
            app_channel=args.app_channel,
            artifacts=args.artifact,
            job_results=args.job_results,
            output_path=Path(args.output),
        )
        print(json.dumps(manifest, indent=2, ensure_ascii=False))
        return 0

    return 2


if __name__ == "__main__":
    raise SystemExit(main())
