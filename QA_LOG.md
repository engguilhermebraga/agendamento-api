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

## 2026-12-01 01:36 — T2 — tentativa 1/3 — APROVADO
- Resumo: 401 (sem token, token inválido, expirado, sessão do painel) e 403 (USER em `POST /api/v1/servicos`) da cadeia `/api/**` saem em `application/json` com os mesmos campos do `GlobalExceptionHandler`, montados só em `CorpoDeErro` e escritos pelo `ErroJsonDaApi`; mensagem genérica, sem token nem exceção no corpo, `WWW-Authenticate: Bearer` no 401. Painel e portal inalterados (redirecionamento e 403 sem o JSON). `./mvnw verify`: 343 testes, 0 falhas. Observação não bloqueante: o `WWW-Authenticate` só é conferido no teste sem token.
- Commit: o próprio commit que traz esta entrada (`feat: 401 e 403 da API no mesmo JSON de erro da API (T2)`); o hash não cabe aqui sem mudar o commit

## 2026-12-01 01:45 — T3 — tentativa 1/3 — REPROVADO
- Resumo: checagem de `DB_URL`/`DB_USER`/`DB_PASSWORD` no prod (`ConfiguracaoDoBancoNoProd`, `EnvironmentPostProcessor`) cumpre o caminho principal, a URL sem `jdbc:` e dev/test inalterados; 364 testes, 0 falhas. Falha: a leitura por `environment.getProperty` resolve `${...}` dentro do valor, então uma senha como `abc${2024}` estoura `PlaceholderResolutionException` com a senha na mensagem (vazamento e regressão: o datasource aceitava). Pedido: ler sem falhar em placeholder não resolvido, com teste de regressão.

## 2026-12-01 01:52 — T3 — tentativa 2/3 — APROVADO
- Resumo: falha da tentativa 1 corrigida: leitura por `PropertySourcesPropertyResolver` que ignora `${...}` não resolvido (como o Binder do datasource) e, em outra falha de resolução (ex.: referência circular), mensagem só com o nome da variável, sem valor nem causa encadeada. Validados os 4 critérios: variáveis ausentes/vazias listadas sem valores (inclusive subindo o `SpringApplication` real no prod), `DB_URL` sem `jdbc:`, dev/test inalterados e 25 testes da checagem. `./mvnw verify`: 368 testes, 0 falhas (o revisor somou 367 nos relatórios do Surefire; o Maven informou 368).
- Commit: o próprio commit que traz esta entrada (`feat: erro claro na inicialização do prod sem DB_URL, DB_USER ou DB_PASSWORD (T3)`); o hash não cabe aqui sem mudar o commit

## 2026-12-01 01:55 — T4 — tentativa 1/3 — APROVADO
- Resumo: no portal, e-mail ou CPF já existente devolve a mesma mensagem genérica (`ClienteService.CADASTRO_RECUSADO_NO_PORTAL`), sem o dado digitado e sem dizer qual conflitou; a recusa continua contando no limite de cadastro por IP (agora testado com uma recusa por e-mail e outra por CPF); API (`POST /api/v1/clientes`) e painel mantêm a mensagem atual; o log registra o campo que conflitou com o CPF mascarado (`*********77`). `./mvnw verify`: 375 testes, 0 falhas. Observação não bloqueante: o log do conflito por e-mail grava o e-mail completo (fora do critério; sugestão de backlog).
- Commit: o próprio commit que traz esta entrada (`feat: cadastro do portal sem revelar se o e-mail ou CPF já existe (T4)`); o hash não cabe aqui sem mudar o commit

## 2026-12-01 19:59 — T5 — tentativa 1/3 — APROVADO
- Resumo: em `/api/**`, rota inexistente (404) e método não mapeado (405, com `Allow`) saem no JSON do `CorpoDeErro` pelo `ErrosDeRotaDaApi` (resolvedor de ordem -1, só em `/api/**` e só sem controller; reaproveita `ErroJsonDaApi.escrever`), com mensagem genérica, sem caminho, `path` ou detalhe interno. A segurança decide antes (401 sem token, 403 para USER em escrita), o `GlobalExceptionHandler` mantém o escopo restrito (Swagger testado) e painel/portal seguem com o 404 HTML, provado com servidor real. README e Javadoc atualizados. `./mvnw verify`: 387 testes, 0 falhas. Observações não bloqueantes: os pacotes `exception` e `security` agora dependem um do outro (coerente com a regra do `CorpoDeErro`/`ErroJsonDaApi`); o commit leva também as definições de T6–T8 do `tasks.md`, que ainda não estavam versionadas.
- Commit: o próprio commit que traz esta entrada (`feat: 404 de rota inexistente e 405 da API no JSON de erro da API (T5)`); o hash não cabe aqui sem mudar o commit

## 2026-12-01 20:05 — T6 — tentativa 1/3 — APROVADO
- Resumo: `LoginResponse.expiracao` virou `Instant`, montado direto do claim `exp` no `AuthController` (sem `ZoneId.systemDefault()` nem `LocalDateTime`). Validados os 6 critérios: JSON com texto ISO-8601 terminado em `Z` (nunca número), igual ao `exp` lido do payload do token, mesmo resultado com a JVM em `America/Sao_Paulo` (fuso restaurado no `finally`) e exemplo de resposta no README. Os 3 testes novos falhavam com o código antigo. `./mvnw verify`: 390 testes, 0 falhas. Fora do escopo respeitado (`CorpoDeErro.timestamp`, datas dos agendamentos e `JWT_EXPIRATION_MS` intactos).
- Commit: o próprio commit que traz esta entrada (`feat: expiracao do login da API em UTC (T6)`); o hash não cabe aqui sem mudar o commit

## 2026-12-02 02:08 — T7 — tentativa 1/3 — APROVADO
- Resumo: a `TrocaDeDonoDaSessao` (nova, no pacote `security`) troca o id da sessão e o token CSRF com o `CsrfTokenRepository` e o `XorCsrfTokenRequestAttributeHandler` da cadeia web (beans no `SecurityConfig`), nos quatro pontos do portal (login, cadastro, ativação e logout). Validados os 9 critérios, inclusive os 3 de 02/12 (efeito aceito no painel com teste e README, troca funcionando sem sessão e `CsrfDoPortalIntegrationTest` em contexto Spring próprio). Teste de mutação: sem a troca do token, falham 6 testes e 1 dá erro; sem o `getSession()`, falha o teste sem sessão. `./mvnw verify`: 400 testes, 0 falhas. A tentativa de 01/12 caiu sem veredito, e o contador foi zerado.
- Commit: o próprio commit que traz esta entrada (`feat: token CSRF renovado quando a sessão do portal muda de dono (T7)`); o hash não cabe aqui sem mudar o commit

## 2026-12-02 02:22 — T8 — tentativa 1/3 — REPROVADO
- Resumo: os 7 critérios estão cumpridos (springdoc 3.0.3 sobre o Boot 4.0.5, Swagger UI e `/api-docs` sem login, `paths-to-match` e `operationsSorter` valendo, README e Javadoc, verify sem aviso do springdoc). O `springdoc.*.enabled=true` explícito foi aceito: é a forma prevista pelo springdoc 3 de silenciar o aviso "enabled by default", e o comportamento é o mesmo de antes. Falha: o comentário acima da dependência no `pom.xml` ainda diz que a versão compatível é a 2.8.6, o que contradiz a mudança.

## 2026-12-02 02:33 — T8 — tentativa 2/3 — APROVADO
- Resumo: falha da tentativa 1 corrigida (o comentário do `pom.xml` agora descreve a linha 3.0.x como a do Spring Boot 4.0.x; não sobra menção a 2.8.6 no código). Os 7 critérios seguem cumpridos: springdoc 3.0.3 (pai `spring-boot-starter-parent` 4.0.5), Swagger UI e `/api-docs` sem login, `paths-to-match` e `operationsSorter` valendo, README e Javadoc com `/api-docs`. `./mvnw verify`: 404 testes, 0 falhas, sem WARN do springdoc no log (o `springdoc.*.enabled=true` explícito mantém a documentação ligada, como antes).
- Commit: o próprio commit que traz esta entrada (`build: springdoc 3.0.3, a linha do Spring Boot 4.0 (T8)`); o hash não cabe aqui sem mudar o commit

## 2026-12-02 03:55 — T9 — tentativa 1/3 — APROVADO
- Resumo: o `OpenApiConfig` não declara mais servidores (saíram `http://localhost:8081` e o fictício `https://api.agendamento.prod.com`), e o springdoc usa o endereço da própria requisição; sem variável de ambiente nova. Validados os 6 critérios: `/api-docs` com um único servidor (`http://localhost` no MockMvc), domínio fictício ausente do documento, servidor real atrás de proxy (`RANDOM_PORT` + `forward-headers-strategy=native`, `X-Forwarded-Proto: https` e `X-Forwarded-Host`) devolvendo `https://agendamento.exemplo.com`, contato sem e-mail com o link do GitHub e Javadoc explicando a dependência do `SERVER_FORWARD_HEADERS_STRATEGY=native`. `./mvnw verify`: 409 testes, 0 falhas, sem aviso do springdoc. Sobra `localhost:8081` só em texto (Javadoc, logs do `DataInitializer` no dev e o `@Schema(example)` do `LinkAtivacaoResponse`, fora do escopo).
- Commit: o próprio commit que traz esta entrada (`feat: Swagger com o endereço real do servidor, sem servidores fixos (T9)`); o hash não cabe aqui sem mudar o commit

## 2026-12-02 06:31 — T10 — tentativa 1/3 — APROVADO
- Resumo: Bootstrap 5.3.3 e Bootstrap Icons 1.11.3 servidos pelo app (WebJars, caminhos sem versão, `/webjars/**` público com caminhos `..;`/`%2e%2e` recusados com 400); nenhum template com `<script>` embutido, evento `on...=` ou `javascript:` (código em `static/js/app.js`, ligado por `data-*`, com guarda `TemplatesCompativeisComCspTest`); CSP exata na cadeia web (com `X-Frame-Options: SAMEORIGIN`) e na API (inclusive 401/403), console H2 do dev fora da política; `validator-url=none`; `JSESSIONID` com `SameSite=Lax` e `HttpOnly` pelo `CookieDeSessaoConfig`, provado com servidor real. Defeito antigo corrigido de quebra: os scripts de 6 telas do painel ficavam fora do `th:fragment` e nunca chegavam ao navegador (filtro, duração/preço e aviso de CANCELADO não funcionavam). Mutações conferidas: sem o bean do `SameSite` ou sem a exceção do H2, os testes falham. `./mvnw verify`: 472 testes, 0 falhas.
- Verificação no navegador (Chromium/Playwright, app em `dev`), sem violação de CSP, erro de JavaScript ou pedido a outro domínio: `/web/login` (mostrar senha), `/dashboard`, `/web/clientes`, `/web/profissionais`, `/web/servicos` (filtro e aviso de nenhum resultado; exclusão cancelada sem POST), `/web/clientes/1` (gerar link cancelado/aceito; copiar), `/web/agendamentos/novo` (duração e preço; volta com erro de validação), `/web/agendamentos/listar`, `/web/agendamentos/editar/1`, `/web/agendamentos/1/status` (aviso do CANCELADO), `/portal/ativar?token=…` e `/portal/cadastro` (senhas diferentes bloqueiam), `/portal`, `/portal/meus-agendamentos`, `/portal/servicos`, `/portal/agendar/servico`, `/portal/inexistente` (Voltar), `/error` (Tentar novamente), `/dashboard` como USER (403), `/swagger-ui.html` (Try it out: 401 sem token, 200 com Authorize; sem selo do validador). Controle positivo: script, `javascript:` e imagem externa injetados foram bloqueados (3 violações). O revisor repetiu a verificação de forma independente no Chrome headless. Únicos erros HTTP: os esperados e `/favicon.ico` 404 (o app nunca teve favicon).
- Fora do escopo (pré-existente, vira tarefa própria): o POST de `/portal/ativar` recebe 403 "Invalid CORS request" no Chrome, porque o `Referrer-Policy: no-referrer` faz o navegador mandar `Origin: null` e a cadeia web herda o CORS da API. Sugestão não bloqueante: o guarda ignora comentários, inclusive o de protótipo do Thymeleaf (`<!--/*/ ... /*/-->`), que vira HTML na renderização.
- Commit: o próprio commit que traz esta entrada (`feat: Content-Security-Policy, cookie de sessão SameSite=Lax e Bootstrap servido pelo app (T10)`); o hash não cabe aqui sem mudar o commit
