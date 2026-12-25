"""Host runner, limited to this new disposable QA root. No production mounts."""
import argparse
import os
from pathlib import Path
import subprocess

BASE = Path("/opt/w4ve-portability-qa-20261013")
ROOT = BASE / "codex-b-emotes-20261022-0218"


def main(mode, label):
    if mode not in ("before", "after") or not label.isalnum():
        raise ValueError("invalid QA run")
    work = ROOT / ("gl-" + mode + "-" + label)
    work.mkdir(mode=0o700)
    os.chown(work, 65534, 65534)
    command = ["docker", "run", "--rm", "--name", "codex-b-emotes-gl-" + mode + "-" + label,
        "--network", "none", "--user", "65534:65534", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
        "--read-only", "--tmpfs", "/tmp:rw,exec,nosuid,size=512m", "--memory", "2g", "--cpus", "2",
        "--pids-limit", "256", "--hostname", "w4ve-emote-qa", "--add-host", "w4ve-emote-qa:127.0.0.1",
        "--env", "W4VE_EMOTE_QA_MODE=" + mode, "--workdir", "/qa"]
    for source, target, ro in ((work, "/qa", False), (ROOT / "gl-inputs", "/qa-inputs", True),
            (BASE / "gl-client-20261016/inputs", "/qa-old-inputs", True),
            (BASE / "gl-client-20261016/client-inputs", "/qa-client-inputs", True),
            (BASE / "fabric-20261014/jre-21", "/qa-jre", True)):
        command += ["--mount", "type=bind,source=%s,target=%s%s" % (source, target, ",readonly" if ro else "")]
    command += ["w4ve-gl-qa:20261016", "python", "/qa-inputs/run_fixture.py"]
    result = subprocess.run(command, capture_output=True, text=True, timeout=240)
    (work / "driver.log").write_text(result.stdout + result.stderr)
    print(result.stdout + result.stderr)
    raise SystemExit(result.returncode)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("before", "after"))
    parser.add_argument("label")
    args = parser.parse_args()
    main(args.mode, args.label)
