"""Pulls the confirmed-findings list out of a Workflow task output file.

Written as a file rather than a heredoc because the shell here mangles the
backslashes a JSON-string regex needs.
"""
import json
import sys


def main(path):
    text = open(path, encoding="utf-8", errors="replace").read()
    start = text.find('{"confirmed"')
    if start < 0:
        print("no confirmed block")
        return
    decoder = json.JSONDecoder()
    try:
        data, _ = decoder.raw_decode(text[start:])
    except ValueError as error:
        print("truncated json:", error)
        return
    for finding in data.get("confirmed", []):
        print("[%s/%s] %s" % (finding["kind"], finding["severity"], finding["title"]))
        print("    %s:%s" % (finding["file"].split("/")[-1], finding["line"]))
        print("    %s" % finding["summary"][:300])
    print("confirmed:", len(data.get("confirmed", [])),
          "rejected:", len(data.get("rejected", [])))


if __name__ == "__main__":
    main(sys.argv[1])
