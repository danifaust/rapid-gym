"""Upload a signed Rapid Gym bundle through a Google Play internal-track edit."""

import argparse
import json
import os
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen


PACKAGE = "com.danifoust.rapidgym"
HOST = "https://androidpublisher.googleapis.com"
APPLICATION = f"/androidpublisher/v3/applications/{PACKAGE}"
EDITS = f"{APPLICATION}/edits"


class PlayError(Exception):
    pass


def play_request(token, method, path, *, payload=None, bundle=None):
    headers = {"Authorization": f"Bearer {token}"}
    data = None
    timeout = 60
    if bundle is not None:
        headers["Content-Type"] = "application/octet-stream"
        headers["Content-Length"] = str(os.fstat(bundle.fileno()).st_size)
        data = bundle
        timeout = 600
    elif payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode()
    request = Request(HOST + path, data=data, headers=headers, method=method)
    try:
        with urlopen(request, timeout=timeout) as response:
            body = response.read()
            return json.loads(body) if body.strip() else {}
    except HTTPError as error:
        try:
            detail = json.load(error).get("error", {}).get("message", "")
        except (ValueError, AttributeError):
            detail = ""
        detail = " ".join(str(detail).split())[:800]
        raise PlayError(f"Google Play returned HTTP {error.code}. {detail}".strip()) from error
    except (URLError, TimeoutError, ConnectionError) as error:
        raise PlayError(f"Connection failed during {method} to Google Play. Check the Play Console before retrying.") from error


def check_access(token):
    response = play_request(token, "GET", f"{APPLICATION}/tracks/internal/releases")
    codes = {
        int(artifact["versionCode"])
        for release in response.get("releases", [])
        for artifact in release.get("activeArtifacts", [])
    }
    print(f"Google Play read access verified for {PACKAGE} internal testing.")
    if codes:
        print("Version codes on the track: " + ", ".join(map(str, sorted(codes))))
    else:
        print("The track has no releases with active artifacts.")


def publish(token, bundle_path, notes):
    edit = play_request(token, "POST", EDITS, payload={})
    edit_path = f"{EDITS}/{quote(edit['id'], safe='')}"
    track_path = f"{edit_path}/tracks/internal"
    commit_started = False
    try:
        track = play_request(token, "GET", track_path)
        current_codes = {
            int(code)
            for release in track.get("releases", [])
            for code in release.get("versionCodes", [])
        }
        with bundle_path.open("rb") as bundle:
            uploaded = play_request(token, "POST", f"/upload{edit_path}/bundles?uploadType=media", bundle=bundle)
        version_code = int(uploaded["versionCode"])
        if current_codes and version_code <= max(current_codes):
            raise PlayError(f"Version code {version_code} must exceed the current internal track code {max(current_codes)}.")

        release = {"versionCodes": [str(version_code)], "status": "completed"}
        if notes:
            release["releaseNotes"] = [{"language": "pt-BR", "text": notes}]
        play_request(token, "PUT", track_path, payload={"track": "internal", "releases": [release]})
        commit_started = True
        play_request(token, "POST", f"{edit_path}:commit")
        print(f"Google Play committed internal testing for {PACKAGE}, version code {version_code}.")
    finally:
        if not commit_started:
            try:
                play_request(token, "DELETE", edit_path)
            except PlayError:
                print("The uncommitted Google Play edit will expire.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("bundle", type=Path, nargs="?")
    mode.add_argument("--check-access", action="store_true", help="Read the internal track without uploading.")
    args = parser.parse_args()
    token = os.environ.get("PLAY_API_ACCESS_TOKEN")
    if not token:
        parser.error("PLAY_API_ACCESS_TOKEN is required.")
    try:
        if args.check_access:
            check_access(token)
        else:
            if not args.bundle.is_file():
                parser.error("The signed bundle was not found.")
            notes = os.environ.get("PLAY_RELEASE_NOTES", "").strip()
            if len(notes) > 500:
                parser.error("Release notes must have at most 500 characters.")
            publish(token, args.bundle, notes)
    except (PlayError, OSError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
