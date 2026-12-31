# Vendored sources

Copied unchanged from upstream (only the files the build needs). `libarchive` is built by `scripts/build-rar.sh`
(with our `rar/config/config.h`), the rest by `scripts/build-proot.sh`. `talloc/replace.h` is ours.

| Folder | Version | Source | License |
|---|---|---|---|
| `proot` | v5.1.107.102 (`52d65a4d`) | https://github.com/termux/proot | GPL-2.0-or-later |
| `libandroid-shmem` | v0.7 (`7f0bd7e2`) | https://github.com/termux/libandroid-shmem | BSD-3-Clause |
| `talloc` | 2.5.0 (tarball SHA-256 `912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007`) | https://www.samba.org/ftp/talloc/ | LGPL-3.0-or-later |
| `libarchive` | v3.8.12 (RAR readers only) | https://github.com/libarchive/libarchive | BSD-2-Clause, see `libarchive/COPYING` |
