"""Run the real native discovery/lifecycle implementations without Minecraft or network."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--gson', type=Path, required=True)
    args = parser.parse_args()
    client = ROOT / 'src/client/java/xyz/w4ve/wavemotes/client'
    server = ROOT / 'src/main/java/xyz/w4ve/wavemotes/server'
    sources = [client / name for name in ('hub/Hub.java', 'hub/NativeConnection.java', 'hub/NativeLifecycle.java',
                                         'chat/NativeTimeline.java', 'chat/NativeHistory.java')]
    sources += [server / (name + '.java') for name in ('NativeHttp', 'NativeMessage', 'NativeProvenance')]
    sources += [ROOT / 'tools' / (name + '.java') for name in ('NativeServicesCheck', 'NativeLifecycleCheck')]
    with tempfile.TemporaryDirectory(prefix='wavechat-services-') as scratch:
        subprocess.run([str(args.java_home / 'bin/javac'), '-encoding', 'UTF-8', '-cp', str(args.gson),
                        '-d', scratch, *map(str, sources)], check=True, timeout=30)
        for check in ('NativeServicesCheck', 'NativeLifecycleCheck'):
            subprocess.run([str(args.java_home / 'bin/java'), '-cp', scratch + os.pathsep + str(args.gson), check],
                           check=True, timeout=20)


if __name__ == '__main__':
    main()
