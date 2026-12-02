#!/usr/bin/env bash
# Backup do banco de produção (docker-compose.prod.yml), feito para rodar pelo cron.
#   ./deploy/backup.sh [pasta-de-destino]        (padrão: ~/backups-agendamento)
# Grava backup-AAAA-MM-DD_HHMM.sql.gz, legível só pelo seu usuário, e apaga os com mais de
# BACKUP_DIAS dias (padrão: 14). Se o mysqldump falhar, sai com erro e não deixa arquivo pela metade.
# Guia: docs/deploy.md
set -euo pipefail
umask 077 # backup e pasta só para o dono: o dump tem dados pessoais (nomes, CPFs, telefones)

# O cron roda a partir do $HOME: entra na pasta do projeto (a que tem os composes e o .env)
cd "$(dirname "$0")/.."

destino="${1:-$HOME/backups-agendamento}"
dias="${BACKUP_DIAS:-14}"
mkdir -p "$destino"

final="$destino/backup-$(date +%Y-%m-%d_%H%M).sql.gz"
parcial="$final.parcial"
trap 'rm -f "$parcial"' EXIT

# MYSQL_PWD no lugar de -p: a senha não aparece na lista de processos.
# --no-tablespaces: o usuário da aplicação não tem o privilégio PROCESS.
docker compose -f docker-compose.yml -f docker-compose.prod.yml exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump --single-transaction --no-tablespaces -u"$MYSQL_USER" "$MYSQL_DATABASE"' \
  | gzip > "$parcial"

mv "$parcial" "$final"
find "$destino" -maxdepth 1 -name 'backup-*.sql.gz' -mtime +"$dias" -delete
echo "backup gravado em $final"
