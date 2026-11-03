#!/usr/bin/python3
"""One-time Ubuntu administrator setup; never run from a workflow."""
import ast
import datetime
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path('/opt/haazy')
HERE = Path(__file__).resolve().parent
BASE = ['/usr/bin/docker', 'compose', '--env-file', str(ROOT / '.env')]


def config(path):
    result = subprocess.run(BASE + ['-f', str(path), 'config', '--format', 'json'],
                            capture_output=True, text=True, check=True)
    return json.loads(result.stdout)


def main():
    if os.geteuid() != 0:
        raise SystemExit('Run this one-time installer with sudo as the Ubuntu administrator.')
    os.umask(0o077)
    compose = ROOT / 'docker-compose.yml'
    helper = Path('/usr/local/sbin/haazy-deploy')
    rule = Path('/etc/sudoers.d/haazy-deploy')
    current = config(compose)
    ast.parse((HERE / 'haazy_deploy.py').read_text())
    with tempfile.TemporaryDirectory(prefix='.setup-', dir=ROOT) as directory:
        candidate = Path(directory) / 'compose.yml'
        # Put candidate beside the live file so relative env/init paths match.
        candidate = ROOT / '.compose-candidate.yml'
        try:
            shutil.copyfile(HERE.parent / 'compose.ec2.yml', candidate)
            candidate.chmod(0o600)
            wanted = config(candidate)
            if current['services']['db'] != wanted['services']['db'] or current['volumes'] != wanted['volumes']:
                raise RuntimeError('Database settings differ; existing settings were preserved.')
            staged_rule = Path(directory) / 'sudoers'
            staged_rule.write_text('haazy-runner ALL=(root) NOPASSWD: /usr/local/sbin/haazy-deploy *\n')
            subprocess.run(['/usr/sbin/visudo', '-cf', str(staged_rule)],
                           capture_output=True, text=True, check=True)
            stamp = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ')
            backup = Path('/var/backups/haazy-cicd') / stamp
            backup.mkdir(parents=True, mode=0o700)
            existing = {}
            for name, path in [('compose.yml', compose), ('haazy-deploy', helper), ('sudoers', rule)]:
                existing[name] = path.exists()
                if path.exists():
                    shutil.copy2(path, backup / name)
            try:
                shutil.copyfile(candidate, compose)
                compose.chmod(0o600)
                shutil.copyfile(HERE / 'haazy_deploy.py', helper)
                helper.chmod(0o755)
                shutil.copyfile(staged_rule, rule)
                rule.chmod(0o440)
                subprocess.run(['/usr/sbin/visudo', '-c'], capture_output=True, text=True, check=True)
                config(compose)
            except Exception:
                for name, path in [('compose.yml', compose), ('haazy-deploy', helper), ('sudoers', rule)]:
                    if existing[name]:
                        shutil.copy2(backup / name, path)
                    elif path.exists():
                        path.unlink()
                raise
            print('PASS: root-owned app deployment helper and restricted sudo rule installed.')
            print('PASS: database configuration and .env preserved; no containers restarted.')
            print('Configuration backup:', backup)
        finally:
            candidate.unlink(missing_ok=True)


if __name__ == '__main__':
    main()
