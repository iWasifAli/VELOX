#!/usr/bin/env python3
"""Review the Git index, including partially staged files, without uploading code."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'graphify-out'


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT, text=True).strip()


def check_handoff(parent, tree):
    """Check the frozen snapshot, including removed files and both sides of a rename."""
    def checkpoint(ref):
        entry = git('ls-tree', ref, '--', 'handoff.md').split()
        if entry and entry[0] in ('100644', '100755'):
            return entry[2]

    paths = (git('ls-tree', '-rz', '--name-only', tree) if parent == 'initial' else
             git('diff', '--no-renames', '--name-only', '-z', parent, tree, '--')).split('\0')
    roots = ('android/', 'web/', 'backend/', 'assets/', 'contracts/', 'tools/', '.github/workflows/', '.githooks/')
    if not any(p.startswith(roots) and not p.endswith('.md') for p in paths):
        return
    blob = checkpoint(tree)
    if not blob or (parent != 'initial' and blob == checkpoint(parent)) or not git('cat-file', 'blob', blob):
        raise SystemExit('Update and stage handoff.md with the implementation, test results and next step.')


def matches(path, value):
    if path.is_symlink() or path.parent.is_symlink() or OUT.is_symlink() or not path.is_file():
        return False
    return path.read_bytes() == value.encode("utf-8")


def replace(path, *, text=None, source=None):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as tmp:
        pending = Path(tmp.name)
        try:
            if source is None:
                tmp.write(text.encode("utf-8"))
            else:
                if not source.is_file() or source.is_symlink():
                    raise SystemExit("Missing or invalid Graphify output.")
                with source.open("rb") as src:
                    shutil.copyfileobj(src, tmp)
            tmp.close()
            os.replace(pending, path)
        finally:
            pending.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--approve', metavar='TREE', help='confirm completed Graphify and Ponytail review')
    mode.add_argument('--check', action='store_true', help='verify the review before commit')
    mode.add_argument('--pass', dest='review', nargs=2, metavar=('COMMIT', 'PASS'),
                      help='independent reviewer only, record a clean pass on an exact commit')
    args = parser.parse_args()
    if OUT.is_symlink() or (OUT / "passes").is_symlink():
        raise SystemExit("Use local review directories, not symbolic links.")
    if args.review:
        rev, step = args.review
        commit = git('rev-parse', '--verify', '--end-of-options', rev + '^{commit}')
        passes = OUT / 'passes'
        passes.mkdir(parents=True, exist_ok=True)
        if step not in ('1', '2') or step == '2' and not matches(passes / (commit + '.1'), commit):
            raise SystemExit('Record an independent first pass before the second pass.')
        replace(passes / (commit + '.' + step), text=commit)
        print('Recorded independent review pass', step, 'for', commit)
        return
    tree = git('write-tree')
    parent = git('rev-list', '-1', 'HEAD') if subprocess.call(
        ['git', 'rev-parse', '--verify', '--quiet', 'HEAD'], cwd=ROOT, stdout=subprocess.DEVNULL
    ) == 0 else 'initial'
    check_handoff(parent, tree)
    stamp = parent + ' ' + tree
    mapped, reviewed = OUT / 'mapped', OUT / 'reviewed'
    if args.check or args.approve:
        receipt = reviewed if args.check else mapped
        if (not matches(receipt, stamp) or (OUT / 'graph.json').is_symlink()
                or not (OUT / 'graph.json').is_file() or (args.approve and args.approve != tree)):
            raise SystemExit('Staged changes require Graphify and Ponytail review. Run python3 tools/review.py and follow AGENTS.md.')
        if args.approve:
            replace(reviewed, text=stamp)
        print('Graphify and Ponytail review recorded for', tree)
        return

    OUT.mkdir(exist_ok=True)
    reviewed.unlink(missing_ok=True)
    mapped.unlink(missing_ok=True)
    binary = ROOT / '.venv/bin/graphify'
    if not binary.is_file():
        raise SystemExit('Run tools/setup-review first.')
    with tempfile.TemporaryDirectory() as folder:
        snapshot = Path(folder) / 'source'
        snapshot.mkdir()
        frozen = dict(os.environ, GIT_INDEX_FILE=str(Path(folder) / 'index'))
        subprocess.run(['git', 'read-tree', tree], check=True, cwd=ROOT, env=frozen)
        subprocess.run(['git', 'checkout-index', '--all', '--prefix=' + str(snapshot) + '/'],
                       check=True, cwd=ROOT, env=frozen)
        if (snapshot / 'graphify-out').exists() or (snapshot / 'graphify-out').is_symlink():
            raise SystemExit('Remove staged Graphify output before review.')
        subprocess.run([binary, 'update', '.', '--force'], check=True, cwd=snapshot)
        if git('write-tree') != tree:
            raise SystemExit('Index changed while building the graph. Run review again.')
        for name in ['graph.json', 'GRAPH_REPORT.md']:
            replace(OUT / name, source=snapshot / 'graphify-out' / name)
    replace(OUT / '.graphify_python', text=str(ROOT / '.venv/bin/python'))
    replace(mapped, text=stamp)
    print('Review graphify-out/GRAPH_REPORT.md and the staged diff using Ponytail. See AGENTS.md.')
    print('After review and tests, confirm with python3 tools/review.py --approve', tree)


if __name__ == '__main__':
    try:
        main()
    except subprocess.CalledProcessError as error:
        raise SystemExit(f'Review stopped because {Path(error.cmd[0]).name} exited with status {error.returncode}.') from None
    except OSError as error:
        raise SystemExit(f'Review failed: {error}') from None
