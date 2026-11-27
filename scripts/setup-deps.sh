#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

compute_sha256() {
    local file="$1"
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$file" | awk '{print $1}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$file" | awk '{print $1}'
    else
        echo "Error: neither sha256sum nor shasum found." >&2
        exit 1
    fi
}

download_file() {
    local url="$1"
    local dest="$2"
    if command -v curl >/dev/null 2>&1; then
        curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 -o "$dest" "$url"
    elif command -v wget >/dev/null 2>&1; then
        wget -q --tries=3 -O "$dest" "$url"
    else
        echo "Error: neither curl nor wget found." >&2
        exit 1
    fi
}

fetch_and_verify() {
    local rel_path="$1"
    local url="$2"
    local expected_sha="$3"
    local dest="${REPO_ROOT}/${rel_path}"
    local tmp_file="${dest}.part"

    mkdir -p "$(dirname "$dest")"

    if [[ -f "$dest" ]]; then
        local existing_sha
        existing_sha="$(compute_sha256 "$dest")"
        if [[ "$existing_sha" == "$expected_sha" ]]; then
            echo "[ok] ${rel_path} (sha256 verified: ${existing_sha})"
            return 0
        fi
        echo "[warn] ${rel_path} checksum mismatch (got ${existing_sha}, expected ${expected_sha}); re-downloading..."
    fi

    echo "[fetch] ${rel_path} <- ${url}"
    rm -f "$tmp_file"
    download_file "$url" "$tmp_file"

    local actual_sha
    actual_sha="$(compute_sha256 "$tmp_file")"
    if [[ "$actual_sha" != "$expected_sha" ]]; then
        rm -f "$tmp_file"
        echo "Error: SHA-256 mismatch for ${rel_path}!" >&2
        echo "  expected: ${expected_sha}" >&2
        echo "  actual:   ${actual_sha}" >&2
        exit 1
    fi

    mv -f "$tmp_file" "$dest"
    echo "[ok] ${rel_path} (sha256 verified: ${actual_sha})"
}

fetch_and_verify \
    "app/libs/sherpa-onnx-2.0.3.aar" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar" \
    "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50"

fetch_and_verify \
    "app/src/main/assets/models/gtcrn_simple.onnx" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/gtcrn_simple.onnx" \
    "e77603ac0c23dac3227dd2d7135b3a585cbee2679048aecfa886657d3ae1b534"

fetch_and_verify \
    "app/src/main/assets/models/ten-vad.int8.onnx" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/ten-vad.int8.onnx" \
    "880c072f188efa169ea028b2159d1b3a438e153d080b87eac31b74ecad511e61"

echo "All OpenWisp bundled dependencies verified."
