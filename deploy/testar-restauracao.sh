#!/usr/bin/env bash
# Teste de restauração do backup (gate E5). Roda na SUA máquina, nunca no servidor: é onde fica a
# chave privada. Abre o backup cifrado, restaura num MySQL descartável e confere o resultado.
#   ./deploy/testar-restauracao.sh [arquivo.sql.gz.age]
# Sem arquivo, baixa o backup mais recente de BACKUP_REMOTO pelo rclone.
#   BACKUP_CHAVE_PRIVADA  arquivo da chave privada do age (padrão: ~/.config/agendamento/backup-chave.txt)
#   BACKUP_REMOTO         de onde baixar quando nenhum arquivo é passado (ex.: oci:agendamento-backups)
#   MYSQL_IMAGEM          a mesma imagem do docker-compose.yml (padrão: mysql:8.4)
# Sai com erro se o backup não abrir, não restaurar ou vier sem as tabelas do Flyway. Nada é
# gravado em disco aberto: o dump vai direto do age para o MySQL descartável, que guarda os dados
# só na memória (tmpfs) e é apagado no fim.
# Guia: docs/deploy.md
set -euo pipefail
umask 077
# Ordem byte a byte no sort e no [[ > ]]: no locale da máquina (ex.: pt_BR) a pontuação é ignorada
# e um nome antigo (_HHMM.) passaria à frente de um novo do mesmo minuto (_HHMMSSZ.)
export LC_ALL=C

chave_privada="${BACKUP_CHAVE_PRIVADA:-$HOME/.config/agendamento/backup-chave.txt}"
remoto="${BACKUP_REMOTO:-}"
imagem="${MYSQL_IMAGEM:-mysql:8.4}"
arquivo="${1:-}"

precisa=(age docker)
[[ -z "$arquivo" ]] && precisa+=(rclone)
for comando in "${precisa[@]}"; do
  if ! command -v "$comando" >/dev/null; then
    echo "ERRO: $comando não está instalado." >&2
    exit 1
  fi
done
if [[ ! -r "$chave_privada" ]]; then
  echo "ERRO: chave privada não encontrada em $chave_privada (defina BACKUP_CHAVE_PRIVADA)." >&2
  exit 1
fi

temporaria="$(mktemp -d)"
container="agendamento-restauracao-$$"
limpar() {
  docker rm -fv "$container" >/dev/null 2>&1 || true
  rm -rf "$temporaria"
}
trap limpar EXIT

if [[ -z "$arquivo" ]]; then
  if [[ -z "$remoto" ]]; then
    echo "ERRO: passe o arquivo do backup ou defina BACKUP_REMOTO." >&2
    exit 1
  fi
  # Os nomes têm a data em UTC (backup-AAAA-MM-DD_HHMMSSZ), então a ordem alfabética é a
  # cronológica. Um nome antigo, sem segundos (_HHMM), fica antes do novo do mesmo minuto ("." < "0").
  ultimo="$(rclone lsf --files-only --include 'backup-*.sql.gz.age' "$remoto" | sort | tail -n 1)"
  if [[ -z "$ultimo" ]]; then
    echo "ERRO: nenhum backup cifrado em $remoto." >&2
    exit 1
  fi
  # Um nome com data no futuro ficaria sempre como "o mais recente": pode ter sido plantado por
  # quem conhece a chave pública (ela está no servidor). Recusa em vez de restaurar.
  # Compara em UTC, como o backup.sh grava: o fuso desta máquina não importa.
  if [[ "$ultimo" > "backup-$(date -u +%Y-%m-%d_%H%M%SZ).sql.gz.age" ]]; then
    echo "ERRO: $ultimo tem data no futuro; confira o remoto antes de restaurar." >&2
    exit 1
  fi
  echo "baixando $ultimo de $remoto"
  rclone copy "$remoto/$ultimo" "$temporaria"
  arquivo="$temporaria/$ultimo"
fi
if [[ ! -r "$arquivo" ]]; then
  echo "ERRO: não consegui ler $arquivo." >&2
  exit 1
fi

# Antes de subir o MySQL: chave errada ou arquivo corrompido falham aqui, sem esperar o banco
if ! age -d -i "$chave_privada" "$arquivo" | gzip -t; then
  echo "ERRO: o backup não abriu com esta chave ou está corrompido: $arquivo" >&2
  exit 1
fi

# MySQL descartável, sem porta exposta e com senha de uso único
senha="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
# --tmpfs: os dados restaurados (com dados pessoais) ficam só na memória, nunca num volume em disco
docker run -d --rm --name "$container" --tmpfs /var/lib/mysql -e MYSQL_ROOT_PASSWORD="$senha" \
  -e MYSQL_DATABASE=restaurado "$imagem" >/dev/null
# Por TCP: o servidor provisório que a imagem sobe para se configurar só aceita o socket, então o
# primeiro SELECT 1 que responde já é o do servidor definitivo
sql() {
  docker exec -i -e MYSQL_PWD="$senha" "$container" mysql -h127.0.0.1 --protocol=TCP -uroot -N -B restaurado "$@"
}
echo "esperando o MySQL descartável ($imagem)..."
for _ in $(seq 1 60); do
  if sql -e 'SELECT 1' >/dev/null 2>&1; then break; fi
  sleep 2
done
sql -e 'SELECT 1' >/dev/null

echo "restaurando $(basename "$arquivo")..."
age -d -i "$chave_privada" "$arquivo" | gunzip | sql

aplicadas="$(sql -e 'SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1')"
falhas="$(sql -e 'SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0')"
if [[ "$aplicadas" -lt 1 || "$falhas" -ne 0 ]]; then
  echo "ERRO: histórico do Flyway inesperado (aplicadas=$aplicadas, com falha=$falhas)." >&2
  exit 1
fi

echo "migrations do Flyway: $aplicadas aplicadas, nenhuma com falha"
# Cada consulta numa atribuição própria: o set -e não vale para um comando dentro da lista do for
# ou de um argumento do printf, e uma falha ali terminaria em "restauração OK".
tabelas="$(sql -e 'SHOW TABLES')"
if [[ -z "$tabelas" ]]; then
  echo "ERRO: o banco restaurado não tem tabelas." >&2
  exit 1
fi
echo "linhas por tabela:"
for tabela in $tabelas; do
  linhas="$(sql -e "SELECT COUNT(*) FROM \`$tabela\`")"
  printf '  %-24s %s\n' "$tabela" "$linhas"
done
echo "restauração OK: $(basename "$arquivo")"
