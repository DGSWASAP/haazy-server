#!/usr/bin/env python3
"""Export one platform and verify the exact archive consumed by deployment."""
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import subprocess
import sys
import tarfile


def main(revision):
    if not re.fullmatch('[a-f0-9]{40}', revision):
        raise ValueError('Expected a full Git commit SHA')
    root = Path(__file__).resolve().parents[1]
    directory = root / 'image-artifact'
    directory.mkdir(exist_ok=True)
    output = directory / 'app-image.tar.gz'
    with output.open('wb') as stream:
        save = subprocess.Popen(['docker', 'image', 'save', '--platform', 'linux/amd64',
                                 'haazy-backend:' + revision], stdout=subprocess.PIPE)
        gzip = subprocess.Popen(['gzip', '-1'], stdin=save.stdout, stdout=stream)
        save.stdout.close()
        gzip_code = gzip.wait()
        save_code = save.wait()
    if save_code or gzip_code:
        raise RuntimeError('Image archive export failed')
    with tarfile.open(output, 'r:gz') as archive:
        manifest = json.load(archive.extractfile('manifest.json'))
        if len(manifest) != 1:
            raise ValueError('Expected one platform image')
        config_digest = hashlib.sha256(archive.extractfile(manifest[0]['Config']).read()).hexdigest()
    (directory / 'image.id').write_text('sha256:' + config_digest + '\n')
    (directory / 'commit.sha').write_text(revision + '\n')
    digest = hashlib.sha256()
    with output.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    (directory / 'image.sha256').write_text(digest.hexdigest() + '  app-image.tar.gz\n')
    spec = importlib.util.spec_from_file_location('deploy_check', root / 'docker/deploy/haazy_deploy.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    try:
        module.check_image(directory, revision)
    finally:
        (directory / 'verified-image.tar').unlink(missing_ok=True)
        (directory / 'verified-config.json').unlink(missing_ok=True)
    print('PASS: exported and verified the Linux x86_64 deployment image.')


if __name__ == '__main__':
    main(sys.argv[1])
