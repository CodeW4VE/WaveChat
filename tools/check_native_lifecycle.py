"""Compile and exercise the Minecraft-independent native lifecycle and cache."""
import argparse
from pathlib import Path
import subprocess
import tempfile
import os

ROOT = Path(__file__).resolve().parents[1]


def check(args):
    with tempfile.TemporaryDirectory(prefix='wavechat-lifecycle-') as directory:
        classes = Path(directory) / 'classes'
        base = ROOT / 'src/client/java/xyz/w4ve/wavemotes/client'
        sources = [base / 'hub/Hub.java', base / 'hub/NativeConnection.java', base / 'hub/NativeLifecycle.java', base / 'chat/NativeTimeline.java', base / 'chat/NativeHistory.java',
                   *[ROOT / 'src/main/java/xyz/w4ve/wavemotes/server' / (name + '.java')
                     for name in ('NativeHttp', 'NativeMessage', 'NativeProvenance')], ROOT / 'tools/NativeLifecycleCheck.java']
        subprocess.run([str(args.java_home / 'bin/javac'), '-cp', str(args.gson), '-d', str(classes),
                        *map(str, sources)], check=True, timeout=30)
        subprocess.run([str(args.java_home / 'bin/java'), '-cp', str(classes) + os.pathsep + str(args.gson),
                        'NativeLifecycleCheck'], check=True, timeout=15)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--gson', type=Path, required=True)
    check(parser.parse_args())
