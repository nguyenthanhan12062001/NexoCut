#!/usr/bin/env python3
"""NexoTool App Version Manager.

Validates version.json against Git history and release tags, resolves channel
version metadata for Gradle, and generates separate Stable and Beta changelogs.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Any

STABLE_TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")
BETA_TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)-beta\.(\d+)$")
WORKFLOW_TAG_PREFIX = "wf/"


def run_git(repo_root: Path, *args: str, check: bool = False) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args],
        cwd=str(repo_root),
        text=True,
        capture_output=True,
        check=check,
    )


def load_json(path: Path) -> dict[str, Any]:
    with path.open("r", encoding="utf-8") as fh:
        data = json.load(fh)
    if not isinstance(data, dict):
        raise ValueError(f"Expected JSON object in {path}")
    return data


def is_git_repo(repo_root: Path) -> bool:
    res = run_git(repo_root, "rev-parse", "--is-inside-work-tree")
    return res.returncode == 0 and res.stdout.strip() == "true"


def is_shallow_repo(repo_root: Path) -> bool:
    res = run_git(repo_root, "rev-parse", "--is-shallow-repository")
    return res.returncode == 0 and res.stdout.strip() == "true"


def list_all_tags(repo_root: Path) -> list[str]:
    res = run_git(repo_root, "tag", "-l")
    if res.returncode != 0:
        return []
    return [line.strip() for line in res.stdout.splitlines() if line.strip()]


def tag_commit(repo_root: Path, tag: str) -> str | None:
    res = run_git(repo_root, "rev-list", "-n", "1", f"refs/tags/{tag}")
    if res.returncode != 0:
        return None
    sha = res.stdout.strip()
    return sha or None


def read_version_json_at_ref(repo_root: Path, ref: str, rel_path: str = "version.json") -> dict[str, Any] | None:
    res = run_git(repo_root, "show", f"{ref}:{rel_path}")
    if res.returncode != 0:
        return None
    try:
        parsed = json.loads(res.stdout)
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        return None


def iter_history_version_snapshots(repo_root: Path, rel_path: str = "version.json") -> list[tuple[str, dict[str, Any]]]:
    res = run_git(repo_root, "log", "--format=%H", "--", rel_path)
    if res.returncode != 0:
        return []
    snapshots: list[tuple[str, dict[str, Any]]] = []
    for sha in res.stdout.splitlines():
        sha = sha.strip()
        if not sha:
            continue
        snap = read_version_json_at_ref(repo_root, sha, rel_path)
        if snap is not None:
            snapshots.append((sha, snap))
    return snapshots


def validate_channel_tag(channel: str, version_name: str, release_tag: str, errors: list[str]) -> None:
    expected_tag = f"v{version_name}"
    if release_tag != expected_tag:
        errors.append(
            f"Channel '{channel}': releaseTag '{release_tag}' must equal 'v{version_name}'."
        )
    if channel == "stable":
        if not STABLE_TAG_RE.match(release_tag):
            errors.append(
                f"Channel 'stable': releaseTag '{release_tag}' must match vMAJOR.MINOR.PATCH (no beta suffix)."
            )
    elif channel == "beta":
        if not BETA_TAG_RE.match(release_tag):
            errors.append(
                f"Channel 'beta': releaseTag '{release_tag}' must match vMAJOR.MINOR.PATCH-beta.N."
            )
    else:
        errors.append(f"Unsupported channel '{channel}'. Expected 'stable' or 'beta'.")


def validate_version_data(
    repo_root: Path,
    version_file: Path,
    require_git: bool = True,
    target_channel: str | None = None,
    check_tag_absence_for_release: bool = False,
) -> tuple[list[str], list[str]]:
    errors: list[str] = []
    warnings: list[str] = []

    if not version_file.exists():
        return [f"Missing version file: {version_file}"], warnings

    try:
        data = load_json(version_file)
    except Exception as exc:
        return [f"Invalid JSON in {version_file}: {exc}"], warnings

    required_top = [
        "schemaVersion",
        "applicationId",
        "maxIssuedVersionCode",
        "channels",
        "history",
    ]
    for key in required_top:
        if key not in data:
            errors.append(f"version.json missing required top-level field '{key}'.")

    if errors:
        return errors, warnings

    if not isinstance(data["maxIssuedVersionCode"], int) or data["maxIssuedVersionCode"] < 1:
        errors.append("maxIssuedVersionCode must be a positive integer.")

    channels = data.get("channels", {})
    if not isinstance(channels, dict) or "stable" not in channels or "beta" not in channels:
        errors.append("version.json 'channels' must define both 'stable' and 'beta'.")
        return errors, warnings

    max_issued = data["maxIssuedVersionCode"]
    if channels["stable"].get("markAsLatest") is not True:
        warnings.append("Stable channel usually sets markAsLatest=true.")
    if channels["beta"].get("markAsLatest") is True:
        errors.append("Beta channel must NEVER set markAsLatest=true (cannot replace Stable Latest).")

    # Validate current channel definitions.
    for ch_name in ("stable", "beta"):
        ch = channels[ch_name]
        if not isinstance(ch, dict):
            errors.append(f"Channel '{ch_name}' must be an object.")
            continue
        for field in ("versionName", "versionCode", "minSupportedVersionCode", "status", "releaseTag", "releaseDate", "releaseNotes"):
            if field not in ch or ch[field] in (None, ""):
                errors.append(f"Channel '{ch_name}' missing required field '{field}'.")
        vc = ch.get("versionCode")
        min_vc = ch.get("minSupportedVersionCode")
        if not isinstance(vc, int) or vc < 1:
            errors.append(f"Channel '{ch_name}' versionCode must be a positive integer.")
        if not isinstance(min_vc, int) or min_vc < 1:
            errors.append(f"Channel '{ch_name}' minSupportedVersionCode must be a positive integer.")
        if isinstance(vc, int) and isinstance(min_vc, int) and min_vc > vc:
            errors.append(f"Channel '{ch_name}' minSupportedVersionCode ({min_vc}) exceeds versionCode ({vc}).")
        if isinstance(vc, int) and vc > max_issued:
            errors.append(
                f"Channel '{ch_name}' versionCode ({vc}) exceeds maxIssuedVersionCode ({max_issued})."
            )
        vn = ch.get("versionName", "")
        rt = ch.get("releaseTag", "")
        if isinstance(vn, str) and isinstance(rt, str):
            validate_channel_tag(ch_name, vn, rt, errors)
        if ch.get("status") not in ("draft", "released", "yanked"):
            errors.append(f"Channel '{ch_name}' status must be one of: draft, released, yanked.")

    # Validate history entries inside current version.json.
    history = data.get("history", [])
    if not isinstance(history, list):
        errors.append("'history' must be a JSON array.")
        return errors, warnings

    seen_codes: dict[int, tuple[str, str, str]] = {}
    seen_names: dict[str, tuple[int, str, str]] = {}
    seen_tags: set[str] = set()
    highest_history_code = 0

    for idx, entry in enumerate(history):
        if not isinstance(entry, dict):
            errors.append(f"history[{idx}] must be an object.")
            continue
        for field in ("versionName", "versionCode", "channel", "releaseTag", "releaseDate", "releaseNotes"):
            if field not in entry or entry[field] in (None, ""):
                errors.append(f"history[{idx}] missing required field '{field}'.")
        vc = entry.get("versionCode")
        vn = entry.get("versionName")
        ch_name = entry.get("channel")
        rt = entry.get("releaseTag")
        if not isinstance(vc, int) or vc < 1:
            errors.append(f"history[{idx}] versionCode must be a positive integer.")
            continue
        if isinstance(vn, str) and isinstance(ch_name, str) and isinstance(rt, str):
            validate_channel_tag(ch_name, vn, rt, errors)
            if rt.startswith(WORKFLOW_TAG_PREFIX):
                errors.append(f"history[{idx}] uses workflow tag prefix '{WORKFLOW_TAG_PREFIX}'.")
            if rt in seen_tags:
                errors.append(f"Duplicate releaseTag '{rt}' in history.")
            seen_tags.add(rt)
            if vc in seen_codes:
                prev_vn, prev_ch, prev_rt = seen_codes[vc]
                errors.append(
                    f"Duplicate versionCode {vc} in history: '{prev_vn}' ({prev_ch}/{prev_rt}) and '{vn}' ({ch_name}/{rt})."
                )
            seen_codes[vc] = (vn, ch_name, rt)
            if vn in seen_names:
                prev_vc, prev_ch, prev_rt = seen_names[vn]
                if prev_vc != vc or prev_ch != ch_name or prev_rt != rt:
                    errors.append(
                        f"Released versionName '{vn}' changed identity: ({prev_vc}, {prev_ch}, {prev_rt}) -> ({vc}, {ch_name}, {rt})."
                    )
            seen_names[vn] = (vc, ch_name, rt)
            highest_history_code = max(highest_history_code, vc)

    if highest_history_code > max_issued:
        errors.append(
            f"maxIssuedVersionCode ({max_issued}) is lower than highest history versionCode ({highest_history_code})."
        )

    # Active channel codes cannot collide with already released history entries of different versionName.
    for ch_name in ("stable", "beta"):
        ch = channels[ch_name]
        vc = ch.get("versionCode")
        vn = ch.get("versionName")
        rt = ch.get("releaseTag")
        status = ch.get("status")
        if not isinstance(vc, int) or not isinstance(vn, str) or not isinstance(rt, str):
            continue
        if vc in seen_codes:
            hist_vn, hist_ch, hist_rt = seen_codes[vc]
            if hist_vn != vn or hist_ch != ch_name or hist_rt != rt:
                errors.append(
                    f"Channel '{ch_name}' reuses versionCode {vc} already assigned to '{hist_vn}' ({hist_ch}/{hist_rt})."
                )
        if vn in seen_names:
            hist_vc, hist_ch, hist_rt = seen_names[vn]
            if hist_vc != vc or hist_ch != ch_name or hist_rt != rt:
                errors.append(
                    f"Channel '{ch_name}' mutates identity of released versionName '{vn}': "
                    f"expected ({hist_vc}, {hist_ch}, {hist_rt}), got ({vc}, {ch_name}, {rt})."
                )
        if target_channel == ch_name and status == "draft" and vc < highest_history_code:
            errors.append(
                f"Channel '{ch_name}' draft versionCode ({vc}) is lower than highest released versionCode ({highest_history_code})."
            )

    # Prevent Stable and Beta draft entries from accidentally sharing the same versionCode once >1 draft?
    # Note: initial bootstrap may have both at 1 while status=draft. Once either is released or bumped, enforce uniqueness.
    stable_ch = channels["stable"]
    beta_ch = channels["beta"]
    if stable_ch.get("versionCode") == beta_ch.get("versionCode"):
        if stable_ch.get("status") == "released" or beta_ch.get("status") == "released" or history:
            errors.append(
                f"Stable and Beta channels share versionCode {stable_ch.get('versionCode')}. "
                "Each release must hold a unique monotonic versionCode."
            )

    # Git history & tag verification.
    if not is_git_repo(repo_root):
        msg = "Not inside a Git repository; cannot verify version history and tags."
        if require_git:
            errors.append(msg)
        else:
            warnings.append(msg)
        return errors, warnings

    if is_shallow_repo(repo_root):
        errors.append(
            "Git repository history is shallow. Run with full history (git fetch --unshallow / fetch-depth: 0) before validating versions."
        )
        return errors, warnings

    all_tags = set(list_all_tags(repo_root))
    rel_version_path = str(version_file.resolve().relative_to(repo_root.resolve()))
    snapshots = iter_history_version_snapshots(repo_root, rel_version_path)

    historical_max_code = 0
    historical_code_identity: dict[int, tuple[str, str, str]] = {}
    historical_name_identity: dict[str, tuple[int, str, str]] = {}

    # Inspect released app tags in Git to enforce immutable identities.
    for tag in sorted(all_tags):
        if tag.startswith(WORKFLOW_TAG_PREFIX):
            continue
        if not (STABLE_TAG_RE.match(tag) or BETA_TAG_RE.match(tag)):
            continue
        sha = tag_commit(repo_root, tag)
        if not sha:
            errors.append(f"Release tag '{tag}' does not resolve to a valid commit.")
            continue
        tag_snap = read_version_json_at_ref(repo_root, sha, rel_version_path)
        if tag_snap is None:
            warnings.append(f"Tag '{tag}' ({sha[:8]}) does not contain {rel_version_path}.")
            continue
        tag_channel = "beta" if BETA_TAG_RE.match(tag) else "stable"
        ch_snap = tag_snap.get("channels", {}).get(tag_channel, {})
        t_vc = ch_snap.get("versionCode")
        t_vn = ch_snap.get("versionName")
        t_rt = ch_snap.get("releaseTag")
        if isinstance(t_vc, int):
            historical_max_code = max(historical_max_code, t_vc)
            if t_vn and t_rt:
                historical_code_identity[t_vc] = (t_vn, tag_channel, t_rt)
                historical_name_identity[t_vn] = (t_vc, tag_channel, t_rt)
        if t_rt and t_rt != tag:
            errors.append(
                f"Git tag '{tag}' points to commit {sha[:8]} whose version.json declares releaseTag '{t_rt}'."
            )

    # Also inspect historical commits touching version.json for maxIssuedVersionCode monotonicity
    # and released history entry immutability (while allowing releaseNotes edits!).
    for sha, snap in snapshots:
        snap_max = snap.get("maxIssuedVersionCode")
        if isinstance(snap_max, int):
            historical_max_code = max(historical_max_code, snap_max)
        for h_entry in snap.get("history", []):
            h_vc = h_entry.get("versionCode")
            h_vn = h_entry.get("versionName")
            h_ch = h_entry.get("channel")
            h_rt = h_entry.get("releaseTag")
            if isinstance(h_vc, int) and isinstance(h_vn, str) and isinstance(h_ch, str) and isinstance(h_rt, str):
                historical_max_code = max(historical_max_code, h_vc)
                prev_c = historical_code_identity.get(h_vc)
                if prev_c and prev_c != (h_vn, h_ch, h_rt):
                    errors.append(
                        f"History conflict in commit {sha[:8]}: versionCode {h_vc} changed identity {prev_c} vs {(h_vn, h_ch, h_rt)}."
                    )
                historical_code_identity[h_vc] = (h_vn, h_ch, h_rt)
                prev_n = historical_name_identity.get(h_vn)
                if prev_n and prev_n != (h_vc, h_ch, h_rt):
                    errors.append(
                        f"History conflict in commit {sha[:8]}: versionName '{h_vn}' changed identity {prev_n} vs {(h_vc, h_ch, h_rt)}."
                    )
                historical_name_identity[h_vn] = (h_vc, h_ch, h_rt)

    if max_issued < historical_max_code:
        errors.append(
            f"Version code regression: maxIssuedVersionCode ({max_issued}) < highest issued code in Git history ({historical_max_code})."
        )

    # Check current active channels & history against Git history identities (allowing releaseNotes changes).
    for entry in history:
        vc = entry.get("versionCode")
        vn = entry.get("versionName")
        ch_name = entry.get("channel")
        rt = entry.get("releaseTag")
        if not (isinstance(vc, int) and isinstance(vn, str) and isinstance(ch_name, str) and isinstance(rt, str)):
            continue
        if vc in historical_code_identity and historical_code_identity[vc] != (vn, ch_name, rt):
            errors.append(
                f"History entry mutates issued versionCode {vc}: Git has {historical_code_identity[vc]}, file has {(vn, ch_name, rt)}."
            )
        if vn in historical_name_identity and historical_name_identity[vn] != (vc, ch_name, rt):
            errors.append(
                f"History entry mutates released versionName '{vn}': Git has {historical_name_identity[vn]}, file has {(vc, ch_name, rt)}."
            )
        # Verify tag existence & commit pointer for history entries marked released.
        if entry.get("status", "released") == "released":
            if rt not in all_tags:
                errors.append(f"Released history entry '{vn}' expects existing Git tag '{rt}', but tag was not found.")
            else:
                expected_commit = entry.get("commitRef")
                actual_sha = tag_commit(repo_root, rt)
                if expected_commit and actual_sha and not actual_sha.startswith(expected_commit):
                    errors.append(
                        f"Tag '{rt}' points to commit {actual_sha[:12]}, expected prefix '{expected_commit}'."
                    )

    for ch_name in ("stable", "beta"):
        ch = channels[ch_name]
        vc = ch.get("versionCode")
        vn = ch.get("versionName")
        rt = ch.get("releaseTag")
        if not (isinstance(vc, int) and isinstance(vn, str) and isinstance(rt, str)):
            continue
        if vc in historical_code_identity and historical_code_identity[vc] != (vn, ch_name, rt):
            errors.append(
                f"Channel '{ch_name}' reuses versionCode {vc} already used in Git history by {historical_code_identity[vc]}."
            )
        if vn in historical_name_identity and historical_name_identity[vn] != (vc, ch_name, rt):
            errors.append(
                f"Channel '{ch_name}' changes versionCode/channel of released versionName '{vn}': "
                f"Git has {historical_name_identity[vn]}, file has {(vc, ch_name, rt)}."
            )
        if ch.get("status") == "released" and rt not in all_tags:
            errors.append(f"Channel '{ch_name}' is marked released, but Git tag '{rt}' does not exist.")
        if target_channel == ch_name and check_tag_absence_for_release and rt in all_tags:
            errors.append(f"Cannot create new release: tag '{rt}' already exists in Git.")

    return errors, warnings


def build_changelog_markdown(data: dict[str, Any], channel: str) -> str:
    entries = [
        e for e in data.get("history", [])
        if isinstance(e, dict) and e.get("channel") == channel
    ]
    # Also include active channel if already released and not duplicated in history.
    ch_entry = data.get("channels", {}).get(channel, {})
    existing_tags = {e.get("releaseTag") for e in entries}
    if ch_entry.get("status") == "released" and ch_entry.get("releaseTag") not in existing_tags:
        entries.append(
            {
                "versionName": ch_entry.get("versionName"),
                "versionCode": ch_entry.get("versionCode"),
                "channel": channel,
                "releaseTag": ch_entry.get("releaseTag"),
                "releaseDate": ch_entry.get("releaseDate"),
                "releaseNotes": ch_entry.get("releaseNotes"),
            }
        )

    entries.sort(key=lambda e: int(e.get("versionCode", 0)), reverse=True)
    title = "Changelog — Stable Channel" if channel == "stable" else "Changelog — Beta Channel"
    lines = [
        f"# {title}",
        "",
        f"> Tự động sinh từ `version.json` (kênh `{channel}`). Không trộn lịch sử giữa Stable và Beta.",
        "",
    ]
    if not entries:
        lines.append("_Chưa có bản phát hành chính thức nào trên kênh này._")
        lines.append("")
        return "\n".join(lines)

    for entry in entries:
        vn = entry.get("versionName", "unknown")
        vc = entry.get("versionCode", "?")
        rt = entry.get("releaseTag", f"v{vn}")
        rd = entry.get("releaseDate", "unknown")
        notes = str(entry.get("releaseNotes", "")).strip()
        lines.append(f"## {rt} — `{vn}` (code `{vc}`)")
        lines.append(f"- **Kênh:** `{channel}`")
        lines.append(f"- **Ngày phát hành:** {rd}")
        lines.append(f"- **Thay đổi:** {notes}")
        lines.append("")
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description="NexoTool App Version Manager")
    sub = parser.add_subparsers(dest="command", required=True)

    p_val = sub.add_parser("validate", help="Validate version.json against Git history and tags")
    p_val.add_argument("--repo-root", default=".")
    p_val.add_argument("--version-file", default="version.json")
    p_val.add_argument("--require-git", action="store_true", default=False)
    p_val.add_argument("--allow-no-git", action="store_true", default=False)
    p_val.add_argument("--channel", choices=["stable", "beta"], default=None)
    p_val.add_argument("--check-tag-absent", action="store_true", default=False)

    p_ch = sub.add_parser("changelog", help="Generate channel-isolated Markdown changelog")
    p_ch.add_argument("--repo-root", default=".")
    p_ch.add_argument("--version-file", default="version.json")
    p_ch.add_argument("--channel", choices=["stable", "beta", "all"], default="all")
    p_ch.add_argument("--output-dir", default="docs/releases")

    p_res = sub.add_parser("resolve", help="Resolve version info for Gradle or CI")
    p_res.add_argument("--repo-root", default=".")
    p_res.add_argument("--version-file", default="version.json")
    p_res.add_argument("--channel", choices=["stable", "beta"], required=True)

    args = parser.parse_args()
    repo_root = Path(args.repo_root).resolve()
    version_file = (repo_root / args.version_file).resolve() if not Path(args.version_file).is_absolute() else Path(args.version_file)

    if args.command == "validate":
        require_git = True
        if args.allow_no_git:
            require_git = False
        if args.require_git:
            require_git = True
        errors, warnings = validate_version_data(
            repo_root=repo_root,
            version_file=version_file,
            require_git=require_git,
            target_channel=args.channel,
            check_tag_absence_for_release=args.check_tag_absent,
        )
        for w in warnings:
            print(f"[WARN] {w}", file=sys.stderr)
        if errors:
            for e in errors:
                print(f"[ERROR] {e}", file=sys.stderr)
            return 1
        print("[OK] version.json passed validation.")
        return 0

    if args.command == "changelog":
        data = load_json(version_file)
        out_dir = repo_root / args.output_dir
        out_dir.mkdir(parents=True, exist_ok=True)
        channels = ["stable", "beta"] if args.channel == "all" else [args.channel]
        for ch in channels:
            out_path = out_dir / f"CHANGELOG_{ch.upper()}.md"
            out_path.write_text(build_changelog_markdown(data, ch), encoding="utf-8")
            print(f"[OK] Generated {out_path}")
        return 0

    if args.command == "resolve":
        data = load_json(version_file)
        ch = data["channels"][args.channel]
        print(json.dumps({
            "channel": args.channel,
            "versionName": ch["versionName"],
            "versionCode": ch["versionCode"],
            "minSupportedVersionCode": ch["minSupportedVersionCode"],
            "releaseTag": ch["releaseTag"],
            "status": ch["status"],
            "markAsLatest": bool(ch.get("markAsLatest", False)),
            "releaseDate": ch["releaseDate"],
            "releaseNotes": ch["releaseNotes"],
        }, ensure_ascii=False))
        return 0

    return 2


if __name__ == "__main__":
    raise SystemExit(main())
