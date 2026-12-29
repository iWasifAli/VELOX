#!/usr/bin/env python3
"""Review the Git index, including partially staged files, without uploading code."""
from pathlib import Path
import argparse
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'graphify-out'


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT, text=True).strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--approve', metavar='TREE', help='confirm completed Graphify and Ponytail review')
    mode.add_argument('--check', action='store_true', help='verify the review before commit')
    mode.add_argument('--pass', dest='review', nargs=2, metavar=('COMMIT', 'PASS'),
                      help='independent reviewer only, record a clean pass on an exact commit')
    args = parser.parse_args()
    if args.review:
        rev, step = args.review
        commit = git('rev-parse', '--verify', '--end-of-options', rev + '^{commit}')
        passes = OUT / 'passes'
        passes.mkdir(parents=True, exist_ok=True)
        if step not in ('1', '2') or step == '2' and not (passes / (commit + '.1')).exists():
            raise SystemExit('Record an independent first pass before the second pass.')
        (passes / (commit + '.' + step)).write_text(commit)
        print('Recorded independent review pass', step, 'for', commit)
        return
    tree = git('write-tree')
    parent = git('rev-list', '-1', 'HEAD') if subprocess.call(
        ['git', 'rev-parse', '--verify', '--quiet', 'HEAD'], cwd=ROOT, stdout=subprocess.DEVNULL
    ) == 0 else 'initial'
    stamp = parent + ' ' + tree
    mapped, reviewed = OUT / 'mapped', OUT / 'reviewed'
    if args.check or args.approve:
        receipt = reviewed if args.check else mapped
        if (not receipt.exists() or receipt.read_text() != stamp
                or not (OUT / 'graph.json').is_file() or (args.approve and args.approve != tree)):
            raise SystemExit('Staged changes require Graphify and Ponytail review. Run python3 tools/review.py and follow AGENTS.md.')
        if args.approve:
            reviewed.write_text(stamp)
        print('Graphify and Ponytail review recorded for', tree)
        return

    OUT.mkdir(exist_ok=True)
    reviewed.unlink(missing_ok=True)
    mapped.unlink(missing_ok=True)
    binary = ROOT / '.venv/bin/graphify'
    if not binary.is_file():
        raise SystemExit('Run tools/setup-review first.')
    with tempfile.TemporaryDirectory() as folder:
        snapshot = Path(folder)
        git('checkout-index', '--all', '--prefix=' + str(snapshot) + '/')
        subprocess.run([binary, 'update', '.', '--force'], check=True, cwd=snapshot)
        for name in ['graph.json', 'GRAPH_REPORT.md']:
            shutil.copyfile(snapshot / 'graphify-out' / name, OUT / name)
    (OUT / '.graphify_python').write_text(str(ROOT / '.venv/bin/python'))
    mapped.write_text(stamp)
    print('Review graphify-out/GRAPH_REPORT.md and the staged diff using Ponytail. See AGENTS.md.')
    print('After review and tests, confirm with python3 tools/review.py --approve', tree)


if __name__ == '__main__':
    main()
