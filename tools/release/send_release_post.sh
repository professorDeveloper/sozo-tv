#!/usr/bin/env bash
# Sends a finished post to every chat in TELEGRAM_CHAT_IDS, once per release.
#
#   send_release_post.sh <folder from `release_post.py build`> <release.json>
#
# A hidden comment on the release page remembers who has it, by place in the
# list and never by chat id: <!-- telegram-post 1 2 -->. A chat is written down
# before its post goes out and struck off only when Telegram refused it, so a
# run that dies half way, or gets no answer, can not lead to a second post.
# AGAIN=true sends regardless.
#
# Needs TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_IDS, GH_TOKEN and GH_REPO.
# Same file in sozo and sozo-tv.
set -uo pipefail

POST="$1"
RELEASE="repos/${GH_REPO}/releases/$(jq -r .databaseId "$2")"
API="https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}"
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT
ANSWER="${WORK}/answer.json"

read_page() { gh api "${RELEASE}" --jq '.body // ""' > "${WORK}/page.md"; }

remember() {
  read_page || return 1
  # $(...) drops the empty lines at the end, so they do not pile up.
  printf '%s\n' "$(sed -E '/^<!-- telegram-post [0-9 ]*-->[[:space:]]*$/d' "${WORK}/page.md")" > "${WORK}/new.md"
  if [ -n "$1" ]; then printf '\n<!-- telegram-post %s -->\n' "$1" >> "${WORK}/new.md"; fi
  jq -n --rawfile body "${WORK}/new.md" '{body: $body}' > "${WORK}/patch.json"
  gh api -X PATCH "${RELEASE}" --input "${WORK}/patch.json" > /dev/null
}

answered() { jq -e "$1" "${ANSWER}" > /dev/null 2>&1; }

# 0 sent, 1 refused, 2 nobody knows: it may have arrived.
tg() {
  local method="$1" code try
  shift
  for try in 1 2; do
    : > "${ANSWER}"
    curl -sS --max-time 180 -X POST "${API}/${method}" "$@" -o "${ANSWER}"
    code=$?
    if [ "${code}" -eq 0 ] && answered '.ok == true'; then return 0; fi
    if [ "${try}" -eq 1 ] && answered '.error_code == 429'; then
      sleep "$(jq -r '[(.parameters.retry_after // 5) + 1, 90] | min' "${ANSWER}")"
      continue
    fi
    if answered '.ok == false and .error_code < 500'; then return 1; fi
    # No address, no connection, no TLS, no readable file: nothing left this computer.
    case "${code}" in 5 | 6 | 7 | 26 | 35) return 1 ;; esac
    return 2
  done
}

why() { jq -r '.description // "no answer"' "${ANSWER}" 2>/dev/null || echo "no answer"; }

post() {
  local to=(--form-string "chat_id=$1")
  if [ -s "${POST}/banner.png" ]; then
    tg sendPhoto "${to[@]}" -F "photo=@${POST}/banner.png" -F "caption=<${POST}/caption.html" \
      -F "parse_mode=HTML" -F "reply_markup=<${POST}/buttons.json"
    case $? in 0) return 0 ;; 2) return 2 ;; esac
    echo "::warning title=Post without the picture::$(why)"
  fi
  tg sendMessage "${to[@]}" -F "text=<${POST}/caption.html" -F "parse_mode=HTML" \
    -F "disable_web_page_preview=true" -F "reply_markup=<${POST}/buttons.json"
  case $? in 0) return 0 ;; 2) return 2 ;; esac
  echo "::warning title=Post as plain text::$(why)"
  tg sendMessage "${to[@]}" -F "text=<${POST}/post.txt" -F "disable_web_page_preview=true"
}

if ! read_page; then
  echo "::error title=Not posted::The release page could not be read."
  exit 1
fi
SENT="$(sed -nE 's/^<!-- telegram-post ([0-9 ]*)-->[[:space:]]*$/\1/p' "${WORK}/page.md" | xargs)"

fail=0
place=0
seen=" "
IFS=',' read -ra CHATS <<< "${TELEGRAM_CHAT_IDS}"
for raw in "${CHATS[@]}"; do
  chat="${raw//[[:space:]]/}"
  if [ -z "${chat}" ] || [[ "${seen}" == *" ${chat} "* ]]; then continue; fi
  seen="${seen}${chat} "
  place=$((place + 1))
  has=no
  if [[ " ${SENT} " == *" ${place} "* ]]; then has=yes; fi
  if [ "${has}" = yes ] && [ "${AGAIN:-false}" != true ]; then
    echo "::notice title=Already posted::Chat ${place} has the post of this release. Run again with 'again' to send another."
    continue
  fi
  with="${SENT}"
  if [ "${has}" = no ]; then with="$(echo "${SENT} ${place}" | xargs)"; fi
  if ! remember "${with}"; then
    echo "::error title=Not posted::The release page could not be marked, so chat ${place} was left out rather than risk two posts."
    fail=1
    continue
  fi
  post "${chat}"
  case $? in
    0) SENT="${with}"; echo "Chat ${place}: sent" ;;
    1)
      echo "::error title=Not posted::Telegram refused chat ${place}: $(why)"
      remember "${SENT}" || echo "::warning::Chat ${place} is still marked as posted; run with 'again'."
      fail=1
      ;;
    *)
      SENT="${with}"
      echo "::error title=No answer::Telegram did not say whether chat ${place} got the post. Look there first, then run with 'again' if it did not."
      fail=1
      ;;
  esac
done
exit "${fail}"
