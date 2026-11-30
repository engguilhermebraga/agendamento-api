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
- Agendamento em fluxo guiado: escolha de serviço → profissional → data/hora
- Histórico de agendamentos com status atualizado
- Cancelamento de agendamentos futuros, com pelo menos 2 h de antecedência (configurável em `agendamento.cancelamento.antecedencia-horas`)

### API REST (`/api/v1/`)
- Autenticação só via JWT (sem sessão): sem token ou com token inválido → `401`
- CRUD completo de todas as entidades
- Respostas de erro padronizadas em JSON, sem detalhes internos (ver [Erros da API](#erros-da-api))
- Controle de acesso por papel (`ROLE_USER`, `ROLE_ADMIN`)
- Documentação automática via Swagger UI

---

## Stack Tecnológica

| Tecnologia | Versão | Papel |
|---|---|---|
| Java | 21 (LTS) | Linguagem principal |
| Spring Boot | 4.0.5 | Framework base + servidor embutido |
| Spring Web MVC | — | Camada REST e MVC |
| Spring Data JPA + Hibernate | — | Persistência e ORM |
| Spring Security | — | Autenticação e autorização |
| JJWT | 0.12.3 | Tokens JWT para a API REST |
| Thymeleaf | — | Templates HTML server-side |
| Bootstrap | 5.3.3 | Estilização das interfaces |
| SpringDoc OpenAPI | 2.8.6 | Documentação automática (Swagger UI) |
| H2 Database | — | Banco em memória (dev/testes) |
| MySQL Connector | — | Driver para banco persistente (produção) |
| Flyway | — | Migrações versionadas do esquema do banco |
| Docker + Compose | — | Imagem da aplicação e MySQL para rodar com um comando |
| Lombok | — | Redução de boilerplate |
| JUnit 5 + Mockito | — | Testes unitários e de integração |
| Maven | 3.9.x | Build e dependências |
| GitHub Actions + Qodana | — | CI e análise estática de qualidade |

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
# Esperado: Tests run: 281, Failures: 0, Errors: 0, Skipped: 0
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
| Swagger UI | http://localhost:8081/swagger-ui.html |
| OpenAPI JSON | http://localhost:8081/api-docs |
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

> Documentação interativa completa disponível em `/swagger-ui.html` (botão **Authorize** para colar o token).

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
| `401` | Login recusado em `/auth/login` (sempre "Usuário ou senha inválidos.", sem dizer se o usuário existe) |
| `404` | Recurso não encontrado |
| `409` | Regra de negócio (conflito de horário, fora do horário de funcionamento, e-mail duplicado...) ou registro em uso (ex.: excluir um profissional que tem agendamentos) |
| `415` | `Content-Type` diferente de `application/json` |
| `500` | Erro inesperado. A resposta traz só uma mensagem genérica e um código `referencia`; a exceção completa fica no log com o mesmo código |

Nenhuma resposta repete a mensagem interna da exceção (SQL, nomes de classes, stack trace).

Ficam fora desse formato os erros que acontecem antes de chegar a um endpoint, respondidos pelo Spring:
- `401` por falta de token ou token inválido: sem corpo;
- `403` por token sem o papel exigido, `404` de rota inexistente e `405` de método não mapeado: formato padrão do Spring Boot (`timestamp`, `status`, `error`, `path`), também sem detalhes internos.

---

## Testes

```bash
./mvnw test
```

**281 testes** distribuídos em 5 camadas:

| Camada | Ferramenta | Escopo |
|---|---|---|
| Unitária | JUnit 5 + Mockito | Serviços em isolamento total |
| Repositório | JUnit 5 + H2 real | Consultas JPQL com rollback automático |
| Controlador | MockMvc + @WithMockUser | Status HTTP, serialização, controle de acesso e respostas de erro |
| Integração | MockMvc + H2 real | Fluxo completo criação → transições de status, as 4 etapas de agendamento do portal e a ativação de conta pelo link |
| Configuração e segurança | JUnit 5 + MockEnvironment + MockMvc | Perfis dev/prod, migrações Flyway, segredo JWT, credenciais por variável de ambiente, CSRF e as cadeias da API e do painel |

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
| `DB_URL` | Sim | JDBC do MySQL, ex.: `jdbc:mysql://host:3306/agendamento_db`. Sem ela, a aplicação não sobe (erro `'url' must start with "jdbc"`). |
| `DB_USER` / `DB_PASSWORD` | Sim | Credenciais do banco. Sem elas, a aplicação falha ao conectar (`Access denied`). |

### Variáveis de ambiente do JWT

| Variável | Obrigatória | Descrição |
|---|---|---|
| `JWT_SECRET` | Sim, fora dos perfis `dev`/`test` | Segredo HS512 com **pelo menos 64 bytes**. Sem ela (ou com menos de 64 bytes), a aplicação não sobe. |
| `JWT_EXPIRATION_MS` | Não | Validade do token em milissegundos, de 1 a 30 dias. Padrão: `86400000` (24 h). |

Nos perfis `dev` e `test` (sem `prod` junto), sem `JWT_SECRET`, a aplicação gera uma chave aleatória a cada inicialização (os tokens deixam de valer quando ela reinicia). Os testes (`./mvnw test`) ignoram o `JWT_SECRET` da máquina.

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

> **Ao trocar uma senha por suspeita de vazamento, troque também o `JWT_SECRET`.** Os tokens já emitidos continuam válidos até expirar (24 h por padrão), porque só dependem da assinatura. Um token de um usuário que deixou de existir (nome trocado) passa a ser tratado como requisição sem autenticação.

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
