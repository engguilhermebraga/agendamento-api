# Projeto

## Idioma
- Responda sempre em português do Brasil: explicações, planos, perguntas, resumos, mensagens de commit e descrições de PR.
- Ao explicar o que fez, use linguagem simples: o que mudou, por que e como isso aparece para quem usa o sistema.

# >>> contexto-projeto >>>
## Contexto e objetivo
- TCC de Engenharia de Software (UNDB 2026) de Guilherme Braga: sistema de agendamentos com API REST, painel admin e portal do cliente.
- Objetivo atual: terminar as melhorias pós-TCC e deixar o projeto pronto para produção e portfólio.
- O backlog, as decisões e o handoff ficam na nota `Projetos/agendamento-api.md` do segundo cérebro. O contexto dela é carregado ao abrir a sessão.

## Fluxo de trabalho
- Código Maven em `agendamento-api/` (`pom.xml` e `mvnw` lá dentro).
- Uma melhoria por branch `melhoria/<nome>` → `/plan` → implementar → `./mvnw verify` → `/diff` → `/code-review` → PR → CI verde → merge squash.
- Mudanças em segurança, login, JWT, limites de tentativa ou dados pessoais passam também por `/security-review` (e `/gate-seguranca`, se instalado).
- Ao terminar cada tarefa: `/registrar`.
# <<< contexto-projeto <<<

## Stack
- Java 21, Spring Boot 4 (Web, Data JPA, Validation, Security, Thymeleaf), JWT com jjwt 0.12, Flyway, Lombok, springdoc (Swagger).
- Banco: MySQL no `prod` (Docker Compose); H2 em memória no `dev` e nos testes (`MODE=MySQL`).

## Mapa do código (`agendamento-api/src/main/java/com/guilhermebraga/agendamento_api/`)
- Três frentes, cada uma com sua cadeia de segurança em `config/SecurityConfig`:
  - **API REST** `/api/v1/**`: `controller/*Controller`, JWT, erros em JSON.
  - **Painel admin** `/web/**`: `controller/web`, Thymeleaf, login por sessão.
  - **Portal do cliente**: `controller/portal`, Thymeleaf, cadastro, ativação e agendamento.
- Camadas: `controller` → `service` (regras de negócio) → `repository` (Spring Data). `entity` são as tabelas; `dto/request`, `dto/response` e `dto/form` (telas) entram e saem dos controllers; `mapper` converte entre eles.
- Erros: lance `BusinessException` (regra violada) ou `ResourceNotFoundException`; o `GlobalExceptionHandler` responde. O JSON de erro da API é montado só em `CorpoDeErro`/`ErroJsonDaApi`, sem duplicar.
- Configurações do domínio ficam em `application.properties` com prefixo `agendamento.*`, lidas por variável de ambiente com padrão.

## Comandos (dentro de `agendamento-api/`)
- Rodar local: `./mvnw spring-boot:run` (perfil `dev`, H2 e dados de exemplo). Swagger: http://localhost:8081/swagger-ui.html
- Testes completos (o mesmo que o CI roda): `./mvnw verify`. Uma classe: `./mvnw test -Dtest=NomeDaClasse`.
- Ambiente parecido com produção: `docker compose up --build` na raiz (precisa do `.env`, baseado no `.env.example`).
- Sem perfil ativo vale o `prod`, que exige `DB_URL`, `DB_USER`, `DB_PASSWORD` e `JWT_SECRET`.

## Convenções
- Siga o padrão do código existente. Classes novas com nomes em português descritivos (ex.: `LimitesDoPortal`, `SenhaDoPortal`); mantenha os nomes em inglês que já existem.
- Controllers finos: nada de regra de negócio nem acesso a repository no controller. Nunca exponha `entity` direto na API; use DTOs.
- Validação de entrada com Bean Validation (`@Valid`) nos DTOs.
- Mudanças de escopo pequeno: não refatore nem renomeie o que a tarefa não pede.

## Banco e migrations
- O esquema é só do Flyway (`src/main/resources/db/migration`, `ddl-auto=validate`).
- Nunca altere uma migration existente (`V1`, `V2`…). Toda mudança de esquema é um arquivo novo `V<próximo>__descricao.sql`, compatível com MySQL e com o H2 em `MODE=MySQL`.
- Não apague nem renomeie colunas com dados sem antes perguntar.

## Segurança (invariantes, não quebre)
- Segredos só por variável de ambiente. Nunca grave senha, token ou chave em código, teste, log ou commit; `application-prod.properties` só tem `${...}`. Variável nova vai para o `.env.example` e o README.
- Achado do gitleaks (`scripts/gitleaks.sh`, job do CI) é segredo real até prova em contrário. Nunca acrescente linha no `.gitleaksignore` nem comentário `gitleaks:allow` sem antes perguntar: segredo real se revoga primeiro, e só uma credencial já revogada pode ir para o `.gitleaksignore`, com a data.
- Respostas de erro genéricas: sem stack trace, sem detalhe do token e sem revelar se e-mail ou CPF já existe (portal).
- Login, cadastro e ativação respeitam os limites de tentativa (`LimiteDeTentativas`, `LimitesDoPortal`, `LimitesDoPainel`). Endpoint público novo também precisa de limite.
- CORS só pelas origens de `CORS_ALLOWED_ORIGINS`; nunca `*` com credenciais.
- Logs sem dados pessoais completos (CPF, senha, token).
- Toda rota nova precisa de regra explícita de acesso no `SecurityConfig` e de teste cobrindo acesso permitido e negado.

## Testes
- Toda mudança de comportamento vem com teste. Regra de negócio: teste unitário do service. Endpoint, segurança ou banco: `*IntegrationTest` com `@SpringBootTest` e H2.
- Testes ficam no pacote espelhado de `src/test/java` (`security`, `config`, `controller/portal`…).
- Nunca enfraqueça, apague ou desative testes para fazer algo passar.

<!-- >>> ciclo-autonomo >>> -->
## Ciclo Autônomo de Execução e QA

Vale sempre que você estiver trabalhando na fila de `tasks.md`.

- **Uma tarefa por vez:** a primeira linha `- [ ]` de `tasks.md`. Não comece outra, não adiante partes de tarefas seguintes e não mexa em nada fora do escopo dela.
- **Branch:** só trabalhe num branch `melhoria/<nome>`. Se estiver na `main` ou `master`, pare e avise (o `scripts/auto-dev-loop.sh` cria o branch sozinho). Nunca faça commit nem push na `main`.
- **Commit automático:** exceção autorizada à regra global "não faça commit sem eu pedir", válida **só** para o commit de tarefa aprovada, num branch `melhoria/*`. Push, PR e merge continuam só quando eu pedir.
- **Ciclo de cada tarefa:**
  1. Leia os critérios de aceite e planeje a menor mudança que os cumpre, seguindo as seções acima.
  2. Implemente com testes e rode `cd agendamento-api && ./mvnw verify` até passar.
  3. Aumente em 1 o contador `[tentativas: k/3]` da tarefa e chame **obrigatoriamente** o subagente `qa-reviewer`, informando o ID da tarefa.
  4. Registre a resposta em `QA_LOG.md` no formato do arquivo.
  5. **REPROVADO:** corrija exatamente as falhas apontadas e volte ao passo 2.
  6. **APROVADO:** marque `- [x]` na tarefa (e os critérios dela), registre no `QA_LOG.md`, e, se houver repositório Git, faça **um** commit atômico com Conventional Commits em português incluindo código, testes, `tasks.md` e `QA_LOG.md` (ex.: `feat: cadastro de clientes com e-mail único (T3)`). Use `git add <caminhos>`: nunca `git add -A` e nunca inclua este `CLAUDE.md`. Depois avance para a próxima `- [ ]`.
- **Nunca marque `- [x]` por conta própria.** Só depois de um `VEREDITO: APROVADO` do `qa-reviewer` nesta mesma tarefa.
- **Limite de 3 tentativas:** se a terceira submissão for reprovada, marque a tarefa como `- [!]`, registre o motivo e as falhas pendentes no `QA_LOG.md`, e **pare** para intervenção humana. Não tente uma quarta vez nem pule para a próxima tarefa.
- Se uma tarefa for ambígua ou exigir uma decisão que não está nos critérios (escolher biblioteca, mudar contrato público, nova migration que apaga ou renomeia dados), trate como bloqueio: `- [!]` com a pergunta no `QA_LOG.md`.
<!-- <<< ciclo-autonomo <<< -->
