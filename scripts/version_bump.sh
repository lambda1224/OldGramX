#!/bin/bash
set -e

PROPERTY_NAME=${1:-version.app}
VERSION_FILE=${2:-version.properties}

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

CURRENT_VERSION=$(cat "$VERSION_FILE" | grep "${PROPERTY_NAME}=" | cut -c 13-)
re='^[0-9]+$'
if ! [[ $CURRENT_VERSION =~ $re ]]; then
  echo "Error: $PROPERTY_NAME is not a number: \"$CURRENT_VERSION\"" >&2; exit 1
fi

NEW_VERSION=$((${CURRENT_VERSION}+1))
sed -i.bak "s/${PROPERTY_NAME}=${CURRENT_VERSION}.*/${PROPERTY_NAME}=${NEW_VERSION}/" "$VERSION_FILE"

UPDATED_VERSION=$(cat "$VERSION_FILE" | grep "${PROPERTY_NAME}=" | cut -c 13-)
if ! [ "$NEW_VERSION" -eq "$UPDATED_VERSION" ]; then
  if [ -f "${VERSION_FILE}.bak" ]; then
    rm "$VERSION_FILE" && mv "${VERSION_FILE}.bak" "$VERSION_FILE"
  fi
  echo "Error: $PROPERTY_NAME is not updated: \"$UPDATED_VERSION\", expected: \"$NEW_VERSION\"" >&2; exit 1
fi
rm "$VERSION_FILE.bak"

COMMIT_MESSAGE=
if [[ "$PROPERTY_NAME" == "version.app" ]]; then
  COMMIT_MESSAGE="Version bump to \`${NEW_VERSION}\`"
else
  COMMIT_MESSAGE="Bump \`${PROPERTY_NAME}\` to \`${NEW_VERSION}\`"
fi

echo "$COMMIT_MESSAGE"

# region @MadeByLLM("gpt-5", id = "safe-version-bump")
git --literal-pathspecs commit --only -m "$COMMIT_MESSAGE" -- "$VERSION_FILE"
git push origin HEAD:refs/heads/main
# endregion
