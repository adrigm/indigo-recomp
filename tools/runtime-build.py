#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Pinned local Android build support. No device installation or CI calls."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

from linux.project_git import git_args

PREFIX = Path("/opt/indigo")
APP_ID = "io.github.adrigm.indigo"
PACKAGES = ["build-essential", "cmake", "autoconf", "automake", "libtool",
            "pkg-config", "bison", "xxd", "openjdk-21-jdk-headless", "libssl-dev",
            "libyaml-dev", "zlib1g-dev", "libffi-dev", "libreadline-dev", "python3"]


def fail(message: str):
    raise RuntimeError(message)


def run(args, *, cwd=None, binary=False):
    result = subprocess.run([str(x) for x in args], cwd=cwd, check=True,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    return result.stdout if binary else result.stdout.decode("utf-8", "replace").strip()


def digest(path: Path) -> str:
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def load_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write_json(path: Path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def validate_lock(lock, runtime_lock):
    if lock["schemaVersion"] != 1 or lock["runtime"] != {
            key: runtime_lock[key] for key in ("repository", "commit")}:
        fail("Runtime and native locks disagree.")
    for entry in [lock["runtime"], *lock["native"], *lock["submodules"]]:
        if not re.fullmatch(r"[a-f0-9]{40}", entry["commit"]):
            fail("Invalid commit in lock: " + str(entry))
        if not entry["repository"].startswith("https://"):
            fail("Only locked HTTPS repository URLs are allowed.")
    for entry in lock["archives"].values():
        if not re.fullmatch(r"[a-f0-9]{64}", entry["sha256"]):
            fail("Invalid archive SHA-256.")
        if PurePosixPath(entry["filename"]).name != entry["filename"]:
            fail("Invalid archive filename.")
    directories = [x["directory"] for x in lock["native"] + lock["submodules"]]
    if len(set(directories)) != len(directories):
        fail("Duplicate dependency directory.")
    for directory in directories:
        if PurePosixPath(directory).is_absolute() or ".." in PurePosixPath(directory).parts:
            fail("Dependency directory escapes runtime.")


def verify_git(path: Path, entry, *, allow_changes=False):
    if not (path / ".git").exists():
        fail(f"Missing Git checkout: {path}")
    if run(["git", "remote", "get-url", "origin"], cwd=path) != entry["repository"]:
        fail(f"Unexpected Git origin in {path}; preserving it.")
    if run(["git", "rev-parse", "HEAD"], cwd=path) != entry["commit"]:
        fail(f"Commit mismatch in {path}; preserving checkout and stopping.")
    changes = run(["git", "status", "--porcelain", "--untracked-files=no"], cwd=path)
    if changes and not allow_changes:
        fail(f"Tracked dependency files changed in {path}; review them before rebuilding.\n{changes}")


def ensure_git(path: Path, entry, *, allow_changes=False):
    initialize = not path.exists()
    if path.exists() and not path.is_dir():
        fail(f"Source destination is not a directory: {path}; preserving it.")
    if path.is_dir() and not any(path.iterdir()):
        # Git creates empty directories for uninitialized gitlinks.
        initialize = True
    if not initialize:
        # A fetch interrupted before the first checkout can be retried safely.
        head = subprocess.run(["git", "rev-parse", "--verify", "HEAD"], cwd=path,
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if head.returncode == 0:
            verify_git(path, entry, allow_changes=allow_changes)
            return
        if not (path / ".git").is_dir() or any(p.name != ".git" for p in path.iterdir()):
            fail(f"Existing incomplete source directory has unknown files: {path}; preserving it.")
        if run(["git", "remote", "get-url", "origin"], cwd=path) != entry["repository"]:
            fail(f"Incomplete checkout has unexpected origin: {path}")
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.mkdir(exist_ok=True)
        run(["git", "init", "--quiet", path])
        run(["git", "remote", "add", "origin", entry["repository"]], cwd=path)
    # Never reset or clean an existing checkout. A partial failure remains inspectable.
    run(["git", "-c", "advice.detachedHead=false", "fetch", "--depth", "1",
         "origin", entry["commit"]], cwd=path)
    run(["git", "-c", "advice.detachedHead=false", "checkout", "--detach", entry["commit"]], cwd=path)
    verify_git(path, entry, allow_changes=allow_changes)


def archive(source_root: Path, entry) -> Path:
    destination = PREFIX / "cache" / entry["filename"]
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.exists():
        if digest(destination) != entry["sha256"] or destination.stat().st_size != entry["sizeBytes"]:
            fail(f"Existing cache archive failed verification: {destination}. Preserving it.")
        return destination
    windows_cache = source_root / ".local" / "bootstrap-cache" / entry["filename"]
    with tempfile.NamedTemporaryFile(dir=destination.parent, prefix="download-", delete=False) as handle:
        temporary = Path(handle.name)
        if windows_cache.is_file():
            with windows_cache.open("rb") as src:
                shutil.copyfileobj(src, handle)
        else:
            request = urllib.request.Request(entry["url"], headers={"User-Agent": "IndigoLocalBuild/1"})
            with urllib.request.urlopen(request, timeout=120) as response:
                total = 0
                while block := response.read(1024 * 1024):
                    total += len(block)
                    if total > entry["sizeBytes"]:
                        fail("Download exceeds locked size: " + entry["filename"])
                    handle.write(block)
    if temporary.stat().st_size != entry["sizeBytes"] or digest(temporary) != entry["sha256"]:
        fail(f"Archive checksum/size mismatch; partial file preserved at {temporary}")
    temporary.rename(destination)
    return destination


def unpack_commandline_tools(path: Path):
    target = PREFIX / "android-sdk" / "cmdline-tools" / "indigo-13114758"
    marker = target / ".indigo-archive-sha256"
    if target.exists():
        if not marker.is_file() or marker.read_text().strip() != digest(path):
            fail("Existing Android command-line tools lack matching provenance; preserving them.")
        if not (target / "bin" / "sdkmanager").is_file():
            fail("Android command-line tools installation is incomplete.")
        return
    target.mkdir(parents=True)
    with zipfile.ZipFile(path) as package:
        for info in package.infolist():
            components = PurePosixPath(info.filename).parts
            if not components or components[0] != "cmdline-tools" or ".." in components:
                fail("Unsafe or unexpected Android tools ZIP member.")
            relative = Path(*components[1:])
            if not relative.parts:
                continue
            destination = target / relative
            if info.is_dir():
                destination.mkdir(parents=True, exist_ok=True)
            else:
                destination.parent.mkdir(parents=True, exist_ok=True)
                with package.open(info) as src, destination.open("wb") as dst:
                    shutil.copyfileobj(src, dst)
                mode = (info.external_attr >> 16) & 0o777
                destination.chmod(mode or 0o644)
    (target / "bin" / "sdkmanager").chmod(0o755)
    marker.write_text(digest(path) + "\n")


def verify_iconv(runtime: Path, path: Path):
    target = runtime / "app" / "jni" / "libiconv"
    if not target.is_dir():
        fail("libiconv source is missing.")
    with tarfile.open(path) as package:
        for member in package.getmembers():
            parts = PurePosixPath(member.name).parts
            if not parts or parts[0] != "libiconv-1.18" or ".." in parts:
                fail("Unsafe libiconv archive member.")
            if member.isfile():
                candidate = target.joinpath(*parts[1:])
                original = package.extractfile(member)
                if original is None or not candidate.is_file():
                    fail("libiconv source is incomplete.")
                expected = hashlib.sha256(original.read()).hexdigest()
                if digest(candidate) != expected:
                    fail(f"Original libiconv file changed: {candidate}; preserving it.")


def prepare(source_root: Path, lock):
    cached = {name: archive(source_root, entry) for name, entry in lock["archives"].items()}
    unpack_commandline_tools(cached["androidCommandlineTools"])
    ensure_git(PREFIX / "ruby-build", {
        "repository": lock["hostRuby"]["rubyBuildRepository"],
        "commit": lock["hostRuby"]["rubyBuildCommit"]})
    runtime = PREFIX / "runtime"
    ensure_git(runtime, lock["runtime"], allow_changes=True)
    # Check known runtime edits before fetching any dependencies into it.
    apply_patches(runtime, source_root, check_only=True, allow_unpatched=True)
    for entry in lock["native"] + lock["submodules"]:
        ensure_git(runtime / "app" / "jni" / entry["directory"], entry)
    verify_submodule_links(runtime, lock)
    iconv = runtime / "app" / "jni" / "libiconv"
    if not iconv.exists():
        with tempfile.TemporaryDirectory(dir=PREFIX / "cache", prefix="iconv-") as temp:
            with tarfile.open(cached["libiconv"]) as package:
                package.extractall(temp, filter="data")
            Path(temp, "libiconv-1.18").rename(iconv)
    verify_iconv(runtime, cached["libiconv"])
    print("Pinned runtime sources and bootstrap archives prepared; Android APK not built.")


PATCH_DIRECTORY = PurePosixPath("patches/runtime")


def runtime_patches(source_root: Path) -> list[Path]:
    """The ordered series of project edits to the pinned runtime checkout."""
    patches = sorted((source_root / PATCH_DIRECTORY).glob("[0-9][0-9][0-9][0-9]-*.patch"))
    if not patches:
        fail("No runtime patches found in " + str(PATCH_DIRECTORY))
    return patches


def patched_files(patch: Path) -> list[str]:
    names = []
    for line in patch.read_text(encoding="utf-8").splitlines():
        if line.startswith("+++ b/"):
            name = line[len("+++ b/"):]
            if PurePosixPath(name).is_absolute() or ".." in PurePosixPath(name).parts:
                fail("Runtime patch escapes the checkout: " + patch.name)
            names.append(name)
    if not names:
        fail("Runtime patch changes no file: " + patch.name)
    return names


def runtime_patch_files(source_root: Path) -> list[str]:
    names = [name for patch in runtime_patches(source_root) for name in patched_files(patch)]
    if len(set(names)) != len(names):
        fail("Each runtime file must be changed by one patch only.")
    return names


def original_file(runtime: Path, name: str):
    result = subprocess.run(["git", "show", f"HEAD:{name}"], cwd=runtime,
                            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    return result.stdout if result.returncode == 0 else None


def expected_files(runtime: Path, patch: Path) -> dict:
    """Applies one patch to the pinned versions of its files, outside the checkout."""
    with tempfile.TemporaryDirectory(prefix="indigo-patch-") as temp:
        root = Path(temp)
        for name in patched_files(patch):
            original = original_file(runtime, name)
            if original is not None:
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                (root / name).write_bytes(original)
        result = subprocess.run(["git", "apply", "--whitespace=nowarn", str(patch)], cwd=root,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if result.returncode != 0:
            fail(f"{patch.name} no longer applies to the pinned runtime commit: "
                 + result.stderr.decode("utf-8", "replace").strip())
        return {name: (root / name).read_bytes() for name in patched_files(patch)}


def applied_record(runtime: Path) -> Path:
    """Where apply_patches notes what it wrote, inside the checkout's git directory."""
    return runtime / run(["git", "rev-parse", "--git-path", "indigo-applied-patches.json"], cwd=runtime)


def apply_patches(runtime: Path, source_root: Path, *, check_only=False, allow_unpatched=False):
    """Brings each file named by patches/runtime/*.patch to its patched content.

    A file is rewritten only when it still matches the pinned commit or holds
    exactly what an earlier run wrote there (another branch's patches); any
    other content is preserved and reported. The checkout is never reset.
    """
    owned = set(runtime_patch_files(source_root))
    modified = set(run(["git", "diff", "--name-only", "HEAD"], cwd=runtime).splitlines())
    if modified - owned:
        fail("Unexpected runtime edits; preserving them: " + ", ".join(sorted(modified - owned)))
    record = applied_record(runtime)
    try:
        applied = json.loads(record.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        applied = {}
    if not isinstance(applied, dict):
        applied = {}
    for patch in runtime_patches(source_root):
        for name, desired in expected_files(runtime, patch).items():
            path = runtime / name
            current = path.read_bytes() if path.is_file() else None
            if current == desired:
                applied[name] = hashlib.sha256(desired).hexdigest()
                continue
            original = original_file(runtime, name)
            earlier = current is not None and applied.get(name) == hashlib.sha256(current).hexdigest()
            if current != original and not earlier:
                fail(f"Runtime file differs from both the pinned commit and {patch.name}: {path}; "
                     "preserving it.")
            if check_only:
                if not allow_unpatched:
                    fail("Runtime patch has not been applied: " + name)
                continue
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(desired)
            applied[name] = hashlib.sha256(desired).hexdigest()
    if not check_only:
        record.write_text(json.dumps(applied, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def export_patches(runtime: Path, source_root: Path):
    """Rewrites each patch from the runtime checkout after a deliberate edit there."""
    owned = set(runtime_patch_files(source_root))
    modified = set(run(["git", "diff", "--name-only", "HEAD"], cwd=runtime).splitlines())
    if modified - owned:
        fail("Add a new numbered patch for these files first: " + ", ".join(sorted(modified - owned)))
    for patch in runtime_patches(source_root):
        names = patched_files(patch)
        new_files = [name for name in names if original_file(runtime, name) is None]
        if new_files:
            run(["git", "add", "--intent-to-add", "--", *new_files], cwd=runtime)
        try:
            diff = run(["git", "diff", "--no-color", "--full-index", "HEAD", "--", *names],
                       cwd=runtime, binary=True)
        finally:
            if new_files:
                run(["git", "reset", "--quiet", "--", *new_files], cwd=runtime)
        if not diff:
            fail("Patch would become empty; delete it deliberately instead: " + patch.name)
        patch.write_bytes(diff)
    print("Runtime patches rewritten from " + str(runtime))


SETUP_ASSET_DIRECTORY = PREFIX / "cache/setup-assets"
RUBY_LIBRARY = PurePosixPath("app/jni/build-arm64-v8a/lib/ruby/3.1.0")


def setup_asset_sources(source_root: Path, runtime: Path) -> dict:
    """Files the in-app preparation needs, by their path under assets/."""
    return {
        "indigo-setup/bundle-lock.json": source_root / "tools/anil/bundle-lock.json",
        "indigo-setup/mkxp.json": source_root / "adapters/anil/mkxp.json",
        "indigo-setup/android.rb": source_root / "adapters/anil/android.rb",
        "indigo-setup/socket.rb": runtime / RUBY_LIBRARY / "socket.rb",
        "indigo-setup/ipaddr.rb": runtime / RUBY_LIBRARY / "ipaddr.rb",
    }


def stage_setup_assets(source_root: Path, runtime: Path):
    lock = load_json(source_root / "tools/anil/bundle-lock.json")
    editions = lock.get("editions") if lock.get("schemaVersion") == 2 else None
    if not editions:
        fail("bundle-lock.json has no editions.")
    for edition in editions:
        if set(edition.get("outputCanonicalSha256", {})) != {"Data/Scripts.rxdata", "Data/PluginScripts.rxdata"}:
            fail("bundle-lock.json lacks the canonical output digests of " + str(edition.get("id")) + ".")
    if SETUP_ASSET_DIRECTORY.exists():
        shutil.rmtree(SETUP_ASSET_DIRECTORY)
    for name, source in setup_asset_sources(source_root, runtime).items():
        if not source.is_file() or source.is_symlink():
            fail("Missing setup asset source: " + str(source))
        target = SETUP_ASSET_DIRECTORY / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, target)
    print("Setup assets staged in " + str(SETUP_ASSET_DIRECTORY))


def verify_submodule_links(runtime: Path, lock):
    native_root = runtime / "app" / "jni"
    for entry in lock["submodules"]:
        child = native_root / entry["directory"]
        parent = next((p for p in child.parents if (p / ".git").exists()), None)
        if parent is None:
            fail("Submodule parent checkout is missing.")
        relative = child.relative_to(parent).as_posix()
        tree = run(["git", "ls-tree", "HEAD", "--", relative], cwd=parent)
        if not tree.startswith("160000 commit " + entry["commit"] + "\t"):
            fail("Submodule pin disagrees with parent Git tree: " + entry["directory"])


def revision(element):
    values = {node.tag.split("}")[-1]: node.text for node in element}
    return ".".join(values[key] for key in ("major", "minor", "micro") if key in values)


def sdk_catalog(lock):
    url = lock["toolchain"]["sdkRepositoryUrl"]
    with urllib.request.urlopen(url, timeout=120) as response:
        content = response.read(16 * 1024 * 1024)
    document = ET.fromstring(content)
    packages = {node.attrib["path"]: node for node in document
                if node.tag.split("}")[-1] == "remotePackage"}
    for entry in lock["toolchain"]["sdkPackages"]:
        package = packages.get(entry["path"])
        if package is None or revision(package.find("revision")) != entry["revision"]:
            fail("SDK catalog revision changed or missing: " + entry["path"])
        archives = [node for node in package.findall("archives/archive")
                    if node.findtext("host-os") in (None, "linux")]
        match = any(node.findtext("complete/url") == entry["archiveUrl"] and
                    node.findtext("complete/checksum") == entry["archiveSha1"] for node in archives)
        if not match:
            fail("SDK archive hash/URL changed: " + entry["path"])
    print("Official SDK catalog matches locked package revisions and archive hashes.")


def sdk_verify(lock):
    sdk = PREFIX / "android-sdk"
    result = []
    for entry in lock["toolchain"]["sdkPackages"]:
        package_file = sdk.joinpath(*entry["path"].split(";"), "package.xml")
        if not package_file.is_file():
            fail("SDK package not installed: " + entry["path"])
        document = ET.parse(package_file).getroot()
        local = next((node for node in document if node.tag.split("}")[-1] == "localPackage"), None)
        if local is None or local.attrib.get("path") != entry["path"] or revision(local.find("revision")) != entry["revision"]:
            fail("Installed SDK revision differs from lock: " + entry["path"])
        result.append({"package": entry["path"], "revision": entry["revision"], "packageXmlSha256": digest(package_file)})
    return result


def verify(source_root: Path, lock):
    runtime = PREFIX / "runtime"
    verify_git(runtime, lock["runtime"], allow_changes=True)
    apply_patches(runtime, source_root, check_only=True)
    ensure_entries = lock["native"] + lock["submodules"]
    for entry in ensure_entries:
        verify_git(runtime / "app" / "jni" / entry["directory"], entry)
    verify_submodule_links(runtime, lock)
    verify_iconv(runtime, archive(source_root, lock["archives"]["libiconv"]))
    verify_git(PREFIX / "ruby-build", {"repository": lock["hostRuby"]["rubyBuildRepository"],
                                      "commit": lock["hostRuby"]["rubyBuildCommit"]})
    print("Locked Git sources, original libiconv files and runtime patches verified.")


def release_version(source_root: Path, variant: str):
    application = load_json(source_root / "project.json")["application"]
    code = application["versionCode"]
    name = application["versionName"]
    if (application["id"] != APP_ID or application["targetAbis"] != ["arm64-v8a"]
            or type(code) is not int or not 1 <= code <= 2_100_000_000
            or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.]+)?", name)):
        fail("Invalid ARM64 release identity in project.json.")
    if variant == "baseline":
        if code <= 1:
            fail("A baseline needs a versionCode below the first public release.")
        return (1, "0.1.0-m7-test")
    if run([*git_args(source_root), "status", "--porcelain", "--untracked-files=normal"]):
        fail("Build a public release from a clean Git checkout.")
    return (code, name)


def report(source_root: Path, lock, stamp: str, jobs: int, variant: str):
    if not re.fullmatch(r"\d{8}T\d{6}Z", stamp):
        fail("Invalid artifact timestamp.")
    runtime = PREFIX / "runtime"
    debug = variant == "debug"
    application_id = APP_ID + ".diagnostic" if debug else APP_ID
    version_code, version_name = (1, "0.1.0-dev-debug") if debug else release_version(source_root, variant)
    candidates = list((runtime / "app/build/outputs/apk" / ("debug" if debug else "release")).glob("*.apk"))
    if len(candidates) != 1:
        fail("Expected exactly one ARM64 APK; refusing to guess: " + str(candidates))
    apk = candidates[0]
    tools = PREFIX / "android-sdk/build-tools/36.0.0"
    badging = run([tools / "aapt", "dump", "badging", apk])
    if f"package: name='{application_id}' versionCode='{version_code}' versionName='{version_name}'" not in badging:
        fail("APK identity/version differs from the requested configuration.")
    if ("application-debuggable" in badging) != debug:
        fail("APK debuggability differs from the requested variant.")
    permissions = run([tools / "aapt", "dump", "permissions", apk])
    if "MANAGE_EXTERNAL_STORAGE" in permissions or "SET_WALLPAPER" in permissions:
        fail("APK contains a removed permission.")
    if ("android.permission.REQUEST_INSTALL_PACKAGES" in permissions) == debug:
        fail("APK installer permission differs from the requested variant.")
    run([tools / "zipalign", "-c", "-P", "16", "4", apk])
    signature = None
    certificate_sha256 = None
    if debug:
        signature = run([tools / "apksigner", "verify", "--verbose", "--print-certs", apk])
        certificate = run(["keytool", "-exportcert", "-alias", "indigodiagnostic", "-keystore",
                           PREFIX / "keys/indigo-diagnostic.jks", "-storepass", "android"], binary=True)
        certificate_sha256 = hashlib.sha256(certificate).hexdigest()
        match = re.search(r"Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)", signature)
        if not match or match.group(1).lower() != certificate_sha256:
            fail("APK signature does not match the local diagnostic certificate.")
    readelf = PREFIX / "android-sdk/ndk/25.2.9519653/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
    libraries = []
    with zipfile.ZipFile(apk) as package, tempfile.TemporaryDirectory(dir=PREFIX / "cache", prefix="verify-") as temp:
        names = [name for name in package.namelist() if name.startswith("lib/") and not name.endswith("/")]
        if not names or any(not re.fullmatch(r"lib/arm64-v8a/[^/]+\.so", name) for name in names):
            fail("APK contains unexpected native ABI/files.")
        present = {PurePosixPath(name).name for name in names}
        required = {"libSDL2.so", "libSDL2_image.so", "libSDL2_ttf.so", "libSDL2_sound.so", "libopenal.so", "libruby.so", "libmkxp-z.so"}
        if not required <= present:
            fail("APK is missing a required native library.")
        system = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libz.so", "libandroid.so", "libEGL.so", "libGLESv1_CM.so", "libGLESv2.so", "libOpenSLES.so", "libjnigraphics.so"}
        for name in names:
            data = package.read(name)
            if data[:5] != b"\x7fELF\x02" or struct.unpack_from("<H", data, 18)[0] != 183:
                fail("Native library is not ARM64 ELF: " + name)
            extracted = Path(temp, PurePosixPath(name).name)
            extracted.write_bytes(data)
            program = run([readelf, "-lW", extracted])
            alignments = [int(line.split()[-1], 16) for line in program.splitlines() if line.strip().startswith("LOAD ")]
            if not alignments or min(alignments) < 16384:
                fail("Native ELF library lacks 16 KB alignment: " + name)
            dynamic = run([readelf, "-d", extracted])
            needed = re.findall(r"\(NEEDED\).*?\[([^]]+)\]", dynamic)
            if set(needed) - present - system:
                fail("APK native dependency is missing: " + name + ": " + str(set(needed) - present - system))
            if name.endswith("/libruby.so") and not re.search(r"\(SONAME\).*?\[libruby\.so\]", dynamic):
                fail("Ruby SONAME is not libruby.so.")
            libraries.append({"name": name, "sha256": hashlib.sha256(data).hexdigest(), "needed": needed, "minLoadAlignment": min(alignments)})
    artifact_dir = source_root / ".local/artifacts" / (("m1-" if debug else f"{variant}-") + stamp)
    artifact_dir.mkdir(parents=True, exist_ok=False)
    file_name = ("indigo-diagnostic-0.1.0-dev-arm64-v8a-debug.apk" if debug else
                 f"indigo-{version_name}-arm64-v8a-unsigned.apk")
    exported = artifact_dir / file_name
    shutil.copy2(apk, exported)
    (artifact_dir / "SHA256SUMS").write_text(digest(exported) + "  " + exported.name + "\n")
    (artifact_dir / "apk-badging.txt").write_text(badging + "\n")
    (artifact_dir / "apk-permissions.txt").write_text(permissions + "\n")
    if signature:
        (artifact_dir / "apk-signature.txt").write_text(signature + "\n")
    maven_cache = PREFIX / "gradle-home/caches/modules-2/files-2.1"
    maven = [{"artifact": p.relative_to(maven_cache).as_posix(), "sha256": digest(p)}
             for p in sorted(maven_cache.rglob("*")) if p.is_file()] if maven_cache.exists() else []
    script_files = ["tools/runtime-build.py", "tools/linux/bootstrap-runtime.sh",
                    "tools/linux/build-runtime.sh", "tools/linux/project_git.py"]
    script_files += sorted(path.relative_to(source_root).as_posix()
                           for path in (source_root / "android").rglob("*") if path.is_file())
    script_files += sorted(path.relative_to(source_root).as_posix()
                           for path in runtime_patches(source_root))
    script_files += ["tools/anil/bundle-lock.json", "adapters/anil/mkxp.json", "adapters/anil/android.rb"]
    result = {
        "status": "compiled-and-static-checks-passed-device-not-tested",
        "timestampUtc": stamp, "applicationId": application_id,
        "variant": variant, "versionCode": version_code, "versionName": version_name,
        "runtimeCommit": lock["runtime"]["commit"], "jobs": jobs,
        "projectCommit": run([*git_args(source_root), "rev-parse", "HEAD"]),
        "projectTrackedChanges": run([*git_args(source_root), "diff", "--name-only", "HEAD"]).splitlines(),
        "apk": {"file": exported.name, "sha256": digest(exported), "sizeBytes": exported.stat().st_size},
        "diagnosticCertificateSha256": certificate_sha256,
        "lockSha256": digest(source_root / "native-dependencies.lock.json"),
        "buildScriptsSha256": {name: digest(source_root / name) for name in script_files},
        "runtimePatchFilesSha256": {name: digest(runtime / name) for name in runtime_patch_files(source_root)},
        "nativeDependencies": [{"directory": e["directory"], "commit": run(["git", "rev-parse", "HEAD"], cwd=runtime / "app/jni" / e["directory"]),
                                "trackedChanges": run(["git", "diff", "--name-only", "HEAD"], cwd=runtime / "app/jni" / e["directory"]).splitlines()}
                               for e in lock["native"] + lock["submodules"]],
        "archives": {name: {"file": entry["filename"], "sha256": entry["sha256"]} for name, entry in lock["archives"].items()},
        "sdk": sdk_verify(lock), "nativeLibraries": libraries,
        "hostPackages": run(["dpkg-query", "-W", "-f=${binary:Package}=${Version}\n", *PACKAGES]).splitlines(),
        "hostRuby": run([PREFIX / "host-ruby/bin/ruby", "--version"]),
        "mavenArtifactHashes": maven,
        "limits": ["No device test has been performed by this build command.", "Ubuntu packages are recorded but not pinned to an apt snapshot.", "Maven hashes are collected evidence; a reviewed dependency verification baseline is pending."]
    }
    write_json(artifact_dir / "build-report.json", result)
    print(json.dumps({"apk": str(exported), "report": str(artifact_dir / "build-report.json")}, ensure_ascii=False))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("command", choices=["check-lock", "prepare", "patch", "export-patches", "stage-setup-assets", "verify", "sdk-catalog", "sdk-verify", "release-version", "report"])
    parser.add_argument("--stamp")
    parser.add_argument("--jobs", type=int, default=12)
    parser.add_argument("--variant", choices=["debug", "baseline", "release"], default="debug")
    args = parser.parse_args()
    source_root = args.source_root.resolve()
    global CURRENT_LOCK
    CURRENT_LOCK = load_json(source_root / "native-dependencies.lock.json")
    validate_lock(CURRENT_LOCK, load_json(source_root / "runtime.lock.json"))
    gradle_sum = "+distributionSha256Sum=" + CURRENT_LOCK["toolchain"]["gradleDistributionSha256"]
    if not any(gradle_sum in patch.read_text(encoding="utf-8").splitlines()
               for patch in runtime_patches(source_root)):
        fail("The Gradle wrapper patch disagrees with the locked distribution SHA-256.")
    if args.command == "check-lock":
        print(json.dumps({"status": "locks-validated-not-built", "nativeRepositories": len(CURRENT_LOCK["native"]), "submodules": len(CURRENT_LOCK["submodules"])}))
        return
    if args.command == "release-version":
        if args.variant == "debug":
            fail("A release variant is required.")
        print(*release_version(source_root, args.variant))
        return
    if sys.platform != "linux" or os.geteuid() != 0:
        fail("Execute only as root in the dedicated Ubuntu WSL environment.")
    if args.jobs < 1:
        fail("Jobs must be positive.")
    if args.command == "prepare":
        prepare(source_root, CURRENT_LOCK)
    elif args.command == "patch":
        apply_patches(PREFIX / "runtime", source_root)
    elif args.command == "export-patches":
        export_patches(PREFIX / "runtime", source_root)
    elif args.command == "stage-setup-assets":
        stage_setup_assets(source_root, PREFIX / "runtime")
    elif args.command == "verify":
        verify(source_root, CURRENT_LOCK)
    elif args.command == "sdk-catalog":
        sdk_catalog(CURRENT_LOCK)
    elif args.command == "sdk-verify":
        print(json.dumps(sdk_verify(CURRENT_LOCK)))
    elif args.command == "report":
        if not args.stamp:
            fail("--stamp is required for build reports.")
        report(source_root, CURRENT_LOCK, args.stamp, args.jobs, args.variant)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.CalledProcessError, OSError, ValueError, ET.ParseError, KeyError) as error:
        print("Indigo build preparation failed: " + str(error), file=sys.stderr)
        if isinstance(error, subprocess.CalledProcessError) and error.stderr:
            print(error.stderr.decode("utf-8", "replace"), file=sys.stderr)
        sys.exit(1)
