"""Seed one new Hetzner QA root from preserved inputs, never touching old runs."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile
import sys

BASE = Path('/opt/w4ve-portability-qa-20261013')
ROOT = BASE / 'codex-native-20261022'
OLD = BASE / 'gl-profiles-20261019'


def refresh():
    if ROOT.resolve() != ROOT or not (ROOT / 'inputs').is_dir():
        raise ValueError('refuses an unprepared QA root')
    inputs = ROOT / 'inputs'
    shutil.copyfile(ROOT / 'wavechat.jar', inputs / 'wavechat.jar')
    shutil.copyfile(ROOT / 'gl-addon.jar', inputs / 'gl-addon.jar')
    # Reuse the installed hub fixture unchanged; replace only its paired jar.
    with zipfile.ZipFile(OLD / 'wavechat-server.w4ve') as source, zipfile.ZipFile(inputs / 'wavechat-server.w4ve', 'w', zipfile.ZIP_DEFLATED) as target:
        manifest = json.loads(source.read('w4ve.json'))
        companion = next(c['file'] for c in manifest['components'] if c.get('kind') == 'mod' and c.get('required'))
        for item in source.infolist():
            target.writestr(item.filename, (ROOT / 'wavechat.jar').read_bytes() if item.filename == companion else source.read(item))
    configure_scripts()


def configure_scripts():
    inputs = ROOT / 'inputs'
    shutil.copyfile(ROOT / 'plain_observer.cjs', inputs / 'plain_observer.cjs')
    fixture = (OLD / 'run_gl_fixture.py').read_text()
    fixture = fixture.replace("row != ('', 1, 4)", "row != ('', 1, result['canonical_revision'])")
    fixture = fixture.replace("'max-players': '1'", "'max-players': '2'")
    fixture = fixture.replace('client = screen = guardian = None', 'client = screen = guardian = observer = None')
    anchor = "            screen = subprocess.Popen(['Xvfb'"
    offset = fixture.index(anchor)
    fixture = fixture[:offset] + """            observer = subprocess.Popen(['/qa-node/bin/node', '/qa/inputs/plain_observer.cjs'],
                cwd=CLIENT, stdout=client_log, stderr=client_log)
            wait(lambda: (CLIENT / 'plain-ready.signal').exists(), observer, 30)
""" + fixture[offset:]
    fixture = fixture.replace('            client.wait(timeout=30)', """            wait(lambda: (CLIENT / 'plain-result.json').exists(), observer, 20)
            plain = json.loads((CLIENT / 'plain-result.json').read_text())
            if plain.get('ok') is not True:
                raise AssertionError('plain Minecraft observer did not receive readable native messages')
            result['plain_client_without_mod'] = 'passed'
            client.wait(timeout=30)""")
    fixture = fixture.replace('for child in (client, guardian, screen):', 'for child in (observer, client, guardian, screen):')
    (inputs / 'run_gl_fixture.py').write_text(fixture)
    driver = (OLD / 'run_gl_docker.py').read_text()
    driver = driver.replace("ROOT = BASE / 'gl-profiles-20261019'", "ROOT = BASE / 'codex-native-20261022'")
    start = driver.index('    shared = BASE /')
    end = driver.index("    for name in ('wavechat-server.w4ve'", start)
    driver = driver[:start] + driver[end:]
    driver = driver.replace("(BASE / 'fabric-20261014/jre-21', '/qa/jre', True)):",
        "(BASE / 'fabric-20261014/jre-21', '/qa/jre', True),\n"
        "            (BASE / 'bridge-hub-live-20261016/node', '/qa/node', True),\n"
        "            (BASE / 'bridge-hub-live-20261016/tools/node-dist/node-v22.23.3-linux-x64', '/qa-node', True)):")
    (ROOT / 'run_gl_docker.py').write_text(driver)


def main():
    if ROOT.resolve() != ROOT or not ROOT.is_dir() or (ROOT / 'inputs').exists():
        raise ValueError('refuses a non-new QA root')
    shutil.copytree(OLD / 'inputs', ROOT / 'inputs')
    inputs = ROOT / 'inputs'
    refresh()
    # Fresh self-signed QA identity and trust store. No network/service credentials.
    for name in ('qa-tls.key', 'qa-tls.crt', 'qa-trust.p12'):
        (inputs / name).unlink()
    subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-sha256', '-nodes', '-days', '2',
                    '-keyout', str(inputs / 'qa-tls.key'), '-out', str(inputs / 'qa-tls.crt'),
                    '-subj', '/CN=localhost', '-addext', 'subjectAltName=DNS:localhost,IP:127.0.0.1'],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run([str(BASE / 'fabric-20261014/jre-21/bin/keytool'), '-importcert', '-noprompt', '-alias', 'qa',
                    '-file', str(inputs / 'qa-tls.crt'), '-keystore', str(inputs / 'qa-trust.p12'),
                    '-storetype', 'PKCS12', '-storepass', 'fixture-only'], check=True, capture_output=True)
    for path in inputs.rglob('*'):
        if path.is_file(): path.chmod(0o644)
    print('Prepared new isolated normal-chat fixture; no production mounts or services', flush=True)


if __name__ == '__main__':
    if sys.argv[1:] == ['--refresh']:
        refresh()
    else:
        main()
