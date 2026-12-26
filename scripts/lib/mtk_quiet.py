#!/usr/bin/env python3
"""Show mtkclient's output without the messages it prints even when everything worked.

mtkclient 1.6.3 reports "Failed to dump partition …" in red after every partition it read correctly
(xflash readflash returns b"" on success, and the caller treats that as a failure), and a yellow
"Error on patching da1 version check" on every connection, and a "SEJ Legacy Hardware … Results may be
wrong" warning right before "Successfully wrote seccfg" when unlocking. Both showed on clocks whose backups verified
byte for byte, and they make a good backup look broken. The full output still goes to the log (tee before
this filter); whether a read worked is decided by our own check afterwards (verify_backup.py: every
partition present with the size from the GPT), not by these lines.

Usage: mtk … 2>&1 | tee log.txt | python3 -u scripts/lib/mtk_quiet.py
Keeps progress bars live: text ending in a carriage return is passed through at once.
"""
import os
import re
import sys

ANSI = re.compile(r"\x1b\[[0-9;]*m")
FALSE_ALARMS = ("Failed to dump partition", "Failed to dump sector", "Failed to dump all partitions",
                "Failed to dump some partitions", "Error on patching da1 version check",
                "SEJ Legacy Hardware seems not to be configured correctly",   # during a successful seccfg unlock
                "DeprecationWarning: pkg_resources", "__import__('pkg_resources')")
BARE_HEADER = re.compile(r"^[A-Za-z_]+$")   # "DA_handler" alone: the first line of a two-line error


def main():
    out = sys.stdout.buffer
    held = b""          # a bare header line, shown only if the next line isn't a false alarm
    buf = b""
    hidden = 0
    while True:
        chunk = os.read(sys.stdin.fileno(), 4096)
        if not chunk:
            break
        buf += chunk
        while True:
            cut = min((i for i in (buf.find(b"\n"), buf.find(b"\r")) if i >= 0), default=-1)
            if cut < 0:
                break
            piece, buf = buf[:cut + 1], buf[cut + 1:]
            if piece.endswith(b"\r"):           # progress bar: pass through as is
                out.write(held + piece); held = b""; out.flush(); continue
            text = ANSI.sub("", piece.decode("utf-8", "replace")).strip()
            if any(a in text for a in FALSE_ALARMS):
                hidden += 1; held = b""; continue
            if BARE_HEADER.match(text):
                out.write(held); held = piece; continue
            out.write(held + piece); held = b""; out.flush()
    out.write(held + buf)
    if hidden:
        out.write(f"({hidden} harmless mtkclient messages hidden; the full output is in the log)\n".encode())
    out.flush()


if __name__ == "__main__":
    main()
