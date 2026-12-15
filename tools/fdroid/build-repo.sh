#!/usr/bin/env bash
# Builds the self-hosted F-Droid repository (signed index + the release APK) for GitHub Pages.
#   tools/fdroid/build-repo.sh <signed-release.apk> <output-dir>
# Environment:
#   FDROID_REPO_KEYSTORE           path to the repo index signing keystore (PKCS12, alias repokey)
#   FDROID_REPO_KEYSTORE_PASSWORD  its password (store and key)
#   FDROID_REPO_URL                public URL of the repo folder, e.g. https://<user>.github.io/<project>/repo
#   ANDROID_HOME                   SDK with build-tools (apksigner)
# The app's descriptions, screenshots and changelogs come from fastlane/metadata/android/.
set -euo pipefail

apk="$(realpath "$1")"
out="$(realpath -m "$2")"
root="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
: "${FDROID_REPO_KEYSTORE:?}" "${FDROID_REPO_KEYSTORE_PASSWORD:?}" "${FDROID_REPO_URL:?}" "${ANDROID_HOME:?}"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/repo" "$work/metadata/app.damail.android"
cp "$apk" "$work/repo/"
cp "$FDROID_REPO_KEYSTORE" "$work/keystore.p12"

umask 077
cat >"$work/config.yml" <<EOF
repo_url: $FDROID_REPO_URL
repo_name: DaMail
repo_description: >-
  Releases of the DaMail Android client, built by GitHub Actions and signed by its developer.
repo_keyalias: repokey
keystore: keystore.p12
keystorepass: $FDROID_REPO_KEYSTORE_PASSWORD
keypass: $FDROID_REPO_KEYSTORE_PASSWORD
keydname: CN=DaMail F-Droid repo
repo_icon: icon.png
sdk_path: $ANDROID_HOME
EOF
umask 022

# App metadata for a binary repo: no build recipe, only the store listing.
sed -n '1,/^AutoName:/p' "$root/tools/fdroid/app.damail.android.yml" >"$work/metadata/app.damail.android.yml"
# The current version tells fdroid which changelogs/<versionCode>.txt is "what's new".
version_name="$(sed -nE 's/^\s*versionName = "([^"]+)".*/\1/p' "$root/app/build.gradle.kts")"
version_code="$(sed -nE 's/^\s*versionCode = ([0-9]+).*/\1/p' "$root/app/build.gradle.kts")"
# A build entry (never built here) is what attaches the changelog to the version in index-v2.
cat >>"$work/metadata/app.damail.android.yml" <<EOF

Builds:
  - versionName: $version_name
    versionCode: $version_code
    commit: v$version_name

CurrentVersion: $version_name
CurrentVersionCode: $version_code
EOF
cp -r "$root/fastlane/metadata/android/." "$work/metadata/app.damail.android/"
# repo_icon is read relative to the working directory and copied into repo/icons/.
cp "$root/fastlane/metadata/android/en-US/images/icon.png" "$work/icon.png"

(cd "$work" && fdroid update --pretty --use-date-from-apk --rename-apks)

mkdir -p "$out"
rm -rf "$out/repo"
cp -r "$work/repo" "$out/repo"
fingerprint="$(cd "$work" && keytool -exportcert -keystore keystore.p12 -alias repokey -storepass "$FDROID_REPO_KEYSTORE_PASSWORD" | sha256sum | cut -d' ' -f1)"
cat >"$out/index.html" <<EOF
<!doctype html>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width">
<title>DaMail F-Droid repository</title>
<p>Add this repository in F-Droid, Droid-ify or Neo Store:</p>
<p><a href="fdroidrepos://${FDROID_REPO_URL#https://}?fingerprint=$fingerprint">$FDROID_REPO_URL?fingerprint=$fingerprint</a></p>
<p>Fingerprint: <code>$fingerprint</code></p>
<p><a href="https://github.com/linusxiong/DaMail_Android">Source code</a></p>
EOF
echo "repo written to $out (fingerprint $fingerprint)"
