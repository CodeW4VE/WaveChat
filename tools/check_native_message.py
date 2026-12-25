"""Compile and validate native message provenance without Minecraft or GL."""
import argparse
from pathlib import Path
import subprocess
import tempfile
import os

ROOT = Path(__file__).resolve().parents[1]


def check(args):
    with tempfile.TemporaryDirectory(prefix='wavechat-message-') as directory:
        classes = Path(directory) / 'classes'
        base = ROOT / 'src/main/java/xyz/w4ve/wavemotes/server'
        sources = [base / 'NativeMessage.java', base / 'NativeProvenance.java', base / 'NativeEnvelope.java', ROOT / 'tools/NativeMessageCheck.java',
                   ROOT / 'src/client/java/xyz/w4ve/wavemotes/client/chat/NativeTimeline.java', ROOT / 'tools/NativeTimelineCheck.java',
                   ROOT / 'src/client/java/xyz/w4ve/wavemotes/client/chat/NativeHistory.java', ROOT / 'tools/NativeHistoryCheck.java']
        subprocess.run([str(args.java_home / 'bin/javac'), '-cp', str(args.gson), '-d', str(classes),
                        *map(str, sources)], check=True, timeout=30)
        subprocess.run([str(args.java_home / 'bin/java'), '-cp', str(classes) + os.pathsep + str(args.gson),
                        'NativeMessageCheck'], check=True, timeout=15)
        subprocess.run([str(args.java_home / 'bin/java'), '-cp', str(classes) + os.pathsep + str(args.gson),
                        'NativeTimelineCheck'], check=True, timeout=15)
        subprocess.run([str(args.java_home / 'bin/java'), '-cp', str(classes) + os.pathsep + str(args.gson),
                        'NativeHistoryCheck'], check=True, timeout=15)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--gson', type=Path, required=True)
    check(parser.parse_args())
