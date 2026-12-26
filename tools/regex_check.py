#!/usr/bin/env python3
"""Compiles every regular expression in the app with ICU, the engine Android uses.

    python3 tools/regex_check.py

The unit tests run on the computer's Java, whose engine forgives what Android's refuses (a bare "}" above all):
such a pattern passes every test and crashes on the phone. This reads the Regex("...") and Pattern.compile("...")
literals in the Kotlin sources, puts in the constants they are built from, and compiles each one for real.
A pattern with something only known at run time in it is listed as skipped. Exits with 1 when one is refused.
"""
import ctypes
import ctypes.util
import glob
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = next(p for p in (os.path.join(ROOT, "app/src/main/java"), os.path.join(ROOT, "src/main/kotlin")) if os.path.isdir(p))

path = next(iter(sorted(glob.glob("/usr/lib/libicui18n.so.*") + glob.glob("/usr/lib/*/libicui18n.so.*"))), None) or ctypes.util.find_library("icui18n")
if not path:
    sys.exit("ICU is not installed (package icu)")
icu = ctypes.CDLL(path)
ver = re.search(r"\.so\.(\d+)", os.path.realpath(path)).group(1)
uopen, uclose = getattr(icu, "uregex_open_" + ver), getattr(icu, "uregex_close_" + ver)
uopen.restype = ctypes.c_void_p
uclose.argtypes = [ctypes.c_void_p]


def refused(pattern):
    """None when ICU takes the pattern, else the number of its error."""
    data = pattern.encode("utf-16-le")
    err = ctypes.c_int(0)
    r = uopen(ctypes.c_char_p(data + b"\0\0"), len(data) // 2, 0, None, ctypes.byref(err))
    if r:
        uclose(ctypes.c_void_p(r))
    return err.value if err.value > 0 else None


LIT = re.compile(r'"""(.*?)"""|"((?:\\.|[^"\\\n])*)"', re.S)
ESC = {"n": "\n", "t": "\t", "r": "\r", "b": "\b", '"': '"', "'": "'", "\\": "\\", "$": "\0"}


def value(raw, text, consts):
    if not raw:
        text = re.sub(r"\\(u[0-9a-fA-F]{4}|.)", lambda m: chr(int(m[1][1:], 16)) if m[1][0] == "u" and len(m[1]) == 5 else ESC.get(m[1], m[1]), text)
    text = text.replace("${'$'}", "\0")
    text = re.sub(r"\$\{?([A-Za-z_]\w*)\}?", lambda m: consts.get(m[1], m[0] + "\1"), text)
    return text.replace("\0", "$")


def main():
    bad, seen, skipped = [], 0, []
    for f in sorted(glob.glob(SRC + "/**/*.kt", recursive=True)):
        code = open(f).read()
        consts = {}
        for m in re.finditer(r'(?:const )?val (\w+)(?:: String)? = (?="")?', code):
            l = LIT.match(code, m.end())
            if l:
                consts[m[1]] = value(l[1] is not None, l[1] if l[1] is not None else l[2], consts)
        for m in re.finditer(r'(?:\bRegex|Pattern\.compile)\(\s*', code):
            at, parts = m.end(), []
            while True:
                l = LIT.match(code, at)
                if not l:
                    break
                parts.append(value(l[1] is not None, l[1] if l[1] is not None else l[2], consts))
                nxt = re.compile(r"\s*\+\s*").match(code, l.end())
                at = nxt.end() if nxt else l.end()
                if not nxt:
                    break
            line = "%s:%d" % (os.path.relpath(f, ROOT), code.count("\n", 0, m.start()) + 1)
            p = "".join(parts)
            if not parts or "\1" in p or re.compile(r"\s*\+").match(code, at):
                skipped.append(line)
                continue
            seen += 1
            e = refused(p)
            if e:
                bad.append((line, e, p))
    print("%d patterns, %d refused by Android's engine, %d skipped" % (seen, len(bad), len(skipped)))
    for line, e, p in bad:
        print("  %s  error %d  %s" % (line, e, p.replace("\n", "\\n")[:200]))
    if "-v" in sys.argv:
        print("skipped: " + ", ".join(skipped))
    return 1 if bad else 0


if __name__ == "__main__":
    assert refused("a{1,2}") is None and refused("${[^}]*}") and refused("(")
    sys.exit(main())
