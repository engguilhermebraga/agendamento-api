#!/usr/bin/env bash
# Backup do banco de produção (docker-compose.prod.yml), feito para rodar pelo cron.
#   ./deploy/backup.sh [pasta-de-destino]        (padrão: ~/backups-agendamento)
# Grava backup-AAAA-MM-DD_HHMMSSZ.sql.gz, legível só pelo seu usuário, e apaga os com mais de
# BACKUP_DIAS dias (padrão: 14). Se o mysqldump falhar, sai com erro e não deixa arquivo pela metade.
# A data do nome é em UTC (o Z no fim): a ordem dos nomes é a mesma em qualquer fuso, também na
# máquina que testa a restauração. Nunca sobrescreve um backup já gravado com o mesmo nome.
#
# Cópia cifrada fora do servidor (gate E5), lida do ambiente ou do .env do projeto:
#   BACKUP_CHAVE_PUBLICA  chave pública do age (age1...). O dump é cifrado antes de tocar o disco:
#                         grava backup-....sql.gz.age e nunca a versão aberta. A chave privada fica
#                         fora do servidor (só ela abre o backup).
#   BACKUP_REMOTO         destino do rclone (ex.: oci:agendamento-backups). Cada backup é enviado
#                         para lá; se o envio falhar, sai com erro e a cópia local fica.
#                         Exige BACKUP_CHAVE_PUBLICA: backup aberto não sai do servidor.
# A restauração é conferida fora do servidor por deploy/testar-restauracao.sh.
# Guia: docs/deploy.md
set -euo pipefail
umask 077 # backup e pasta só para o dono: o dump tem dados pessoais (nomes, CPFs, telefones)

# O cron roda a partir do $HOME: entra na pasta do projeto (a que tem os composes e o .env)
cd "$(dirname "$0")/.."

# Lê uma variável do ambiente ou, se ausente, a última linha NOME=valor do .env, sem executar o
# .env. Como o Docker Compose, ignora o comentário no fim (" # ..."), as aspas em volta, os espaços
# e o \r de um .env salvo no Windows.
config() {
  local valor="${!1:-}"
  if [[ -z "$valor" && -f .env ]]; then
    valor="$(sed -n "s/^$1=//p" .env | tail -n 1)"
    valor="${valor%$'\r'}"
    valor="$(printf '%s' "$valor" | sed -E 's/[[:space:]]+#.*$//; s/^[[:space:]]+//; s/[[:space:]]+$//')"
    if [[ "$valor" =~ ^\"(.*)\"$ || "$valor" =~ ^\'(.*)\'$ ]]; then
      valor="${BASH_REMATCH[1]}"
    fi
  fi
  printf '%s' "$valor"
}

destino="${1:-$HOME/backups-agendamento}"
dias="$(config BACKUP_DIAS)"
dias="${dias:-14}"
chave="$(config BACKUP_CHAVE_PUBLICA)"
remoto="$(config BACKUP_REMOTO)"

if [[ ! "$dias" =~ ^[0-9]+$ ]]; then
  echo "ERRO: BACKUP_DIAS precisa ser um número de dias (valor atual: $dias)." >&2
  exit 1
fi
if [[ -n "$chave" && ! "$chave" =~ ^age1[0-9a-z]+$ ]]; then
  echo "ERRO: BACKUP_CHAVE_PUBLICA não é uma chave pública do age (age1 seguido de letras e números)." >&2
  exit 1
fi
if [[ -n "$remoto" && -z "$chave" ]]; then
  echo "ERRO: BACKUP_REMOTO definido sem BACKUP_CHAVE_PUBLICA: o backup não sai do servidor sem cifra." >&2
  exit 1
fi
precisa=()
[[ -n "$chave" ]] && precisa+=(age)
[[ -n "$remoto" ]] && precisa+=(rclone)
for comando in "${precisa[@]}"; do
  if ! command -v "$comando" >/dev/null; then
    echo "ERRO: $comando não está instalado (ver docs/deploy.md)." >&2
    exit 1
  fi
done

mkdir -p "$destino"
final="$destino/backup-$(date -u +%Y-%m-%d_%H%M%SZ).sql.gz${chave:+.age}"
# Mesmo nome = mesmo segundo. Sobrescrever trocaria o backup local, mas o envio pularia o novo (o
# remoto já tem esse nome) e o script diria que deu certo com o dump antigo no remoto.
if [[ -e "$final" ]]; then
  echo "ERRO: $final já existe; rode de novo daqui a um segundo." >&2
  exit 1
fi
# Um .parcial por execução: duas no mesmo segundo não escrevem no mesmo arquivo
parcial="$final.parcial.$$"
trap 'rm -f "$parcial"' EXIT

# Com a chave, cifra no próprio pipe; sem ela, só compacta
cifrar() {
  if [[ -n "$chave" ]]; then age -r "$chave"; else cat; fi
}

# MYSQL_PWD no lugar de -p: a senha não aparece na lista de processos.
# --no-tablespaces: o usuário da aplicação não tem o privilégio PROCESS.
docker compose -f docker-compose.yml -f docker-compose.prod.yml exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump --single-transaction --no-tablespaces -u"$MYSQL_USER" "$MYSQL_DATABASE"' \
  | gzip | cifrar > "$parcial"

# ln no lugar de mv: falha se o nome já existir (outra execução no mesmo segundo), sem sobrescrever
if ! ln "$parcial" "$final"; then
  echo "ERRO: $final apareceu durante o backup (outra execução ao mesmo tempo?); nada foi sobrescrito." >&2
  exit 1
fi
rm -f "$parcial"
echo "backup gravado em $final"

if [[ -n "$chave" ]] && compgen -G "$destino/backup-*.sql.gz" >/dev/null; then
  echo "AVISO: ainda há backups sem cifra em $destino (backup-*.sql.gz, de antes da chave). Apague-os quando a cópia cifrada estiver conferida." >&2
fi

if [[ -n "$remoto" ]]; then
  # Envia todos os cifrados que ainda não estão no remoto: um envio que falhou numa noite vai na
  # seguinte. --ignore-existing compara só pelo nome, sem ler nem sobrescrever o que já foi enviado
  # (a credencial do servidor só cria e lista; a retenção no remoto é regra do armazenamento).
  if ! rclone copy --ignore-existing --include 'backup-*.sql.gz.age' "$destino" "$remoto"; then
    echo "ERRO: o envio para $remoto falhou; a cópia local foi mantida em $final." >&2
    exit 1
  fi
  echo "backup enviado para $remoto"
else
  echo "AVISO: sem BACKUP_REMOTO, o backup fica só neste servidor (ver docs/deploy.md)." >&2
fi

# Rotação local por último: se falhar, o backup do dia já foi gravado e enviado
find "$destino" -maxdepth 1 \( -name 'backup-*.sql.gz' -o -name 'backup-*.sql.gz.age' \) -mtime +"$dias" -delete
