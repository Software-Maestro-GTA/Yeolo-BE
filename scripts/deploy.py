"""Root-owned Lightsail receiver. Only the two fixed SSM documents invoke this."""

import fcntl
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time
from pathlib import Path

ROOT = Path("/opt/yeolo")
REGISTRY = "ghcr.io/software-maestro-gta/yeolo-"
DIGEST = r"sha256:[0-9a-f]{64}"
SHARED = {
    "YEOLO_PROD_DB_PASSWORD",
    "YEOLO_PROD_POSTGRES_PASSWORD",
    "YEOLO_PROD_INTERNAL_KEY",
}
COMPOSE = ["docker", "compose", "--env-file", "env/prod.env", "-f", "compose.prod.yaml"]


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def receive(client, service, checksum):
    prefix = f"/yeolo/prod/{service}/"
    names = [prefix + "environment"]
    if service == "be":
        names.append("/yeolo/prod/common/environment")
    names.append(prefix + "release")
    result = client.get_parameters(Names=names, WithDecryption=True)
    data = {
        p["Name"]: p["Value"]
        for p in result["Parameters"]
        if p["Type"] == "SecureString"
    }
    require(set(data) == set(names), "Missing encrypted parameters")
    payload = "\n".join(data[name] for name in names)
    require(
        "sha256:" + hashlib.sha256(payload.encode()).hexdigest() == checksum,
        "Release changed, retry the workflow",
    )
    release = json.loads(data[names[-1]])
    require(
        release["service"] == service
        and release["mode"] in ("prepare", "deploy", "auto")
        and re.fullmatch(DIGEST, release["digest"])
        and -60 < time.time() - release["issued"] < 600,
        "Invalid or expired release",
    )
    common = json.loads(data[names[1]]) if service == "be" else {}
    if service == "be":
        require(
            set(common) == SHARED | {"YEOLO_PROD_JWT_SECRET", "YEOLO_PROD_DDL_AUTO"}
            and common["YEOLO_PROD_DDL_AUTO"] == "validate"
            and all(
                re.fullmatch(r"[a-zA-Z0-9_+/=.-]{32,}", v)
                for k, v in common.items()
                if k != "YEOLO_PROD_DDL_AUTO"
            ),
            "Check production keys and DDL mode",
        )
    return release, json.loads(data[names[0]]), common


def run(*args, token=None, timeout=30):
    return subprocess.run(
        args, input=token, capture_output=True, text=True, check=True, timeout=timeout
    ).stdout.strip()


def pull(image, release):
    # Never leave registry credentials in the host's Docker profile.
    with tempfile.TemporaryDirectory(dir="/run") as config:
        docker = ["docker", "--config", config]
        run(
            *docker,
            "login",
            "ghcr.io",
            "--username",
            release["actor"],
            "--password-stdin",
            token=release["token"],
        )
        run(*docker, "pull", "--platform", "linux/amd64", image, timeout=120)


def render(values):
    for key, value in values.items():
        require(
            re.fullmatch("[A-Z][A-Z0-9_]*", key)
            and value
            and not any(c in value for c in "\r\n\x00"),
            "Invalid environment entry",
        )
    return "".join(f"{k}={v}\n" for k, v in sorted(values.items()))


def replace(path, content):
    if content is None:
        path.unlink(missing_ok=True)
        return
    with tempfile.NamedTemporaryFile(dir=path.parent, mode="w", delete=False) as tmp:
        tmp.write(content)
    os.replace(tmp.name, path)


def container(service, healthy=False):
    args = [
        "docker",
        "ps",
        "-a",
        "-q",
        "--filter",
        "label=com.docker.compose.project=yeolo-prod",
        "--filter",
        f"label=com.docker.compose.service={service}",
    ]
    if healthy:
        args.extend(["--filter", "health=healthy", "--filter", "status=running"])
    return run(*args)


def start(service):
    run(
        *COMPOSE,
        "up",
        "-d",
        "--no-build",
        "--no-deps",
        "--pull",
        "never",
        "--wait",
        "--wait-timeout",
        "160",
        service,
        timeout=265,
    )
    require(container(service, healthy=True), "Target failed its health check")


def apply(service, release, app, common):
    prod = ROOT / "env/prod.env"
    target = ROOT / f"env/{service}.env"
    old_prod = prod.read_text() if prod.exists() else None
    old_app = target.read_text() if target.exists() else None
    settings = dict(
        line.split("=", 1)
        for line in (old_prod or "").splitlines()
        if line.strip() and not line.startswith("#")
    )
    key = f"YEOLO_PROD_{service.upper()}_IMAGE"
    image = REGISTRY + service + "@" + release["digest"]
    preparing = release["mode"] == "prepare"
    # The first workflow may itself arrive in a merge, before the DB exists.
    if release["mode"] == "auto" and not container("db") and not container(service):
        preparing = True
    if preparing:
        require(not container(service), "prepare is only for initial installation")
    else:
        require(container("db", healthy=True), "Prepare the database first")
        if service == "be":
            require(container("ai", healthy=True), "Start AI first")
        if container(service):
            require(
                old_app
                and re.fullmatch(
                    re.escape(REGISTRY + service + "@") + DIGEST, settings.get(key, "")
                ),
                "No rollback image configured",
            )
    if service == "be":
        require(
            not (SHARED & settings.keys())
            or all(settings.get(k) == common[k] for k in SHARED),
            "DB and shared keys require coordinated rotation",
        )
        settings.update(common)
    elif not preparing:
        require(settings.get("YEOLO_PROD_INTERNAL_KEY"), "Run BE prepare first")
    previous = settings.get(key)
    settings[key] = image
    new_prod, new_app = render(settings), render(app)
    print("Pulling verified image reference", flush=True)
    pull(image, release)
    started = False
    try:
        replace(target, new_app)
        replace(prod, new_prod)
        if preparing:
            print("YEOLO_STAGED")
            return
        run(*COMPOSE, "config", "--quiet")
        started = True
        start(service)
    except (OSError, subprocess.SubprocessError, SystemExit):
        replace(prod, old_prod)
        replace(target, old_app)
        if started and previous and old_app:
            print("Restoring previous release", flush=True)
            start(service)
            raise SystemExit("Deployment failed, previous release healthy") from None
        raise SystemExit("Deployment failed, previous files restored") from None
    print("Target healthy")


def main(service, checksum):
    import boto3

    require(
        service in ("be", "ai") and re.fullmatch(DIGEST, checksum), "Invalid request"
    )
    client = boto3.client("ssm", region_name="ap-northeast-2")
    with (ROOT / ".deploy.lock").open("a") as lock:
        deadline = time.monotonic() + 100
        while True:
            try:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except BlockingIOError:
                require(
                    time.monotonic() < deadline, "Other deployment still active, retry"
                )
                time.sleep(2)
        apply(service, *receive(client, service, checksum))


if __name__ == "__main__":
    try:
        main(*sys.argv[1:])
    except Exception as err:  # noqa: BLE001 - redact all provider errors at process boundary
        # AWS/Compose exception text may contain secrets.
        sys.exit(
            f"Deployment stopped ({type(err).__name__}). Check SSM, GHCR and container health."
        )
