"""The prebuilt game (tools/prebuilt_game.py) for a phone, built on a computer.

Mods are compiled on the phone, by Rust's own compiler for Linux with musl: Android's kernel runs it, given musl's
loader. So the libraries mods link are Android's, while the proc-macro libraries, which that compiler loads, are musl's.
Cargo builds the macros for this computer; `rustc_wrapper.py` compiles each host library a second time for the phone.

rustc records in each crate the hash of every crate it was built with, and a macro's hash depends on the system it was
built for. `stamp` gives the phone's copy the hash of this computer's, which is the one the game's crates name.
"""

import os
import re
import subprocess
from pathlib import Path

HOSTS = {"aarch64-linux-android": "aarch64-unknown-linux-musl", "x86_64-linux-android": "x86_64-unknown-linux-musl"}
WRAPPER = Path(__file__).with_name("rustc_wrapper.py")
# Read by the wrapper: the phone's compiler host, the folder for what is built for it, and musl's libraries.
HOST, OUT, LIBRARIES = "HORIZON_PHONE_HOST", "HORIZON_PHONE_OUT", "HORIZON_PHONE_LIBRARIES"


def environment(target: str, out: Path) -> dict[str, str]:
    """What cargo needs so that every host library is also built for the phone's compiler, into `out`."""
    out.mkdir(parents=True, exist_ok=True)
    return {"RUSTC_WRAPPER": str(WRAPPER), HOST: HOSTS[target], OUT: str(out)}


def crate_hash(library: Path) -> bytes:
    said = subprocess.run(["rustc", "-Zls=root", str(library)], env={**os.environ, "RUSTC_BOOTSTRAP": "1"},
                          check=True, capture_output=True, text=True).stdout
    found = re.search(r"^hash ([0-9a-f]{32}) ", said, re.MULTILINE)
    if not found:
        raise ValueError(f"rustc names no hash for {library}")
    return bytes.fromhex(found[1])


def stamp(computers: Path, phones: Path, out: Path) -> None:
    """Writes `phones` to `out` with the crate hash of `computers`: the same macro, built from the same source."""
    ours, theirs = crate_hash(computers)[::-1], crate_hash(phones)[::-1]
    data = phones.read_bytes()
    if data.count(theirs) != 1:
        raise ValueError(f"{phones} holds its hash {data.count(theirs)} times, not once")
    out.write_bytes(data.replace(theirs, ours))
    out.chmod(0o755)
    if crate_hash(out)[::-1] != ours:
        raise ValueError(f"{out} did not take the hash of {computers}")
