"""A VPN for the checks (vpn-app/): built here with what the SDK of this machine has, put on the emulator, turned on and off, and asked whom it went to for the app."""
import os
import pathlib
import re
import subprocess
import tempfile
import time

from device import PKG, adb, now, say, sh, until

NAME = "mapsand.test.vpn"

def build(folder):
    """The app of the VPN, signed with a key that is gone with this machine. Its path."""
    source, sdk = pathlib.Path(__file__).parent / "vpn-app", pathlib.Path(os.environ["ANDROID_HOME"])
    def newest(where):
        numbered = [p for p in (sdk / where).iterdir() if re.search(r"\d+(\.\d+)*$", p.name)]
        return max(numbered, key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])
    tools, android = newest("build-tools"), newest("platforms") / "android.jar"
    def do(*words):
        done = subprocess.run([str(w) for w in words], capture_output=True, text=True, timeout=300, cwd=folder)
        if done.returncode:
            raise RuntimeError(f"{words[0]}: {done.stdout[-1500:]}{done.stderr[-1500:]}")
    folder = pathlib.Path(folder)
    do("javac", "-source", "11", "-target", "11", "-classpath", android, "-d", folder / "classes", source / "Vpn.java")
    do(tools / "d8", "--lib", android, "--min-api", "26", "--output", folder, *sorted((folder / "classes").rglob("*.class")))
    do(tools / "aapt2", "link", "-o", folder / "raw.apk", "-I", android, "--manifest", source / "AndroidManifest.xml", "--min-sdk-version", "26", "--target-sdk-version", "28")
    do("zip", "-q", "raw.apk", "classes.dex")
    do(tools / "zipalign", "-f", "4", "raw.apk", "vpn.apk")
    do("keytool", "-genkeypair", "-keystore", "key", "-storepass", "only-here", "-keypass", "only-here", "-alias", "test", "-keyalg", "RSA", "-dname", "CN=Test", "-validity", "30")
    do(tools / "apksigner", "sign", "--ks", "key", "--ks-pass", "pass:only-here", "vpn.apk")
    return folder / "vpn.apk"

class TestVpn:
    """The VPN of the checks, for the app alone. [is_there]: it could be put on the emulator."""

    def __init__(self):
        self.is_there = False
        self.since = now()
        try:
            with tempfile.TemporaryDirectory() as folder:
                put = adb("install", "-r", "-g", str(build(folder)))
            # As if somebody had tapped OK on Android's question
            allowed = sh(f"appops set {NAME} ACTIVATE_VPN allow 2>&1").strip()
            self.is_there = NAME in sh("pm list packages " + NAME)
            say("the VPN of the checks:", str(put)[-100:].strip(), allowed)
        except Exception as e:
            say("no VPN of the checks:", str(e)[-600:])

    def start(self, routes="0.0.0.0/0", names=True):
        """Turns it on. Whether the phone then goes by it."""
        self.since = now()
        time.sleep(1)
        said = sh(f"am start-foreground-service -n {NAME}/.Vpn --es app {PKG} --es routes {routes} --ez names {str(names).lower()} 2>&1").strip()
        there = until(lambda: "10.9.0.2" in sh("ip -4 addr"), 20)
        if not there:
            say("the VPN does not begin:", said[-300:], sh(f"logcat -d -v brief -T '{self.since}' 'TestVpn:V' 'AndroidRuntime:E' '*:S'")[-1200:])
        return bool(there)

    def stop(self):
        """Whether it is gone then."""
        sh(f"am start-foreground-service -n {NAME}/.Vpn --ez end true 2>&1")
        return bool(until(lambda: "10.9.0.2" not in sh("ip -4 addr"), 20))

    def heard(self, words):
        lines = sh(f"logcat -d -v brief -T '{self.since}' 'TestVpn:V' '*:S'").splitlines()
        return sorted({m[1] for m in (re.search(rf": {words} (\S+)", line) for line in lines) if m})

    def servers(self):
        """Where it went for the app since it was turned on, as "address:port"."""
        return self.heard("to")

    def names(self):
        """And which names it looked up."""
        return self.heard("looks up")

    def leave(self):
        """Takes it off the emulator."""
        self.stop()
        adb("uninstall", NAME)
