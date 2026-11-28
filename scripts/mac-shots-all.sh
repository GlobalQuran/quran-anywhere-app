#!/bin/bash
# Mac App Store screenshots in every store language (runs mac-shots.mjs once per language).
#   scripts/mac-shots-all.sh <outdir> [storeLocale:computerLanguage ...]     (no pairs = all 26)
# Takes about 45 minutes for all. Look at every set before uploading: a Listen shot can be caught mid-fade; rerun that one.
cd "$(dirname "$0")/.." || exit 1
[ -n "$1" ] || { echo "usage: $0 <outdir> [locale:lang ...]"; exit 1; }
OUT="$1"; shift
for p in ${@:-en-US:en ar-SA:ar bn-BD:bn zh-Hans:zh-Hans cs:cs nl-NL:nl fr-FR:fr de-DE:de hi:hi id:id it:it ja:ja ko:ko ms:ms ml-IN:ml no:nb pl:pl pt-BR:pt-BR ro:ro ru:ru es-ES:es sv:sv ta-IN:ta th:th tr:tr ur-PK:ur}; do
  loc="${p%%:*}"; lang="${p#*:}"
  rm -rf "${OUT:?}/$loc"
  for try in 1 2; do
    r=$(GQ_SHOT_LANG="$lang" perl -e 'alarm 240; exec @ARGV' node scripts/mac-shots.mjs "$OUT/$loc" 2>&1)
    n=$(ls "$OUT/$loc"/*.png 2>/dev/null | wc -l | tr -d ' ')
    echo "$loc try=$try shots=$n | $(echo "$r" | grep '^page:\|did not' | head -1)"
    pkill -f "remote-debugging-port=9333" 2>/dev/null; sleep 3
    [ "$n" = 5 ] && break
  done
done
echo ALL DONE
