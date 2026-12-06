"""Select a release when a main push changes the application version."""
import json
import os
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path.cwd()))
from scripts.release import FILE, precedence, version_in


def main():
    before = os.environ['BEFORE_SHA']
    if set(before) == {'0'}:
        print('No previous main commit; skipping automatic release.')
        return
    previous = subprocess.check_output(['git', 'show', f'{before}:{FILE}'], text=True)
    version = version_in(Path(FILE).read_text())
    if version == version_in(previous):
        print('Application version did not change.')
        return
    order = precedence(version)
    pages = json.loads(subprocess.check_output(
        ['gh', 'api', 'repos/{owner}/{repo}/releases', '--paginate', '--slurp'], text=True))
    for page in pages:
        for release in page:
            if release['draft']:
                continue
            tag = release['tag_name']
            try:
                previous_order = precedence(tag.removeprefix('v'))
            except ValueError:
                continue
            if order <= previous_order:
                raise ValueError(f'{version} must be newer than GitHub release {tag}')
    with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
        print(f'version={version}', file=output)
        print(f'prerelease={str("-" in version.split("+", 1)[0]).lower()}', file=output)


if __name__ == '__main__':
    main()
