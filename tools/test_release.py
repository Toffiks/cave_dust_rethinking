# SPDX-License-Identifier: MPL-2.0
"""Small release-guard tests. Fixtures are temporary, never release outputs."""
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from release import DESCRIPTORS, RELEASE, TARGETS, release_name, verify_jar


class MatrixTest(unittest.TestCase):
    def test_six_unique_artifacts_seven_game_versions(self):
        self.assertEqual(len(TARGETS), 6)
        self.assertEqual(len(set(map(release_name, TARGETS))), 6)
        self.assertEqual(sum(len(t["versions"]) for t in TARGETS), 7)

    def test_archive_guards(self):
        target = next(t for t in TARGETS if t["id"] == "fabric-26.4.x")
        root = "net/lizistired/cavedust/"
        meta = {"id":"cavedust","version":RELEASE,"name":"Cave Dust Rethinking",
                "environment":"client","entrypoints":{"client":["net.lizistired.cavedust.CaveDustClient"]},
                "depends":{"fabric-api":"*","minecraft":["26.4","26.4.1"]}}
        fixture = {k: b"\xca\xfe\xba\xbe\x00\x00\x00\x45"
                   for k in [root+"CaveDustMoteParticle.class", root+"CaveDustPlumeParticle.class",
                             root+"CaveDustClient.class"] + [root+"shared/"+n+".class" for n in
                         ("DustMath","DustMotion","DustEnvironmentCache","DustConfigStore","DustSpawnBudget")]}
        fixture.update({"assets/cavedust/lang/en_us.json":b"{}","assets/cavedust/lang/ru_ru.json":b"{}",
                        "assets/cavedust/icon.png":b""})
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)/"fixture.jar"
            def write(patch=None, extra=None):
                with zipfile.ZipFile(path, "w") as archive:
                    for key, value in (fixture | (extra or {}) | {"fabric.mod.json":json.dumps(meta | (patch or {}))}).items():
                        archive.writestr(key,value)
            write()
            self.assertEqual(len(verify_jar(target,path)),64)
            for patch in ({"environment":"*"}, {"version":"3.4.1"},
                          {"depends":{"fabric-api":"*","minecraft":"26.4.x"}}):
                write(patch)
                with self.assertRaises(ValueError):
                    verify_jar(target,path)
            write(extra={DESCRIPTORS["neoforge"]:"ignored"})
            with self.assertRaises(ValueError):
                verify_jar(target,path)

if __name__ == "__main__":
    unittest.main()
