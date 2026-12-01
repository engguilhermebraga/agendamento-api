# Log de auditoria de QA

> Uma entrada por submissão ao `qa-reviewer`, a mais recente no fim. Versionado junto com o código: é o histórico de por que cada tarefa foi aprovada ou bloqueada.
>
> Formato de cada entrada:
>
> ```
> ## AAAA-MM-DD HH:MM — T<n> — tentativa <k>/3 — APROVADO | REPROVADO | BLOQUEADA
> - Resumo: <o que foi validado ou o que falhou, em 1 a 3 linhas>
> - Commit: <hash curto, se aprovado>
> ```

## 2026-12-01 01:28 — T1 — tentativa 1/3 — APROVADO
- Resumo: origens do CORS da API vêm de `app.cors.allowed-origins` (`CORS_ALLOWED_ORIGINS`); dev com padrão `http://localhost:3000`, prod sem padrão (nenhuma origem) e `*` recusado na inicialização. Validados os 5 critérios: preflight com origem listada e não listada, resolução por perfil, documentação no prod/README e repasse no docker compose. `./mvnw verify`: 340 testes, 0 falhas.
- Commit: o próprio commit que traz esta entrada (`feat: CORS da API configurável por variável de ambiente (T1)`); o hash não cabe aqui sem mudar o commit
