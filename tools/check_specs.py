#!/usr/bin/env python3
"""Run the VELOX specification integrity checks using Python and Spec Kit's shell scripts."""
import json
import os
from pathlib import Path
import re
import subprocess
from collections import Counter

ROOT = Path(__file__).resolve().parents[1]
BASH = ROOT / '.specify/scripts/bash'
COUNTS = Counter()


def require(ok, error):
    if not ok:
        raise SystemExit(error)


def run(script, *args, **env):
    raw = subprocess.check_output([str(BASH / script), *args, '--json'],
                                  cwd=ROOT, env={**os.environ, **env}, text=True)
    return json.loads(raw)


def read(path):
    return path.read_text(encoding='utf-8')


def check_feature(path):
    doc = read(path)
    folder = path.parent
    selected = run('check-prerequisites.sh', '--paths-only',
                   SPECIFY_FEATURE_DIRECTORY=str(folder.relative_to(ROOT)))
    require(Path(selected['FEATURE_SPEC']).resolve() == path, f'Wrong feature for {path}')
    required = ['## User Scenarios & Testing', '### Edge Cases', '## Requirements',
                '### Functional Requirements', '### Key Entities', '## Success Criteria',
                '### Measurable Outcomes', '## Assumptions']
    positions = [doc.find(h) for h in required]
    require(min(positions) >= 0 and positions == sorted(positions), f'Section error in {path}')
    require(str(folder.relative_to(ROOT)) in doc, f'Incorrect metadata in {path}')
    stories = doc.split('### Edge Cases')[0].split('### User Story ')[1:]
    require(stories, f'No stories in {path}')
    for number, story in enumerate(stories, 1):
        label = f'{path} story {number}'
        require(story.startswith(f'{number} - ') and re.search(r'\(Priority: P\d+\)', story), label)
        for title in ['**Why this priority**', '**Independent Test**', '**Acceptance Scenarios**']:
            require(title in story, f'{label} missing {title}')
        cases = re.findall(r'^\d+\. \*\*Given\*\* .+\*\*When\*\* .+\*\*Then\*\* .+', story, re.M)
        require(cases and len(cases) == story.count('**Given**'), f'Invalid scenarios in {label}')
        COUNTS['scenarios'] += len(cases)
    COUNTS['stories'] += len(stories)
    review = read(folder / 'checklists/requirements.md')
    require('- [ ]' not in review and review.count('- [x]') >= 16, f'Incomplete review of {path}')
    for prefix, metric in [('FR', 'requirements'), ('SC', 'outcomes')]:
        ids = re.findall(r'^- \*\*' + prefix + r'-(\d{3})\*\* .+', doc, re.M)
        require(ids and ids == [f'{n:03}' for n in range(1, len(ids)+1)], f'{prefix} sequence in {path}')
        require(f'{prefix}-{ids[-1]}' in review, f'Stale checklist for {path}')
        COUNTS[metric] += len(ids)
    require(f"{doc.count('**Given**')} acceptance scenarios" in review, f'Stale scenarios for {path}')
    COUNTS['features'] += 1


def check_handoff(doc, expected):
    rows = [line for line in doc.splitlines() if re.match(r'^\| (?:\d{3} FR|NFR)-', line)]
    ids = []
    statuses = ('Complete', 'In progress', 'Pending')
    groups = {'Functional': Counter(), 'Non-functional': Counter()}
    for row in rows:
        cells = [s.strip() for s in row.split('|')[1:-1]]
        require(row.endswith('|') and len(cells) == 4 and all(cells) and cells[2] in statuses,
                f'Invalid handoff status row: {row}')
        ids.append(cells[0])
        groups['Non-functional' if cells[0].startswith('NFR-') else 'Functional'][cells[2]] += 1
    wanted, found = Counter(expected), Counter(ids)
    missing, extra = wanted - found, found - wanted
    require(not missing and not extra, f'handoff.md missing {list(missing)} or unexpected/duplicate {list(extra)}')
    for group, counts in groups.items():
        values = ' | '.join(str(counts[s]) for s in statuses)
        summary = f'| {group} | {values} | {sum(counts.values())} |'
        require([s for s in doc.splitlines() if s.startswith(f'| {group} |')] == [summary],
                f'Stale handoff.md totals, expected {summary}')
    COUNTS['tracked requirements'] = len(ids)


def main():
    for template in ['constitution-template', 'spec-template', 'checklist-template']:
        require(run('resolve-template.sh', template)['TEMPLATE_CONTENT'], template)
    specs = sorted(ROOT.glob('specs/*/spec.md'))
    require([p.parent.name[:3] for p in specs] == [f'{i:03}' for i in range(1, 18)], 'Expected features 001–017')
    index = read(ROOT / 'docs/product/requirements.md')
    for spec in specs:
        check_feature(spec)
        require(str(spec.relative_to(ROOT)) in index, f'Missing index entry for {spec}')
    register = read(ROOT / 'docs/product/decisions.md')
    for prefix, count in [('Q', 53), ('D', 29)]:
        rows = re.findall(r'^\| ' + prefix + r'(\d+) \| (.+)$', register, re.M)
        require([n for n, _ in rows] == [f'{i:02}' for i in range(1, count+1)], f'{prefix} register gap')
        require(all('](' in desc for _, desc in rows), f'{prefix} missing references')
    for file, pattern, total, label in [
        ('quality/non-functional-requirements.md', r'^\| NFR-(\d+) \|', 40, 'non-functional requirements'),
        ('product/user-journeys.md', r'^## J(\d+) ', 12, 'journeys'),
    ]:
        ids = re.findall(pattern, read(ROOT / 'docs' / file), re.M)
        require([int(i) for i in ids] == list(range(1, total+1)), f'Gap in {file}')
        COUNTS[label] = len(ids)
    handoff = ROOT / 'handoff.md'
    require('](handoff.md)' in read(ROOT / 'README.md'), 'Link README.md to handoff.md')
    expected = [f'{p.parent.name[:3]} {fr}' for p in specs
                for fr in re.findall(r'^- \*\*(FR-\d+)\*\*', read(p), re.M)]
    expected.extend(re.findall(r'^\| (NFR-\d+) \|', read(ROOT / 'docs/quality/non-functional-requirements.md'), re.M))
    check_handoff(read(handoff), expected)
    documents = [ROOT / 'README.md', handoff, ROOT / 'AGENTS.md', ROOT / 'third-party/README.md',
                 ROOT / '.specify/memory/constitution.md',
                 *ROOT.glob('docs/**/*.md'), *ROOT.glob('specs/**/*.md')]
    for path in documents:
        doc = read(path)
        require(not re.search(r'NEEDS CLARIFICATION|\[FEATURE NAME\]|\[PROJECT_NAME\]|\bTODO\b', doc),
                f'Placeholder in {path}')
        for ref in re.findall(r'\]\(([^)]+)\)', doc):
            if ref.startswith(('https://', 'http://', '#')):
                continue
            target = (path.parent / ref.split('#')[0]).resolve()
            require(target.is_relative_to(ROOT) and target.exists(), f'Broken link in {path} to {ref}')
            COUNTS['local links'] += 1
    print('Spec Kit document checks passed')
    print(', '.join(f'{n} {metric}' for metric, n in sorted(COUNTS.items())))
    print('Q01–Q53 and D01–D29 are present and linked. Device tests are separate.')


if __name__ == '__main__':
    main()
