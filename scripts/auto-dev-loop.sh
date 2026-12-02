#!/usr/bin/env bash
# Loop autônomo: processa tasks.md tarefa por tarefa, cada uma numa sessão limpa do Claude Code
# (implementação → testes → auditoria do qa-reviewer → resultado), até não restar "- [ ]".
#
# Uso:  scripts/auto-dev-loop.sh [--dry-run] [--help]
#
# Configuração por variáveis de ambiente (valores padrão entre parênteses):
#   MAX_CYCLES       sessões no máximo nesta execução (15)
#   MAX_ATTEMPTS     submissões ao QA por tarefa antes de bloquear (3)
#   MAX_STALLS       sessões seguidas sem nenhum progresso antes de parar (2)
#   MAX_TURNS        turnos por sessão do Claude (80)
#   MAX_BUDGET_USD   teto estimado de gasto por sessão; vazio desliga (5)
#   PERMISSION_MODE  modo de permissão do Claude (acceptEdits)
#   MODEL            modelo do Claude; vazio usa o padrão
#   AUTO_BRANCH      1 = se estiver na main/master, cria um branch melhoria/auto-loop-<data> (1)
#   ALLOW_DIRTY      1 = permite começar com alterações não commitadas (0)
#
# Códigos de saída: 0 fila concluída · 2 tarefa bloqueada · 3 sem progresso
#                   4 limite de ciclos atingido · 1 erro de configuração
set -uo pipefail

MAX_CYCLES="${MAX_CYCLES:-15}"
MAX_ATTEMPTS="${MAX_ATTEMPTS:-3}"
MAX_STALLS="${MAX_STALLS:-2}"
MAX_TURNS="${MAX_TURNS:-80}"
MAX_BUDGET_USD="${MAX_BUDGET_USD-5}"
PERMISSION_MODE="${PERMISSION_MODE:-acceptEdits}"
MODEL="${MODEL:-}"
AUTO_BRANCH="${AUTO_BRANCH:-1}"
ALLOW_DIRTY="${ALLOW_DIRTY:-0}"
DRY_RUN=0

case "${1:-}" in
  --dry-run) DRY_RUN=1 ;;
  -h|--help) sed -n '2,22p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
  "") ;;
  *) echo "Opção desconhecida: $1 (use --help)"; exit 1 ;;
esac

ROOT="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
cd "$ROOT" || exit 1
TASKS="tasks.md"; QALOG="QA_LOG.md"; LOGDIR=".claude/auto-dev/logs"

# ---------- saída no terminal ----------
if [ -t 1 ]; then B=$'\e[1m'; G=$'\e[32m'; R=$'\e[31m'; Y=$'\e[33m'; C=$'\e[36m'; N=$'\e[0m'; else B=""; G=""; R=""; Y=""; C=""; N=""; fi
titulo() { printf '\n%s━━━ %s ━━━%s\n' "$B$C" "$*" "$N"; }
ok()     { printf '%s✓ %s%s\n' "$G" "$*" "$N"; }
falha()  { printf '%s✗ %s%s\n' "$R" "$*" "$N"; }
aviso()  { printf '%s⚠ %s%s\n' "$Y" "$*" "$N"; }

# ---------- leitura de tasks.md ----------
proxima_linha() { grep -m1 -E '^- \[ \] ' "$TASKS"; }
id_da_linha()   { sed -nE 's/.*\*\*(T[0-9]+)[^*]*\*\*.*/\1/p' <<<"$1"; }
titulo_linha()  { sed -nE 's/.*\*\*T[0-9]+ — ([^*]*)\*\*.*/\1/p' <<<"$1"; }
linha_do_id()   { grep -m1 -E "^- \[.\] \*\*$1 " "$TASKS"; }
estado_do_id()  { linha_do_id "$1" | sed -nE 's/^- \[(.)\].*/\1/p'; }
tentativas()    { sed -nE 's/.*\[tentativas: ([0-9]+)\/[0-9]+\].*/\1/p' <<<"$1"; }
ha_bloqueada()  { grep -qE '^- \[!\] ' "$TASKS"; }
pendentes()     { grep -cE '^- \[ \] ' "$TASKS" || true; }

bloquear() {  # bloquear <ID> <motivo>
  sed -i -E "s/^- \[ \] (\*\*$1 )/- [!] \1/" "$TASKS"
  printf '\n## %s — %s — BLOQUEADA (pelo script)\n- Resumo: %s\n' "$(date '+%F %H:%M')" "$1" "$2" >> "$QALOG"
}

# ---------- progresso ao vivo (lê o stream-json do Claude) ----------
PROGRESSO='
import sys, json
fase = None
def say(txt): print("   " + txt, flush=True)
for line in sys.stdin:
    try:
        ev = json.loads(line)
    except Exception:
        continue
    qa = bool(ev.get("parent_tool_use_id"))
    pre = "[QA] " if qa else ""
    t = ev.get("type")
    msg = ev.get("message")
    content = (msg.get("content") if isinstance(msg, dict) else None) or []
    if not isinstance(content, list):
        content = []
    if t == "assistant":
        for c in content:
            if not isinstance(c, dict) or c.get("type") != "tool_use":
                continue
            n, i = c.get("name"), (c.get("input") or {})
            if n in ("Agent", "Task"):
                sub = i.get("subagent_type", "")
                say("🔍 Auditoria QA: qa-reviewer revisando em contexto limpo" if "qa" in sub else "🤖 subagente " + sub)
            elif n in ("Edit", "Write", "MultiEdit", "NotebookEdit") and not qa:
                if fase != "impl":
                    say("🛠  Implementação"); fase = "impl"
                say("   ✏️  " + str(i.get("file_path", "")))
            elif n == "Bash":
                cmd = (i.get("command") or "").strip().splitlines()[0][:110] if i.get("command") else ""
                if any(k in cmd for k in ("test", "verify", "pytest", "build", "lint")):
                    say("🧪 " + pre + cmd)
                elif cmd.startswith("git commit"):
                    say("📦 " + cmd)
    elif t == "user":
        for c in content:
            if isinstance(c, dict) and c.get("type") == "tool_result":
                txt = json.dumps(c.get("content"), ensure_ascii=False)
                if "VEREDITO: APROVADO" in txt:
                    say("✅ Resultado do QA: APROVADO")
                elif "VEREDITO: REPROVADO" in txt:
                    say("❌ Resultado do QA: REPROVADO, voltando para correção")
    elif t == "result":
        cost, turns, sub = ev.get("total_cost_usd"), ev.get("num_turns"), ev.get("subtype", "?")
        extra = f", ~US$ {cost:.2f}" if isinstance(cost, (int, float)) else ""
        say(f"🏁 sessão encerrada ({sub}, {turns} turnos{extra})")
'

# ---------- verificações iniciais ----------
[ -f "$TASKS" ] || { falha "tasks.md não encontrado em $ROOT"; exit 1; }
[ -f ".claude/agents/qa-reviewer.md" ] || { falha "subagente .claude/agents/qa-reviewer.md não encontrado"; exit 1; }
[ -f "$QALOG" ] || printf '# Log de auditoria de QA\n' > "$QALOG"
if [ "$DRY_RUN" = 0 ]; then
  command -v claude  >/dev/null || { falha "Claude Code (claude) não encontrado no PATH"; exit 1; }
  command -v python3 >/dev/null || { falha "python3 não encontrado"; exit 1; }
fi
mkdir -p "$LOGDIR"

GIT=0
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  GIT=1
  # tasks.md e QA_LOG.md são escritos pelo próprio ciclo. O CLAUDE.md (versionado) fica de fora para
  # um ajuste local no guia não travar o ciclo; os commits do ciclo nunca o incluem.
  SUJO="$(git status --porcelain | grep -vE " (tasks\.md|QA_LOG\.md|CLAUDE\.md)$" || true)"
  if [ -n "$SUJO" ] && [ "$ALLOW_DIRTY" != 1 ]; then
    falha "Há alterações não commitadas (além de tasks.md, QA_LOG.md e CLAUDE.md):"
    echo "$SUJO"
    echo "Faça commit ou stash antes, ou rode com ALLOW_DIRTY=1."
    exit 1
  fi
  BRANCH="$(git branch --show-current)"
  if [ "$AUTO_BRANCH" = 1 ] && { [ "$BRANCH" = main ] || [ "$BRANCH" = master ]; }; then
    NOVO="melhoria/auto-loop-$(date +%Y%m%d-%H%M)"
    if [ "$DRY_RUN" = 1 ]; then aviso "(dry-run) criaria o branch $NOVO"
    else git switch -q -c "$NOVO" && ok "Branch criado: $NOVO (a main fica intocada)"; BRANCH="$NOVO"; fi
  fi
fi

# O Maven deste projeto fica em agendamento-api/, por isso o "cd agendamento-api && ./mvnw".
ALLOWED=(Read Edit Write Grep Glob Agent
  "Bash(cd agendamento-api && ./mvnw *)" "Bash(./mvnw *)" "Bash(mvn *)" "Bash(./gradlew *)" "Bash(gradle *)"
  "Bash(npm *)" "Bash(npx *)" "Bash(pnpm *)" "Bash(yarn *)"
  "Bash(pytest *)" "Bash(python -m pytest *)" "Bash(python3 -m pytest *)" "Bash(go test *)" "Bash(go build *)"
  "Bash(bash tests/*)" "Bash(ls *)" "Bash(cat *)"
  "Bash(git status *)" "Bash(git diff *)" "Bash(git log *)" "Bash(git add *)" "Bash(git commit *)"
  "Bash(git branch --show-current)" "Bash(git rev-parse *)" "Bash(date *)")
# Proibidos: publicar, desfazer ou trocar de branch é decisão humana (o script já cria o branch quando precisa).
DISALLOWED=("Bash(git push *)" "Bash(git reset *)" "Bash(git checkout *)" "Bash(git switch *)"
  "Bash(git stash *)" "Bash(git rebase *)" "Bash(git merge *)" "Bash(gh *)" "Bash(rm -rf *)")

titulo "Ciclo autônomo · $(pendentes) tarefa(s) pendente(s) · máximo de $MAX_CYCLES sessões"

CICLO=0; STALLS=0; APROVADAS=0
while :; do
  if ha_bloqueada; then
    falha "Há tarefa bloqueada em tasks.md:"; grep -E '^- \[!\] ' "$TASKS"
    echo "Veja o motivo no fim de $QALOG, resolva e volte a tarefa para '- [ ]' com tentativas zeradas."
    exit 2
  fi
  LINHA="$(proxima_linha)"
  if [ -z "$LINHA" ]; then
    titulo "Fila concluída 🎉  ($APROVADAS aprovada(s) nesta execução)"
    [ "$GIT" = 1 ] && [ "$APROVADAS" -gt 0 ] && echo "Revise e abra o PR:  git log --oneline -$APROVADAS && gh pr create --fill"
    exit 0
  fi
  if [ "$CICLO" -ge "$MAX_CYCLES" ]; then
    aviso "Limite de $MAX_CYCLES sessões atingido. Ainda há $(pendentes) tarefa(s). Rode de novo para continuar."
    exit 4
  fi

  ID="$(id_da_linha "$LINHA")"; NOME="$(titulo_linha "$LINHA")"; ANTES="$(tentativas "$LINHA")"; ANTES="${ANTES:-0}"
  if [ -z "$ID" ]; then falha "Linha fora do formato esperado em tasks.md:"; echo "$LINHA"; exit 1; fi
  if [[ "$NOME" == Exemplo:* ]]; then falha "tasks.md ainda tem as tarefas de exemplo ($ID). Escreva as tarefas reais antes."; exit 1; fi
  if [ "$ANTES" -ge "$MAX_ATTEMPTS" ]; then
    bloquear "$ID" "limite de $MAX_ATTEMPTS tentativas atingido sem aprovação"
    falha "$ID bloqueada: $MAX_ATTEMPTS tentativas sem aprovação."; exit 2
  fi

  CICLO=$((CICLO + 1))
  titulo "Sessão $CICLO/$MAX_CYCLES · $ID — $NOME · tentativas $ANTES/$MAX_ATTEMPTS"
  echo "   Etapas: Implementação → Testes → Auditoria QA → Resultado"

  PROMPT="Processe somente a tarefa $ID de tasks.md, seguindo à risca a seção \"Ciclo Autônomo de Execução e QA\" do CLAUDE.md: implemente com testes, rode build e testes, incremente o contador de tentativas, chame o subagente qa-reviewer, registre o veredito em QA_LOG.md e repita a correção enquanto houver tentativas. Se aprovada: marque - [x], registre e faça o commit (git add só com os caminhos da tarefa, nunca -A, nunca o CLAUDE.md). Se a $MAX_ATTEMPTS.ª tentativa for reprovada ou houver uma decisão que não está nos critérios: marque - [!] e registre o motivo. Ao terminar esta tarefa, encerre sem começar a próxima: o script cuida de avançar."

  CMD=(claude -p "$PROMPT" --output-format stream-json --verbose
       --permission-mode "$PERMISSION_MODE" --max-turns "$MAX_TURNS"
       --allowedTools "${ALLOWED[@]}" --disallowedTools "${DISALLOWED[@]}")
  [ -n "$MAX_BUDGET_USD" ] && CMD+=(--max-budget-usd "$MAX_BUDGET_USD")
  [ -n "$MODEL" ] && CMD+=(--model "$MODEL")

  if [ "$DRY_RUN" = 1 ]; then
    echo "   (dry-run) comando: ${CMD[*]:0:2} \"…\" ${CMD[*]:3}"
    exit 0
  fi

  HEAD_ANTES="$([ "$GIT" = 1 ] && git rev-parse HEAD 2>/dev/null || true)"
  LOG="$LOGDIR/$(date +%Y%m%d-%H%M%S)-$ID.jsonl"
  "${CMD[@]}" 2>&1 | tee "$LOG" | python3 -c "$PROGRESSO"
  RC="${PIPESTATUS[0]}"
  [ "$RC" -ne 0 ] && aviso "o Claude encerrou com código $RC (limite de turnos/gasto ou erro). Log: $LOG"

  ESTADO="$(estado_do_id "$ID")"; DEPOIS="$(tentativas "$(linha_do_id "$ID")")"; DEPOIS="${DEPOIS:-0}"
  case "$ESTADO" in
    x)
      APROVADAS=$((APROVADAS + 1)); STALLS=0
      ok "Resultado: $ID APROVADA pelo qa-reviewer (tentativas $DEPOIS/$MAX_ATTEMPTS)"
      if [ "$GIT" = 1 ] && [ "$(git rev-parse HEAD 2>/dev/null)" = "$HEAD_ANTES" ]; then
        aviso "nenhum commit foi feito para $ID. Confira com git status antes de seguir."
      fi ;;
    '!')
      falha "Resultado: $ID BLOQUEADA. Motivo no fim de $QALOG."; exit 2 ;;
    *)
      if [ "$DEPOIS" -gt "$ANTES" ]; then
        STALLS=0; aviso "Resultado: $ID ainda não aprovada (tentativas $DEPOIS/$MAX_ATTEMPTS). Continua na próxima sessão."
      else
        STALLS=$((STALLS + 1)); aviso "Resultado: sessão sem progresso em $ID ($STALLS/$MAX_STALLS). Log: $LOG"
        if [ "$STALLS" -ge "$MAX_STALLS" ]; then
          bloquear "$ID" "$MAX_STALLS sessões seguidas sem progresso (veja $LOG)"
          falha "$ID bloqueada por falta de progresso."; exit 3
        fi
      fi ;;
  esac
done
