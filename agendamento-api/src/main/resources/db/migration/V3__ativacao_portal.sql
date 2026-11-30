-- Link de ativação/redefinição de senha do portal, gerado pela clínica (painel ou API).
-- Guarda só o hash SHA-256 do código (64 caracteres hex): quem lê o banco não consegue usar o link.
-- Os dois ficam nulos quando não há link pendente.
alter table clientes add column token_ativacao_hash varchar(64);
alter table clientes add column token_ativacao_expira_em datetime(6);
create unique index uk_clientes_token_ativacao on clientes (token_ativacao_hash);
