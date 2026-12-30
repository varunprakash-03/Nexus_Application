"""Operator-only registration. No network destination is accepted over HTTP or MCP."""
import argparse

import psycopg
from pydantic import TypeAdapter

from applications import Endpoint, Name, enable, register
from history import connect, DDL


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["register", "pause", "resume"])
    parser.add_argument("application")
    parser.add_argument("--port", type=int)
    parser.add_argument("--path", default="/health")
    args = parser.parse_args()
    try:
        name = TypeAdapter(Name).validate_python(args.application)
        with connect() as db:
            db.execute(DDL)
            if args.action == "register":
                register(db, Endpoint(name=name, port=args.port, path=args.path))
            else:
                enable(db, name, args.action == "resume")
    except (ValueError, OSError, psycopg.Error):
        parser.error("Check the history store, unique application name, loopback port and health path.")
    print("Application configuration saved:", name, args.action)


if __name__ == "__main__":
    main()
