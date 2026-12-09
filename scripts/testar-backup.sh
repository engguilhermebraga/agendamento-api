#!/usr/bin/env bash
# Testes automáticos de deploy/backup.sh e das recusas de deploy/testar-restauracao.sh (gate E5).
#   scripts/testar-backup.sh
# docker, age e rclone são trocados por versões falsas (no PATH), então roda em qualquer máquina e
# no CI sem banco nem armazenamento. A restauração de verdade, com MySQL, é conferida à mão
# (docs/deploy.md, seção 5.4).
# As condições do esperar() vão entre aspas simples de propósito: são avaliadas depois, pelo eval.
# shellcheck disable=SC2016
set -uo pipefail

raiz="$(cd "$(dirname "$0")/.." && pwd)"
# Sem a pasta temporária, as versões falsas iriam para /bin: para antes de gravar qualquer coisa
tmp="$(mktemp -d)" || exit 1
trap 'rm -rf "$tmp"' EXIT
falhas=0
total=0

# --- versões falsas -------------------------------------------------------------------------
mkdir -p "$tmp/bin"
cat > "$tmp/bin/docker" <<'EOF'
#!/usr/bin/env bash
echo "docker $*" >> "$STUB_LOG"
[[ "${STUB_DOCKER_FALHA:-}" == 1 ]] && { echo "service \"mysql\" is not running" >&2; exit 1; }
# Simula outra execução gravando o mesmo nome enquanto este dump roda
[[ -n "${STUB_DOCKER_CRIA:-}" ]] && printf 'outro' > "$STUB_DOCKER_CRIA"
printf -- '-- dump falso\nINSERT INTO `clientes` VALUES (1,'"'"'Fulano'"'"');\n'
EOF
cat > "$tmp/bin/age" <<'EOF'
#!/usr/bin/env bash
echo "age $*" >> "$STUB_LOG"
printf 'age-encryption.org/v1\n'
cat
EOF
cat > "$tmp/bin/rclone" <<'EOF'
#!/usr/bin/env bash
echo "rclone $*" >> "$STUB_LOG"
[[ "${STUB_RCLONE_FALHA:-}" == 1 ]] && exit 1
if [[ "$1" == lsf ]]; then printf '%s\n' ${STUB_RCLONE_LSF:-}; exit 0; fi
# copy [flags] origem destino: copia os .age que ainda não estão no destino (pasta local no teste)
origem="${*: -2:1}"; destino="${*: -1}"
mkdir -p "$destino"
for f in "$origem"/backup-*.sql.gz.age; do
  [[ -e "$f" && ! -e "$destino/$(basename "$f")" ]] && cp "$f" "$destino/"
done
exit 0
EOF
# date fixo, só nos casos que põem $tmp/bin-data no PATH: dois backups no mesmo segundo
mkdir -p "$tmp/bin-data"
cat > "$tmp/bin-data/date" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$STUB_DATA"
EOF
chmod +x "$tmp/bin/"* "$tmp/bin-data/date"

chave_ok="age1ql3z7hjy54pw3hyww5ayyfg7zqgvc7w3j2elw8zmrj2kg5sfn9aqmcac8p"

# --- utilitários ----------------------------------------------------------------------------
# Prepara um caso novo: projeto com o backup.sh, o .env dado (@REMOTO@ vira a pasta do "remoto")
novo_caso() {
  nome="$1"; total=$((total + 1)); erros=()
  caso="$tmp/caso$total"
  mkdir -p "$caso/proj/deploy" "$caso/destino" "$caso/remoto"
  cp "$raiz/deploy/backup.sh" "$caso/proj/deploy/"
  local conteudo="${2:-}"
  printf '%b' "${conteudo//@REMOTO@/$caso/remoto}" > "$caso/proj/.env"
  export STUB_LOG="$caso/stubs.log"; : > "$STUB_LOG"
}
# Roda o backup do caso, de fora da pasta do projeto (como o cron), sem as BACKUP_* da máquina
executar() {
  saida="$(cd / && env -u BACKUP_CHAVE_PUBLICA -u BACKUP_REMOTO -u BACKUP_DIAS PATH="$tmp/bin:$PATH" \
    "$@" bash "$caso/proj/deploy/backup.sh" "$caso/destino" 2>&1)"
  codigo=$?
}
esperar() { if ! eval "$1"; then erros+=("$2"); fi; }
fim_do_caso() {
  if [[ ${#erros[@]} -eq 0 ]]; then
    echo "ok    - $nome"
  else
    falhas=$((falhas + 1))
    echo "FALHA - $nome"
    printf '        %s\n' "${erros[@]}"
    printf '        saída: %s\n' "$saida"
  fi
}

# --- backup.sh ------------------------------------------------------------------------------
novo_caso "sem variáveis: backup só local e sem cifra, com aviso (como antes)"
executar
esperar '[[ $codigo -eq 0 ]]' "código $codigo, esperado 0"
esperar 'compgen -G "$caso/destino/backup-*.sql.gz" >/dev/null' "sem o .sql.gz"
esperar 'gunzip -c "$caso"/destino/backup-*.sql.gz | grep -q "INSERT INTO"' "dump não está no arquivo"
esperar '[[ "$saida" == *"AVISO: sem BACKUP_REMOTO"* ]]' "sem o aviso"
esperar '! grep -qE "^(age|rclone)" "$STUB_LOG"' "chamou age ou rclone"
esperar 'compgen -G "$caso/destino/backup-[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]Z.sql.gz" >/dev/null' \
  "nome fora do formato backup-AAAA-MM-DD_HHMMSSZ: $(ls "$caso/destino")"
fim_do_caso

novo_caso "chave e remoto no .env com comentário, aspas e CRLF: cifra, não grava aberto e envia" \
  "BACKUP_CHAVE_PUBLICA=\"$chave_ok\"   # comentário\r\nBACKUP_REMOTO='@REMOTO@'\r\nBACKUP_DIAS=14 # dias\r\n"
executar
esperar '[[ $codigo -eq 0 ]]' "código $codigo, esperado 0"
esperar 'grep -qx "age -r $chave_ok" "$STUB_LOG"' "age não recebeu a chave limpa"
esperar 'compgen -G "$caso/destino/backup-*.sql.gz.age" >/dev/null' "sem o .sql.gz.age local"
esperar '! compgen -G "$caso/destino/backup-*.sql.gz" >/dev/null' "gravou a versão aberta"
esperar 'head -c 21 "$caso"/destino/*.age | grep -q "age-encryption.org/v1"' "arquivo não passou pelo age"
esperar 'grep -q -- "--ignore-existing" "$STUB_LOG"' "rclone sem --ignore-existing"
esperar 'compgen -G "$caso/remoto/backup-*.sql.gz.age" >/dev/null' "não chegou ao remoto"
fim_do_caso

novo_caso "remoto sem chave: recusa antes do dump e não grava nada" "BACKUP_REMOTO=oci:balde\n"
executar
esperar '[[ $codigo -eq 1 ]]' "código $codigo, esperado 1"
esperar '[[ "$saida" == *"sem cifra"* ]]' "mensagem errada"
esperar '[[ -z "$(ls -A "$caso/destino")" ]]' "gravou arquivo"
esperar '! grep -q "^docker" "$STUB_LOG"' "chegou a fazer o dump"
fim_do_caso

for chave_ruim in "ssh-rsa AAAA" "age1abc def" "age1ABC" "age1"; do
  novo_caso "chave inválida ($chave_ruim): recusa antes do dump" "BACKUP_CHAVE_PUBLICA=$chave_ruim\n"
  executar
  esperar '[[ $codigo -eq 1 ]]' "código $codigo, esperado 1"
  esperar '! grep -q "^docker" "$STUB_LOG"' "chegou a fazer o dump"
  fim_do_caso
done

novo_caso "BACKUP_DIAS inválido: recusa antes do dump" "BACKUP_DIAS=quatorze\n"
executar
esperar '[[ $codigo -eq 1 ]]' "código $codigo, esperado 1"
esperar '! grep -q "^docker" "$STUB_LOG"' "chegou a fazer o dump"
fim_do_caso

novo_caso "envio falha: sai com erro e mantém a cópia local cifrada" \
  "BACKUP_CHAVE_PUBLICA=$chave_ok\nBACKUP_REMOTO=oci:balde\n"
executar STUB_RCLONE_FALHA=1
esperar '[[ $codigo -eq 1 ]]' "código $codigo, esperado 1"
esperar '[[ "$saida" == *"cópia local foi mantida"* ]]' "mensagem errada"
esperar 'compgen -G "$caso/destino/backup-*.sql.gz.age" >/dev/null' "apagou a cópia local"
fim_do_caso

novo_caso "dump falha: sai com erro e não deixa arquivo (nem .parcial)" "BACKUP_CHAVE_PUBLICA=$chave_ok\n"
executar STUB_DOCKER_FALHA=1
esperar '[[ $codigo -ne 0 ]]' "código $codigo, esperado erro"
esperar '[[ -z "$(ls -A "$caso/destino")" ]]' "deixou arquivo: $(ls -A "$caso/destino")"
fim_do_caso

novo_caso "reenvio: um backup que não chegou ao remoto vai no envio seguinte" \
  "BACKUP_CHAVE_PUBLICA=$chave_ok\nBACKUP_REMOTO=@REMOTO@\n"
printf 'cifrado' > "$caso/destino/backup-2000-01-01_0300.sql.gz.age"
executar
esperar '[[ $codigo -eq 0 ]]' "código $codigo, esperado 0"
esperar '[[ -e "$caso/remoto/backup-2000-01-01_0300.sql.gz.age" ]]' "o backup antigo não foi reenviado"
esperar '[[ $(ls "$caso/remoto" | wc -l) -eq 2 ]]' "remoto deveria ter o antigo e o do dia: $(ls "$caso/remoto")"
fim_do_caso

novo_caso "aviso sobre backups antigos sem cifra quando a chave é ligada" "BACKUP_CHAVE_PUBLICA=$chave_ok\n"
printf 'aberto' | gzip > "$caso/destino/backup-2000-01-01_0300.sql.gz"
executar
esperar '[[ $codigo -eq 0 ]]' "código $codigo, esperado 0"
esperar '[[ "$saida" == *"ainda há backups sem cifra"* ]]' "sem o aviso"
fim_do_caso

novo_caso "rotação: apaga os backups mais velhos que BACKUP_DIAS e mantém o do dia" "BACKUP_DIAS=14\n"
printf 'velho' > "$caso/destino/backup-2000-01-01_0300.sql.gz.age"
printf 'velho' | gzip > "$caso/destino/backup-2000-01-01_0300.sql.gz"
touch -d '20 days ago' "$caso"/destino/backup-2000-01-01_0300.*
executar
esperar '[[ $codigo -eq 0 ]]' "código $codigo, esperado 0"
esperar '! compgen -G "$caso/destino/backup-2000-*" >/dev/null' "não apagou os velhos"
esperar '[[ $(ls "$caso/destino" | wc -l) -eq 1 ]]' "deveria sobrar só o do dia: $(ls "$caso/destino")"
fim_do_caso

novo_caso "mesmo nome já gravado: recusa antes do dump e não sobrescreve" "BACKUP_CHAVE_PUBLICA=$chave_ok\n"
printf 'original' > "$caso/destino/backup-2030-01-01_030000Z.sql.gz.age"
executar STUB_DATA=2030-01-01_030000Z PATH="$tmp/bin-data:$tmp/bin:$PATH"
esperar '[[ $codigo -eq 1 && "$saida" == *"já existe"* ]]' "código $codigo, esperado 1"
esperar '[[ "$(cat "$caso/destino/backup-2030-01-01_030000Z.sql.gz.age")" == original ]]' "sobrescreveu o backup"
esperar '! grep -q "^docker" "$STUB_LOG"' "chegou a fazer o dump"
fim_do_caso

novo_caso "mesmo nome gravado durante o dump: sai com erro, não sobrescreve e não deixa .parcial" \
  "BACKUP_CHAVE_PUBLICA=$chave_ok\n"
executar STUB_DATA=2030-01-01_030000Z PATH="$tmp/bin-data:$tmp/bin:$PATH" \
  STUB_DOCKER_CRIA="$caso/destino/backup-2030-01-01_030000Z.sql.gz.age"
esperar '[[ $codigo -eq 1 && "$saida" == *"nada foi sobrescrito"* ]]' "código $codigo, esperado 1"
esperar '[[ "$(cat "$caso/destino/backup-2030-01-01_030000Z.sql.gz.age")" == outro ]]' "sobrescreveu o backup"
esperar '! compgen -G "$caso/destino/*.parcial*" >/dev/null' "deixou .parcial"
fim_do_caso

# --- testar-restauracao.sh (recusas antes de subir o MySQL) ---------------------------------
rodar_restauracao() {
  export STUB_LOG="$tmp/restauracao.log"; : > "$STUB_LOG"
  saida=""; codigo=0
  saida="$(env PATH="$tmp/bin:$PATH" "$@" bash "$raiz/deploy/testar-restauracao.sh" 2>&1)"
  codigo=$?
}
printf 'AGE-SECRET-KEY-FALSA\n' > "$tmp/chave.txt"

nome="restauração sem a chave privada: recusa"; total=$((total + 1)); erros=()
rodar_restauracao BACKUP_CHAVE_PRIVADA="$tmp/nao-existe.txt" BACKUP_REMOTO=oci:balde
esperar '[[ $codigo -eq 1 && "$saida" == *"chave privada não encontrada"* ]]' "código $codigo"
esperar '! grep -q "^docker run" "$STUB_LOG"' "subiu o MySQL"
fim_do_caso

nome="restauração: backup com data no futuro no remoto é recusado"; total=$((total + 1)); erros=()
rodar_restauracao BACKUP_CHAVE_PRIVADA="$tmp/chave.txt" BACKUP_REMOTO=oci:balde \
  STUB_RCLONE_LSF="backup-2001-01-01_0300.sql.gz.age backup-9999-12-31_2359.sql.gz.age"
esperar '[[ $codigo -eq 1 && "$saida" == *"data no futuro"* ]]' "código $codigo"
esperar '! grep -q "^rclone copy" "$STUB_LOG"' "baixou o arquivo"
esperar '! grep -q "^docker run" "$STUB_LOG"' "subiu o MySQL"
fim_do_caso

nome="restauração: escolhe o mais recente entre nomes antigos (_HHMM) e novos (_HHMMSSZ)"; total=$((total + 1)); erros=()
rodar_restauracao BACKUP_CHAVE_PRIVADA="$tmp/chave.txt" BACKUP_REMOTO=oci:balde \
  STUB_RCLONE_LSF="backup-2001-01-01_0300.sql.gz.age backup-2001-01-01_030000Z.sql.gz.age backup-2000-12-31_235959Z.sql.gz.age"
esperar '[[ "$saida" != *"data no futuro"* ]]' "recusou um backup do passado"
esperar '[[ "$saida" == *"baixando backup-2001-01-01_030000Z.sql.gz.age"* ]]' "escolheu o arquivo errado"
fim_do_caso

echo
echo "$((total - falhas)) de $total casos passaram"
[[ $falhas -eq 0 ]]
