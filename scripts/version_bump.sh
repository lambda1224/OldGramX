#!/bin/bash
set -e

PROPERTY_NAME=${1:-version.app}
VERSION_FILE=${2:-version.properties}
# region @MadeByLLM("gpt-5", id = "exact-version-property")
if [[ $VERSION_FILE == -* ]]; then
  VERSION_FILE=./$VERSION_FILE
fi
# endregion

# region @MadeByLLM("gpt-5", id = "safe-version-bump")
if [[ ! -f "$VERSION_FILE" || -L "$VERSION_FILE" ]]; then
  echo "Expected a regular version file at $VERSION_FILE" >&2
  exit 1
fi
git --literal-pathspecs ls-files --error-unmatch -- "$VERSION_FILE" > /dev/null

if [[ -e "$VERSION_FILE.bak" || -L "$VERSION_FILE.bak" ]]; then
  echo "Refusing to overwrite $VERSION_FILE.bak" >&2
  exit 1
fi

if [[ $(git symbolic-ref --quiet --short HEAD) != main ]] ||
    ! git diff --quiet || ! git diff --cached --quiet; then
  echo "Version bumps require a clean main branch." >&2
  exit 1
fi

git fetch --quiet origin main
if [[ $(git rev-parse HEAD) != "$(git rev-parse FETCH_HEAD)" ]]; then
  echo "Synchronize main with origin/main before bumping the version." >&2
  exit 1
fi
# endregion

# region @MadeByLLM("gpt-5", id = "exact-version-property")
if [[ ! $PROPERTY_NAME =~ ^[a-z][a-zA-Z0-9_.]*$ ]]; then
  echo "Invalid property name: $PROPERTY_NAME" >&2
  exit 1
fi

CURRENT_VERSION=$(awk -v prefix="$PROPERTY_NAME=" '
  index($0, prefix) == 1 {
    value = substr($0, length(prefix) + 1)
    sub(/\r$/, "", value)
    count++
  }
  END {
    if (count != 1 || value !~ /^[0-9]+$/ || value + 0 >= 2147483647) exit 1
    print value
  }
' < "$VERSION_FILE") || {
  echo "Expected one incrementable integer for $PROPERTY_NAME in $VERSION_FILE" >&2
  exit 1
}

NEW_VERSION=$((10#$CURRENT_VERSION + 1))
KEY_PATTERN=${PROPERTY_NAME//./[.]}
sed -i.bak "s/^${KEY_PATTERN}=${CURRENT_VERSION}/${PROPERTY_NAME}=${NEW_VERSION}/" "$VERSION_FILE"
rm "$VERSION_FILE.bak"

COMMIT_MESSAGE="chore(release): bump $PROPERTY_NAME to $NEW_VERSION"
echo "$COMMIT_MESSAGE"
# endregion

# region @MadeByLLM("gpt-5", id = "safe-version-bump")
git --literal-pathspecs commit --only -m "$COMMIT_MESSAGE" -- "$VERSION_FILE"
git push origin HEAD:refs/heads/main
# endregion
