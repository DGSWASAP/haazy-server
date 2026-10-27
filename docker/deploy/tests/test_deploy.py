import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tarfile
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('deploy', Path(__file__).parents[1] / 'haazy_deploy.py')
deploy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(deploy)
SHA = 'a' * 40


def artifact(folder, tag=None, index=None):
    config = json.dumps({'architecture': 'amd64', 'os': 'linux',
                        'rootfs': {'type': 'layers', 'diff_ids': []}, 'config': {
        'User': '10001:10001', 'Entrypoint': ['java', '-jar', '/app/app.jar'],
        'Labels': {'org.opencontainers.image.revision': SHA,
                   'org.opencontainers.image.source': 'https://github.com/DGSWASAP/haazy-server'}}}).encode()
    digest = hashlib.sha256(config).hexdigest()
    filename = digest + '.json'
    manifest = [{'Config': filename, 'RepoTags': [tag or 'haazy-backend:' + SHA], 'Layers': []}]
    with tarfile.open(folder / 'app-image.tar.gz', 'w:gz') as archive:
        entries = {filename: config, 'manifest.json': json.dumps(manifest).encode()}
        if index:
            entries['index.json'] = json.dumps(index).encode()
        for name, data in entries.items():
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
    (folder / 'commit.sha').write_text(SHA + '\n')
    (folder / 'image.id').write_text('sha256:' + digest + '\n')
    checksum(folder)


def checksum(folder):
    digest = hashlib.sha256((folder / 'app-image.tar.gz').read_bytes()).hexdigest()
    (folder / 'image.sha256').write_text(digest + '  app-image.tar.gz\n')


class DeploymentBoundaryTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name).resolve()

    def test_valid_image_is_repacked_without_unverified_oci_index(self):
        artifact(self.root, index={'manifests': [{'annotations': {'tag': 'mariadb:11.4'}}]})
        image_id = deploy.check_image(self.root, SHA)
        self.assertTrue(image_id.startswith('sha256:'))
        with tarfile.open(self.root / 'verified-image.tar') as archive:
            self.assertNotIn('index.json', archive.getnames())
            manifest = json.load(archive.extractfile('manifest.json'))
            self.assertEqual(manifest[0]['RepoTags'], ['haazy-backend:' + SHA])

    def test_archive_checksum_mismatch_is_rejected(self):
        artifact(self.root)
        (self.root / 'app-image.tar.gz').write_bytes(b'corrupted archive')
        with self.assertRaisesRegex(ValueError, 'checksum mismatch'):
            deploy.check_image(self.root, SHA)

    def test_other_image_tag_is_rejected(self):
        artifact(self.root, tag='mariadb:11.4')
        with self.assertRaisesRegex(ValueError, 'exactly the expected'):
            deploy.check_image(self.root, SHA)

    def test_symlinked_artifact_directory_is_rejected(self):
        real = self.root / 'real'
        real.mkdir()
        link = self.root / 'link'
        link.symlink_to(real, target_is_directory=True)
        with self.assertRaises(OSError):
            deploy.copy_artifact(link, self.root)

    def test_hardlinked_artifact_file_is_rejected(self):
        source = self.root / 'source'
        source.mkdir()
        (source / 'commit.sha').write_text(SHA)
        os.link(source / 'commit.sha', source / 'other')
        with patch.object(deploy.pwd, 'getpwnam', return_value=SimpleNamespace(pw_uid=os.getuid())):
            with self.assertRaisesRegex(ValueError, 'Invalid artifact file'):
                deploy.copy_artifact(source, self.root)

    def test_tag_update_preserves_existing_credential_bytes(self):
        raw = b"DB_PASSWORD='literal$with#symbols'\nJWT_SECRET=existing-value\nAPP_IMAGE_TAG=old\n"
        (self.root / '.env').write_bytes(raw)
        with patch.object(deploy, 'ROOT', self.root):
            deploy.image_tag(SHA)
        self.assertTrue((self.root / '.env').read_bytes().startswith(raw))
        self.assertTrue((self.root / '.env').read_bytes().endswith(('APP_IMAGE_TAG=' + SHA + '\n').encode()))
        self.assertEqual((self.root / '.env').stat().st_mode & 0o777, 0o600)


if __name__ == '__main__':
    unittest.main()
