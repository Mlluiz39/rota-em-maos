#!/usr/bin/env bash
set -euo pipefail

DATA="${DATA:-/var/lib/saintdeni}"
DEST="${DEST:-/var/backups/saintdeni}"
STAMP="$(date +%F-%H%M)"

umask 077
mkdir -p "$DEST"

# .backup é seguro com o servidor rodando e inclui o WAL.
sqlite3 "$DATA/rotas.db" ".backup '$DEST/rotas-$STAMP.db'"
cp "$DATA/acesso.json" "$DEST/acesso-$STAMP.json"

# Mantém 30 dias.
find "$DEST" -type f -mtime +30 -delete
