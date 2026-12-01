# Fila de tarefas

> Processada de cima para baixo, uma tarefa por vez, pelo ciclo autônomo (veja "Ciclo Autônomo de Execução e QA" no `CLAUDE.md`).
>
> Formato obrigatório de cada tarefa (o script `scripts/auto-dev-loop.sh` lê exatamente este padrão):
> `- [ ] **T<número> — <título curto>** [tentativas: 0/3]`, seguida dos critérios de aceite indentados.
>
> Estados: `- [ ]` pendente · `- [x]` aprovada pelo qa-reviewer · `- [!]` bloqueada (precisa de você).
> Para liberar uma bloqueada: resolva o motivo registrado em `QA_LOG.md`, volte para `- [ ]` e zere as tentativas.

- [ ] **T1 — CORS da API configurável por variável de ambiente** [tentativas: 0/3]
  - Contexto: hoje a origem permitida está fixa em `http://localhost:3000` no `SecurityConfig.corsConfigurationSource()`. Um front em outro domínio não consegue chamar a API sem mudar código.
  - Critérios de aceite:
    - [ ] As origens vêm da propriedade `app.cors.allowed-origins` (lista separada por vírgula), lida da variável de ambiente `CORS_ALLOWED_ORIGINS`.
    - [ ] No perfil dev, o padrão continua `http://localhost:3000`. No perfil prod não há padrão permissivo: sem a variável, nenhuma origem externa é liberada (nunca `*` com credenciais).
    - [ ] Teste de integração: preflight `OPTIONS /api/v1/servicos` com `Origin` permitida recebe `Access-Control-Allow-Origin`; com origem não listada, não recebe.
    - [ ] A variável aparece documentada no `application-prod.properties` (comentário) e no README.
    - [ ] Testes cobrindo os critérios acima e `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: métodos e cabeçalhos permitidos, cadeia de segurança do painel e do portal.

- [ ] **T2 — 401 e 403 da API no mesmo JSON de erro da API** [tentativas: 0/3]
  - Contexto: em `/api/**`, sem token a resposta é 401 sem corpo (`HttpStatusEntryPoint`) e o 403 sai no formato padrão do Spring, diferente do `GlobalExceptionHandler`.
  - Critérios de aceite:
    - [ ] 401 em `/api/**` (sem token, token inválido ou expirado) devolve `application/json` com os mesmos campos de erro que o `GlobalExceptionHandler` usa, mensagem genérica, sem stack trace nem detalhe do token.
    - [ ] 403 em `/api/**` (ex.: perfil USER fazendo `POST /api/v1/servicos`) devolve o mesmo formato JSON com status 403.
    - [ ] O formato é montado num lugar só, reaproveitado pelo handler e pela segurança (sem duplicar a estrutura do JSON).
    - [ ] O painel (`/web/**`) e o portal continuam com o comportamento atual (redirecionar para login / página de erro).
    - [ ] Testes de integração para 401 sem token, 401 com token inválido e 403 por perfil; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: 404 de rota inexistente e 405 (ficam para outra tarefa).

- [ ] **T3 — Erro claro na inicialização do prod quando falta configuração do banco** [tentativas: 0/3]
  - Contexto: sem `DB_URL`, `DB_USER` ou `DB_PASSWORD` no perfil prod, a aplicação falha com mensagens confusas (`'url' must start with "jdbc"`, `Access denied`).
  - Critérios de aceite:
    - [ ] No perfil prod, se `DB_URL`, `DB_USER` ou `DB_PASSWORD` estiver ausente ou vazia, a aplicação para na inicialização com uma mensagem que diz exatamente quais variáveis faltam (sem imprimir o valor de nenhuma).
    - [ ] Se `DB_URL` não começar com `jdbc:`, a mensagem diz isso.
    - [ ] Nos perfis dev e test nada muda.
    - [ ] Teste unitário da checagem cobrindo: tudo presente, cada variável faltando, URL sem `jdbc:`; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: `JWT_SECRET` e `ADMIN_*` (já têm checagem própria), trocar de banco.

- [ ] **T4 — Cadastro do portal sem revelar se o e-mail ou CPF já existe** [tentativas: 0/3]
  - Contexto: no cadastro público do portal, a mensagem de erro repete o e-mail/CPF e confirma que ele já está cadastrado (enumeração de usuários).
  - Critérios de aceite:
    - [ ] No portal (`PortalHomeController`), cadastro com e-mail ou CPF já existente mostra uma mensagem genérica única, sem repetir o dado digitado e sem dizer qual dos dois conflitou.
    - [ ] O cadastro recusado continua contando no limite de tentativas do portal (`LimitesDoPortal`).
    - [ ] A API administrativa (`POST /api/v1/clientes`, autenticada) e o painel continuam com a mensagem atual.
    - [ ] O log continua registrando a tentativa, sem gravar o CPF completo.
    - [ ] Testes cobrindo e-mail duplicado e CPF duplicado no portal; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: fluxo de ativação e de redefinição de senha.
