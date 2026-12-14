"""Run one external kill/relaunch check against the already installed offline TEST-03 APKs."""
import argparse
import re
import subprocess
import uuid

APP = "com.spendtrack.app.cloud"
RUNNER = APP + ".test/androidx.test.runner.AndroidJUnitRunner"
TEST = "com.spendtrack.app.data.reliability.RoomRestartTest#committedGraphSurvivesRestart"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Owner-designated disposable test installation only")
    parser.add_argument("boundary", choices=[
        "receipt-interrupt", "receipt-commit", "receipt-reversed",
        "interrupt", "commit", "carry-current-cash", "carry-current-allocation",
        "carry-legacy-cash", "carry-legacy-allocation",
        "carry-current-commit", "carry-current-reversed", "carry-legacy-commit", "carry-legacy-reversed",
    ])
    args = parser.parse_args()
    token = str(uuid.uuid4())
    shell = ["adb", "-s", args.serial, "shell"]
    instrument = shell + ["am", "instrument", "-w", "-r", "-e", "class", TEST,
                          "-e", "test03token", token, "-e", "test03phase"]

    def pid():
        result = subprocess.run(shell + ["pidof", APP], text=True, capture_output=True, timeout=10)
        if result.returncode not in (0, 1) or result.stderr:
            raise RuntimeError(result)
        return result.stdout.strip()

    def log(line):
        print(line, flush=True)

    launch = instrument + [args.boundary, RUNNER]
    log(" ".join(launch))
    with subprocess.Popen(launch, stdout=subprocess.PIPE, text=True) as proc:
        for line in proc.stdout:
            log(line.rstrip())
            match = re.fullmatch(rf"INSTRUMENTATION_STATUS: test03={args.boundary} {token} (\d+) ([a-f0-9]{{64}})",
                                 line.strip())
            if match:
                old, digest = match.groups()
                if pid() != old:
                    raise RuntimeError("Barrier PID mismatch")
                stop = shell + ["am", "force-stop", "--user", "0", APP]
                log(" ".join(stop))
                subprocess.run(stop, check=True, timeout=15)
                output, _ = proc.communicate(timeout=20)
                log(output)
                if pid():
                    raise RuntimeError("Target still running")
                log(f"PID {old} gone, interrupted runner exit {proc.returncode}")
                break
        else:
            raise RuntimeError("No matching barrier, refusing to stop the package")

    verify = instrument + ["verify", "-e", "test03boundary", args.boundary, "-e", "test03pid", old,
                           "-e", "test03digest", digest, RUNNER]
    log(" ".join(verify))
    output = subprocess.check_output(verify, text=True, timeout=120)
    log(output)
    result = re.search(rf"INSTRUMENTATION_STATUS: test03=verified {token} (\d+) {digest}", output)
    if not result or result[1] == old or "OK (1 test)" not in output:
        raise RuntimeError("Relaunch, snapshot or assertions failed")
    log(f"PASS {args.boundary} PID {old} -> {result[1]}, SHA-256 {digest}")


if __name__ == "__main__":
    main()
