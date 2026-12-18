#!/usr/bin/env python3
"""Generate the scattered .nex key shares compiled into libnexfile.so.

The master key itself is never committed. CI injects it through the
NEXFILE_MASTER_KEY environment variable (GitHub Actions secret, 64 hex
chars = 32 bytes). Without it a clearly-marked development key is used
so local builds work; .nex files from dev builds do not open in release
builds and vice versa. Set NEXFILE_REQUIRE_KEY=1 (release workflow) to
fail instead of falling back.

Output goes to engine/nexfile/generated/ (gitignored, deleted by
build-engines.sh after compiling): the key is split into 8 XOR shares
spread over three C files, each share stored under its own mask /
rotation / addition transform, next to decoy tables. The last share is
additionally bound to the release signing-certificate SHA-256: at
runtime it is unmasked with the actual certificate hash, so a
repackaged APK derives the wrong key. Override the expected hash with
NEXFILE_CERT_SHA256 if the signing key ever rotates.
"""

import hashlib
import os
import secrets
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "engine", "nexfile", "generated")

# Public information: SHA-256 of the release signing certificate.
DEFAULT_CERT_SHA256 = (
    "0e5a42e86e264405e55937c4fca5ebb9fb77227ffb45516fb7691dadd8b90aa5"
)

SHARES = 8


def rol8(v, r):
    return ((v << r) | (v >> (8 - r))) & 0xFF if r else v & 0xFF


def load_key():
    raw = os.environ.get("NEXFILE_MASTER_KEY", "").strip()
    if raw:
        try:
            key = bytes.fromhex(raw)
        except ValueError:
            sys.exit("NEXFILE_MASTER_KEY is not valid hex")
        if len(key) != 32:
            sys.exit("NEXFILE_MASTER_KEY must be 64 hex chars (32 bytes)")
        return key, True
    if os.environ.get("NEXFILE_REQUIRE_KEY") == "1":
        sys.exit("NEXFILE_MASTER_KEY is required for this build but not set")
    print("WARNING: no NEXFILE_MASTER_KEY; using the development key")
    return hashlib.sha256(b"nextunnel-dev-nexfile-key-v2").digest(), False


def load_cert(release):
    if not release:
        return bytes(32)  # dev builds: no certificate binding
    if "NEXFILE_CERT_SHA256" not in os.environ and \
            os.environ.get("NEXFILE_REQUIRE_KEY") != "1":
        print("WARNING: binding to the default release certificate; "
              "a locally signed (debug) APK will derive the wrong key. "
              "Set NEXFILE_CERT_SHA256 to that APK's signing cert.")
    raw = os.environ.get("NEXFILE_CERT_SHA256", DEFAULT_CERT_SHA256).strip()
    cert = bytes.fromhex(raw)
    if len(cert) != 32:
        sys.exit("NEXFILE_CERT_SHA256 must be 64 hex chars")
    return cert


def c_array(name, data):
    body = ",".join(f"0x{b:02X}" for b in data)
    return f"static const uint8_t {name}[{len(data)}] = {{{body}}};"


def main():
    key, release = load_key()
    cert = load_cert(release)

    shares = [secrets.token_bytes(32) for _ in range(SHARES - 1)]
    last = bytearray(key)
    for s in shares:
        for i in range(32):
            last[i] ^= s[i]
    for i in range(32):
        last[i] ^= cert[i]
    shares.append(bytes(last))

    # Self-check: XOR of all shares, with the cert hash applied to the
    # last one at runtime, must reproduce the key.
    acc = bytearray(32)
    for s in shares:
        for i in range(32):
            acc[i] ^= s[i]
    for i in range(32):
        acc[i] ^= cert[i]
    assert bytes(acc) == key

    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "shares.h"), "w") as f:
        f.write("#pragma once\n#include <stdint.h>\n")
        for i in range(SHARES - 1):
            f.write(f"void nex_share_{i}(uint8_t out[32]);\n")
        f.write(
            "void nex_share_7(const uint8_t cert[32], uint8_t out[32]);\n"
        )

    # Three translation units, shares interleaved so no single file
    # holds consecutive pieces.
    groups = [[0, 3, 6], [1, 4], [2, 5, 7]]
    for part, group in enumerate(groups):
        lines = ['#include "shares.h"', "#include <string.h>", ""]
        # Decoy tables, kept in the binary on purpose.
        for d in range(3):
            lines.append(
                f'__attribute__((used)) {c_array(f"decoy_{part}_{d}", secrets.token_bytes(32))}'
            )
        lines.append("")
        for idx in group:
            mask = secrets.token_bytes(32)
            rot = secrets.randbelow(7) + 1
            add = secrets.randbelow(255) + 1
            stored = bytes(
                (rol8(shares[idx][i] ^ mask[i], rot) + add) & 0xFF
                for i in range(32)
            )
            lines.append(c_array(f"tbl_{idx}", stored))
            lines.append(c_array(f"msk_{idx}", mask))
            if idx == SHARES - 1:
                lines += [
                    f"void nex_share_{idx}(const uint8_t cert[32], uint8_t out[32]) {{",
                    "    (void)cert;",
                    "    for (int i = 0; i < 32; i++) {",
                    f"        uint8_t v = (uint8_t)(tbl_{idx}[i] - {add});",
                    f"        v = (uint8_t)((v >> {rot}) | (v << {8 - rot}));",
                    f"        out[i] = (uint8_t)(v ^ msk_{idx}[i]"
                    + (" ^ cert[i]);" if release else ");")
                    + ("" if release else "  /* dev: no cert binding */"),
                    "    }",
                    "}",
                    "",
                ]
            else:
                lines += [
                    f"void nex_share_{idx}(uint8_t out[32]) {{",
                    "    for (int i = 0; i < 32; i++) {",
                    f"        uint8_t v = (uint8_t)(tbl_{idx}[i] - {add});",
                    f"        v = (uint8_t)((v >> {rot}) | (v << {8 - rot}));",
                    f"        out[i] = (uint8_t)(v ^ msk_{idx}[i]);",
                    "    }",
                    "}",
                    "",
                ]
        with open(os.path.join(OUT, f"part{part}.c"), "w") as f:
            f.write("\n".join(lines))

    print(
        f"nexfile shares generated ({'release' if release else 'dev'} key, "
        f"cert binding {'on' if release else 'off'})"
    )


if __name__ == "__main__":
    main()
