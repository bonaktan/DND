#!/usr/bin/env python3
"""Commit and publish a version bump in the order required by release CI."""
import json
import re
import subprocess
import sys
from pathlib import Path

FILE = 'app/build.gradle.kts'
VERSION = re.compile(r'^version = "([^"\n]+)"$', re.MULTILINE)
SEMVER = re.compile(r'^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$')


def precedence(version):
    match = SEMVER.fullmatch(version)
    if not match:
        raise ValueError(f'Invalid SemVer version: {version}')
    pre = match.group(4)
    parts = []
    if pre:
        for part in pre.split('.'):
            if part.isdigit():
                if len(part) > 1 and part[0] == '0':
                    raise ValueError(f'Invalid SemVer version: {version}')
                parts.append((0, int(part)))
            else:
                parts.append((1, part))
    return tuple(int(match.group(i)) for i in range(1, 4)), (0, parts) if pre else (1, [])


def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()


def version_in(content):
    matches = VERSION.findall(content)
    if len(matches) != 1:
        raise ValueError(f'Expected exactly one version assignment in {FILE}')
    return matches[0]


def main():
    if len(sys.argv) != 1:
        raise ValueError('Usage: ./run release')
    if git('branch', '--show-current') != 'main':
        raise ValueError('Release must be run on main')
    if git('diff', '--cached', '--name-only'):
        raise ValueError('Unstage changes before releasing')
    old = git('show', f'HEAD:{FILE}')
    new = Path(FILE).read_text().rstrip('\n')
    version = version_in(new)
    if VERSION.sub('version = "VERSION"', old) != VERSION.sub('version = "VERSION"', new):
        raise ValueError(f'Only the version assignment may change in {FILE}')
    version_order = precedence(version)
    releases = json.loads(subprocess.check_output(
        ['gh', 'api', 'repos/{owner}/{repo}/releases', '--paginate', '--slurp'], text=True))
    for page in releases:
        for release in page:
            if release['draft']:
                continue
            tag = release['tag_name']
            try:
                release_order = precedence(tag.removeprefix('v'))
            except ValueError:
                continue
            if version_order <= release_order:
                raise ValueError(f'{version} must be newer than GitHub release {tag}')
    remote = git('ls-remote', '--heads', '--tags', 'origin')
    refs = dict(line.split('\t', 1)[::-1] for line in remote.splitlines())
    if refs.get('refs/heads/main') != git('rev-parse', 'HEAD'):
        raise ValueError('Local main must match origin/main before releasing')
    tags = set(git('tag', '--list').splitlines()) | {
        ref.removeprefix('refs/tags/') for ref in refs if ref.startswith('refs/tags/') and not ref.endswith('^{}')
    }
    if version in tags:
        raise ValueError(f'Tag {version} already exists')
    git('check-ref-format', f'refs/tags/{version}')
    if old != new:
        subprocess.run(['git', 'add', '--', FILE], check=True)
        subprocess.run(['git', 'commit', '-m', 'Bump version number'], check=True)
    subprocess.run(['git', 'tag', '-a', version, '-m', f'Release {version}'], check=True)
    # CI requires the tagged commit to already be reachable from remote main.
    subprocess.run(['git', 'push', 'origin', 'HEAD:refs/heads/main'], check=True)
    subprocess.run(['git', 'push', 'origin', f'refs/tags/{version}'], check=True)


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f'Release stopped: {error}', file=sys.stderr)
        sys.exit(1)
