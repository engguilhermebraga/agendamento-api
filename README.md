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
- [Diagramas](#diagramas)
- [Como Executar](#como-executar)
- [URLs Disponíveis](#urls-disponíveis)
- [Credenciais de Desenvolvimento](#credenciais-de-desenvolvimento)
- [API REST](#api-rest)
- [Testes](#testes)
- [Qualidade de Código](#qualidade-de-código)
- [Licença](#licença)

---

## Visão Geral

O sistema resolve o problema de gestão manual de agendamentos em negócios de prestação de serviços (salões, clínicas, estúdios, etc.). Permite que gestores administrem clientes, profissionais e serviços por um painel web, enquanto os próprios clientes podem agendar e acompanhar atendimentos pelo portal de autoatendimento, sem necessidade de ligação ou presença física.

---

## Funcionalidades

### Painel Administrativo (`/dashboard`)
- Cadastro, edição e remoção de **clientes**, **profissionais** e **serviços**
- Criação e gestão de **agendamentos** com validação de conflito de horário
- Transição de status: `AGENDADO → CONFIRMADO → CONCLUIDO` (ou `CANCELADO`)
- Busca e filtragem em todas as listagens
- Dashboard com métricas em tempo real (totais, agendamentos do dia, gráficos)

### Portal do Cliente (`/portal`)
- Cadastro e login com autenticação por sessão, com proteção CSRF nos formulários
- Agendamento em fluxo guiado: escolha de serviço → profissional → data/hora
- Histórico de agendamentos com status atualizado
- Cancelamento de agendamentos futuros

### API REST (`/api/v1/`)
- Autenticação só via JWT (sem sessão): sem token ou com token inválido → `401`
- CRUD completo de todas as entidades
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

> A verificação de conflito de horário usa JPQL com algoritmo de overlap de intervalos (`dataHoraFim` calculado e persistido). Apenas agendamentos `AGENDADO` ou `CONFIRMADO` bloqueiam o horário.

---

## Telas do Sistema

### Painel Administrativo

#### Dashboard
![Dashboard](screenshots/admin/dashboard.png)

#### Listagem de Agendamentos
![Agendamentos](screenshots/admin/agendamentos-listar.png)

#### Novo Agendamento
![Novo Agendamento](screenshots/admin/agendamentos-novo.png)

#### Alterar Status do Agendamento
![Alterar Status](screenshots/admin/agendamentos-status.png)

#### Listagem de Clientes
![Clientes](screenshots/admin/clientes-listar.png)

#### Listagem de Profissionais
![Profissionais](screenshots/admin/profissionais-listar.png)

#### Listagem de Serviços
![Serviços](screenshots/admin/servicos-listar.png)

#### Documentação — Swagger UI
![Swagger UI](screenshots/admin/swagger-ui.png)

---

### Portal do Cliente

#### Tela de Identificação / Login
![Portal Login](screenshots/portal/portal-login.png)

#### Cadastro de Cliente
![Portal Cadastro](screenshots/portal/portal-cadastro.png)

#### Home do Portal
![Portal Home](screenshots/portal/portal-home.png)

#### Fluxo de Agendamento — Escolha do Serviço
![Portal Agendamento Serviço](screenshots/portal/portal-agendamento-servico.png)

#### Fluxo de Agendamento — Escolha do Profissional
![Portal Agendamento Profissional](screenshots/portal/portal-agendamento-profissional.png)

#### Fluxo de Agendamento — Escolha da Data/Hora
![Portal Agendamento Data](screenshots/portal/portal-agendamento-data.png)

#### Confirmação do Agendamento
![Portal Confirmação](screenshots/portal/portal-agendamento-confirmacao.png)

#### Meus Agendamentos
![Portal Meus Agendamentos](screenshots/portal/portal-meus-agendamentos.png)

---

## Diagramas

#### Diagrama de Classes
![Diagrama de Classes](screenshots/diagramas/diagrama-classes.png)

#### Diagrama Entidade-Relacionamento (ER)
![Diagrama ER](screenshots/diagramas/diagrama-er.png)

#### Diagrama de Casos de Uso
![Casos de Uso](screenshots/diagramas/diagrama-casos-de-uso.png)

#### Diagrama de Sequência — Fluxo de Agendamento
![Diagrama de Sequência](screenshots/diagramas/diagrama-sequencia-agendamento.png)

#### Arquitetura do Sistema
![Arquitetura](screenshots/diagramas/diagrama-arquitetura.png)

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
# Esperado: Tests run: 195, Failures: 0, Errors: 0, Skipped: 0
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
| Console H2 | http://localhost:8081/h2-console |

---

## Credenciais de Desenvolvimento

### Painel Administrativo (Form Login)

Valem **somente nos perfis `dev` e `test`**, quando `ADMIN_*`/`USER_*` não estão definidas. Em produção a aplicação não aceita essas senhas (ver [Usuários de acesso](#variáveis-de-ambiente-dos-usuários-de-acesso)).

| Usuário | Senha | Papel |
|---|---|---|
| `admin` | `admin123` | ROLE_ADMIN |
| `user` | `user123` | ROLE_USER |

### Portal do Cliente

Qualquer cliente criado pelo `DataInitializer` com senha `cliente123`.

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

### Como a segurança está organizada

São duas cadeias de filtros do Spring Security (`SecurityConfig`):

| Cadeia | Caminhos | Autenticação | CSRF |
|---|---|---|---|
| API | `/api/**` | Só JWT no header `Authorization`. Sem sessão: o cookie do painel **não** autentica a API. | Desligado (sem cookie de autenticação, não há o que forjar) |
| Web | painel (`/dashboard`, `/web/**`), portal (`/portal/**`) e o resto | Sessão (form login no painel; sessão própria no portal) | **Ligado**: os formulários com `th:action` recebem o campo `_csrf` automaticamente; POST sem ele → `403` |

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
| `GET /profissionais` | Listar todos | USER |
| `POST /profissionais` | Cadastrar | ADMIN |
| `PUT /profissionais/{id}` | Atualizar | ADMIN |
| `DELETE /profissionais/{id}` | Remover | ADMIN |
| `GET /servicos` | Listar todos | USER |
| `POST /servicos` | Cadastrar | ADMIN |
| `PUT /servicos/{id}` | Atualizar | ADMIN |
| `DELETE /servicos/{id}` | Remover | ADMIN |
| `GET /agendamentos` | Listar (filtros: status, data) | USER |
| `POST /agendamentos` | Criar | USER |
| `PUT /agendamentos/{id}` | Atualizar | ADMIN |
| `PATCH /agendamentos/{id}/status` | Transição de status | ADMIN |
| `DELETE /agendamentos/{id}` | Remover | ADMIN |

> Documentação interativa completa disponível em `/swagger-ui.html`.

---

## Testes

```bash
./mvnw test
```

**195 testes** distribuídos em 5 camadas:

| Camada | Ferramenta | Escopo |
|---|---|---|
| Unitária | JUnit 5 + Mockito | Serviços em isolamento total |
| Repositório | JUnit 5 + H2 real | Consultas JPQL com rollback automático |
| Controlador | MockMvc + @WithMockUser | Status HTTP, serialização e controle de acesso |
| Integração | MockMvc + H2 real | Fluxo completo criação → transições de status |
| Configuração e segurança | JUnit 5 + MockEnvironment + MockMvc | Perfis dev/prod, segredo JWT, credenciais por variável de ambiente, CSRF e as cadeias da API e do painel |

---

## Qualidade de Código

O projeto usa [Qodana](https://www.jetbrains.com/qodana/) via GitHub Actions para análise estática automatizada a cada push e pull request. O workflow está em `.github/workflows/qodana_code_quality.yml`.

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
| `JPA_DDL_AUTO` | Não | Padrão `update` (cria e ajusta as tabelas sem apagar dados). Passa a ser `validate` quando o projeto usar Flyway. |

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

---

## Licença

MIT License — Copyright (c) 2026 Guilherme Braga
