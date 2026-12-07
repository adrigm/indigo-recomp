# SPDX-License-Identifier: GPL-3.0-only
"""Use Linux Git with a worktree registered by Git for Windows."""

import re
from pathlib import Path


def git_args(directory):
    root = Path(directory)
    pointer = root / ".git"
    if pointer.is_file():
        match = re.fullmatch(r"gitdir: ([A-Za-z]):[/\\](.+)", pointer.read_text().strip())
        if match:
            path = Path("/mnt", match[1].lower(), match[2].replace("\\", "/"))
            return ["git", "-C", root, f"--git-dir={path}", f"--work-tree={root}"]
    return ["git", "-C", root]
