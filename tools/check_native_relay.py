"""Compile and exercise native relay failure windows without Minecraft or GL."""
import argparse
from pathlib import Path
import subprocess
import tempfile
import os

ROOT = Path(__file__).resolve().parents[1]


def check(args):
    with tempfile.TemporaryDirectory(prefix='wavechat-relay-') as directory:
        work = Path(directory)
        base = ROOT / 'src/main/java/xyz/w4ve/wavemotes/server'
        names = ['NativeRelay', 'NativeDispatchJournal', 'NativeTransport', 'NativeMessage',
                 'NativeProvenance', 'NativeHttp', 'IdentityBinding', 'IdentityProof']
        sources = [base / (name + '.java') for name in names] + [ROOT / 'tools/NativeRelayCheck.java']
        subprocess.run([str(args.java_home / 'bin/javac'), '--release', '21', '-cp', str(args.gson),
                        '-d', str(work / 'classes'), *map(str, sources)], check=True, timeout=30)
        subprocess.run([str(args.java_home / 'bin/java'), '-cp', str(work / 'classes') + os.pathsep + str(args.gson),
                        'NativeRelayCheck', str(work)], check=True, timeout=20)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--gson', type=Path, required=True)
    check(parser.parse_args())
