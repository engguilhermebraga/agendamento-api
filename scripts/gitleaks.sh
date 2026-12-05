#!/usr/bin/env bash
# Procura senhas, chaves e tokens em todo o histórico do Git com o gitleaks (pelo Docker).
# Roda no CI (job "Segredos no histórico (gitleaks)" do ci.yml) e na máquina: scripts/gitleaks.sh
#
# Lê todos os commits do HEAD (no PR, a main mais os commits do PR), inclusive o que foi escrito à
# mão na resolução de conflito de um merge (--diff-merges=remerge; sem isso o git log não mostra o
# diff dos merges). --redact: o log do CI é público, então o valor encontrado aparece como REDACTED.
# --no-color: sem ele, o log mostra até 20 caracteres em volta do achado, e um segundo segredo na
# mesma linha sairia sem máscara; com ele, só o trecho achado, já mascarado.
# Falso positivo e segredo real: ver o .gitleaksignore.
set -euo pipefail

# Imagem oficial fixa por versão e digest (fora do Dependabot). Para atualizar, troque os dois
# ("docker pull ghcr.io/gitleaks/gitleaks:vX.Y.Z" mostra o digest) e a versão na tabela do README.
IMAGEM="ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f"

cd "$(git rev-parse --show-toplevel)"

# Com só parte do histórico (clone com --depth), o resultado não vale: um segredo posto e tirado
# num commit antigo some, e as ocorrências já conferidas voltam com outro commit.
if [ "$(git rev-parse --is-shallow-repository)" = "true" ]; then
  echo "gitleaks: o clone tem só parte do histórico. Rode \"git fetch --unshallow\" e tente de novo." >&2
  exit 2
fi

saida="$(mktemp)"
trap 'rm -f "$saida"' EXIT

set +e
docker run --rm -v "$PWD:/repo" -w /repo "$IMAGEM" \
  git . --redact --verbose --no-banner --no-color --log-opts="--full-history --diff-merges=remerge HEAD" 2>&1 | tee "$saida"
status="${PIPESTATUS[0]}"
set -e

# Com vazamento (1) ou erro do próprio gitleaks, vale o código de saída dele.
if [ "$status" -ne 0 ]; then
  exit "$status"
fi

# Quando o git falha dentro do container (dono da pasta, SELinux, Docker sem root...), o gitleaks
# mostra o erro, lê 0 commits, diz "no leaks found" e sai com 0. Aí o resultado não vale.
limpa="$(sed 's/\x1b\[[0-9;]*m//g' "$saida")"
if ! grep -Eq ' [1-9][0-9]* commits scanned' <<<"$limpa" || grep -Eq '^[^ ]+ ERR ' <<<"$limpa"; then
  echo "gitleaks: o histórico não foi lido (veja o erro acima), então o resultado não vale." >&2
  exit 2
fi
