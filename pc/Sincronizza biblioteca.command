#!/bin/bash
cd "$(dirname "$0")" || exit 1
export PYTHONUTF8=1
programma/.venv/bin/python programma/pc/sincronizza.py "$@" && exit 0
[ -t 0 ] && read -r -p "Premi Invio per chiudere."
exit 1
