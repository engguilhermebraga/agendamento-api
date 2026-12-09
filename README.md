# Sistema de Agendamento de Serviços

> Trabalho de Conclusão de Curso — Engenharia de Software, UNDB 2026  
> **Autor:** Guilherme Braga · **Orientador:** Prof. Rodrigo Justino

Aplicação web full-stack para gestão de agendamentos de serviços, composta por uma **API REST**, um **painel administrativo** e um **portal de autoatendimento do cliente**, todos compartilhando a mesma base de regras de negócio e persistência.

---

## Sumário

- [Visão Geral](#visão-geral)
- [Funcionalidades](#funcionalidades)
- [Stack Tecnológica](#stack-tecnológica)
- [Arquitetura](#arquitetura)
- [Telas do Sistema](#telas-do-sistema)
- [Como Executar](#como-executar)
- [URLs Disponíveis](#urls-disponíveis)
- [Credenciais de Desenvolvimento](#credenciais-de-desenvolvimento)
- [Segurança](#segurança)
- [API REST](#api-rest)
- [Testes](#testes)
- [Qualidade de Código](#qualidade-de-código)
- [Rodando com Docker](#rodando-com-docker)
- [Configuração para Produção (MySQL)](#configuração-para-produção-mysql)
- [Banco de Dados e Migrações](#banco-de-dados-e-migrações)
- [Licença](#licença)

---

## Visão Geral

O sistema resolve o problema de gestão manual de agendamentos em negócios de prestação de serviços (salões, clínicas, estúdios, etc.). Permite que gestores administrem clientes, profissionais e serviços por um painel web, enquanto os próprios clientes podem agendar e acompanhar atendimentos pelo portal de autoatendimento, sem necessidade de ligação ou presença física.

---

## Funcionalidades

### Painel Administrativo (`/dashboard`)
- Cadastro, edição e remoção de **clientes**, **profissionais** e **serviços**
- Criação e gestão de **agendamentos** com validação de conflito de horário, horário de funcionamento e data passada
- Transição de status: `AGENDADO → CONFIRMADO → CONCLUIDO` (ou `CANCELADO`)
- Busca e filtragem em todas as listagens
- **Acesso ao portal** no detalhe do cliente: gera o link para o cliente criar a senha (ou redefinir, se esqueceu). Ver [Acesso ao portal](#acesso-ao-portal-ativação-e-redefinição-de-senha)
- Dashboard com métricas em tempo real (totais, agendamentos do dia, gráficos)

### Portal do Cliente (`/portal`)
- Cadastro e login com autenticação por sessão, com proteção CSRF nos formulários
- Ativação da conta pelo link enviado pela clínica, para quem foi cadastrado pelo painel ou pela API (`/portal/ativar`)
- Limite de tentativas no login, no cadastro e na ativação contra robôs (configurável por variável de ambiente); o login do painel e o da API também têm limite
- Cadastro com proteção contra robôs sem serviço externo: campo-isca e tempo mínimo de preenchimento (ver [Proteção contra robôs no cadastro](#proteção-contra-robôs-no-cadastro))
- Agendamento em fluxo guiado: escolha de serviço → profissional → data/hora
- Histórico de agendamentos com status atualizado
- Cancelamento de agendamentos futuros, com pelo menos 2 h de antecedência (configurável em `agendamento.cancelamento.antecedencia-horas`)

### API REST (`/api/v1/`)
- Autenticação só via JWT (sem sessão): sem token ou com token inválido → `401`; sem o papel exigido → `403` (os dois no JSON de erro da API)
- CRUD completo de todas as entidades
- Respostas de erro padronizadas em JSON, sem detalhes internos (ver [Erros da API](#erros-da-api))
- Controle de acesso por papel (`ROLE_USER`, `ROLE_ADMIN`)
- Documentação automática via Swagger UI

---

## Stack Tecnológica

| Tecnologia | Versão | Papel |
|---|---|---|
| Java | 21 (LTS) | Linguagem principal |
| Spring Boot | 4.0.10 | Framework base + servidor embutido |
| Spring Web MVC | — | Camada REST e MVC |
| Spring Data JPA + Hibernate | — | Persistência e ORM |
| Spring Security | — | Autenticação e autorização |
| JJWT | 0.12.3 | Tokens JWT para a API REST |
| Thymeleaf | — | Templates HTML server-side |
| Bootstrap + Bootstrap Icons | 5.3.3 / 1.11.3 | Estilização e ícones das interfaces, servidos pelo próprio app (WebJars, em `/webjars/**`), sem CDN |
| SpringDoc OpenAPI | 3.0.3 | Documentação automática (Swagger UI) |
| H2 Database | — | Banco em memória (dev/testes) |
| MySQL Connector | — | Driver para banco persistente (produção) |
| Flyway | — | Migrações versionadas do esquema do banco |
| Docker + Compose | — | Imagem da aplicação e MySQL para rodar com um comando |
| Lombok | — | Redução de boilerplate |
| JUnit 5 + Mockito | — | Testes unitários e de integração |
| Maven | 3.9.x | Build e dependências |
| GitHub Actions + Qodana | — | CI e análise estática de qualidade |
| gitleaks | 8.30.1 | Procura senhas, chaves e tokens no histórico do Git em todo PR para a `main` |

---

## Arquitetura

O projeto segue arquitetura em camadas dentro de um único módulo Spring Boot:

```
com.guilhermebraga.agendamento_api/
├── controller/          # Controllers REST (@RestController) — respostas JSON
├── controller/web/      # Controllers MVC do painel administrativo
├── controller/portal/   # Controllers MVC do portal do cliente
├── service/             # Regras de negócio (validações, transições de estado)
├── repository/          # Interfaces Spring Data JPA + consultas JPQL
├── entity/              # Entidades JPA mapeadas para as tabelas
├── dto/request/         # Objetos de entrada com Bean Validation
├── dto/response/        # Objetos de saída serializados para JSON/template
├── dto/form/            # Formulários de agendamento multi-etapa (@SessionAttributes)
├── mapper/              # Conversão entidade ↔ DTO
├── security/            # Filtro JWT, provedor de tokens e configurações
├── exception/           # Exceções de domínio e GlobalExceptionHandler
└── config/              # SecurityConfig, OpenApiConfig, configurações MVC
```

### Modelo de Domínio

| Entidade | Descrição |
|---|---|
| `Cliente` | Pessoa que realiza agendamentos; possui e-mail, CPF e senha (BCrypt) |
| `Profissional` | Prestador do serviço com especialidade |
| `Servico` | Tipo de atendimento com nome, duração em minutos e preço |
| `Agendamento` | Associa cliente + profissional + serviço + data/hora; controla o ciclo de vida |

### Ciclo de Vida do Agendamento

```
        criar
          ↓
      AGENDADO ──────────────────────→ CANCELADO
          │
   admin confirma
          ↓
     CONFIRMADO ────────────────────→ CANCELADO
          │
    admin conclui
          ↓
      CONCLUIDO  (estado terminal)
```

> A verificação de conflito de horário usa JPQL com algoritmo de overlap de intervalos (`dataHoraFim` calculado e persistido). Apenas agendamentos `AGENDADO` ou `CONFIRMADO` bloqueiam o horário. Durante a reserva, a linha do profissional fica travada (`SELECT ... FOR UPDATE`): duas reservas simultâneas do mesmo horário são feitas uma depois da outra, e a segunda recebe o aviso de conflito.
>
> Todo agendamento nasce `AGENDADO`, e mudar o status pela edição (API ou painel) segue as mesmas transições do `PATCH /status`. Profissional ou serviço com agendamentos no histórico não pode ser excluído (409 com mensagem clara).

> **Horário de funcionamento:** o atendimento inteiro (início + duração do serviço) precisa caber no expediente do mesmo dia, num dia em que a clínica abre. Também não se agenda no passado. A regra fica no serviço e vale igual para a API (409), o painel e o portal (que nem oferece horários em dia fechado). Configuração inválida impede a aplicação de subir, com mensagem dizendo o que corrigir.
>
> | Variável | Padrão | Exemplo |
> |---|---|---|
> | `AGENDAMENTO_HORARIO_INICIO` / `AGENDAMENTO_HORARIO_FIM` | `08:00` / `18:00` | `09:00` / `17:30` |
> | `AGENDAMENTO_HORARIO_DIAS` | todos os dias | `MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY,SATURDAY` (nomes em inglês) |
> | `AGENDAMENTO_HORARIO_FERIADOS` | nenhum | `01-01,04-21,05-01,09-07,10-12,11-02,11-15,11-20,12-25,2027-02-09` (`MM-dd` repete todo ano; `yyyy-MM-dd` vale só naquela data, útil para feriados móveis como o Carnaval) |
>
> **Expediente por profissional:** cada profissional pode ter um horário próprio (`horarioInicio`/`horarioFim` na API, "Expediente próprio" no painel), que substitui o geral para ele, inclusive na lista de horários do portal. Os dois horários vão juntos; vazios, vale o geral. Dias da semana e feriados continuam sendo os da clínica.

---

## Telas do Sistema

#### Painel administrativo — Dashboard
![Dashboard](screenshots/admin/dashboard.png)

#### Portal do cliente — Escolha do serviço
![Portal Agendamento Serviço](screenshots/portal/portal-agendamento-servico.png)

> As demais telas (listagens do painel, Swagger UI, login, cadastro e meus agendamentos no portal) podem ser vistas rodando o projeto localmente: veja [Como Executar](#como-executar).

---

## Como Executar

### Pré-requisitos

- **Java 21** ou superior — [Adoptium](https://adoptium.net/)
- **Git**
- Maven Wrapper incluído (não requer instalação separada do Maven)

### Passos

```bash
# 1. Clonar o repositório
git clone https://github.com/engguilhermebraga/agendamento-api.git
cd agendamento-api/agendamento-api

# 2. Executar no perfil de desenvolvimento (banco H2 em memória)
#    O spring-boot:run já ativa o perfil dev
./mvnw spring-boot:run

# 3. Executar os testes
./mvnw test
# Esperado: Tests run: 340, Failures: 0, Errors: 0, Skipped: 0
```

> No perfil `dev`, o `DataInitializer` popula automaticamente o banco com clientes, profissionais, serviços e agendamentos de exemplo ao subir o servidor.
>
> Rodando pela IDE (classe `AgendamentoApiApplication`), defina a variável `SPRING_PROFILES_ACTIVE=dev`. Sem perfil ativo vale o `prod`, que exige `DB_URL` e `JWT_SECRET`. Para usar outro perfil pelo Maven: `./mvnw spring-boot:run -Dspring-boot.run.profiles=prod`.

### Perfis

| Perfil | Como ativar | Banco | O que muda |
|---|---|---|---|
| `dev` | `./mvnw spring-boot:run` ou `SPRING_PROFILES_ACTIVE=dev` | H2 em memória | Console H2, dados de exemplo, SQL no log, templates sem cache |
| `prod` | `SPRING_PROFILES_ACTIVE=prod`, ou nenhum perfil (padrão) | MySQL (variáveis de ambiente) | Sem dados de exemplo, sem console H2, sem SQL no log |
| `test` | automático no `./mvnw test` | H2 em memória | Usado só pelos testes |

A configuração comum fica em `application.properties`, e cada perfil tem o seu `application-<perfil>.properties`.

---

## URLs Disponíveis

| Recurso | URL |
|---|---|
| Painel administrativo | http://localhost:8081/dashboard |
| Portal do cliente | http://localhost:8081/portal |
| Swagger UI (perfil `dev`; no prod, ver [Documentação da API](#documentação-da-api-swagger)) | http://localhost:8081/swagger-ui.html |
| OpenAPI JSON (idem) | http://localhost:8081/api-docs |
| Console H2 (só no perfil `dev`) | http://localhost:8081/h2-console |

---

## Credenciais de Desenvolvimento

### Painel Administrativo (Form Login)

Valem **somente nos perfis `dev` e `test`**, quando `ADMIN_*`/`USER_*` não estão definidas. Em produção a aplicação não aceita essas senhas (ver [Usuários de acesso](#variáveis-de-ambiente-dos-usuários-de-acesso)).

| Usuário | Senha | Papel |
|---|---|---|
| `admin` | `admin123` | ROLE_ADMIN |
| `user` | `user123` | ROLE_USER |

### Portal do Cliente

Qualquer cliente criado pelo `DataInitializer` (perfil `dev`) com senha `cliente123`, por exemplo `maria.fernanda@email.com`.

### API REST — Obter Token JWT

```bash
curl -X POST http://localhost:8081/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"admin","senha":"admin123"}'
```

Resposta (`200`):

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tipo": "Bearer",
  "expiracao": "2026-12-02T22:05:40Z"
}
```

`expiracao` é o instante em que o token deixa de valer (o mesmo do claim `exp`), sempre em UTC no formato ISO-8601 com `Z`, qualquer que seja o fuso do servidor. Converta para o fuso local no cliente (ex.: `22:05:40Z` = `19:05:40` em Brasília). A validade vem de `JWT_EXPIRATION_MS` (padrão de **1 h**). A API não renova o token: quando ele vence, as requisições recebem `401` e o cliente faz login de novo.

Usar o token retornado no header de todas as requisições protegidas:

```
Authorization: Bearer <token>
```

---

## Segurança

São duas cadeias de filtros do Spring Security (`SecurityConfig`):

| Cadeia | Caminhos | Autenticação | CSRF |
|---|---|---|---|
| API | `/api/**` | Só JWT no header `Authorization`. Sem sessão: o cookie do painel **não** autentica a API. Sem token ou com token inválido → `401`. | Desligado (sem cookie de autenticação, não há o que forjar) |
| Web | painel (`/dashboard`, `/web/**`), portal (`/portal/**`) e o resto | Sessão (form login no painel; sessão própria no portal) | **Ligado**: os formulários com `th:action` recebem o campo `_csrf` automaticamente. Um POST sem o token (ou com a sessão expirada) volta para o login com o aviso "Sua sessão expirou" |

Ações que alteram dados (excluir, cancelar, sair) são sempre `POST` com token CSRF, nunca links `GET`. O console H2 só é liberado no perfil `dev`.

Quando a sessão muda de dono (login no painel; no portal, login, cadastro com entrada automática, ativação da conta e saída), o id da sessão e o token CSRF são trocados: um formulário aberto antes não vale depois (volta com o aviso de sessão expirada), e qualquer página carregada depois funciona normalmente.

Painel e portal dividem a mesma sessão do navegador e, nela, um token CSRF só. Por isso, entrar, cadastrar-se, ativar a conta ou sair no portal também invalida um formulário do painel aberto antes em outra aba do mesmo navegador: o envio é recusado e leva à tela de login com o aviso de sessão expirada. O login do painel continua valendo, e basta recarregar a página do painel. O contrário também acontece: entrar no painel invalida formulários do portal abertos antes.

**Content-Security-Policy (CSP).** Toda resposta diz ao navegador de onde a página pode carregar coisas. No painel, no portal, no Swagger UI e nas páginas de erro, a política é `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'`. Na prática, só roda JavaScript servido pelo próprio app: se alguém conseguir injetar um `<script>`, um `onclick=` ou um link `javascript:` numa página, o navegador não executa. Também ficam bloqueados recursos de outros domínios e formulários que enviam para outro site. Por isso os templates não têm script embutido: o código das telas fica em `static/js/app.js`, ligado por atributos `data-*`, e o Bootstrap vem do próprio app. Um teste (`TemplatesCompativeisComCspTest`) lê todos os templates e falha se uma tela nova trouxer script embutido, evento, `javascript:` ou recurso de outro domínio. Os estilos embutidos ainda passam (`'unsafe-inline'` só no `style-src`): estilo não executa código, e movê-los para o CSS está no backlog. O console H2 do perfil `dev` fica fora da política, porque usa script embutido e frames. Na API (`/api/**`) a política é `default-src 'none'; frame-ancestors 'none'`, porque JSON não carrega nada.

**Cookie de sessão com `SameSite=Lax`.** O `JSESSIONID` sai `HttpOnly` e `SameSite=Lax` em todos os perfis (`CookieDeSessaoConfig`). O navegador não manda o cookie quando outro site tenta enviar um formulário ou carregar uma página do sistema por baixo dos panos: é uma segunda barreira, além do token CSRF. Não é `Strict` de propósito: com ele, quem abre um link do sistema vindo de um e-mail ou do WhatsApp chegaria deslogado.

O CORS da API (quais sites podem chamá-la pelo navegador) vem da variável `CORS_ALLOWED_ORIGINS` (ver [CORS da API](#cors-da-api)).

As páginas públicas do portal e o login da equipe (painel e API) têm limite de tentativas (ver [Limite de tentativas do portal](#limite-de-tentativas-do-portal) e [Limite de tentativas no login da equipe](#limite-de-tentativas-no-login-da-equipe)). O cadastro do portal também tem campo-isca e tempo mínimo contra robôs (ver [Proteção contra robôs no cadastro](#proteção-contra-robôs-no-cadastro)).

**Trilha de auditoria do painel.** Cada ação do painel que grava dados (criar, editar e apagar serviço, profissional, cliente e agendamento; mudar status e cancelar agendamento; gerar o link de ativação do portal) escreve uma linha no log `AUDITORIA` dizendo quem fez, o quê, em qual registro e o resultado, inclusive quando a ação é recusada:

```
AUDITORIA - usuario=admin acao=agendamento.cancelar id=12 resultado=recusada motivo=regra
```

O `resultado` é `sucesso`, `recusada` (com o `motivo`: `validacao`, `regra`, `nao-encontrado` ou `conflito`) ou `erro` (inesperado), tirado do tipo do erro e nunca da mensagem. A linha tem só o id do registro (`-` quando não há, como num cadastro recusado): nunca nome, e-mail ou CPF de cliente, nem o texto do erro (que pode trazer o que foi digitado) ou o link de ativação. O `usuario` é o login do painel inteiro (`ADMIN_USERNAME`/`USER_USERNAME`); prefira um login que não seja e-mail pessoal. O nível do logger é fixo em `INFO` (`logging.level.AUDITORIA`), para a trilha não sumir se o nível geral do log subir. Para ver com o dia de cada linha: `docker compose logs -t app | grep AUDITORIA` (o padrão do log só traz a hora), ou nos arquivos `logs/agendamento*.log` (volume `app-logs`, um arquivo por dia). **Limites conhecidos:** a trilha dura o quanto o log durar (nos arquivos, até 30 dias ou 500 MB no total, o que vier primeiro; na saída do contêiner, até o teto de tamanho do `docker-compose.prod.yml`) e quem tem acesso ao servidor pode alterá-la. Recusas que não chegam à ação não geram linha: sem permissão (403), sem token CSRF ou com um valor que não se converte (como um id com letras). As ações pela API (`/api/v1`) ainda não entram na trilha.

**Segredos fora do repositório.** Senhas, chaves e tokens só entram por variável de ambiente. Em todo PR para a `main` e em todo push nela, o CI roda o [gitleaks](https://github.com/gitleaks/gitleaks) em todos os commits que vão para a `main`, inclusive no que foi escrito à mão na resolução de conflito de um merge (job "Segredos no histórico (gitleaks)" do `ci.yml`, que chama o `scripts/gitleaks.sh`). Se algum commit trouxer algo com cara de senha, chave ou token, o check falha (as regras padrão do gitleaks pulam imagens, inclusive SVG, e arquivos gerados como os de lock), e o log mostra o arquivo, a linha e o commit, com o valor trocado por `REDACTED`. Se o gitleaks não conseguir ler o histórico, o check também falha, em vez de passar sem ter lido nada. Ocorrências antigas já conferidas que não são segredo (tokens de exemplo cortados, as senhas de demonstração do perfil `dev` nos documentos do TCC) ficam no `.gitleaksignore`, uma por linha e com o motivo; uma ocorrência nova continua sendo apontada. Um falso positivo novo ganha o comentário `gitleaks:allow` no fim da própria linha, já no commit que trouxe a linha (o `.gitleaksignore` explica por quê). O comentário silencia a linha inteira: numa revisão, recuse mudança numa linha que já o tem. Se aparecer um segredo de verdade, revogue-o primeiro (troque a senha ou a chave): apagar o arquivo não basta, porque o valor continua no histórico. Depois de revogado, se o valor ainda estiver só no PR, reescreva os commits do PR sem ele; se já estiver na `main`, a ocorrência entra no `.gitleaksignore` com a data da revogação, para o CI dos outros PRs voltar a ficar verde. Para rodar o mesmo scan na máquina (precisa do Docker): `scripts/gitleaks.sh`.

---

## API REST

Base: `/api/v1/`

| Recurso | Operações | Acesso mínimo |
|---|---|---|
| `POST /auth/login` | Autenticar, obter JWT | Público |
| `GET /clientes` | Listar todos | USER |
| `POST /clientes` | Cadastrar | ADMIN |
| `GET /clientes/{id}` | Buscar por ID | USER |
| `PUT /clientes/{id}` | Atualizar | ADMIN |
| `DELETE /clientes/{id}` | Remover | ADMIN |
| `POST /clientes/{id}/link-ativacao` | Gerar link de acesso ao portal | ADMIN |
| `GET /profissionais` | Listar todos | USER |
| `GET /profissionais/{id}` | Buscar por ID | USER |
| `POST /profissionais` | Cadastrar | ADMIN |
| `PUT /profissionais/{id}` | Atualizar | ADMIN |
| `DELETE /profissionais/{id}` | Remover | ADMIN |
| `GET /servicos` | Listar todos | USER |
| `GET /servicos/{id}` | Buscar por ID | USER |
| `POST /servicos` | Cadastrar | ADMIN |
| `PUT /servicos/{id}` | Atualizar | ADMIN |
| `DELETE /servicos/{id}` | Remover | ADMIN |
| `GET /agendamentos` | Listar todos | USER |
| `GET /agendamentos/{id}` | Buscar por ID | USER |
| `POST /agendamentos` | Criar | ADMIN |
| `PUT /agendamentos/{id}` | Atualizar | ADMIN |
| `PATCH /agendamentos/{id}/status?status=CONFIRMADO` | Transição de status | ADMIN |
| `DELETE /agendamentos/{id}` | Remover | ADMIN |

Regra geral: todo `GET` exige `ROLE_USER` ou `ROLE_ADMIN`; `POST`, `PUT`, `PATCH` e `DELETE` exigem `ROLE_ADMIN`.

> Documentação interativa completa disponível em `/swagger-ui.html` (botão **Authorize** para colar o token). Vem ligada no perfil `dev` e desligada em produção (ver [Documentação da API](#documentação-da-api-swagger)).

### Erros da API

Os erros lançados pelos endpoints da API (`/auth`, `/clientes`, `/profissionais`, `/servicos`, `/agendamentos`) seguem um formato único:

```json
{
  "timestamp": "2026-11-29T10:15:30.123",
  "status": 400,
  "erro": "Bad Request",
  "mensagem": "Erro de validação",
  "detalhes": { "nome": "O nome deve ter entre 3 e 100 caracteres.; O nome é obrigatório." }
}
```

| Status | Quando |
|---|---|
| `400` | Validação (`detalhes` traz as mensagens por campo, em ordem alfabética; erros que não são de um campo ficam em `geral`), JSON mal formatado, parâmetro com tipo errado (ex.: `/clientes/abc`) ou ausente |
| `401` | Login recusado em `/auth/login` (sempre "Usuário ou senha inválidos.", sem dizer se o usuário existe). Em qualquer rota protegida de `/api/**`, sem token ou com token inválido/expirado: sempre a mesma mensagem genérica, sem dizer qual foi o motivo nem repetir o token, com o cabeçalho `WWW-Authenticate: Bearer` |
| `403` | Token válido sem o papel exigido (ex.: perfil `USER` fazendo `POST /api/v1/servicos`): "Acesso negado." |
| `404` | Recurso não encontrado. Rota inexistente em `/api/**` também (ex.: `GET /api/v1/auth/inexistente`): "Recurso não encontrado.", sem repetir o caminho pedido |
| `405` | Método não aceito pela rota (ex.: `GET /api/v1/auth/login`, que só aceita `POST`): "Método HTTP não permitido para este recurso.", com os métodos aceitos no cabeçalho `Allow` |
| `409` | Regra de negócio (conflito de horário, fora do horário de funcionamento, e-mail duplicado...) ou registro em uso (ex.: excluir um profissional que tem agendamentos) |
| `415` | `Content-Type` diferente de `application/json` |
| `500` | Erro inesperado. A resposta traz só uma mensagem genérica e um código `referencia`; a exceção completa fica no log com o mesmo código |

Nenhuma resposta repete a mensagem interna da exceção (SQL, nomes de classes, stack trace).

Os `401` e `403` da camada de segurança (antes de chegar a um endpoint) e o `404`/`405` de rota inexistente ou método não mapeado usam o mesmo formato, montado num lugar só (`CorpoDeErro`). O painel e o portal não mudam: sem login, redirecionam para a tela de login, e uma página inexistente mostra a página de erro HTML.

A segurança decide antes do roteamento: sem token, uma rota inexistente em `/api/v1/**` responde `401` (e não `404`), e um perfil `USER` num método de escrita recebe `403`. Assim a API não revela quais rotas existem a quem não está autenticado. A exceção é a parte pública `/api/v1/auth/**` (login), aberta a todos: ali, mesmo sem token, uma rota inexistente responde `404` e um método não aceito responde `405` com o cabeçalho `Allow`.

---

## Testes

```bash
./mvnw test
```

**340 testes** distribuídos em 5 camadas:

| Camada | Ferramenta | Escopo |
|---|---|---|
| Unitária | JUnit 5 + Mockito | Serviços em isolamento total |
| Repositório | JUnit 5 + H2 real | Consultas JPQL com rollback automático |
| Controlador | MockMvc + @WithMockUser | Status HTTP, serialização, controle de acesso e respostas de erro |
| Integração | MockMvc + H2 real | Fluxo completo criação → transições de status, as 4 etapas de agendamento do portal, a ativação de conta pelo link e o limite de tentativas |
| Configuração e segurança | JUnit 5 + MockEnvironment + MockMvc | Perfis dev/prod, migrações Flyway, segredo JWT, credenciais por variável de ambiente, CORS da API, CSRF e as cadeias da API e do painel |

---

## Qualidade de Código

O projeto usa [Qodana](https://www.jetbrains.com/qodana/) via GitHub Actions para análise estática automatizada a cada push e pull request. O workflow está em `.github/workflows/qodana_code_quality.yml`.

---

## Rodando com Docker

Sobe a aplicação (perfil `prod`) e um MySQL 8.4 com um comando. Precisa só do Docker com o Compose.

```bash
cp .env.example .env      # preencha os valores vazios (senhas, JWT_SECRET)
docker compose up --build
```

- Painel em `http://localhost:8081/web/login` (usuário e senha de `ADMIN_USERNAME`/`ADMIN_PASSWORD`) e API em `http://localhost:8081/api/v1`.
- Os segredos do `.env.example` vêm vazios de propósito: sem eles, o Compose para com a mensagem `defina ... no .env`, em vez de subir com uma senha de exemplo conhecida. O `.env` é ignorado pelo git.
- Os dados ficam no volume `mysql-dados` e sobrevivem a `docker compose down`. Para apagar tudo: `docker compose down -v`.
- A imagem é construída em duas etapas: o build usa o Maven Wrapper do projeto (com a verificação de SHA-256 do Maven), e a imagem final tem só o JRE e roda com um usuário sem privilégios. O CI faz o build da imagem em todo PR.
- Para mudar a porta no seu computador, use `APP_PORT` no `.env`.
- O container roda no fuso `America/Sao_Paulo` (variável `TZ`). Os horários são gravados na hora local da clínica, e as regras "no passado", horários de hoje e antecedência do cancelamento dependem desse fuso. Sem ele, o container ficaria em UTC, 3 horas à frente.

### Deploy num servidor próprio (VPS)

O `docker-compose.prod.yml` acrescenta ao compose acima o [Caddy](https://caddyserver.com/) como proxy na frente da aplicação, com HTTPS automático (Let's Encrypt):

```bash
# no .env, além dos segredos: DOMINIO=agendamento.duckdns.org (o endereço público, apontando para o servidor)
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
```

- Só o Caddy abre portas para a internet (80 e 443, com HTTP redirecionando para HTTPS). A porta 8081 deixa de ser publicada: o app só é alcançado pelo Caddy, na rede interna do Docker.
- O arquivo já liga `SERVER_FORWARD_HEADERS_STRATEGY=native` (o limite de tentativas vê o IP real, o cookie de sessão sai com `Secure` e as respostas trazem HSTS) e usa `https://DOMINIO` como `AGENDAMENTO_PORTAL_URL_BASE` quando essa variável fica vazia.
- No servidor, `COMPOSE_FILE=docker-compose.yml:docker-compose.prod.yml` no `.env` faz todo `docker compose` usar os dois arquivos, sem o risco de um `up -d` esquecido subir o app na 8081, fora do HTTPS.
- Logs dos containers com teto (3 × 10 MB por serviço) e backup do banco por `deploy/backup.sh` (cron diário, rotação local, legível só pelo dono). Com `BACKUP_CHAVE_PUBLICA` e `BACKUP_REMOTO`, o backup é cifrado com o `age` antes de tocar o disco e enviado para fora do servidor pelo `rclone` (ex.: Object Storage da Oracle). A restauração é conferida na sua máquina por `deploy/testar-restauracao.sh`, num MySQL descartável. Passo a passo em [docs/deploy.md](docs/deploy.md#5-backup-fora-do-servidor).
- Precisa do Docker Compose 2.24 ou mais novo. O CI valida a combinação dos dois arquivos em todo PR.
- Passo a passo completo (servidor, rede só IPv4, primeira subida com o Flyway, conferências, backup, restauração e atualização): [docs/deploy.md](docs/deploy.md).

---

## Configuração para Produção (MySQL)

O `application-prod.properties` já vem no repositório e não contém segredos: tudo vem de variáveis de ambiente.

```bash
cd agendamento-api && ./mvnw -DskipTests package

SPRING_PROFILES_ACTIVE=prod \
DB_URL="jdbc:mysql://host:3306/agendamento_db" \
DB_USER="agendamento" \
DB_PASSWORD="..." \
JWT_SECRET="$(openssl rand -base64 64 | tr -d '\n')" \
ADMIN_USERNAME="gestor" \
ADMIN_PASSWORD="..." \
java -jar target/agendamento-api-1.0.0.jar
```

### Variáveis de ambiente do banco

| Variável | Obrigatória | Descrição |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Recomendada | `prod`. Sem nenhum perfil, o `prod` já é o padrão. |
| `DB_URL` | Sim | JDBC do MySQL, ex.: `jdbc:mysql://host:3306/agendamento_db`. Precisa começar com `jdbc:`. |
| `DB_USER` / `DB_PASSWORD` | Sim | Credenciais do banco. |

No perfil `prod`, as três são conferidas logo na inicialização, antes de qualquer conexão: se alguma estiver ausente ou vazia, ou se o `DB_URL` não começar com `jdbc:`, a aplicação não sobe e a mensagem diz exatamente o que corrigir (por exemplo, `variáveis de ambiente ausentes ou vazias: DB_USER, DB_PASSWORD`), sem mostrar nenhum valor. Nos perfis `dev` e `test` (H2) elas não são usadas.

### Variáveis de ambiente do JWT

| Variável | Obrigatória | Descrição |
|---|---|---|
| `JWT_SECRET` | Sim, fora dos perfis `dev`/`test` | Segredo HS512 com **pelo menos 64 bytes**. Sem ela (ou com menos de 64 bytes), a aplicação não sobe. |
| `JWT_EXPIRATION_MS` | Não | Validade do token em milissegundos, de `1` a `86400000` (24 h); fora disso, a aplicação não sobe. Padrão: `3600000` (1 h). |

Nos perfis `dev` e `test` (sem `prod` junto), sem `JWT_SECRET`, a aplicação gera uma chave aleatória a cada inicialização (os tokens deixam de valer quando ela reinicia). Os testes (`./mvnw test`) ignoram o `JWT_SECRET` da máquina.

> **Por que 1 h e no máximo 24 h:** o token não pode ser revogado, ou seja, quem tiver um token o usa até ele vencer. A validade curta limita o tempo de uso de um token vazado. Quem já tem um `.env` com `JWT_EXPIRATION_MS=86400000` continua com 24 h até trocar o valor. **Valor acima de `86400000` (antes era aceito até 30 dias) impede a aplicação de subir:** baixe-o antes de atualizar. Atualizar não encurta tokens já emitidos; para invalidá-los, troque o `JWT_SECRET`. Renovação (refresh token), rotação e revogação são evoluções futuras.

Gere o segredo numa linha só (o `tr` remove a quebra de linha que o base64 insere e que atrapalha arquivos `.env`):

```bash
export JWT_SECRET="$(openssl rand -base64 64 | tr -d '\n')"
```

### Variáveis de ambiente dos usuários de acesso

| Variável | Obrigatória | Descrição |
|---|---|---|
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` | Sim, fora dos perfis `dev`/`test` | Usuário `ROLE_ADMIN` (painel e escrita na API). Sem elas, a aplicação não sobe. |
| `USER_USERNAME` / `USER_PASSWORD` | Não | Usuário `ROLE_USER` (só leitura na API). Sem as duas, ele não é criado. |

- As duas variáveis de cada usuário vão juntas: só uma delas impede a aplicação de subir.
- Senha com **pelo menos 12 caracteres e no máximo 72 bytes** (limite do BCrypt), sem espaço nas pontas e diferente de `admin123`/`user123`. Os dois usuários não podem ter o mesmo nome (sem diferenciar maiúsculas).
- As senhas ficam em memória só com hash BCrypt e nunca são logadas.
- Nos perfis `dev` e `test` (sem `prod` junto), quem não tiver as variáveis usa `admin/admin123` e `user/user123`, e a tela de login mostra essas credenciais. Os testes (`./mvnw test`) ignoram essas variáveis da máquina.

Gere uma senha forte com `openssl rand -base64 24`.

### Documentação da API (Swagger)

| Variável | Padrão | O que faz |
|---|---|---|
| `AGENDAMENTO_DOCUMENTACAO_API` | `false` (`true` no perfil `dev`) | Liga o Swagger UI (`/swagger-ui.html`) e o documento OpenAPI (`/api-docs` e `/api-docs.yaml`). Desligada, essas rotas respondem `404`. |

Em produção a documentação vem **desligada**, porque o Swagger é o mapa da API: mostra todas as rotas, os campos de cada uma e o formato do token. Ele não expõe dados nem abre acesso, porque as rotas continuam exigindo o token, mas não há motivo para entregar esse mapa por padrão. Para uma demonstração (ex.: o portfólio), ligue de propósito com `AGENDAMENTO_DOCUMENTACAO_API=true`: no `.env`, com o Docker Compose, ou na linha do `java -jar`, rodando o JAR direto (`AGENDAMENTO_DOCUMENTACAO_API=true java -jar ...`). Desligue depois.

### CORS da API

CORS é a regra do navegador que decide se um site em outro domínio (ex.: um front React em `https://app.suaclinica.com.br`) pode chamar a API. Vale só para a API (`/api/**`).

| Variável | Obrigatória | Descrição |
|---|---|---|
| `CORS_ALLOWED_ORIGINS` | Não | Origens liberadas, exatas (esquema + domínio + porta) e separadas por vírgula, ex.: `https://app.suaclinica.com.br,https://admin.suaclinica.com.br`. Propriedade `app.cors.allowed-origins`. |

- No perfil `prod`, sem a variável, **nenhuma origem externa é liberada**: o navegador bloqueia chamadas de outros sites. Ferramentas como `curl` e Postman não passam por CORS e continuam funcionando.
- No perfil `dev`, sem a variável, vale `http://localhost:3000`.
- `*` é recusado na inicialização: as credenciais são liberadas no CORS, e um curinga deixaria qualquer site chamar a API em nome do usuário.
- O CORS vale só para `/api/**`. Painel, portal e o documento OpenAPI (`/api-docs`) não mandam cabeçalhos de CORS, nem para as origens listadas: um script de outro site não consegue ler essas respostas. Um formulário vindo de outro site é barrado pelo token CSRF e pelo cookie de sessão `SameSite=Lax`, e não pelo CORS. Por isso a ativação de conta do portal funciona mesmo com o navegador mandando `Origin: null` (a página usa `Referrer-Policy: no-referrer` para o link não vazar). O Swagger UI do próprio app não é afetado; um front em outro domínio que precise do OpenAPI deve buscá-lo pelo servidor dele.

### Limite de tentativas no login da equipe

O login do painel (`/web/login`) e o da API (`POST /api/v1/auth/login`) usam os mesmos usuários e **dividem os contadores**: quem foi bloqueado num não ganha tentativas novas no outro. Os contadores são separados dos do portal, para erros de clientes não travarem a equipe.

| Variável | Padrão | O que conta |
|---|---|---|
| `AGENDAMENTO_LIMITE_PAINEL_LOGIN_IP` | `10/15m` | Senhas erradas por IP. Login certo não conta. |
| `AGENDAMENTO_LIMITE_PAINEL_LOGIN_USUARIO` | `20/1h` | Senhas erradas por usuário (vindas de qualquer IP, sem diferenciar maiúsculas). Login certo zera o contador. Com o usuário bloqueado, um IP sem erros ainda pode tentar uma vez. |

- **Painel bloqueado:** a tela de login volta com "Muitas tentativas. Tente de novo em X minutos.", status `429` e `Retry-After`.
- **API bloqueada:** `429` no formato de erro da API, com `Retry-After`. Senha errada continua dando `401`.
- As mesmas regras do portal valem aqui: a tentativa conta antes de conferir a senha, IPv6 pela rede `/64`, log com o IP e nunca o usuário, contadores em memória e a configuração de proxy (ver [Limite de tentativas do portal](#limite-de-tentativas-do-portal)). A lógica fica em `LimiteDeLogin`, reaproveitada pelos dois logins.

> **Ao trocar uma senha por suspeita de vazamento, troque também o `JWT_SECRET`.** Os tokens já emitidos continuam válidos até expirar (1 h por padrão, no máximo 24 h para tokens emitidos a partir desta versão; um token emitido antes, com validade maior, vale até o próprio prazo), porque só dependem da assinatura. Um token de um usuário que deixou de existir (nome trocado) passa a ser tratado como requisição sem autenticação.

### Acesso ao portal: ativação e redefinição de senha

Cliente cadastrado pelo painel ou pela API não tem senha e não entra no portal. Liberar a conta só com e-mail e CPF deixaria qualquer pessoa que conheça esses dados tomar a conta, então a clínica entrega um **link de uso único**:

1. No painel, em **Clientes → detalhe → Acesso ao portal**, clique em **Gerar link de ativação** (ou chame `POST /api/v1/clientes/{id}/link-ativacao`).
2. Envie o link só ao cliente (WhatsApp, e-mail). No painel ele aparece uma única vez.
3. O cliente abre o link, cria a senha e já entra no portal. Depois disso, faz login com e-mail e senha.

O mesmo botão vira **Gerar link para redefinir a senha** quando o cliente já tem acesso e esqueceu a senha.

- O código do link tem 256 bits aleatórios e o banco guarda só o hash SHA-256 dele: quem lê o banco ou o log não consegue usar o link.
- Vale uma vez e até a validade. Gerar outro anula o anterior. Link inválido, vencido ou já usado mostra a mesma mensagem genérica.
- A página do link não envia o endereço para outros sites (`Referrer-Policy: no-referrer`).
- Limite conhecido: redefinir a senha não encerra sessões do portal já abertas em outros aparelhos (elas duram até o logout ou o fim da sessão).

| Variável | Padrão | Descrição |
|---|---|---|
| `AGENDAMENTO_PORTAL_ATIVACAO_VALIDADE` | `48h` | Validade do link (`30m`, `48h`, `2d`) |
| `AGENDAMENTO_PORTAL_URL_BASE` | endereço da requisição | Endereço público usado no link, ex.: `https://agenda.suaclinica.com.br`. Defina quando houver proxy ou domínio na frente da aplicação (precisa começar com `http://` ou `https://`). |

### Limite de tentativas do portal

Login, cadastro e ativação são páginas públicas: sem freio, um robô testaria milhares de senhas ou criaria contas em massa. Cada regra conta tentativas numa janela de tempo. Passou do limite, a mesma página mostra "Muitas tentativas. Tente de novo em X minutos." com status `429` e o cabeçalho `Retry-After`, até a janela acabar. Durante o bloqueio, nem a senha certa entra (com a exceção do IP limpo, abaixo).

| Variável | Padrão | O que conta |
|---|---|---|
| `AGENDAMENTO_LIMITE_LOGIN_IP` | `10/15m` | Senhas erradas no login, por IP. Login certo não conta. |
| `AGENDAMENTO_LIMITE_LOGIN_EMAIL` | `20/1h` | Senhas erradas no login, por e-mail (vindas de qualquer IP). Login certo zera o contador. Com o e-mail bloqueado, um IP sem erros nos últimos minutos ainda pode tentar uma vez. |
| `AGENDAMENTO_LIMITE_CADASTRO_IP` | `5/1h` | Cadastros enviados por IP: os feitos, os recusados pela [proteção contra robôs](#proteção-contra-robôs-no-cadastro) e os recusados por e-mail ou CPF já existente. Erro de digitação (senha curta, CPF incompleto) não conta. |
| `AGENDAMENTO_LIMITE_ATIVACAO_IP` | `20/15m` | Links de ativação inválidos, por IP. Link válido não conta. |

O formato é `tentativas/janela`, com as unidades `s`, `m`, `h` ou `d` (janela de 1 s a 30 d). Um valor inválido impede a aplicação de subir, com a mensagem dizendo qual variável corrigir.

- **Por IP e por e-mail:** o limite por IP para o robô que testa muitas contas de um endereço só. O limite por e-mail para o ataque espalhado em muitos IPs contra uma conta.
- **Exceção do IP limpo:** um bloqueio rígido por e-mail deixaria qualquer um trancar a conta de um cliente errando a senha dele a partir de 2 IPs. Por isso, com o e-mail bloqueado, um IP sem nenhum erro na janela do limite por IP ainda pode tentar uma vez. O dono da conta entra de casa ou do celular (e o acerto destrava o e-mail); cada IP do atacante fica com um só chute contra aquele e-mail, em vez de 10.
- **O log** registra o IP bloqueado (uma vez por janela), nunca o e-mail.
- **IPv6 conta pela rede `/64`**: uma conexão costuma receber a faixa inteira, e cada endereço dela teria o próprio limite. **O e-mail conta sem acentos, espaços e maiúsculas**, como o MySQL compara: "víctor@x.com" e "victor@x.com" dividem o mesmo contador.
- **Memória com teto** de 10 mil chaves por regra. Cheia, saem primeiro as janelas vencidas e depois as chaves com menos tentativas, então uma enxurrada de chaves novas não apaga o contador de quem está perto do limite.
- **Atrás de proxy reverso** (nginx, balanceador), todas as requisições chegam com o IP do proxy e o limite por IP valeria para todo mundo junto. Nesse caso defina `SERVER_FORWARD_HEADERS_STRATEGY=native` para usar o IP do cabeçalho `X-Forwarded-For`, e garanta que o proxy sobrescreve esse cabeçalho (o `docker-compose.prod.yml` já faz isso, com o Caddy; ver [Deploy num servidor próprio](#deploy-num-servidor-próprio-vps)). Por padrão o Tomcat confia nesse cabeçalho vindo de qualquer endereço de rede privada (10.x, 172.16–31.x, 192.168.x); se outras máquinas dessas redes alcançam a aplicação sem passar pelo proxy, restrinja ao IP do proxy com `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` (expressão regular, ex.: `10\.0\.0\.5`). Sem proxy, deixe `none` (o padrão): senão qualquer um forja o cabeçalho e escapa do limite.
- **Limites conhecidos:** os contadores ficam na memória da aplicação. Reiniciar zera tudo, e com várias instâncias cada uma conta separado (aí o caminho é guardar os contadores no Redis). Clientes atrás do mesmo IP (rede de operadora com CGNAT, Wi-Fi da clínica) dividem o limite por IP; se isso atrapalhar, aumente os valores.

### Proteção contra robôs no cadastro

O limite por IP freia o volume, mas ainda deixa um robô criar algumas contas por hora em cada IP que usar. O cadastro do portal tem mais duas armadilhas, sem CAPTCHA nem serviço externo (sem chave, sem cookie de terceiros, nada enviado para fora):

- **Campo-isca:** o formulário tem um campo que a pessoa não vê nem alcança (fora da tela, sem foco pelo Tab e fora do leitor de tela). Robô simples preenche todos os campos; se esse vier preenchido, o envio é recusado.
- **Tempo mínimo:** abrir o formulário grava a hora na sessão. Envio antes do tempo mínimo, ou sem ter aberto o formulário, é recusado: uma pessoa leva mais que alguns segundos para preencher.

As duas armadilhas mostram a mesma mensagem ("Não foi possível concluir o cadastro. Confira os dados e envie de novo."), para o robô não descobrir qual o pegou, e o envio recusado conta no limite por IP. O log registra só o motivo, sem nenhum dado digitado. A página volta com o tempo zerado: quem preencheu rápido demais (com o preenchimento automático do navegador, por exemplo) só precisa preencher e enviar de novo (como em qualquer erro do cadastro, os campos voltam vazios). O campo-isca tem um nome sem sentido de propósito: com nomes como "website" ou "email", o preenchimento automático e os gerenciadores de senha o preencheriam, e a pessoa seria recusada como robô.

| Variável | Padrão | Descrição |
|---|---|---|
| `AGENDAMENTO_PORTAL_CADASTRO_TEMPO_MINIMO` | `3s` | Tempo mínimo entre abrir o formulário e enviar, de `1s` a `1m`, com a unidade. `0` desliga só esta conferência (o campo-isca e a exigência de abrir o formulário antes continuam). Outro valor impede a aplicação de subir. |

**Limites conhecidos:** não segura um robô feito sob medida para este site, que espera o tempo mínimo e deixa o campo vazio. O tempo conta por sessão: um robô que guarda o cookie espera uma vez só, e os envios seguintes da mesma sessão não esperam de novo. Contra esses continua valendo o limite por IP; se aparecer abuso, o próximo passo é um CAPTCHA (como Turnstile ou hCaptcha).

---

## Banco de Dados e Migrações

O esquema do banco é criado e alterado só pelo [Flyway](https://documentation.red-gate.com/flyway), com os arquivos SQL de `agendamento-api/src/main/resources/db/migration`. O Hibernate não cria nem altera tabelas: ele apenas confere, ao iniciar, se o banco bate com as entidades (`ddl-auto=validate`). Se não bater, a aplicação não sobe.

- **Dev e testes:** H2 em memória no modo MySQL (`MODE=MySQL`), rodando as mesmas migrações da produção. Um esquema que diverge das entidades quebra os testes, e portanto o CI.
- **Banco vazio:** na primeira inicialização, o Flyway roda todas as migrações e registra cada uma na tabela `flyway_schema_history`.
- **Banco criado antes do Flyway** (pelo antigo `ddl-auto=update`): é marcado como versão 1 sem rodar a `V1__esquema_inicial.sql` (`spring.flyway.baseline-on-migrate`), e os dados ficam intactos. Daí em diante, só as migrações novas são aplicadas. O esquema que o Hibernate criava é igual ao da V1 (testado com MySQL 8.4). Se o banco foi alterado à mão e a validação recusar alguma coluna, compare-o com a `V1__esquema_inicial.sql` antes do deploy.

### Como mudar o esquema

1. Crie um arquivo novo com o próximo número, por exemplo `V2__expediente_profissional.sql`. Nunca edite uma migração que já rodou: o Flyway confere o checksum e a aplicação não sobe.
2. Use SQL que funcione no MySQL 8 e no H2 em modo MySQL.
3. Ajuste a entidade e rode `./mvnw test`: os testes aplicam a migração e validam o esquema.

---

## Licença

MIT License — Copyright (c) 2026 Guilherme Braga
