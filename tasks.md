# Fila de tarefas

> Processada de cima para baixo, uma tarefa por vez, pelo ciclo autônomo (veja "Ciclo Autônomo de Execução e QA" no `CLAUDE.md`).
>
> Formato obrigatório de cada tarefa (o script `scripts/auto-dev-loop.sh` lê exatamente este padrão):
> `- [ ] **T<número> — <título curto>** [tentativas: 0/3]`, seguida dos critérios de aceite indentados.
>
> Estados: `- [ ]` pendente · `- [x]` aprovada pelo qa-reviewer · `- [!]` bloqueada (precisa de você).
> Para liberar uma bloqueada: resolva o motivo registrado em `QA_LOG.md`, volte para `- [ ]` e zere as tentativas.

- [x] **T1 — CORS da API configurável por variável de ambiente** [tentativas: 1/3]
  - Contexto: hoje a origem permitida está fixa em `http://localhost:3000` no `SecurityConfig.corsConfigurationSource()`. Um front em outro domínio não consegue chamar a API sem mudar código.
  - Critérios de aceite:
    - [x] As origens vêm da propriedade `app.cors.allowed-origins` (lista separada por vírgula), lida da variável de ambiente `CORS_ALLOWED_ORIGINS`.
    - [x] No perfil dev, o padrão continua `http://localhost:3000`. No perfil prod não há padrão permissivo: sem a variável, nenhuma origem externa é liberada (nunca `*` com credenciais).
    - [x] Teste de integração: preflight `OPTIONS /api/v1/servicos` com `Origin` permitida recebe `Access-Control-Allow-Origin`; com origem não listada, não recebe.
    - [x] A variável aparece documentada no `application-prod.properties` (comentário) e no README.
    - [x] Testes cobrindo os critérios acima e `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: métodos e cabeçalhos permitidos, cadeia de segurança do painel e do portal.

- [x] **T2 — 401 e 403 da API no mesmo JSON de erro da API** [tentativas: 1/3]
  - Contexto: em `/api/**`, sem token a resposta é 401 sem corpo (`HttpStatusEntryPoint`) e o 403 sai no formato padrão do Spring, diferente do `GlobalExceptionHandler`.
  - Critérios de aceite:
    - [x] 401 em `/api/**` (sem token, token inválido ou expirado) devolve `application/json` com os mesmos campos de erro que o `GlobalExceptionHandler` usa, mensagem genérica, sem stack trace nem detalhe do token.
    - [x] 403 em `/api/**` (ex.: perfil USER fazendo `POST /api/v1/servicos`) devolve o mesmo formato JSON com status 403.
    - [x] O formato é montado num lugar só, reaproveitado pelo handler e pela segurança (sem duplicar a estrutura do JSON).
    - [x] O painel (`/web/**`) e o portal continuam com o comportamento atual (redirecionar para login / página de erro).
    - [x] Testes de integração para 401 sem token, 401 com token inválido e 403 por perfil; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: 404 de rota inexistente e 405 (ficam para outra tarefa).

- [x] **T3 — Erro claro na inicialização do prod quando falta configuração do banco** [tentativas: 2/3]
  - Contexto: sem `DB_URL`, `DB_USER` ou `DB_PASSWORD` no perfil prod, a aplicação falha com mensagens confusas (`'url' must start with "jdbc"`, `Access denied`).
  - Critérios de aceite:
    - [x] No perfil prod, se `DB_URL`, `DB_USER` ou `DB_PASSWORD` estiver ausente ou vazia, a aplicação para na inicialização com uma mensagem que diz exatamente quais variáveis faltam (sem imprimir o valor de nenhuma).
    - [x] Se `DB_URL` não começar com `jdbc:`, a mensagem diz isso.
    - [x] Nos perfis dev e test nada muda.
    - [x] Teste unitário da checagem cobrindo: tudo presente, cada variável faltando, URL sem `jdbc:`; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: `JWT_SECRET` e `ADMIN_*` (já têm checagem própria), trocar de banco.

- [x] **T4 — Cadastro do portal sem revelar se o e-mail ou CPF já existe** [tentativas: 1/3]
  - Contexto: no cadastro público do portal, a mensagem de erro repete o e-mail/CPF e confirma que ele já está cadastrado (enumeração de usuários).
  - Critérios de aceite:
    - [x] No portal (`PortalHomeController`), cadastro com e-mail ou CPF já existente mostra uma mensagem genérica única, sem repetir o dado digitado e sem dizer qual dos dois conflitou.
    - [x] O cadastro recusado continua contando no limite de tentativas do portal (`LimitesDoPortal`).
    - [x] A API administrativa (`POST /api/v1/clientes`, autenticada) e o painel continuam com a mensagem atual.
    - [x] O log continua registrando a tentativa, sem gravar o CPF completo.
    - [x] Testes cobrindo e-mail duplicado e CPF duplicado no portal; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: fluxo de ativação e de redefinição de senha.

- [x] **T5 — 404 de rota inexistente e 405 da API no mesmo JSON de erro da API** [tentativas: 1/3]
  - Contexto: em `/api/**`, uma rota que não existe (404) e um método não mapeado (405) não chegam a nenhum controller. Por isso não passam pelo `GlobalExceptionHandler`, restrito por `assignableTypes` para não interferir no Swagger UI e no console H2, e saem no formato padrão do Spring Boot (`timestamp`, `status`, `error`, `path`). O README registra isso como exceção na seção "Erros da API".
  - Critérios de aceite:
    - [x] Rota inexistente em `/api/**` com acesso liberado (ex.: `GET /api/v1/rota-inexistente` com token válido, `GET /api/v1/auth/inexistente` sem token) devolve 404 em `application/json` com os campos do `CorpoDeErro` (`timestamp`, `status`, `erro`, `mensagem`), mensagem genérica, sem repetir o caminho pedido e sem o campo `path`.
    - [x] Método não mapeado em `/api/**` (ex.: `GET /api/v1/auth/login`, que só aceita POST) devolve 405 no mesmo formato JSON, mantendo o cabeçalho `Allow` com os métodos aceitos.
    - [x] A segurança continua decidindo antes do roteamento: rota inexistente em `/api/v1/**` sem token segue com 401, e com token USER num método de escrita segue com 403. A API não revela quais rotas existem a quem não está autenticado.
    - [x] O corpo é montado só pelo `CorpoDeErro` (sem duplicar a estrutura do JSON). O `GlobalExceptionHandler` mantém o escopo restrito, ou, se o escopo mudar, o Swagger UI (`/swagger-ui.html`, `/api-docs`) e o console H2 continuam funcionando, com teste provando.
    - [x] Fora de `/api/**` nada muda: 404 no painel (`/web/...`) e no portal (`/portal/...`) continua na página de erro HTML atual.
    - [x] Sem stack trace, nome de classe ou mensagem interna da exceção no corpo.
    - [x] README ("Erros da API": tabela com o 405 e remoção do parágrafo que trata 404/405 como exceção) e Javadoc do `GlobalExceptionHandler` atualizados.
    - [x] Testes de integração: 404 com token, 404 em rota pública da API sem token, 405 com `Allow`, 401 em rota inexistente sem token e 404 HTML no painel/portal; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: 406, 415 e outros erros já tratados nos controllers; mudar o formato do `CorpoDeErro`.

- [x] **T6 — `expiracao` do login da API com fuso horário (UTC)** [tentativas: 1/3]
  - Contexto: `LoginResponse.expiracao` é `LocalDateTime`, montado com `ZoneId.systemDefault()` no `AuthController`. O JSON sai sem fuso (ex.: `2026-12-02T19:05:40`), e o mesmo instante muda de significado conforme o fuso do servidor (no Docker é UTC, na máquina de dev é -03:00). O cliente não sabe quando o token expira de fato.
  - Decisão já tomada (mudança de contrato autorizada): o campo continua com o nome `expiracao`, mas passa a ser `java.time.Instant`, serializado em ISO-8601 UTC com `Z` (ex.: `2026-12-02T22:05:40Z`).
  - Critérios de aceite:
    - [x] `LoginResponse.expiracao` é `Instant`, e o `AuthController` não usa mais `ZoneId.systemDefault()` nem `LocalDateTime` para montá-lo.
    - [x] O valor é o mesmo instante do claim `exp` do token (precisão de segundos).
    - [x] O JSON de `POST /api/v1/auth/login` traz `expiracao` como texto ISO-8601 terminado em `Z`, nunca como número (timestamp).
    - [x] O resultado não depende do fuso da JVM: teste que roda com `TimeZone` padrão diferente de UTC (ex.: `America/Sao_Paulo`) e confere o mesmo texto em UTC, restaurando o fuso no fim.
    - [x] README: na seção "API REST — Obter Token JWT", um exemplo da resposta mostrando `token`, `tipo` e `expiracao` em UTC.
    - [x] Testes cobrindo os critérios acima; `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: o `timestamp` do `CorpoDeErro` e as datas dos agendamentos (continuam `LocalDateTime`); validade do token (`JWT_EXPIRATION_MS`).

- [x] **T7 — Token CSRF renovado quando a sessão do portal muda de dono** [tentativas: 1/3]
  - Contexto: o login do portal é feito no controller, não pelo `formLogin` do Spring Security, por isso o `CsrfAuthenticationStrategy` não roda. O `request.changeSessionId()` troca o id da sessão mas mantém os atributos, inclusive o token CSRF (`HttpSessionCsrfTokenRepository`, o padrão). Resultado: o token de antes do login continua valendo depois. O painel não tem esse problema, porque o `formLogin` já renova o token.
  - Critérios de aceite:
    - [x] Nos quatro pontos em que o portal chama `changeSessionId()` (login em `POST /portal/login`, cadastro com entrada automática em `POST /portal/cadastro`, ativação em `POST /portal/ativar` e logout em `POST /portal/logout`), o token CSRF também é trocado por um novo.
    - [x] A troca usa o `CsrfTokenRepository` do Spring Security (sem mecanismo de token próprio) e fica num lugar só, reaproveitado pelos quatro pontos (sem copiar o código).
    - [x] Um formulário aberto antes do login (token antigo) e enviado depois é recusado e segue o comportamento atual de CSRF inválido (redireciona para `/portal?sessaoExpirada`). Uma página carregada depois do login funciona normalmente.
    - [x] Login recusado (senha errada, limite de tentativas) não deixa o cliente preso: a página seguinte ainda envia com sucesso.
    - [x] Painel (`/web/login`) e API sem mudança de comportamento, fora o efeito aceito do critério seguinte.
    - [x] Efeito aceito (decisão de 02/12, depois do code review): painel e portal dividem a mesma sessão HTTP, e nela há um token CSRF só. Por isso a troca no portal também invalida o token de um formulário do painel aberto em outra aba do mesmo navegador: o envio volta para `/web/login?expirada`, e uma página do painel carregada depois funciona. Esse efeito fica documentado no README, junto do parágrafo sobre a troca do token, e coberto por um teste de integração: com o admin logado e uma página do painel aberta, um login no portal na mesma sessão faz o envio dessa página ser recusado, e uma página do painel carregada depois envia com sucesso.
    - [x] A `TrocaDeDonoDaSessao` funciona também numa requisição que ainda não tem sessão: cria a sessão antes de trocar o id, em vez de lançar `IllegalStateException` (erro 500). Tem teste cobrindo esse caso.
    - [x] O `CsrfDoPortalIntegrationTest` roda num contexto Spring próprio, não reaproveitado do cache de outras classes. Motivo: o `csrf()` do spring-security-test, usado em outras classes, troca o repositório do `CsrfFilter` no contexto em cache. Num contexto compartilhado, o teste não prova que o filtro e a `TrocaDeDonoDaSessao` usam o mesmo bean `csrfTokenRepository`. Formas possíveis: um `@TestPropertySource` próprio ou `@DirtiesContext(classMode = BEFORE_CLASS)`.
    - [x] Testes de integração com sessão real (MockMvc, sem `csrf()` do spring-security-test nos POSTs que provam a troca): para login, cadastro, ativação e logout, o token anterior é recusado e o novo é aceito. Os tokens renderizados mudam a cada página (`XorCsrfTokenRequestAttributeHandler`), por isso o teste confere aceite e recusa, não igualdade de texto. `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: encerrar sessões abertas ao redefinir a senha (item de backlog separado); mudar o repositório de tokens (cookie, um token por área, etc.); separar a sessão do painel e a do portal (item de backlog: também resolve a saída do painel apagar a sessão do cliente logado no portal).

- [x] **T8 — SpringDoc 3.0.3, a linha feita para o Spring Boot 4.0** [tentativas: 2/3]
  - Contexto: o `pom.xml` usa `springdoc-openapi-starter-webmvc-ui` 2.8.6, da linha do Spring Boot 3. O projeto está no Spring Boot 4.0.5, e o springdoc 3.0.3 é compilado exatamente contra o Boot 4.0.5 (as linhas 3.1.x e 3.2.x são do Boot 4.1 e 4.2).
  - Critérios de aceite:
    - [x] `springdoc-openapi-starter-webmvc-ui` na versão 3.0.3 no `pom.xml`.
    - [x] `GET /swagger-ui.html` sem login chega à interface: redireciona para a página do Swagger UI, e essa página responde 200 com HTML (teste de integração seguindo o redirecionamento).
    - [x] `GET /api-docs` sem login responde 200 com o OpenAPI listando os endpoints de `/api/v1/**` (ex.: `/api/v1/servicos` e `/api/v1/auth/login`) e o esquema `bearerAuth` (o teste atual `openApiDeclaraBearer` continua passando).
    - [x] `springdoc.paths-to-match=/api/v1/**` continua valendo: rotas do painel e do portal não aparecem no `/api-docs`.
    - [x] As propriedades `springdoc.*` dos `application*.properties` (inclusive o de teste) continuam com efeito. Se alguma mudou de nome na 3.x, o nome é ajustado.
    - [x] README (tabela de tecnologias) com a versão nova, e Javadoc do `OpenApiConfig` com o caminho real do JSON (`/api-docs`, não `/v3/api-docs`).
    - [x] `cd agendamento-api && ./mvnw verify` passando, sem aviso novo de incompatibilidade do springdoc no log de inicialização dos testes
  - Fora do escopo: subir o Spring Boot para 4.1/4.2 ou o springdoc para 3.1+; mudar as anotações de documentação dos controllers; a URL de produção fixa no `OpenApiConfig` (item de backlog: vir de variável de ambiente).

- [x] **T9 — Swagger com o endereço real do servidor, sem servidores fixos no `OpenApiConfig`** [tentativas: 1/3]
  - Contexto: o `OpenApiConfig` declara dois servidores fixos: `http://localhost:8081` ("Desenvolvimento") e `https://api.agendamento.prod.com` ("Produção", um domínio que não existe). No Swagger publicado, o "Try it out" chamaria o computador de quem visita ou um endereço inexistente. Sem servidores declarados, o springdoc usa o endereço da própria requisição. O contato também traz um e-mail fictício (`guilhermebraga@email.com`). O deploy planejado (`docker-compose.prod.yml`) roda atrás do Caddy com `SERVER_FORWARD_HEADERS_STRATEGY=native`.
  - Critérios de aceite:
    - [x] O `OpenApiConfig` não declara servidores (`addServersItem`/`servers`), e nenhum outro lugar do código fixa a URL da API. Também não entra variável de ambiente nova: o endereço vem da requisição.
    - [x] `GET /api-docs` responde com um único servidor, igual ao endereço da requisição (ex.: `http://localhost` no MockMvc). Nem `localhost:8081` nem `api.agendamento.prod.com` aparecem na lista de servidores, e o domínio fictício não aparece em lugar nenhum do documento (o exemplo do campo `link` do `LinkAtivacaoResponse` é anotação de DTO, fora do escopo).
    - [x] Atrás de proxy, com o servidor de verdade (`@SpringBootTest(webEnvironment = RANDOM_PORT)` e `server.forward-headers-strategy=native`): uma requisição vinda de `127.0.0.1` com `X-Forwarded-Proto: https` e `X-Forwarded-Host: agendamento.exemplo.com` recebe no `/api-docs` o servidor `https://agendamento.exemplo.com`.
    - [x] Contato sem e-mail: nome e o link do repositório no GitHub (`https://github.com/engguilhermebraga/agendamento-api`). Nenhum e-mail no `OpenApiConfig` (o repositório é público).
    - [x] Javadoc do `OpenApiConfig` atualizado: explica que o servidor vem da requisição e que, atrás de proxy, depende do `SERVER_FORWARD_HEADERS_STRATEGY=native`.
    - [x] Testes cobrindo os critérios acima e `cd agendamento-api && ./mvnw verify` passando
  - Fora do escopo: Content-Security-Policy (T10, com plano próprio); mudar as anotações de documentação dos controllers; propriedades `springdoc.*`.
