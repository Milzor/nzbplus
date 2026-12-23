# Native post-processing tools

NZB+ repairs and extracts downloads the way SABnzbd does: by running external programs.
Two of them are cross-compiled with the Android NDK and shipped in the APK:

| File in `app/src/main/jniLibs/<abi>/` | Program | Version | Source |
|---|---|---|---|
| `libpar2.so` | par2cmdline-turbo | 1.5.0 | https://github.com/animetosho/par2cmdline-turbo |
| `libunrar.so` | unrar (RARLAB) | 7.3.3 | https://www.rarlab.com/rar_add.htm (`unrarsrc-7.3.3.tar.gz`) |

ABIs: `arm64-v8a` (Galaxy Tab A9+) and `x86_64` (emulator). Built with NDK 30.0.16248370 for
API 29, as stripped PIE executables with libc++ linked statically (`-static-libstdc++`); they only
need bionic (`libc`, `libm`, `libdl`). The `lib*.so` names are only there so the package manager
installs them; with `jniLibs.useLegacyPackaging = true` in `app/build.gradle.kts` they are
extracted to `applicationInfo.nativeLibraryDir`, which is the only app location Android still
allows to execute files from.

```kotlin
val dir = applicationInfo.nativeLibraryDir
val par2 = Par2CmdProcessor(File(dir, "libpar2.so").path)
val unrar = UnrarExtractor(File(dir, "libunrar.so").path)
```

## Building

```sh
tools/native/build.sh          # Android binaries -> app/src/main/jniLibs (commit them)
tools/native/build.sh host     # Mac/Linux binaries for the :core tests
```

The script downloads the pinned sources, checks their SHA-256 and builds in
`~/.cache/nzbplus-native` (override with `NZBPLUS_NATIVE_BUILD`), outside git. It needs the NDK
(`android sdk install ndk/30.0.16248370`), `make` and a C/C++ compiler; par2cmdline-turbo's
release tarball already contains `configure`, so autotools are not needed.

`host` also builds par2 and unrar for the machine itself and, on macOS, fetches RARLAB's `rar`
7.30 and 6.24 (6.24 is the last that can still write RAR4 / `.r00` volumes). The tests in
`core/src/test/.../postproc` look for them in `~/.cache/nzbplus-native/host/bin` (or
`NZBPLUS_NATIVE_BIN`, then `PATH`) and are skipped when they are missing, as on CI.

## Licenses

- **par2cmdline-turbo** is GPL-2.0-or-later (`COPYING` in the tarball; it is a fork of
  par2cmdline with ParPar's GF16/hasher code). It runs as a separate program, NZB+ only starts it. When
  distributing the APK, the corresponding source is the release tarball referenced in `build.sh`
  (`par2cmdline-turbo-1.5.0.tar.xz`), together with this script.
- **unrar** uses the freeware UnRAR license (`license.txt` in unrarsrc): the source may be used and
  the binary redistributed freely, as long as it is not used to re-create the RAR compression
  algorithm, which is proprietary. NZB+ uses it only to extract.
- **rar** (host only, for test fixtures) is RARLAB's trial version and is never shipped.
