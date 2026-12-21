"""Exercise the runner and receiver together without contacting AWS, Docker or GitHub."""

import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import deploy
import release


class DeployTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.env = self.root / "env"
        self.env.mkdir()
        self.containers = set()
        self.calls = []
        self.fail_next_up = False
        self.parameters = {}
        for name, value in [
            ("ROOT", self.root),
            ("run", self.docker),
            ("pull", Mock()),
        ]:
            context = patch.object(deploy, name, value)
            context.start()
            self.addCleanup(context.stop)

    def docker(self, *args, **kwargs):
        if args[1] == "ps":
            return (
                args[
                    args.index("label=com.docker.compose.project=yeolo-prod") + 2
                ].split("=")[-1]
                in self.containers
            )
        self.assertEqual(list(args[: len(deploy.COMPOSE)]), deploy.COMPOSE)
        if "up" in args:
            self.assertIn("--no-deps", args)
            self.assertIn("--no-build", args)
            self.assertIn("--wait", args)
            self.calls.append(args[-1])
            if self.fail_next_up:
                self.fail_next_up = False
                raise subprocess.CalledProcessError(1, "docker")
        else:
            self.assertIn("config", args)

    def publish(self, service, version="a", mode="auto"):
        values = {
            "MODE": mode,
            "GH_TOKEN": "temporary",
            "GITHUB_ACTOR": "test",
            "DIGEST": "sha256:" + version * 64,
            "SSM_PARAMETER_PREFIX": f"/yeolo/prod/{service}/",
            "APP_GOOGLE_MAPS_API_KEY": version + "$FOO=bar#",
        }
        if service == "be":
            values.update(
                SSM_COMMON_PARAMETER_PREFIX="/yeolo/prod/common/",
                COMMON_YEOLO_PROD_DDL_AUTO="validate",
                APP_APPLE_PRIVATE_KEY="one\ntwo\\n",
            )
            for key in deploy.SHARED | {"YEOLO_PROD_JWT_SECRET"}:
                values["COMMON_" + key] = "b" * 64
            for key in [
                "GOOGLE_CLIENT_ID",
                "GOOGLE_CLIENT_SECRET",
                "GOOGLE_STATIC_MAPS_API_KEY",
                "GOOGLE_STATIC_MAPS_SIGNING_SECRET",
                "MY_REAL_TRIP_API_KEY",
                "SHARE_LINK_BASE_URL",
            ]:
                values["APP_" + key] = "test"
        else:
            values.update(
                APP_GEMINI_API_KEY="test",
                APP_ABTO_CALLING_KEY="test",
                APP_ABTO_GATEWAY_BASE_URL="test",
            )

        def put(operation, **parameter):
            self.assertEqual(operation, "put-parameter")
            self.assertEqual(parameter["Type"], "SecureString")
            self.assertIn(
                "/yeolo/prod/" + parameter["Name"].split("/")[3] + "/",
                [
                    f"/yeolo/prod/{service}/",
                    *(["/yeolo/prod/common/"] if service == "be" else []),
                ],
            )
            self.parameters[parameter["Name"]] = parameter

        with patch.object(release, "ENV", values), patch.object(release, "ssm", put):
            return release.publish(service)

    def get_parameters(self, Names, WithDecryption):
        self.assertTrue(WithDecryption)
        return {"Parameters": [self.parameters[name] for name in reversed(Names)]}

    def send(self, service, version="a", mode="auto"):
        digest = self.publish(service, version, mode)
        deploy.apply(service, *deploy.receive(self, service, digest))

    def snapshot(self):
        return {p.name: p.read_text() for p in self.env.iterdir()}

    def test_initial_merge_both_orders_and_isolated_releases(self):
        self.send("ai")
        self.send("be")
        self.assertFalse(self.calls)
        before = self.snapshot()
        self.assertIn("APPLE_PRIVATE_KEY=onetwo\n", before["be.env"])
        self.assertNotIn("temporary", str(before))
        self.assertTrue(
            all(p.stat().st_mode & 0o777 == 0o600 for p in self.env.iterdir())
        )
        self.containers.update(["db", "be", "ai"])
        self.send("ai", "b")
        self.assertEqual(self.calls, ["ai"])
        self.assertEqual(self.snapshot()["be.env"], before["be.env"])
        self.send("be", "c")
        self.assertEqual(self.calls, ["ai", "be"])
        self.assertIn("b$FOO=bar#", self.snapshot()["ai.env"])
        self.assertIn("yeolo-ai@sha256:" + "b" * 64, self.snapshot()["prod.env"])

    def test_unhealthy_be_rolls_back_only_be(self):
        self.send("be", mode="prepare")
        self.send("ai", mode="prepare")
        self.containers.update(["db", "be", "ai"])
        before = self.snapshot()
        self.fail_next_up = True
        with self.assertRaisesRegex(SystemExit, "previous release healthy"):
            self.send("be", "b")
        self.assertEqual(self.calls, ["be", "be"])
        self.assertEqual(self.snapshot(), before)

    def test_reject_stale_request_and_changed_internal_key(self):
        checksum = self.publish("be")
        self.send("be", "b")
        with self.assertRaisesRegex(SystemExit, "Release changed"):
            deploy.receive(self, "be", checksum)
        env = self.env / "prod.env"
        env.write_text(env.read_text().replace("KEY=b", "KEY=c"))
        with self.assertRaisesRegex(SystemExit, "coordinated rotation"):
            self.send("be")
        with self.assertRaises(SystemExit):
            deploy.render({"OK": "a\nEVIL=1"})
        self.assertFalse(self.calls)

    def test_check_never_writes_parameters_or_starts_containers(self):
        env = {
            "MODE": "check",
            "SSM_DOCUMENT_NAME": "Yeolo-Prod-AI",
            "SSM_INSTANCE_ID": "mi-test",
        }
        with (
            patch.object(release, "ENV", env),
            patch("time.sleep"),
            patch.object(release, "ssm") as aws,
        ):
            aws.side_effect = [
                {"Command": {"CommandId": "test"}},
                {"Status": "Pending"},
                {"Status": "Success"},
            ]
            release.main("ai")
            self.assertEqual(
                aws.call_args_list[0].kwargs["Parameters"], {"Action": ["check"]}
            )
            self.assertEqual(
                [c.args[0] for c in aws.call_args_list],
                ["send-command", "get-command-invocation", "get-command-invocation"],
            )


if __name__ == "__main__":
    unittest.main()
