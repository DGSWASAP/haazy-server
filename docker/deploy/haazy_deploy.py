#!/usr/bin/python3 -I
"""Root-owned entry point: load one checked image and replace only Haazy app."""
import fcntl
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import pwd
import re
import shutil
import stat
import subprocess
import sys
import tarfile
import tempfile
import time

ROOT = Path('/opt/haazy')
ARTIFACT = Path('/opt/haazy-runner/haazy-server/_work/haazy-server/haazy-server/deploy-artifact')
DOCKER = '/usr/bin/docker'
ENV = {'PATH': '/usr/sbin:/usr/bin:/sbin:/bin', 'HOME': '/root',
       'LANG': 'C.UTF-8', 'DOCKER_HOST': 'unix:///var/run/docker.sock'}
BASE = [DOCKER, 'compose', '--project-name', 'haazy', '--env-file', str(ROOT / '.env'),
        '-f', str(ROOT / 'docker-compose.yml')]
MAX_ARCHIVE = 1024 * 1024 * 1024


def run(args, *, timeout=240, check=True):
    result = subprocess.run(args, capture_output=True, text=True, env=ENV, timeout=timeout)
    if check and result.returncode:
        raise RuntimeError('Command failed: ' + ' '.join(args[:3]))
    return result


def trusted_file(path):
    s = path.lstat()
    if not stat.S_ISREG(s.st_mode) or s.st_uid != 0 or s.st_mode & 0o022:
        raise ValueError('Runtime configuration must be a root-owned, protected regular file')


def copy_artifact(directory, destination):
    # Open every path component without following a runner-controlled symlink.
    fd = os.open('/', os.O_RDONLY | os.O_DIRECTORY)
    try:
        for part in directory.parts[1:]:
            new = os.open(part, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=fd)
            os.close(fd)
            fd = new
        owner = pwd.getpwnam('haazy-runner').pw_uid
        for name in ['commit.sha', 'image.id', 'image.sha256', 'app-image.tar.gz']:
            source = os.open(name, os.O_RDONLY | os.O_NOFOLLOW, dir_fd=fd)
            try:
                s = os.fstat(source)
                limit = MAX_ARCHIVE if name.endswith('.gz') else 1024
                if not stat.S_ISREG(s.st_mode) or s.st_uid != owner or s.st_nlink != 1 or not 0 < s.st_size <= limit:
                    raise ValueError('Invalid artifact file')
                total = 0
                with os.fdopen(os.dup(source), 'rb') as stream, (destination / name).open('xb') as output:
                    while True:
                        chunk = stream.read(1024 * 1024)
                        if not chunk:
                            break
                        total += len(chunk)
                        if total > limit:
                            raise ValueError('Artifact exceeds size limit')
                        output.write(chunk)
                after = os.fstat(source)
                if (s.st_size, s.st_mtime_ns, s.st_ino) != (after.st_size, after.st_mtime_ns, after.st_ino):
                    raise ValueError('Artifact changed during copy')
            finally:
                os.close(source)
    finally:
        os.close(fd)


def check_image(directory, revision):
    if (directory / 'commit.sha').read_text().strip() != revision:
        raise ValueError('Artifact commit mismatch')
    image_id = (directory / 'image.id').read_text().strip()
    if not re.fullmatch(r'sha256:[a-f0-9]{64}', image_id):
        raise ValueError('Invalid image ID')
    checksum = (directory / 'image.sha256').read_text()
    match = re.fullmatch(r'([a-f0-9]{64})  app-image\.tar\.gz\n?', checksum)
    digest = hashlib.sha256()
    with (directory / 'app-image.tar.gz').open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    if not match or digest.hexdigest() != match.group(1):
        raise ValueError('Image archive checksum mismatch')
    with tarfile.open(directory / 'app-image.tar.gz', 'r:gz') as archive:
        names = set()
        total = 0
        for member in archive:
            p = PurePosixPath(member.name)
            total += member.size
            if p.is_absolute() or '..' in p.parts or member.name in names or not (member.isfile() or member.isdir()):
                raise ValueError('Invalid image archive member')
            names.add(member.name)
            if total > 2 * MAX_ARCHIVE or len(names) > 10000:
                raise ValueError('Expanded image exceeds size limit')
        manifest_member = archive.getmember('manifest.json')
        if manifest_member.size > 32768:
            raise ValueError('Invalid image manifest')
        manifest = json.load(archive.extractfile(manifest_member))
        if len(manifest) != 1 or manifest[0]['RepoTags'] != ['haazy-backend:' + revision]:
            raise ValueError('Archive must contain exactly the expected Haazy image')
        config_member = archive.getmember(manifest[0]['Config'])
        if config_member.size > 2 * 1024 * 1024:
            raise ValueError('Image config exceeds size limit')
        raw = archive.extractfile(config_member).read()
        if 'sha256:' + hashlib.sha256(raw).hexdigest() != image_id:
            raise ValueError('Image configuration digest mismatch')
        source_config = json.loads(raw)
        if source_config.get('architecture') != 'amd64' or source_config.get('os') != 'linux':
            raise ValueError('Expected a Linux x86_64 image')
        cfg = source_config['config']
        if cfg.get('User') != '10001:10001' or cfg.get('Entrypoint') != ['java', '-jar', '/app/app.jar'] or cfg.get('Volumes'):
            raise ValueError('Unexpected image runtime configuration')
        labels = cfg.get('Labels', {})
        if labels.get('org.opencontainers.image.revision') != revision or labels.get('org.opencontainers.image.source') != 'https://github.com/DGSWASAP/haazy-server':
            raise ValueError('Image provenance labels mismatch')
        # Import only the verified legacy manifest, config and layers. Ignore an
        # OCI index that could otherwise describe additional, unverified tags.
        layers = manifest[0]['Layers']
        if not isinstance(layers, list) or len(layers) > 256:
            raise ValueError('Invalid layer list')
        canonical = {'Config': manifest[0]['Config'],
                     'RepoTags': ['haazy-backend:' + revision], 'Layers': layers}
        selected = list(dict.fromkeys([canonical['Config']] + layers))
        with tarfile.open(directory / 'verified-image.tar', 'w') as safe:
            for name in selected:
                member = archive.getmember(name)
                if not member.isfile() or name == 'manifest.json':
                    raise ValueError('Invalid referenced image member')
                info = tarfile.TarInfo(name)
                info.size = member.size
                info.mode = 0o444
                safe.addfile(info, archive.extractfile(member))
            data = json.dumps([canonical]).encode()
            info = tarfile.TarInfo('manifest.json')
            info.size = len(data)
            safe.addfile(info, io.BytesIO(data))
        (directory / 'verified-config.json').write_bytes(raw)
    return image_id


def image_tag(tag):
    if not re.fullmatch(r'[a-zA-Z0-9_.-]{1,128}', tag):
        raise ValueError('Invalid image tag')
    envfile = ROOT / '.env'
    data = envfile.read_bytes()
    # Append a final assignment; preserve every existing credential byte.
    data += b'\nAPP_IMAGE_TAG=' + tag.encode('ascii') + b'\n'
    fd, path = tempfile.mkstemp(prefix='.env-deploy-', dir=ROOT)
    try:
        with os.fdopen(fd, 'wb') as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(path, 0o600)
        os.replace(path, envfile)
    finally:
        if os.path.exists(path):
            os.unlink(path)


def replace_app():
    run(BASE + ['up', '-d', '--no-deps', '--no-build', '--pull', 'never',
                '--force-recreate', '--wait', '--wait-timeout', '180', 'app'])
    result = run(['/usr/bin/curl', '-q', '--noproxy', '*', '--silent', '--output', '/dev/null',
                  '--write-out', '%{http_code}', '--max-time', '10', 'http://127.0.0.1:8080/'])
    if result.stdout not in ('200', '401', '403'):
        raise RuntimeError('Application HTTP health check failed')


def deploy(revision, directory):
    for path in [ROOT / '.env', ROOT / 'docker-compose.yml']:
        trusted_file(path)
    config = json.loads(run(BASE + ['config', '--format', 'json']).stdout)
    app = config['services']['app']
    if app.get('user') != '10001:10001' or app.get('cap_drop') != ['ALL'] or not app.get('read_only'):
        raise ValueError('App isolation settings are missing')
    db_ports = config['services']['db'].get('ports', [])
    if any(port.get('host_ip') not in ('127.0.0.1', '::1') for port in db_ports):
        raise ValueError('Database ports must be bound to loopback')
    db_id = run(BASE + ['ps', '-q', 'db']).stdout.strip()
    if not re.fullmatch('[a-f0-9]{12,64}', db_id) or run([DOCKER, 'inspect', '--format', '{{.State.Health.Status}}', db_id]).stdout.strip() != 'healthy':
        raise RuntimeError('Database must already be healthy; it will not be restarted by deployment')
    image_id = check_image(directory, revision)
    run([DOCKER, 'image', 'load', '--input', str(directory / 'verified-image.tar')])
    actual = json.loads(run([DOCKER, 'image', 'inspect', 'haazy-backend:' + revision]).stdout)[0]
    source_config = json.loads((directory / 'verified-config.json').read_bytes())
    def normalized(value):
        return {k: v for k, v in value.items() if v not in (None, '', [], {}, False)}
    # Docker's classic and containerd stores report different image ID types.
    # Compare the actual filesystem diff IDs and runtime config instead.
    if (actual.get('Architecture') != source_config['architecture'] or
            actual.get('Os') != source_config['os'] or
            actual.get('RootFS', {}).get('Layers', []) != source_config['rootfs']['diff_ids'] or
            normalized(actual['Config']) != normalized(source_config['config'])):
        raise ValueError('Loaded image does not match the verified filesystem and config')
    old_id = run(BASE + ['ps', '-a', '-q', 'app']).stdout.strip()
    old = json.loads(run([DOCKER, 'inspect', old_id]).stdout)[0] if old_id else None
    old_ref = config['services']['app']['image']
    if not re.fullmatch(r'haazy-backend:[a-zA-Z0-9_.-]{1,128}', old_ref):
        raise ValueError('Unexpected previous image reference')
    image_tag(revision)
    try:
        current = json.loads(run(BASE + ['config', '--format', 'json']).stdout)
        if current['services']['app']['image'] != 'haazy-backend:' + revision:
            raise ValueError('Image tag was not applied')
        replace_app()
    except Exception:
        image_tag(old_ref.split(':', 1)[1])
        if old and old['State'].get('Running'):
            run([DOCKER, 'image', 'tag', old['Image'], old_ref])
            replace_app()
            print('Previous running application restored.', flush=True)
        else:
            run(BASE + ['stop', '--timeout', '15', 'app'], check=False)
        raise
    state = {'commit': revision, 'image_id': actual['Id'], 'config_digest': image_id,
             'deployed_at_utc': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}
    (ROOT / 'deploy-state.json').write_text(json.dumps(state, indent=2) + '\n')
    print('PASS: deployed ' + revision + '; DB and application secrets preserved.', flush=True)


def main():
    os.umask(0o077)
    if os.geteuid() != 0 or len(sys.argv) != 3:
        raise ValueError('Usage: haazy-deploy ARTIFACT_DIRECTORY COMMIT_SHA')
    if Path(sys.argv[1]) != ARTIFACT or not re.fullmatch('[a-f0-9]{40}', sys.argv[2]):
        raise ValueError('Unexpected artifact directory or commit')
    with (ROOT / '.deploy.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        with tempfile.TemporaryDirectory(prefix='.deploy-', dir=ROOT) as path:
            directory = Path(path)
            copy_artifact(ARTIFACT, directory)
            deploy(sys.argv[2], directory)


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        print('Deployment failed: ' + str(error), file=sys.stderr)
        sys.exit(1)
