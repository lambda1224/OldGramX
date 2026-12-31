#!/bin/bash
set -e
# shellcheck source=set-env.sh
source "$(pwd)/scripts/set-env.sh"

# region @MadeByLLM("gpt-5", id = "protect-local-properties")
if [[ -e local.properties || -L local.properties ]]; then
  echo "Refusing to overwrite local.properties." >&2
  exit 1
fi

RUST_DIR=$(rustup show home)
if [[ -z "$RUST_DIR" ]]; then
  echo "rustup returned an empty home directory." >&2
  exit 1
fi
# endregion

while [[ ! ($TELEGRAM_API_ID =~ ^[0-9]+$) ]]; do
  echo "Telegram API credentials required."
  echo "To obtain them, see https://core.telegram.org/api/obtaining_api_id"
  read -r -p "Telegram API_ID: " TELEGRAM_API_ID
done
while [[ ! ($TELEGRAM_API_HASH =~ ^[0-9a-z]+$) ]]; do
  read -r -p "Telegram API_HASH: " TELEGRAM_API_HASH
done
while [[ ! -f $KEYSTORE_FILE ]]; do
  read -e -r -p "Enter a path to keystore settings file: " KEYSTORE_FILE
done
while [[ ! ($APP_ID =~ ^[a-z.]+$) ]]; do
  read -r -p "Enter package identifier: " APP_ID
done
while [[ ! ($APP_NAME =~ ^.+$) ]]; do
  read -r -p "Enter app name: " APP_NAME
done
while [[ ! ($APP_DOWNLOAD_URL =~ ^https?://.+$) ]]; do
  read -r -p "Enter download url: " APP_DOWNLOAD_URL
done
while [[ ! ($APP_SOURCES_URL =~ ^https?://.+$) ]]; do
  read -r -p "Enter sources url ($(git config --get remote.origin.url): " APP_SOURCES_URL
done

# region @MadeByLLM("gpt-5", id = "protect-local-properties")
umask 077
set -o noclobber
cat <<EOF > local.properties
sdk.dir=$ANDROID_SDK_ROOT
rust.dir=$RUST_DIR
org.gradle.workers.max=$CPU_COUNT
keystore.file=$KEYSTORE_FILE
app.id=$APP_ID
app.name=$APP_NAME
app.download_url=$APP_DOWNLOAD_URL
app.sources_url=$APP_SOURCES_URL
telegram.api_id=$TELEGRAM_API_ID
telegram.api_hash=$TELEGRAM_API_HASH
EOF
# endregion
