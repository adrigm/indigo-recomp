#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Verify and stage a signed Indigo release locally. No upload or device access."""

import argparse
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

from project_git import git_args


PREFIX = Path("/opt/indigo")
RUNTIME = PREFIX / "runtime"
TOOLS = PREFIX / "android-sdk/build-tools/36.0.0"
REPOSITORY = "adrigm/indigo-recomp"
APP_ID = "io.github.adrigm.indigo"
ABI = "arm64-v8a"
NATIVE_LIBRARIES = {
    f"lib/{ABI}/lib{name}.so"
    for name in ("mkxp-z", "SDL2", "SDL2_image", "SDL2_sound", "SDL2_ttf", "openal", "ruby")
}
SIGNATURE_ENTRY = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))")
SDP_COMMIT = "5247182e3c7f6819d00d4d8941f6c2de1d864e9a"
SUPPLEMENTS = {
    "sdp-5247182e.tar.gz": (
        f"https://codeload.github.com/intuit/sdp/tar.gz/{SDP_COMMIT}",
        "3bce605db74e9472de5a81d6bb6769fa071b83c2aed2fdbb3ba2659b358578b1", 932640,
    ),
    "controllerdb-license.txt": (
        "https://raw.githubusercontent.com/mdqinc/SDL_GameControllerDB/7593c5fe37f730b9a0dba7f60e1cb2d22ee6e4de/LICENSE",
        "97f35b302b361680ec1e891e95d2d52097bb95abff361434916d99dc1305f127", 884,
    ),
    "liberation-license.txt": (
        "https://raw.githubusercontent.com/liberationfonts/liberation-fonts/4b0192046158094654e865245832c66d2104219e/LICENSE",
        "93fed46019c38bbe566b479d22148e2e8a1e85ada614accb0211c37b2c61c19b", 4414,
    ),
    "wqy-micro-hei-readme.txt": (
        "https://raw.githubusercontent.com/anthonyfok/fonts-wqy-microhei/cd82defe33ec0e86e628329f1b63049ef562c8e5/README.txt",
        "9b1f9a3d90f88041387700498296fc89d6d600d0ebc9b6258c119dd192eaf6b9", 20027,
    ),
    "wqy-micro-hei-license-Apache2.txt": (
        "https://raw.githubusercontent.com/anthonyfok/fonts-wqy-microhei/cd82defe33ec0e86e628329f1b63049ef562c8e5/LICENSE_Apache2.txt",
        "1c19d8eb506a0e9d501d882fc9fe94eca99bc7b2f69f5e64fa79b7ec48cee54d", 10319,
    ),
    "wqy-micro-hei-license-GPLv3.txt": (
        "https://raw.githubusercontent.com/anthonyfok/fonts-wqy-microhei/cd82defe33ec0e86e628329f1b63049ef562c8e5/LICENSE_GPLv3.txt",
        "8ceb4b9ee5adedde47b31e975c1d90c73ad27b6b165a1dcd80c7c545eb65b903", 35147,
    ),
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def run(*command):
    return subprocess.check_output(command)


def git(directory, *args):
    return run(*git_args(directory), *args)


def json_file(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def relative_path(name):
    path = PurePosixPath(name)
    require(not path.is_absolute() and ".." not in path.parts and "\\" not in name
            and path.as_posix() != ".", "Ruta relativa no válida en el informe.")
    return path


def apk_contents(path):
    files = {}
    with zipfile.ZipFile(path) as apk:
        for entry in apk.infolist():
            if entry.is_dir():
                continue
            name = entry.filename
            require(relative_path(name).as_posix() == name and name not in files,
                    "La APK contiene una ruta no canónica o repetida.")
            with apk.open(entry) as stream:
                files[name] = hashlib.file_digest(stream, "sha256").hexdigest()
    return files


def single(pattern, output, label):
    matches = re.findall(pattern, output, re.MULTILINE)
    require(len(matches) == 1, f"No se pudo determinar {label} a partir de la APK.")
    return matches[0]


def verify_apk(apk, unsigned, metadata, report):
    badging = run(TOOLS / "aapt", "dump", "badging", apk).decode()
    package, code, version = single(
        r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, "paquete y versión"
    )
    min_sdk = int(single(r"^sdkVersion:'([0-9]+)'$", badging, "minSdk"))
    require(package == metadata["id"] == APP_ID and int(code) == metadata["versionCode"]
            and version == metadata["versionName"], "La identidad de la APK no coincide con project.json.")
    require(metadata["targetAbis"] == [ABI] and single(r"^native-code: '([^']+)'$", badging, "ABI") == ABI,
            "La APK de distribución debe contener únicamente ARM64.")
    require("application-debuggable" not in badging, "La APK de distribución permite depuración.")
    permissions = run(TOOLS / "aapt", "dump", "permissions", apk).decode()
    require("MANAGE_EXTERNAL_STORAGE" not in permissions and "SET_WALLPAPER" not in permissions,
            "La APK contiene permisos retirados del port.")

    signature = run(TOOLS / "apksigner", "verify", "--verbose", "--print-certs", apk).decode()
    certificate = single(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$",
                         signature, "certificado de distribución").lower()
    require("Number of signers: 1" in signature.splitlines()
            and "Verified using v2 scheme (APK Signature Scheme v2): true" in signature.splitlines(),
            "Se necesita una APK con un único firmante y firma v2.")

    recorded_apk = report["apk"]
    require(unsigned.is_file() and unsigned.stat().st_size == recorded_apk["sizeBytes"]
            and digest(unsigned) == recorded_apk["sha256"],
            "El APK indicado por el informe de compilación no coincide con su huella.")
    signed_files = apk_contents(apk)
    build_files = signed_files if apk == unsigned else apk_contents(unsigned)
    require({k: v for k, v in signed_files.items() if not SIGNATURE_ENTRY.fullmatch(k)}
            == {k: v for k, v in build_files.items() if not SIGNATURE_ENTRY.fullmatch(k)},
            "La firma cambió el contenido de la APK compilada.")
    native_files = {name: checksum for name, checksum in signed_files.items() if name.startswith("lib/")}
    require(native_files.keys() == NATIVE_LIBRARIES, "Las bibliotecas de la APK no son las esperadas.")
    require(native_files == {entry["name"]: entry["sha256"] for entry in report["nativeLibraries"]},
            "Las bibliotecas no corresponden al informe generado al compilar.")
    return signed_files, min_sdk, certificate


def archive_git(repo, commit, target):
    target.mkdir(parents=True, exist_ok=True)
    with subprocess.Popen([*git_args(repo), "archive", "--format=tar", commit],
                          stdout=subprocess.PIPE) as archive:
        with tarfile.open(fileobj=archive.stdout, mode="r|") as stored:
            stored.extractall(target, filter="data")
        require(archive.wait() == 0, "No se pudo exportar la fuente fijada.")


def checked_supplement(project_root, name):
    url, expected_digest, size = SUPPLEMENTS[name]
    cached = project_root / ".local/bootstrap-cache" / name
    cached.parent.mkdir(parents=True, exist_ok=True)
    if not cached.exists():
        # A partial connection must not leave a cache item marked valid.
        with urllib.request.urlopen(url, timeout=30) as response:
            content = response.read(size + 1)
        require(len(content) == size and sha256(content) == expected_digest,
                f"El complemento de fuentes no coincide con su huella: {name}")
        cached.write_bytes(content)
    require(cached.stat().st_size == size and digest(cached) == expected_digest,
            f"La caché no coincide con la fuente fijada: {name}")
    return cached


def dimensions(documents):
    values = {}
    for name, data in documents:
        folder = PurePosixPath(name).parent.name
        if folder.startswith("values") and name.endswith(".xml"):
            qualifiers = re.sub(r"-v[0-9]+$", "", folder)
            for entry in ET.fromstring(data).findall("dimen"):
                identity = (qualifiers, entry.attrib["name"])
                require(identity not in values, "SDP contiene una dimensión duplicada.")
                values[identity] = (entry.text or "").strip()
    return values


def collect_sdp(project_root, target, report):
    source = checked_supplement(project_root, "sdp-5247182e.tar.gz")
    with tarfile.open(source) as bundle:
        bundle.extractall(target, filter="data")
    sdp = target / f"sdp-{SDP_COMMIT}"
    resources = sdp / "sdp-android/src/main/res"
    maven_path = "com.intuit.sdp/sdp-android/1.1.0"
    expected_artifact = "a5851f4abf28d442f09f2a92eef1f99a6996f69c3ac64e8bb2ccae6057a1f831"
    maven = PREFIX / "gradle-home/caches/modules-2/files-2.1" / maven_path
    aars = [file for file in maven.glob("*/sdp-android-1.1.0.aar") if digest(file) == expected_artifact]
    require(len(aars) == 1 and any(
        entry["sha256"] == expected_artifact
        and entry["artifact"] == f"{maven_path}/{aars[0].parent.name}/{aars[0].name}"
        for entry in report["mavenArtifactHashes"]
    ), "El informe no identifica la misma dependencia SDP de Maven.")
    with zipfile.ZipFile(aars[0]) as package:
        with zipfile.ZipFile(io.BytesIO(package.read("classes.jar"))) as classes:
            require(classes.namelist() == ["com/intuit/sdp/BuildConfig.class"],
                    "SDP contiene clases que no corresponden a su configuración Gradle.")
        products = dimensions((name, package.read(name)) for name in package.namelist()
                              if name.startswith("res/values") and name.endswith(".xml"))
        for resource in (resources / "layout").glob("*.xml"):
            shipped = package.read(f"res/layout/{resource.name}")
            require(ET.tostring(ET.fromstring(shipped)) == ET.tostring(ET.parse(resource).getroot()),
                    "Un layout de SDP no coincide con las fuentes.")
    originals = dimensions((file.as_posix(), file.read_bytes()) for file in resources.glob("values*/*.xml"))
    require(originals and originals == products, "Las dimensiones SDP no coinciden con las fuentes.")
    (sdp / "gradle/wrapper/gradle-wrapper.jar").unlink(missing_ok=True)
    return sdp


def verify_build_sources(project_root, commit, report, lock):
    require(report["projectCommit"] == commit and report["projectTrackedChanges"] == [],
            "El informe requiere una compilación del commit indicado y sin cambios locales.")
    require(report["runtimeCommit"] == lock["runtime"]["commit"]
            and git(RUNTIME, "rev-parse", "HEAD").decode().strip() == report["runtimeCommit"],
            "El checkout y el informe no corresponden al runtime fijado.")
    expected = lock["native"] + lock["submodules"]
    require({(entry["directory"], entry["commit"]) for entry in expected}
            == {(entry["directory"], entry["commit"]) for entry in report["nativeDependencies"]}
            and all(entry["trackedChanges"] == [] for entry in report["nativeDependencies"]),
            "El informe no contiene las dependencias nativas fijadas y limpias.")
    for name, checksum in report["buildScriptsSha256"].items():
        require(sha256(git(project_root, "show", f"{commit}:{relative_path(name)}")) == checksum,
                f"La fuente compilada no coincide con el commit: {name}")
    changed = set(git(RUNTIME, "diff", "--name-only", "HEAD").decode().splitlines())
    patch_files = report["runtimePatchFilesSha256"]
    require(patch_files and changed <= patch_files.keys(), "El runtime tiene cambios ajenos al informe.")
    for name, checksum in patch_files.items():
        path = RUNTIME / relative_path(name)
        require(path.is_file() and not path.is_symlink() and digest(path) == checksum,
                f"La fuente del runtime no coincide con el informe: {name}")


def verify_assets(project, runtime, files):
    adapters = project / "android/adapter"
    helpers = runtime / "app/src/main/assets"
    expected = {
        f"assets/{path.relative_to(root).as_posix()}": digest(path)
        for root in (adapters, helpers) for path in root.rglob("*.rb")
    }
    # Inputs of the in-app preparation, staged by runtime-build.py stage-setup-assets. The
    # build installs socket.rb and ipaddr.rb unchanged from the pinned Ruby's sources, which
    # is what the source archive holds (the build output is not part of it).
    ruby = runtime / "app/jni/ruby"
    for name, source in {
        "indigo-setup/bundle-lock.json": project / "tools/anil/bundle-lock.json",
        "indigo-setup/mkxp.json": project / "adapters/anil/mkxp.json",
        "indigo-setup/android.rb": project / "adapters/anil/android.rb",
        "indigo-setup/socket.rb": ruby / "ext/socket/lib/socket.rb",
        "indigo-setup/ipaddr.rb": ruby / "lib/ipaddr.rb",
    }.items():
        expected["assets/" + name] = digest(source)
    packaged = {name: checksum for name, checksum in files.items() if name.startswith("assets/")}
    require(packaged == expected, "La APK contiene archivos de assets ajenos a los adaptadores aprobados.")


def collect_sources(root, commit, lock, report, apk_files, work):
    sources = work / "sources"
    project = sources / "indigo-recomp"
    runtime = sources / "mkxp-z-android-reworked"
    bundled = sources / "third-party"
    notices = bundled / "notices"
    notices.mkdir(parents=True)
    archive_git(root, commit, project)
    archive_git(RUNTIME, report["runtimeCommit"], runtime)
    (runtime / "app/mkxpz-debug.jks").unlink(missing_ok=True)
    for name, checksum in report["runtimePatchFilesSha256"].items():
        relative = relative_path(name)
        destination = runtime / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(RUNTIME / relative, destination)
        require(digest(destination) == checksum, f"La fuente del runtime cambió durante la copia: {name}")

    for entry in lock["native"] + lock["submodules"]:
        relative = relative_path(entry["directory"])
        checkout = RUNTIME / "app/jni" / relative
        require(git(checkout, "rev-parse", "HEAD").decode().strip() == entry["commit"],
                f"El checkout no corresponde a la dependencia fijada: {relative}")
        archive_git(checkout, entry["commit"], runtime / "app/jni" / relative)
    # After the dependencies, whose sources include the Ruby files the app ships.
    verify_assets(project, runtime, apk_files)
    native = runtime / "app/jni"
    (native / "SDL2/android-project/gradle/wrapper/gradle-wrapper.jar").unlink(missing_ok=True)
    for binary in (native / "SDL2_image/VisualC/external/optional").glob("*/*.dll"):
        binary.unlink()
    fixtures = native / "ruby/spec/ruby/fixtures/code"
    for fixture in (*fixtures.rglob("*.dll"), *fixtures.rglob("*.so")):
        fixture.unlink()

    iconv = lock["archives"]["libiconv"]
    iconv_archive = PREFIX / "cache" / iconv["filename"]
    require(iconv_archive.stat().st_size == iconv["sizeBytes"]
            and digest(iconv_archive) == iconv["sha256"], "La fuente de libiconv no coincide con su lock.")
    with tarfile.open(iconv_archive) as bundle:
        bundle.extractall(bundled, filter="data")
    shutil.copyfile(collect_sdp(root, bundled, report) / "LICENSE", notices / "intuit-sdp.txt")
    for name in SUPPLEMENTS.keys() - {"sdp-5247182e.tar.gz"}:
        shutil.copyfile(checked_supplement(root, name), notices / name)
    ndk = PREFIX / "android-sdk/ndk/25.2.9519653"
    for name in ("NOTICE", "NOTICE.toolchain"):
        shutil.copyfile(ndk / name, notices / f"android-ndk-{name}.txt")
    shutil.copyfile(project / "docs/THIRD-PARTY.md", sources / "THIRD-PARTY.md")
    return sources


def stage_release(args):
    project_doc = json.loads(git(args.project_root, "show", f"{args.source_commit}:project.json"))
    lock_bytes = git(args.project_root, "show", f"{args.source_commit}:native-dependencies.lock.json")
    lock = json.loads(lock_bytes)
    report = json_file(args.build_report)
    version = project_doc["application"]["versionName"]
    version_code = project_doc["application"]["versionCode"]
    signing_certificate = project_doc["updates"]["signingCertificateSha256"]
    require(type(version_code) is int and version_code > 0 and args.release_tag == f"v{version}"
            and re.fullmatch(r"v[0-9][0-9A-Za-z._-]{0,62}", args.release_tag),
            "La versión del proyecto y la etiqueta de la release deben coincidir.")
    require(args.channel == ("prerelease" if "-" in version else "stable"),
            "El canal de la release no concuerda con su versión.")
    require(project_doc["updates"]["repository"] == REPOSITORY and isinstance(signing_certificate, str)
            and re.fullmatch(r"[a-fA-F0-9]{64}", signing_certificate), "Falta el certificado de distribución fijado.")
    require(report["applicationId"] == APP_ID and report["versionCode"] == version_code
            and report["lockSha256"] == sha256(lock_bytes), "El informe no corresponde a la versión o al lock.")

    verify_build_sources(args.project_root, args.source_commit, report, lock)
    reported_name = relative_path(report["apk"]["file"])
    require(len(reported_name.parts) == 1, "El APK del informe debe estar junto al propio informe.")
    unsigned = (args.build_report.parent / reported_name).resolve()
    signed_checksum = digest(args.apk)
    apk_files, min_sdk, certificate = verify_apk(args.apk, unsigned, project_doc["application"], report)
    require(certificate == signing_certificate.lower(), "La firma no corresponde al certificado publicado.")

    releases = args.project_root / ".local/releases"
    output = releases / args.release_tag
    require(not output.exists(), "Ya existe esa release local. Se conservarán sus artefactos.")
    releases.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="indigo-source-") as source_temp, \
            tempfile.TemporaryDirectory(prefix=".staging-", dir=releases) as release_temp:
        sources = collect_sources(args.project_root, args.source_commit, lock, report, apk_files, Path(source_temp))
        stage = Path(release_temp) / args.release_tag
        stage.mkdir()
        apk = stage / f"indigo-{version}-{ABI}.apk"
        shutil.copyfile(args.apk, apk)
        require(digest(apk) == signed_checksum, "La APK firmada cambió durante el empaquetado.")
        manifest = {
            "schemaVersion": 1, "applicationId": APP_ID, "versionName": version,
            "versionCode": version_code, "releaseTag": args.release_tag, "channel": args.channel,
            "apkAssetName": apk.name, "abi": ABI, "minSdk": min_sdk, "sizeBytes": apk.stat().st_size,
            "sha256": signed_checksum, "signingCertificateSha256": certificate,
            "releaseNotesUrl": f"https://github.com/{REPOSITORY}/releases/tag/{args.release_tag}",
        }
        write_json(stage / "indigo-update.json", manifest)
        provenance = {
            key: report[key] for key in ("projectCommit", "runtimeCommit", "lockSha256",
                                         "buildScriptsSha256", "runtimePatchFilesSha256",
                                         "nativeDependencies", "nativeLibraries")
        }
        provenance["distributionApk"] = manifest
        provenance["intuitSdpSourceCommit"] = SDP_COMMIT
        write_json(stage / "build-provenance.json", provenance)
        shutil.copyfile(stage / "build-provenance.json", sources / "build-provenance.json")
        shutil.copyfile(sources / "THIRD-PARTY.md", stage / "THIRD-PARTY.md")
        with (stage / f"indigo-{version}-sources.tar.gz").open("xb") as archive:
            subprocess.run(["tar", "-czf", "-", "-C", sources, "."], stdout=archive, check=True)
        sums = "".join(f"{digest(path)}  {path.name}\n" for path in sorted(stage.iterdir()))
        (stage / "SHA256SUMS").write_text(sums, encoding="utf-8")
        require(not output.exists(), "Apareció otra release local durante el empaquetado.")
        stage.rename(output)
    print(f"Release verificada y preparada en .local/releases/{args.release_tag}/")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project-root", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--build-report", required=True, type=Path)
    parser.add_argument("--source-commit", required=True)
    parser.add_argument("--release-tag", required=True)
    parser.add_argument("--channel", choices=("stable", "prerelease"), required=True)
    try:
        stage_release(parser.parse_args())
    except (ValueError, KeyError, OSError, subprocess.CalledProcessError, tarfile.TarError,
            zipfile.BadZipFile, ET.ParseError) as error:
        sys.exit(f"No se pudo preparar la release: {error}")
