"""Network-none synthetic emote graphics fixture; requires mounted QA inputs."""
import functools
import http.server
import json
import os
from pathlib import Path
import shutil
import subprocess
import threading
import time

ROOT = Path("/qa")
CLIENT = ROOT / "client"
INPUTS = Path("/qa-inputs")


def main():
    mode = os.environ["W4VE_EMOTE_QA_MODE"]
    if mode not in ("before", "after") or CLIENT.exists():
        raise ValueError("fresh isolated QA directory required")
    (CLIENT / "mods").mkdir(parents=True)
    (CLIENT / "config").mkdir()
    for source, name in ((INPUTS / ("wavechat-" + mode + ".jar"), "wavechat.jar"),
                         (INPUTS / "emote-qa.jar", "emote-qa.jar"),
                         (Path("/qa-old-inputs/fabric-api.jar"), "fabric-api.jar")):
        shutil.copyfile(source, CLIENT / "mods" / name)
    (CLIENT / "config/wavechat.json").write_text(json.dumps({
        "dynamicEmotesEnabled": True, "animatedEmotesEnabled": True,
        "mediaBaseUrl": "", "updateUrl": "", "musicBaseUrl": ""}))
    (CLIENT / "options.txt").write_text(
        "renderDistance:2\nsimulationDistance:2\nmaxFps:30\nguiScale:2\ngraphicsMode:0\n"
        "soundCategory_master:0.0\nnarrator:0\nonboardAccessibility:false\npauseOnLostFocus:false\n")
    shutil.copytree(INPUTS / "fixtures", ROOT / "fixtures")
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=ROOT / "fixtures")
    httpd = http.server.ThreadingHTTPServer(("127.0.0.1", 8147), handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    manifest = json.loads(Path("/qa-old-inputs/client-inputs.json").read_text())
    original = Path("/opt/w4ve-portability-qa-20261013/gl-client-20261016/client-inputs")
    jars = ["/qa-client-inputs/client.jar"] + [str(Path("/qa-client-inputs") / Path(item).relative_to(original))
                                            for item in manifest["libraries"]]
    jars += [str(p) for p in Path("/qa-old-inputs/fabric-libraries").rglob("*.jar")]
    args = ["/qa-jre/bin/java", "-XX:ActiveProcessorCount=2", "-Xms128m", "-Xmx1g", "-Duser.home=/tmp",
            "-cp", ":".join(jars), "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "--gameDir", str(CLIENT), "--assetsDir", "/qa-client-inputs/assets", "--assetIndex", "17",
            "--username", "EmoteQA", "--uuid", "11111111222233334444555555555555", "--accessToken", "0",
            "--userType", "legacy", "--version", "1.21", "--versionType", "release", "--width", "1280", "--height", "720"]
    with (ROOT / "xvfb.log").open("w") as screen_log, (ROOT / "client.log").open("w") as client_log:
        screen = subprocess.Popen(["Xvfb", ":99", "-screen", "0", "1280x720x24", "-nolisten", "tcp"],
                                  stdout=screen_log, stderr=screen_log)
        client = None
        try:
            time.sleep(.5)
            client = subprocess.Popen(args, cwd=CLIENT, env={**os.environ, "DISPLAY": ":99",
                "LIBGL_ALWAYS_SOFTWARE": "true", "MESA_SHADER_CACHE_DIR": "/tmp/mesa"}, stdout=client_log, stderr=client_log)
            code = client.wait(timeout=210)
            result = json.loads((CLIENT / "result.json").read_text())
            print(json.dumps(result, indent=2), flush=True)
            if code or not result["ok"]:
                raise AssertionError("graphics fixture failed")
        finally:
            httpd.shutdown()
            for child in (client, screen):
                if child is not None and child.poll() is None:
                    child.terminate()
                    child.wait(timeout=15)


if __name__ == "__main__":
    main()
