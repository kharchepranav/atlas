#!/usr/bin/env bash
# Download the public BEIR SciFact snapshot, then run the same ranker as the API.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .atlas
archive=.atlas/scifact.zip
expected=536e14446a0ba56ed1398ab1055f39fe852686ecad24a6306c80c490fa8e0165
if [[ ! -f "$archive" ]]; then
  curl --fail --location --retry 3 --output "$archive.part" \
    https://public.ukp.informatik.tu-darmstadt.de/thakur/BEIR/datasets/scifact.zip
  mv "$archive.part" "$archive"
fi
if command -v sha256sum >/dev/null; then
  actual=$(sha256sum "$archive")
else
  actual=$(shasum -a 256 "$archive")
fi
if [[ "${actual%% *}" != "$expected" ]]; then
  echo "Checksum mismatch for $archive. Check the source before replacing the cached archive." >&2
  exit 1
fi
unzip -oq "$archive" scifact/corpus.jsonl scifact/queries.jsonl scifact/qrels/test.tsv -d .atlas
./mvnw -q package
java -Xmx1g -jar target/atlas-1.0.0.jar evaluate .atlas/scifact target/scifact.json
