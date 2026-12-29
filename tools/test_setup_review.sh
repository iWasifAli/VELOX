#!/bin/sh
# Check hook preservation in a disposable repository before making any changes here.
set -eu
setup="$(git rev-parse --show-toplevel)/tools/setup-review"
repo=$(mktemp -d)
trap 'rm -rf -- "$repo"' EXIT
cd "$repo"
git init -q
git config --local core.hooksPath custom
mkdir -p custom .venv/bin
touch custom/post-commit .venv/bin/python
chmod +x custom/post-commit .venv/bin/python
# Never touch the network during this test.
printf '#!/bin/sh\nexit 0\n' > uv
chmod +x uv
export PATH="$repo:$PATH"
if "$setup" 2>/dev/null; then exit 1; fi
test "$(git config --local core.hooksPath)" = custom
git config --unset core.hooksPath
for hook in commit-msg post-merge; do
  cp custom/post-commit ".git/hooks/$hook"
  if "$setup" 2>/dev/null; then exit 1; fi
  mv ".git/hooks/$hook" ".git/hooks/$hook.sample"
done
"$setup"
"$setup"
test "$(git config --local core.hooksPath)" = .githooks
echo 'Hook preservation and idempotent setup passed'
