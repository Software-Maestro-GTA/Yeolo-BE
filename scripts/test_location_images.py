"""Offline tests for restoring existing city photos. No credentials or downloads."""

import importlib.util
import io
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("images", Path(__file__).with_name("build-location-images.py"))
images = importlib.util.module_from_spec(spec)
spec.loader.exec_module(images)

# Only the file envelope is checked by the standard-library downloader.
JPEG = b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\xff\xd9"


class RecoveryTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.source = self.root / "local"
        self.source.mkdir()
        self.work = self.root / "recovery"
        self.backup = self.root / "city_images.tsv"
        self.backup.write_text(
            "#version\told\n# cityId\ts3Key\tsource\tsourceId\n"
            "1\tlocations/cities/1.jpg\tpixabay\t42\n"
            "2\tlocations/cities/2.jpg\tpixabay\t43\n"
        )
        self.cities = self.root / "cities.tsv"
        self.cities.write_text("1\t서울\tSeoul\tKR\t1\n2\t부산\tBusan\tKR\t1\n")
        self.log = io.StringIO()
        self.live = self.root / "live.tsv"
        self.live.write_text("#version\tlive\n")
        for ctx in (
            patch.object(images, "CITIES_TSV", self.cities),
            patch.object(images, "OUT_TSV", self.live),
            patch.dict(os.environ, {"PIXABAY_API_KEY": ""}),
            redirect_stderr(self.log), redirect_stdout(self.log),
        ):
            ctx.__enter__()
            self.addCleanup(ctx.__exit__, None, None, None)
        mock = patch.object(images.urllib.request, "urlopen", side_effect=AssertionError("unexpected network"))
        self.network = mock.start()
        self.addCleanup(mock.stop)

    def restore(self, *extra):
        args = ["build", "--restore-tsv", str(self.backup), "--work-dir", str(self.work), *extra]
        with patch("sys.argv", args):
            images.main()

    def test_local_recovery_preserves_inputs_and_only_maps_verified_photos(self):
        original = self.backup.read_bytes()
        (self.source / "1.jpg").write_bytes(JPEG)
        (self.source / "2.jpg").write_bytes(b"<!DOCTYPE html>")
        self.restore("--source-dir", str(self.source))
        self.assertEqual(self.backup.read_bytes(), original)
        self.assertEqual(self.live.read_text(), "#version\tlive\n")
        self.assertEqual((self.work / "images/1.jpg").read_bytes(), JPEG)
        self.assertFalse((self.work / "images/2.jpg").exists())
        self.assertEqual(images.read_tsv(self.work / "city_images.tsv"),
                         [["1", "locations/cities/1.jpg", "pixabay", "42"]])
        self.network.assert_not_called()

    def test_bad_or_missing_source_never_emits_an_empty_dataset(self):
        with self.assertRaises(SystemExit):
            self.restore()
        with self.assertRaises(SystemExit):
            self.restore("--source-dir", str(self.source))
        self.assertFalse((self.work / "city_images.tsv").exists())
        self.network.assert_not_called()

    def test_backup_cannot_redirect_or_overwrite_files(self):
        self.backup.write_text("1\t../secret.jpg\tpixabay\t42\n")
        with self.assertRaises(SystemExit):
            self.restore("--source-base-url", "https://old.example")
        self.network.assert_not_called()
        self.assertFalse((self.work / "city_images.tsv").exists())

    def test_rejects_credentials_in_public_url(self):
        for url in ("http://old.example", "https://old.example/?token=test-secret",
                    "https://test-secret@old.example"):
            with self.assertRaises(SystemExit) as error:
                self.restore("--source-base-url", url)
            self.assertNotIn("test-secret", self.log.getvalue() + str(error.exception))
        self.network.assert_not_called()

    def test_existing_workspace_is_not_published_as_a_new_recovery(self):
        self.work.mkdir()
        previous = self.work / "city_images.tsv"
        previous.write_text("previous")
        with self.assertRaises(SystemExit):
            self.restore("--source-dir", str(self.source))
        self.assertEqual(previous.read_text(), "previous")

    def test_https_copy_checks_for_incomplete_responses(self):
        valid, truncated = io.BytesIO(JPEG), io.BytesIO(JPEG[:-2])
        valid.headers = truncated.headers = {"Content-Type": "image/jpeg"}
        self.network.side_effect = [valid, truncated]
        self.restore("--source-base-url", "https://old.example/")
        self.assertEqual(self.network.call_args_list[0].args[0].full_url,
                         "https://old.example/locations/cities/1.jpg")
        self.assertEqual(len(images.read_tsv(self.work / "city_images.tsv")), 1)
        self.assertEqual([p.name for p in (self.work / "images").iterdir()], ["1.jpg"])

    def test_pixabay_explicitly_recovers_one_matching_source_id_only(self):
        meta = io.BytesIO(b'{"hits":[{"id":42,"webformatURL":"https://pixabay.com/get/test.jpg"}]}')
        photo = io.BytesIO(JPEG)
        photo.headers = {"Content-Type": "image/jpeg"}
        self.network.side_effect = [meta, photo]
        with patch.dict(os.environ, {"PIXABAY_API_KEY": "test-secret"}), patch.object(images.time, "sleep"):
            self.restore("--pixabay-city-id", "1")
        self.assertIn("id=42", self.network.call_args_list[0].args[0].full_url)
        self.assertEqual(self.network.call_count, 2)
        self.assertNotIn("test-secret", self.log.getvalue())
        self.assertEqual(len(images.read_tsv(self.work / "city_images.tsv")), 1)

    def test_missing_key_and_mismatched_pixabay_photo_are_rejected(self):
        with self.assertRaises(SystemExit):
            self.restore("--pixabay-city-id", "1")
        self.network.assert_not_called()
        self.network.side_effect = [io.BytesIO(b'{"hits":[{"id":43,"webformatURL":"https://old.example"}]}')]
        with patch.dict(os.environ, {"PIXABAY_API_KEY": "test-secret"}), patch.object(images.time, "sleep"):
            with self.assertRaises(SystemExit):
                self.restore("--pixabay-city-id", "1")
        self.assertEqual(self.network.call_count, 1)
        self.assertFalse((self.work / "city_images.tsv").exists())

    def test_generation_keeps_manual_rows_and_excludes_failed_downloads(self):
        self.live.write_text("1\tlocations/cities/1.jpg\tmanual\t42\n"
                             "2\tlocations/cities/2.jpg\tpixabay\t43\n")
        geonames = {"1": ("Seoul", "KR", True), "2": ("Busan", "KR", True)}
        result = [{"id": 44, "tags": "busan", "webformatURL": "https://old.example/image.jpg"}]
        self.network.side_effect = OSError("not found")
        with patch.dict(os.environ, {"PIXABAY_API_KEY": "test-secret"}), \
                patch.object(images, "load_geonames", return_value=geonames), \
                patch.object(images, "load_country_names_en", return_value={}), \
                patch.object(images, "pixabay_search", return_value=result), \
                patch("sys.argv", ["build", "--work-dir", str(self.work)]):
            images.main()
        self.network.assert_called_once()
        self.assertEqual(images.read_tsv(self.live), [["1", "locations/cities/1.jpg", "manual", "42"]])

    def test_key_is_redacted_on_api_failure(self):
        self.network.side_effect = OSError("https://pixabay.com/?key=test-secret")
        with patch.dict(os.environ, {"PIXABAY_API_KEY": "test-secret"}), patch.object(images.time, "sleep"):
            with self.assertRaises(SystemExit) as error:
                self.restore("--pixabay-city-id", "1")
        self.assertNotIn("test-secret", self.log.getvalue() + str(error.exception))


if __name__ == "__main__":
    unittest.main()
