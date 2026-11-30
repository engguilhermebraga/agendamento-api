-- Esquema inicial: o mesmo que o Hibernate criava com ddl-auto até o Flyway entrar.
-- Bancos já existentes (criados pelo Hibernate) não rodam este arquivo: em prod,
-- spring.flyway.baseline-on-migrate os marca como versão 1.
-- SQL compatível com MySQL 8 e com o H2 em MODE=MySQL (dev e testes).

create table clientes (
    id            bigint       not null auto_increment,
    nome          varchar(100) not null,
    email         varchar(150) not null,
    telefone      varchar(20)  not null,
    cpf           varchar(11)  not null,
    senha         varchar(255),
    criado_em     datetime(6)  not null,
    atualizado_em datetime(6),
    primary key (id),
    constraint uk_clientes_email unique (email),
    constraint uk_clientes_cpf unique (cpf)
);

create table profissionais (
    id            bigint       not null auto_increment,
    nome          varchar(100) not null,
    especialidade varchar(100) not null,
    email         varchar(150) not null,
    telefone      varchar(20)  not null,
    criado_em     datetime(6)  not null,
    atualizado_em datetime(6),
    primary key (id),
    constraint uk_profissionais_email unique (email)
);

create table servicos (
    id              bigint        not null auto_increment,
    nome            varchar(100)  not null,
    descricao       varchar(255),
    duracao_minutos integer       not null,
    preco           decimal(10,2) not null,
    criado_em       datetime(6)   not null,
    atualizado_em   datetime(6),
    primary key (id)
);

create table agendamentos (
    id              bigint      not null auto_increment,
    cliente_id      bigint      not null,
    profissional_id bigint      not null,
    servico_id      bigint      not null,
    data_hora       datetime(6) not null,
    data_hora_fim   datetime(6) not null,
    status          enum ('AGENDADO','CANCELADO','CONCLUIDO','CONFIRMADO') not null,
    criado_em       datetime(6) not null,
    atualizado_em   datetime(6),
    primary key (id),
    constraint fk_agendamentos_cliente foreign key (cliente_id) references clientes (id),
    constraint fk_agendamentos_profissional foreign key (profissional_id) references profissionais (id),
    constraint fk_agendamentos_servico foreign key (servico_id) references servicos (id)
);

-- Busca de conflito de horário: agendamentos de um profissional num intervalo
create index idx_agendamentos_profissional_data on agendamentos (profissional_id, data_hora);
