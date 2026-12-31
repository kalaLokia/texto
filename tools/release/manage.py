"""Local stable release preparation. Run from the repository root."""
import argparse
import sys

sys.dont_write_bytecode = True
from prepare import review


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for action in ("prepare", "check"):
        commands.add_parser(action).add_argument("record")
    for action in ("rehearse", "resume"):
        sub = commands.add_parser(action)
        sub.add_argument("--state-dir", required=True)
        if action == "rehearse":
            sub.add_argument("--revision", required=True)
            sub.add_argument("--manual", nargs=2, metavar=("UNSIGNED", "VERIFY"))
        else:
            sub.add_argument("--reconcile")
    args = parser.parse_args()
    try:
        if args.command in ("rehearse", "resume"):
            from coordinator import coordinate
            from hosted import GitHub
            coordinate(args.state_dir, GitHub(), getattr(args, "revision", None),
                       getattr(args, "reconcile", None), manual=getattr(args, "manual", None))
        else:
            review(args.record, args.command == "prepare")
    except (ValueError, OSError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
