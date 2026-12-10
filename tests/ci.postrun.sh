#!/usr/bin/env bash
# Copies the images the tests container produced into the sources of the documentation, ready to be
# committed: the workflow on-merge.yml runs it on the runner on every merge to `master`, and it also serves a
# run by hand on the host once the screenshots were regenerated. The container wrote them to docs/img (see
# ci.screenshots.sh); copy that folder out of the container first (docker cp <container>:/home/docs/img results/docs-img).

set -e
cd "$(dirname "$0")"

if [ ! -d results/docs-img/img ]; then
  echo "No screenshots were produced: results/docs-img/img does not exist" >&2
  exit 1
fi

rm -rf ../docs/img/checks
mkdir -p ../docs/img
cp -R results/docs-img/img/. ../docs/img/
echo "Screenshots copied to docs/img"
