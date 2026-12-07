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
    apply_patches(runtime, check_only=True, allow_unpatched=True)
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


def replace_once(text: str, old: str, new: str) -> str:
    if text.count(old) != 1:
        fail("Pinned upstream patch anchor changed: " + old[:100])
    return text.replace(old, new, 1)


def desired_patches(runtime: Path, *, include_displays=True, include_party=True,
                    include_exploration=True, include_battle=True, include_m7=True):
    commit = run(["git", "rev-parse", "HEAD"], cwd=runtime)
    def base(name):
        return run(["git", "show", f"{commit}:{name}"], cwd=runtime) + "\n"
    changes = {}
    name = "app/build.gradle"
    text = base(name)
    for old, new in [
        ("applicationId = 'com.hatkid.mkxpz'", "applicationId = 'io.github.adrigm.indigo'"),
        ("minSdk = 19", "minSdk = 21"),
        ("versionCode = 30", "versionCode = 1"),
        ("versionName = '0.3.0'", "versionName = '0.1.0-dev'"),
        ("            enable = true", "            enable = false"),
        ("            universalApk = true", "            universalApk = false"),
        ("applicationIdSuffix = '.debug'", "applicationIdSuffix = '.diagnostic'"),
        ("storeFile = file('mkxpz-debug.jks')", "storeFile = file('/opt/indigo/keys/indigo-diagnostic.jks')"),
        ("keyAlias = 'androiddebugkey'", "keyAlias = 'indigodiagnostic'"),
        ("signingConfig = signingConfigs.debug", "// Production release signing is intentionally not configured."),
        ("arguments '-j' + Runtime.runtime.availableProcessors()", "arguments '-j' + (project.findProperty('indigoJobs') ?: '12'), 'APP_ABI=arm64-v8a', 'APP_PLATFORM=android-21'"),
        ('archivesName = "mkxp-z-${android.defaultConfig.versionName}"', 'archivesName = "indigo-diagnostic-${android.defaultConfig.versionName}"'),
        ("        externalNativeBuild {", "        ndk { abiFilters 'arm64-v8a' }\n\n        externalNativeBuild {")]:
        text = replace_once(text, old, new)
    changes[name] = text
    name = "app/jni/Application.mk"
    text = replace_once(base(name), "APP_ABI      := armeabi-v7a arm64-v8a x86 x86_64", "APP_ABI      := arm64-v8a")
    changes[name] = replace_once(text, "APP_PLATFORM := android-19", "APP_PLATFORM := android-21")
    name = "gradle/wrapper/gradle-wrapper.properties"
    changes[name] = base(name) + "distributionSha256Sum=" + CURRENT_LOCK["toolchain"]["gradleDistributionSha256"] + "\n"
    name = "app/src/main/AndroidManifest.xml"
    text = base(name)
    for permission in ("MANAGE_EXTERNAL_STORAGE", "SET_WALLPAPER"):
        pattern = r'    <uses-permission\b(?=[^>]*android:name="android\.permission\.' + permission + r'")[^>]*/>\s*'
        text, count = re.subn(pattern, "", text)
        if count != 1:
            fail("Permission patch anchor changed: " + permission)
    text = text.replace('@string/app_name', '@string/indigo_diagnostic_name')
    text = replace_once(text, 'android:label="mkxp-z"', 'android:label="@string/indigo_diagnostic_name"')
    changes[name] = text
    changes["app/src/main/res/values/indigo-diagnostic.xml"] = (
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        '    <string name="indigo_diagnostic_name">Indigo Diagnostics</string>\n'
        '    <string name="indigo_controller">Botones del mando</string>\n'
        '    <string name="indigo_pad_a">A confirma · B vuelve</string>\n'
        '    <string name="indigo_pad_b">B confirma · A vuelve</string>\n'
        '    <string name="indigo_unprepared">Prepara la copia de Añil en el PC e importa la carpeta o ZIP preparado.</string>\n'
        '    <string name="indigo_no_space">No hay espacio suficiente para importar esta carpeta.</string>\n'
        '</resources>\n')

    # SDL translates controller buttons to its joystick events. The legacy
    # interception sent their Android codes through SDL's keyboard path.
    name = "app/src/main/java/com/hatkid/mkxpz/MainActivity.java"
    text = replace_once(base(name),
        "    private boolean mGamepadWanted = true;",
        "    private boolean mGamepadWanted = true;\n    private boolean mSwapControllerButtons;")
    text = replace_once(text, "        prepareLaunch(getIntent());",
        '        mSwapControllerButtons = Prefs.get(this).getBoolean("indigo_swap_ab", false);\n'
        "        prepareLaunch(getIntent());")
    text = replace_once(text,
        "        if (mGamepad.processGamepadEvent(evt))\n            return true;\n\n        return super.dispatchKeyEvent(evt);",
        """        if (mSwapControllerButtons && (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B)) {
            int mapped = code == KeyEvent.KEYCODE_BUTTON_A ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_A;
            evt = new KeyEvent(evt.getDownTime(), evt.getEventTime(), evt.getAction(), mapped,
                evt.getRepeatCount(), evt.getMetaState(), evt.getDeviceId(), evt.getScanCode(),
                evt.getFlags(), evt.getSource());
        }
        return super.dispatchKeyEvent(evt);""")
    changes[name] = text

    name = "app/src/main/java/org/libsdl/app/SDLSurface.java"
    text = replace_once(base(name),
        "        getHolder().addCallback(this);\n\n        setFocusable(true);",
        """        getHolder().addCallback(this);

        // The game draws the entire surface. Keep input focus without drawing
        // Android's focus highlight when SDL returns focus after text entry.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setDefaultFocusHighlightEnabled(false);
        }
        setFocusable(true);""")
    changes[name] = text

    name = "app/src/main/java/com/hatkid/mkxpz/launcher/LauncherActivity.java"
    text = replace_once(base(name), "Ui.toolbarTitle(this, getString(R.string.app_name))",
        "Ui.toolbarTitle(this, getString(R.string.indigo_diagnostic_name))")
    text = replace_once(text, "mPermissionCard.setVisibility(access ? View.GONE : View.VISIBLE);",
        "mPermissionCard.setVisibility(View.GONE);")
    text = replace_once(text, "    private void launch(GameInfo g)\n    {",
        """    private void launch(GameInfo g)
    {
        if (new File(g.dir, "pu_config").isFile() && new File(g.dir, "poke_updater").isDirectory()) {
            Ui.error(this, getString(R.string.indigo_unprepared));
            return;
        }""")
    text = replace_once(text,
        '        mDrawer.addItem(R.drawable.ic_zip_import, getString(R.string.import_zip), this::pickZip);',
        '''        mDrawer.addItem(R.drawable.ic_zip_import, getString(R.string.import_zip), this::pickZip);
        mDrawer.addItem(R.drawable.ic_gamepad, getString(R.string.indigo_controller), () -> {
            boolean swapped = Prefs.get(this).getBoolean("indigo_swap_ab", false);
            Ui.dialog(this).setTitle(R.string.indigo_controller).setSingleChoiceItems(
                new String[] {getString(R.string.indigo_pad_a), getString(R.string.indigo_pad_b)}, swapped ? 1 : 0,
                (dialog, choice) -> {
                    Prefs.get(this).edit().putBoolean("indigo_swap_ab", choice == 1).apply();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
        });''')
    text = replace_once(text,
        '        runImport(getString(R.string.importing, src.getName()), dest, (ops) -> {\n'
        '            List<FsEntry> top = src.list();\n            ops.measure(top);',
        """        runImport(getString(R.string.importing, src.getName()), dest, (ops) -> {
            List<FsEntry> top = src.list();
            ops.measure(top);
            if (ops.totalBytes() > dest.getUsableSpace())
                throw new java.io.IOException(getString(R.string.indigo_no_space));""")
    changes[name] = text

    name = "app/src/main/java/com/hatkid/mkxpz/fs/FileOps.java"
    changes[name] = replace_once(base(name), "    public boolean isCancelled()",
        "    public long totalBytes() { return bytesTotal; }\n\n    public boolean isCancelled()")

    if not include_displays:
        return changes

    name = "app/build.gradle"
    changes[name] = replace_once(changes[name], "android {\n",
        "android {\n    sourceSets.main.java.srcDir(providers.gradleProperty('indigoAndroidSources').get())\n")

    name = "app/src/main/AndroidManifest.xml"
    changes[name] = replace_once(changes[name], "        <!-- Full file manager", """        <activity
            android:name="io.github.adrigm.indigo.display.CompanionActivity"
            android:label="Panel de diagnóstico"
            android:theme="@android:style/Theme.Material.NoActionBar"
            android:process=":game"
            android:taskAffinity="${applicationId}.panel"
            android:launchMode="singleTask"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|density|keyboardHidden|uiMode"
            android:resizeableActivity="true"
            android:excludeFromRecents="true"
            android:exported="false" />

        <!-- Full file manager""")

    name = "app/src/main/java/com/hatkid/mkxpz/launcher/LauncherActivity.java"
    text = replace_once(changes[name], "\nimport java.io.File;",
        "\nimport io.github.adrigm.indigo.display.DisplayRouting;\n\nimport java.io.File;")
    text = replace_once(text,
        '        mDrawer.addItem(R.drawable.ic_storage, getString(R.string.use_traditional_folder), this::useTraditional);',
        '        mDrawer.addItem(R.drawable.ic_desktop, "Pantallas", () -> DisplayRouting.showSettings(this));\n'
        '        mDrawer.addItem(R.drawable.ic_storage, getString(R.string.use_traditional_folder), this::useTraditional);')
    changes[name] = replace_once(text, "            i.putExtra(MainActivity.EXTRA_SCRIPTS, g.scriptsOverride);\n        startActivity(i);",
        "            i.putExtra(MainActivity.EXTRA_SCRIPTS, g.scriptsOverride);\n        DisplayRouting.launchGame(this, i);")

    name = "app/src/main/java/com/hatkid/mkxpz/MainActivity.java"
    text = replace_once(changes[name], "\nimport java.io.File;",
        "\nimport io.github.adrigm.indigo.display.GameDisplays;\n\nimport java.io.File;")
    text = replace_once(text, "    private SideDrawer mDrawer;",
        "    private GameDisplays mIndigoDisplays;\n    private SideDrawer mDrawer;")
    text = replace_once(text, "        buildOverlay();",
        "        mIndigoDisplays = new GameDisplays(this, getIntent(),\n"
        "            () -> mSDLThread != null && mCurrentNativeState == NativeState.RESUMED);\n"
        "        buildOverlay();")
    text = replace_once(text, "        super.onWindowFocusChanged(hasFocus);",
        "        super.onWindowFocusChanged(hasFocus);\n"
        "        if (hasFocus && mIndigoDisplays != null)\n"
        "            mIndigoDisplays.queueRefresh();")
    text = replace_once(text, "        mDrawer.addItem(R.drawable.ic_play, getString(R.string.resume), () -> {});",
        "        mDrawer.addItem(R.drawable.ic_play, getString(R.string.resume), () -> {});\n"
        '        mDrawer.addItem(R.drawable.ic_desktop, "Panel de diagnóstico", mIndigoDisplays::openPanel);')
    text = replace_once(text, "    @Override\n    protected void onDestroy()",
        """    @Override
    protected void onStop()
    {
        super.onStop();
        if (mIndigoDisplays != null)
            mIndigoDisplays.stop();
    }

    @Override
    protected void onDestroy()""")
    changes[name] = replace_once(text,
        "        } else {\n            runSDLThread();\n        }\n    }",
        "        } else {\n            runSDLThread();\n        }\n"
        "        if (mIndigoDisplays != null)\n            mIndigoDisplays.start();\n    }")

    if not include_party:
        return changes

    name = "app/build.gradle"
    changes[name] = replace_once(changes[name],
        "    sourceSets.main.java.srcDir(providers.gradleProperty('indigoAndroidSources').get())",
        "    sourceSets.main.java.srcDir(providers.gradleProperty('indigoAndroidSources').get())\n"
        "    sourceSets.main.assets.srcDir(providers.gradleProperty('indigoPartyAssets').get())")

    name = "app/src/main/java/com/hatkid/mkxpz/MainActivity.java"
    text = replace_once(changes[name], "import io.github.adrigm.indigo.display.GameDisplays;",
        "import io.github.adrigm.indigo.display.GameDisplays;\n"
        "import io.github.adrigm.indigo.display.PartyBridge;")
    text = replace_once(text, "    private GameDisplays mIndigoDisplays;",
        "    private GameDisplays mIndigoDisplays;\n    private File mIndigoPartyRoot;")
    text = replace_once(text, "            () -> mSDLThread != null && mCurrentNativeState == NativeState.RESUMED);",
        "            () -> mSDLThread != null && mCurrentNativeState == NativeState.RESUMED, mIndigoPartyRoot);")
    text = replace_once(text, "            if (preload.length() > 0)\n",
        """            // The read-only bridge belongs to the APK, including for previously imported copies.
            File gameRoot = new File(path);
            if (new File(gameRoot, "indigo-android.rb").isFile()
                    && new File(gameRoot, "Data/PluginScripts.rxdata").isFile()) {
                File party = extractAsset("indigo_party.rb", "indigo_party.rb");
                if (party != null) {
                    preload.put(party.getAbsolutePath());
                    mIndigoPartyRoot = gameRoot;
                    PartyBridge.setBenchmark(new File(getFilesDir(), "indigo-party-benchmark").isFile());
                }
            }
            if (preload.length() > 0)
""")
    text = replace_once(text, 'R.drawable.ic_desktop, "Panel de diagnóstico", mIndigoDisplays::openPanel',
        'R.drawable.ic_desktop, mIndigoPartyRoot == null ? "Panel de diagnóstico" : "Equipo",\n'
        '            mIndigoDisplays::openPanel')
    text = replace_once(text, "    public boolean dispatchKeyEvent(KeyEvent evt)\n    {",
        """    public boolean dispatchKeyEvent(KeyEvent evt)
    {
        // A release still reaches SDL if the same key was held before the player changed focus.
        if (mIndigoDisplays != null && evt.getAction() == KeyEvent.ACTION_DOWN
                && mIndigoDisplays.dispatchPanelKey(evt))
            return true;""")
    changes[name] = replace_once(text, "    public static byte[] bridge(String cmd, byte[] arg)\n    {",
        """    public static byte[] bridge(String cmd, byte[] arg)
    {
        byte[] partyResponse = PartyBridge.dispatch(cmd, arg);
        if (partyResponse != null)
            return partyResponse;""")
    if not include_exploration:
        return changes

    text = replace_once(changes[name],
        "            // The read-only bridge belongs to the APK, including for previously imported copies.",
        "            // The panel bridge belongs to the APK, including for previously imported copies.")
    text = replace_once(text, """                File party = extractAsset("indigo_party.rb", "indigo_party.rb");
                if (party != null) {
                    preload.put(party.getAbsolutePath());""",
        """                File data = extractAsset("indigo_exploration.rb", "indigo_exploration.rb");
                File commands = extractAsset("indigo_exploration_commands.rb", "indigo_exploration_commands.rb");
                File party = extractAsset("indigo_party.rb", "indigo_party.rb");
                if (data != null && commands != null && party != null) {
                    preload.put(data.getAbsolutePath());
                    preload.put(commands.getAbsolutePath());
                    preload.put(party.getAbsolutePath());""")
    text = replace_once(text, 'mIndigoPartyRoot == null ? "Panel de diagnóstico" : "Equipo"',
        'mIndigoPartyRoot == null ? "Panel de diagnóstico" : "Panel Indigo"')
    text = replace_once(text, """        // A release still reaches SDL if the same key was held before the player changed focus.
        if (mIndigoDisplays != null && evt.getAction() == KeyEvent.ACTION_DOWN
                && mIndigoDisplays.dispatchPanelKey(evt))""",
        """        // The panel consumes both edges only for the keys it pressed.
        if (mIndigoDisplays != null && mIndigoDisplays.dispatchPanelKey(evt))""")
    changes[name] = replace_once(text, "    public boolean dispatchKeyEvent(KeyEvent evt)\n",
        """    public boolean dispatchGenericMotionEvent(android.view.MotionEvent evt) {
        return (mIndigoDisplays != null && mIndigoDisplays.dispatchPanelMotion(evt))
            || super.dispatchGenericMotionEvent(evt);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent evt)
""")
    if not include_battle:
        return changes

    text = replace_once(changes[name],
        '                File party = extractAsset("indigo_party.rb", "indigo_party.rb");\n'
        '                if (data != null && commands != null && party != null) {',
        '                File party = extractAsset("indigo_party.rb", "indigo_party.rb");\n'
        '                File battle = extractAsset("indigo_battle.rb", "indigo_battle.rb");\n'
        '                if (data != null && commands != null && party != null && battle != null) {')
    changes[name] = replace_once(text,
        "                    preload.put(commands.getAbsolutePath());\n",
        "                    preload.put(commands.getAbsolutePath());\n"
        "                    preload.put(battle.getAbsolutePath());\n")
    if not include_m7:
        return changes

    name = "app/build.gradle"
    text = replace_once(changes[name],
        "    sourceSets.main.assets.srcDir(providers.gradleProperty('indigoPartyAssets').get())",
        """    sourceSets.main.assets.srcDir(providers.gradleProperty('indigoPartyAssets').get())
    sourceSets.main.java.srcDir(providers.gradleProperty('indigoLauncherSources').get())
    def releaseOverlay = providers.gradleProperty('indigoReleaseOverlay').get()
    sourceSets.release.manifest.srcFile(new File(releaseOverlay, 'AndroidManifest.xml'))
    sourceSets.release.res.srcDir(new File(releaseOverlay, 'res'))""")
    text = replace_once(text, "        versionCode = 1\n        versionName = '0.1.0-dev'",
        """        versionCode = providers.gradleProperty('indigoReleaseCode').orElse('1').get().toInteger()
        versionName = providers.gradleProperty('indigoReleaseName').orElse('0.1.0-dev').get()""")
    text = replace_once(text, """            // Sign with the debug key when no release key is configured, so
            // the APK produced by CI can be installed directly.
            // Production release signing is intentionally not configured.""",
        "            // Release signing runs separately from Gradle.")
    changes[name] = replace_once(text, '    archivesName = "indigo-diagnostic-${android.defaultConfig.versionName}"',
        '    archivesName = "indigo-${android.defaultConfig.versionName}"')

    name = "app/src/main/java/com/hatkid/mkxpz/launcher/LauncherActivity.java"
    changes[name] = replace_once(changes[name],
        '        mDrawer.addItem(R.drawable.ic_desktop, "Pantallas", () -> DisplayRouting.showSettings(this));',
        '''        mDrawer.addItem(R.drawable.ic_desktop, "Pantallas", () -> DisplayRouting.showSettings(this));
        if (getPackageName().equals("io.github.adrigm.indigo")) {
            mDrawer.addItem(R.drawable.ic_zip_import, "Buscar actualizaciones",
                () -> io.github.adrigm.indigo.update.ReleaseUpdates.show(this));
        }''')
    text = replace_once(changes[name], "    private SideDrawer mDrawer;",
        "    private io.github.adrigm.indigo.recovery.SaveRecovery mSaveRecovery;\n    private SideDrawer mDrawer;")
    text = replace_once(text, "        super.onCreate(savedInstanceState);",
        "        super.onCreate(savedInstanceState);\n"
        "        mSaveRecovery = new io.github.adrigm.indigo.recovery.SaveRecovery(this, savedInstanceState);")
    text = replace_once(text, "    @Override\n    protected void onDestroy()",
        """    @Override
    protected void onSaveInstanceState(Bundle state)
    {
        super.onSaveInstanceState(state);
        mSaveRecovery.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy()""")
    text = replace_once(text, "        mBack.unregister();",
        "        mSaveRecovery.onDestroy();\n        mBack.unregister();")
    text = replace_once(text,
        '        mDrawer.addSection(getString(R.string.tools));',
        '        mDrawer.addSection(getString(R.string.tools));\n'
        '        mDrawer.addItem(R.drawable.ic_storage, "Copias de partidas", mSaveRecovery::show);')
    text = replace_once(text,
        "        super.onActivityResult(requestCode, resultCode, data);",
        "        super.onActivityResult(requestCode, resultCode, data);\n"
        "        if (mSaveRecovery.onActivityResult(requestCode, resultCode, data)) return;")
    changes[name] = replace_once(text, "    private void launch(GameInfo g)\n    {",
        """    private void launch(GameInfo g)
    {
        if (mSaveRecovery.isBusy()) {
            Ui.error(this, "Espera a que termine la operación de partidas.");
            return;
        }""")
    return changes


def apply_patches(runtime: Path, *, check_only=False, allow_unpatched=False):
    changes = desired_patches(runtime)
    previous_m2 = desired_patches(runtime, include_displays=False)
    previous_m3 = desired_patches(runtime, include_party=False)
    previous_m4 = desired_patches(runtime, include_exploration=False)
    previous_m5 = desired_patches(runtime, include_battle=False)
    previous_m6 = desired_patches(runtime, include_m7=False)
    modified = set(run(["git", "diff", "--name-only", "HEAD"], cwd=runtime).splitlines())
    if modified - changes.keys():
        fail("Unexpected runtime edits; preserving them: " + ", ".join(sorted(modified - changes.keys())))
    for name, desired in changes.items():
        path = runtime / name
        current = path.read_text(encoding="utf-8") if path.exists() else None
        if current == desired:
            continue
        original_result = subprocess.run(["git", "show", f"HEAD:{name}"], cwd=runtime,
                                         stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        original = original_result.stdout.decode("utf-8").replace("\r\n", "\n") if original_result.returncode == 0 else None
        # M1 generated this resource in the private checkout. Permit upgrading
        # that exact version while preserving any user edits.
        m1_resources = ('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                        '    <string name="indigo_diagnostic_name">Indigo Diagnostics</string>\n</resources>\n')
        known_resource_upgrade = name.endswith("/indigo-diagnostic.xml") and current == m1_resources
        known_upgrade = any(name in stage and current == stage[name]
                            for stage in (previous_m2, previous_m3, previous_m4, previous_m5, previous_m6))
        if current != original and not (known_resource_upgrade or known_upgrade):
            fail(f"Runtime patch file has unexpected edits: {path}; preserving it.")
        if check_only:
            if not allow_unpatched:
                fail("Diagnostic patch has not been applied: " + name)
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(desired, encoding="utf-8", newline="\n")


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
    apply_patches(runtime, check_only=True)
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
                           for path in (source_root / "android/m3/src/main/java").rglob("*.java"))
    script_files += sorted(path.relative_to(source_root).as_posix()
                           for path in (source_root / "android/m4/src/main/assets").glob("*.rb"))
    script_files += sorted(path.relative_to(source_root).as_posix()
                           for path in (source_root / "android/m7/src").rglob("*") if path.is_file())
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
        "runtimePatchFilesSha256": {name: digest(runtime / name) for name in desired_patches(runtime)},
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
    parser.add_argument("command", choices=["check-lock", "prepare", "patch", "verify", "sdk-catalog", "sdk-verify", "release-version", "report"])
    parser.add_argument("--stamp")
    parser.add_argument("--jobs", type=int, default=12)
    parser.add_argument("--variant", choices=["debug", "baseline", "release"], default="debug")
    args = parser.parse_args()
    source_root = args.source_root.resolve()
    global CURRENT_LOCK
    CURRENT_LOCK = load_json(source_root / "native-dependencies.lock.json")
    validate_lock(CURRENT_LOCK, load_json(source_root / "runtime.lock.json"))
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
        apply_patches(PREFIX / "runtime")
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
