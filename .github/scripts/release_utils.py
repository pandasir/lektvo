#!/usr/bin/env python3
"""Release helper utilities for Lektvo Android GitHub Releases.

Subcommands:
  version-info   Compute versionName, versionCode, and prerelease flag from a git tag.
  release-notes  Build release notes from CHANGELOG.md (preferred) or git commits.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

SEMVER_RE = re.compile(
    r"^v?(?P<major>\d+)\.(?P<minor>\d+)(?:\.(?P<patch>\d+))?(?:-(?P<pre>[0-9A-Za-z.-]+))?$"
)
PRE_NUM_RE = re.compile(r"^(?P<label>[A-Za-z]+)(?:\.?(?P<num>\d+))?")
CONVENTIONAL_RE = re.compile(
    r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]+)\))?(?P<breaking>!)?:\s*(?P<desc>.+)$"
)
CHANGELOG_HEADING_RE = re.compile(r"^##\s+\[?(?P<ver>[^\]\s]+)\]?(?:\s+.*)?$")
LINK_REF_RE = re.compile(r"^\[[^\]]+\]:\s+\S+")

CATEGORY_ORDER = [
    ("breaking", "### ⚠️ 破坏性变更"),
    ("feat", "### ✨ 新增功能"),
    ("fix", "### 🐛 问题修复"),
    ("perf", "### ⚡ 性能优化"),
    ("refactor", "### ♻️ 重构与改进"),
    ("docs", "### 📝 文档更新"),
    ("maintenance", "### 🔧 构建与维护"),
    ("other", "### 📦 其他变更"),
]

TYPE_TO_CATEGORY = {
    "feat": "feat",
    "fix": "fix",
    "perf": "perf",
    "refactor": "refactor",
    "docs": "docs",
    "build": "maintenance",
    "ci": "maintenance",
    "test": "maintenance",
    "style": "maintenance",
    "chore": "maintenance",
}


def run_git(*args: str, check: bool = True) -> str:
    result = subprocess.run(
        ["git", *args],
        capture_output=True,
        text=True,
        check=False,
    )
    if check and result.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout.strip()


def compute_version_info(tag: str) -> dict[str, str]:
    version_name = tag[1:] if tag.startswith("v") else tag
    match = SEMVER_RE.match(tag)
    is_prerelease = False
    version_code: int | None = None

    if match:
        major = int(match.group("major"))
        minor = int(match.group("minor"))
        patch = int(match.group("patch") or 0)
        pre = match.group("pre")
        is_prerelease = bool(pre)

        if 0 <= major <= 2099 and 0 <= minor <= 99 and 0 <= patch <= 99:
            if not pre:
                suffix = 99
            else:
                pre_match = PRE_NUM_RE.match(pre)
                label = pre_match.group("label").lower() if pre_match else ""
                num = int(pre_match.group("num")) if pre_match and pre_match.group("num") else 1
                if label in ("alpha", "a"):
                    suffix = min(max(num, 1), 19)
                elif label in ("beta", "b"):
                    suffix = 20 + min(max(num, 1), 29)
                elif label == "rc":
                    suffix = 50 + min(max(num, 1), 48)
                else:
                    suffix = 50
            candidate = major * 1_000_000 + minor * 10_000 + patch * 100 + suffix
            if 1 <= candidate <= 2_100_000_000:
                version_code = candidate

    if version_code is None:
        count_str = run_git("rev-list", "--count", "HEAD", check=False)
        version_code = int(count_str) if count_str.isdigit() and int(count_str) > 0 else 1

    return {
        "tag": tag,
        "version_name": version_name,
        "version_code": str(version_code),
        "is_prerelease": "true" if is_prerelease else "false",
    }


def extract_from_changelog(changelog_path: Path, tag: str) -> str | None:
    if not changelog_path.is_file():
        return None

    version_name = tag[1:] if tag.startswith("v") else tag
    accepted = {tag, version_name, f"v{version_name}"}

    lines = changelog_path.read_text(encoding="utf-8").splitlines()
    collecting = False
    collected: list[str] = []

    for line in lines:
        heading_match = CHANGELOG_HEADING_RE.match(line.strip())
        if heading_match:
            if collecting:
                break
            if heading_match.group("ver") in accepted:
                collecting = True
            continue
        if collecting:
            collected.append(line)

    if not collecting:
        return None

    # Strip trailing Keep-a-Changelog reference link definitions and blank lines
    while collected and (not collected[-1].strip() or LINK_REF_RE.match(collected[-1].strip())):
        collected.pop()
    while collected and not collected[0].strip():
        collected.pop(0)

    content = "\n".join(collected).strip()
    return content if content else None


def resolve_target_ref(tag: str) -> str:
    result = subprocess.run(
        ["git", "rev-parse", "--verify", "--quiet", f"{tag}^{{commit}}"],
        capture_output=True,
        text=True,
        check=False,
    )
    return tag if result.returncode == 0 else "HEAD"


def find_previous_tag(target_ref: str, is_prerelease: bool) -> str | None:
    # Verify parent exists (single-commit repo edge case)
    parent_check = subprocess.run(
        ["git", "rev-parse", "--verify", "--quiet", f"{target_ref}^"],
        capture_output=True,
        text=True,
        check=False,
    )
    if parent_check.returncode != 0:
        return None

    if not is_prerelease:
        prev_stable = run_git(
            "describe", "--tags", "--abbrev=0", "--exclude=*-*", f"{target_ref}^", check=False
        )
        if prev_stable:
            return prev_stable

    prev_any = run_git("describe", "--tags", "--abbrev=0", f"{target_ref}^", check=False)
    return prev_any or None


def detect_github_repo(explicit_repo: str | None) -> str | None:
    if explicit_repo:
        return explicit_repo.strip()
    env_repo = os.environ.get("GITHUB_REPOSITORY", "").strip()
    if env_repo:
        return env_repo
    remote_url = run_git("remote", "get-url", "origin", check=False)
    match = re.search(r"github\.com[:/](?P<repo>[^/\s]+/[^/\s]+?)(?:\.git)?$", remote_url)
    return match.group("repo") if match else None


def generate_commit_changelog(tag: str, repo: str | None) -> str:
    info = compute_version_info(tag)
    is_prerelease = info["is_prerelease"] == "true"
    target_ref = resolve_target_ref(tag)
    prev_tag = find_previous_tag(target_ref, is_prerelease=is_prerelease)

    rev_range = f"{prev_tag}..{target_ref}" if prev_tag else target_ref
    raw_log = run_git(
        "log",
        rev_range,
        "--no-merges",
        "--format=%H%x1f%h%x1f%s%x1f%b%x1e",
        check=False,
    )

    groups: dict[str, list[str]] = {key: [] for key, _ in CATEGORY_ORDER}

    for record in raw_log.split("\x1e"):
        record = record.strip()
        if not record:
            continue
        parts = record.split("\x1f")
        if len(parts) < 3:
            continue
        full_sha = parts[0].strip()
        short_sha = parts[1].strip()
        subject = parts[2].strip()
        body = parts[3].strip() if len(parts) > 3 else ""

        sha_ref = (
            f"[`{short_sha}`](https://github.com/{repo}/commit/{full_sha})"
            if repo
            else f"`{short_sha}`"
        )

        match = CONVENTIONAL_RE.match(subject)
        has_breaking = bool(re.search(r"^BREAKING[ -]CHANGE:", body, re.MULTILINE))

        if match:
            commit_type = match.group("type").lower()
            scope = match.group("scope")
            desc = match.group("desc").strip()
            if match.group("breaking"):
                has_breaking = True
            entry = f"- **{scope}**: {desc} ({sha_ref})" if scope else f"- {desc} ({sha_ref})"
            if has_breaking:
                groups["breaking"].append(entry)
            else:
                category = TYPE_TO_CATEGORY.get(commit_type, "other")
                groups[category].append(entry)
        else:
            entry = f"- {subject} ({sha_ref})"
            if has_breaking:
                groups["breaking"].append(entry)
            else:
                groups["other"].append(entry)

    sections: list[str] = []
    for key, title in CATEGORY_ORDER:
        entries = groups[key]
        if entries:
            sections.append(f"{title}\n\n" + "\n".join(entries))

    if not sections:
        sections.append("暂无可展示的代码提交记录。")

    if prev_tag and repo:
        sections.append(f"**完整变更记录**: https://github.com/{repo}/compare/{prev_tag}...{tag}")

    return "\n\n".join(sections)


def build_release_notes(
    tag: str,
    changelog_path: Path,
    repo: str | None,
    apk_name: str | None,
    apk_sha256: str | None,
) -> str:
    notes = extract_from_changelog(changelog_path, tag)
    if notes is None:
        notes = generate_commit_changelog(tag, repo=repo)

    if apk_name:
        install_lines = [
            "---",
            "",
            "### 📱 Android 安装包",
            "- **系统要求**：Android 8.0 及以上",
            f"- **安装包**：`{apk_name}`",
        ]
        if apk_sha256:
            install_lines.append(f"- **SHA-256**：`{apk_sha256}`")
        notes = f"{notes}\n\n" + "\n".join(install_lines)

    return notes.strip() + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="Lektvo release helper")
    subparsers = parser.add_subparsers(dest="command", required=True)

    ver_parser = subparsers.add_parser("version-info", help="Compute version metadata from tag")
    ver_parser.add_argument("--tag", required=True, help="Git tag name (e.g. v0.1.0)")

    notes_parser = subparsers.add_parser("release-notes", help="Generate release notes markdown")
    notes_parser.add_argument("--tag", required=True, help="Git tag name (e.g. v0.1.0)")
    notes_parser.add_argument(
        "--changelog", default="CHANGELOG.md", help="Path to optional CHANGELOG.md"
    )
    notes_parser.add_argument("--repo", default=None, help="GitHub repository (owner/repo)")
    notes_parser.add_argument("--apk-name", default=None, help="APK filename for install footer")
    notes_parser.add_argument("--apk-sha256", default=None, help="APK SHA-256 checksum")
    notes_parser.add_argument("--output", default=None, help="Output file path (stdout if omitted)")

    args = parser.parse_args()

    if args.command == "version-info":
        info = compute_version_info(args.tag)
        for key, value in info.items():
            print(f"{key}={value}")
        return 0

    if args.command == "release-notes":
        repo = detect_github_repo(args.repo)
        notes = build_release_notes(
            tag=args.tag,
            changelog_path=Path(args.changelog),
            repo=repo,
            apk_name=args.apk_name,
            apk_sha256=args.apk_sha256,
        )
        if args.output:
            Path(args.output).write_text(notes, encoding="utf-8")
        else:
            sys.stdout.write(notes)
        return 0

    return 1


if __name__ == "__main__":
    raise SystemExit(main())
